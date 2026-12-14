use super::layout::{
    compute_docked_below_y, compute_snapped_rect, compute_widget_layout, is_vertically_docked,
    SnapRect, BOTTOM_PAD_DIP, HEADER_HEIGHT_DIP, ROW_HEIGHT_DIP, TOP_LIST_PAD_DIP,
    WIDGET_WIDTH_DIP,
};
use super::{
    NativeWidgetAction, NativeWidgetKind, NativeWidgetSnapshot, SharedWidgetSnapshots,
};
use crate::models::{ThemeMode, WidgetLayerMode};
use std::cell::RefCell;
use std::ffi::c_void;
use std::mem::{size_of, zeroed};
use std::ptr::null_mut;
use std::sync::atomic::{AtomicIsize, Ordering};
use std::sync::mpsc;
use std::sync::{Arc, Mutex};
use windows::core::{w, PCWSTR};
use windows::Win32::Foundation::{COLORREF, HWND, LPARAM, LRESULT, POINT, RECT, SIZE, WPARAM};
use windows::Win32::Graphics::Direct2D::Common::{
    D2D1_ALPHA_MODE_PREMULTIPLIED, D2D1_COLOR_F, D2D1_FIGURE_BEGIN_FILLED,
    D2D1_FIGURE_END_CLOSED, D2D1_PIXEL_FORMAT, D2D_POINT_2F, D2D_RECT_F,
};
use windows::Win32::Graphics::Direct2D::{
    D2D1CreateFactory, ID2D1DCRenderTarget, ID2D1Factory, ID2D1SolidColorBrush,
    D2D1_ANTIALIAS_MODE_PER_PRIMITIVE, D2D1_DRAW_TEXT_OPTIONS_CLIP, D2D1_FACTORY_TYPE_SINGLE_THREADED,
    D2D1_FEATURE_LEVEL_DEFAULT, D2D1_RENDER_TARGET_PROPERTIES, D2D1_RENDER_TARGET_TYPE_DEFAULT,
    D2D1_RENDER_TARGET_USAGE_NONE, D2D1_ROUNDED_RECT, D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE,
};
use windows::Win32::Graphics::DirectWrite::{
    DWriteCreateFactory, IDWriteFactory, IDWriteTextFormat, DWRITE_FACTORY_TYPE_SHARED,
    DWRITE_FONT_STRETCH_NORMAL, DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_WEIGHT_MEDIUM,
    DWRITE_FONT_WEIGHT_NORMAL, DWRITE_FONT_WEIGHT_SEMI_BOLD, DWRITE_MEASURING_MODE_NATURAL,
    DWRITE_PARAGRAPH_ALIGNMENT_CENTER, DWRITE_TEXT_ALIGNMENT_CENTER, DWRITE_TEXT_ALIGNMENT_LEADING,
    DWRITE_TEXT_ALIGNMENT_TRAILING,
    DWRITE_TEXT_RANGE, DWRITE_TRIMMING, DWRITE_TRIMMING_GRANULARITY_CHARACTER,
    DWRITE_WORD_WRAPPING_NO_WRAP,
};
use windows::Win32::Graphics::Dwm::{
    DwmSetWindowAttribute, DWMWCP_DONOTROUND, DWMWA_BORDER_COLOR, DWMWA_WINDOW_CORNER_PREFERENCE,
    DWM_WINDOW_CORNER_PREFERENCE,
};
use windows::Win32::Graphics::Dxgi::Common::DXGI_FORMAT_B8G8R8A8_UNORM;
use windows::Win32::Graphics::Gdi::{
    CreateCompatibleDC, CreateDIBSection, DeleteDC, DeleteObject, GetDC, GetMonitorInfoW,
    MonitorFromRect, MonitorFromWindow, ReleaseDC, SelectObject, AC_SRC_ALPHA, AC_SRC_OVER, BI_RGB,
    BITMAPINFO, BITMAPINFOHEADER, BLENDFUNCTION, DIB_RGB_COLORS, HBITMAP, HDC, HGDIOBJ,
    MONITORINFO, MONITOR_DEFAULTTONEAREST,
};
use windows::Win32::System::Com::{CoInitializeEx, CoUninitialize, COINIT_APARTMENTTHREADED};
use windows::Win32::System::LibraryLoader::GetModuleHandleW;
use windows::Win32::System::Threading::GetCurrentThreadId;
use windows::Win32::UI::HiDpi::GetDpiForWindow;
use windows::Win32::UI::Input::KeyboardAndMouse::{
    GetAsyncKeyState, ReleaseCapture, SetCapture, TrackMouseEvent, TME_LEAVE, TRACKMOUSEEVENT,
    VK_MENU,
};
use windows::Win32::UI::WindowsAndMessaging::{
    CreateWindowExW, DefWindowProcW, DestroyWindow, DispatchMessageW, FindWindowW, GetMessageW,
    GetWindowLongPtrW, GetWindowRect, IsWindowVisible, PostMessageW, PostThreadMessageW,
    RegisterClassExW, SetWindowLongPtrW, SetWindowPos, ShowWindow, SystemParametersInfoW,
    TranslateMessage, UpdateLayeredWindow, CS_HREDRAW, CS_VREDRAW, GWLP_HWNDPARENT,
    GWLP_USERDATA, GWL_EXSTYLE, HWND_BOTTOM, HWND_NOTOPMOST, HWND_TOPMOST, MSG, SPI_GETWORKAREA,
    SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, SW_HIDE, SW_SHOWNA,
    SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS, ULW_ALPHA, WINDOWPOS, WM_APP, WM_DPICHANGED,
    WM_EXITSIZEMOVE, WM_LBUTTONDOWN, WM_LBUTTONUP, WM_MOUSEMOVE, WM_MOUSEWHEEL, WM_MOVING,
    WM_NCDESTROY, WM_QUIT, WM_WINDOWPOSCHANGING, WNDCLASSEXW, WS_EX_APPWINDOW, WS_EX_LAYERED,
    WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW, WS_POPUP,
};

const WM_APP_SYNC: u32 = WM_APP + 1;
const WM_MOUSELEAVE: u32 = 0x02A3;

pub struct NativeWidgetThreadHandle {
    thread_id: u32,
    tasks_hwnd: Arc<AtomicIsize>,
    routines_hwnd: Arc<AtomicIsize>,
}

impl NativeWidgetThreadHandle {
    pub fn notify_sync(&self) {
        unsafe {
            let h1 = self.tasks_hwnd.load(Ordering::SeqCst);
            if h1 != 0 {
                let _ = PostMessageW(HWND(h1 as *mut c_void), WM_APP_SYNC, WPARAM(0), LPARAM(0));
            }
            let h2 = self.routines_hwnd.load(Ordering::SeqCst);
            if h2 != 0 {
                let _ = PostMessageW(HWND(h2 as *mut c_void), WM_APP_SYNC, WPARAM(0), LPARAM(0));
            }
        }
    }

    pub fn shutdown(&self) {
        unsafe {
            let _ = PostThreadMessageW(self.thread_id, WM_QUIT, WPARAM(0), LPARAM(0));
        }
    }
}

pub fn spawn_widget_thread(
    snapshots: Arc<Mutex<SharedWidgetSnapshots>>,
    on_action: Arc<dyn Fn(NativeWidgetAction) + Send + Sync>,
) -> Option<NativeWidgetThreadHandle> {
    let (tx, rx) = mpsc::channel::<Option<NativeWidgetThreadHandle>>();

    std::thread::Builder::new()
        .name("kokina-native-widgets".to_string())
        .spawn(move || unsafe {
            let _ = CoInitializeEx(None, COINIT_APARTMENTTHREADED);
            let thread_id = GetCurrentThreadId();
            let tasks_hwnd = Arc::new(AtomicIsize::new(0));
            let routines_hwnd = Arc::new(AtomicIsize::new(0));

            let Ok(d2d_factory) =
                D2D1CreateFactory::<ID2D1Factory>(D2D1_FACTORY_TYPE_SINGLE_THREADED, None)
            else {
                let _ = tx.send(None);
                CoUninitialize();
                return;
            };

            let Ok(dwrite_factory) =
                DWriteCreateFactory::<IDWriteFactory>(DWRITE_FACTORY_TYPE_SHARED)
            else {
                let _ = tx.send(None);
                CoUninitialize();
                return;
            };

            let Ok(hinstance) = GetModuleHandleW(None) else {
                let _ = tx.send(None);
                CoUninitialize();
                return;
            };

            let class_name = w!("KokinaNativeWidgetWindowClass");
            let wc = WNDCLASSEXW {
                cbSize: size_of::<WNDCLASSEXW>() as u32,
                style: CS_HREDRAW | CS_VREDRAW,
                lpfnWndProc: Some(widget_wnd_proc),
                hInstance: hinstance.into(),
                lpszClassName: class_name,
                ..zeroed()
            };
            let _ = RegisterClassExW(&wc);

            let renderer = RcRenderer::new(d2d_factory, dwrite_factory);
            let docked_below: Arc<Mutex<Option<(NativeWidgetKind, NativeWidgetKind)>>> =
                Arc::new(Mutex::new(None));

            let tasks_state = Box::new(WidgetWindowState::new(
                NativeWidgetKind::Tasks,
                Arc::clone(&routines_hwnd),
                Arc::clone(&snapshots),
                Arc::clone(&docked_below),
                Arc::clone(&on_action),
                renderer.clone(),
            ));
            let routines_state = Box::new(WidgetWindowState::new(
                NativeWidgetKind::Routines,
                Arc::clone(&tasks_hwnd),
                Arc::clone(&snapshots),
                Arc::clone(&docked_below),
                Arc::clone(&on_action),
                renderer.clone(),
            ));

            let tasks_ptr = Box::into_raw(tasks_state);
            let routines_ptr = Box::into_raw(routines_state);

            let hwnd_tasks = CreateWindowExW(
                WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE,
                class_name,
                w!("Kokina Görevler"),
                WS_POPUP,
                0,
                0,
                272,
                160,
                None,
                None,
                hinstance,
                Some(tasks_ptr.cast()),
            );

            let hwnd_routines = CreateWindowExW(
                WS_EX_LAYERED | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE,
                class_name,
                w!("Kokina Rutinler"),
                WS_POPUP,
                0,
                0,
                272,
                160,
                None,
                None,
                hinstance,
                Some(routines_ptr.cast()),
            );

            let (ht, hr) = match (hwnd_tasks, hwnd_routines) {
                (Ok(ht), Ok(hr)) => (ht, hr),
                (res1, res2) => {
                    if let Ok(ht) = res1 {
                        let _ = DestroyWindow(ht);
                    } else {
                        drop(Box::from_raw(tasks_ptr));
                    }
                    if let Ok(hr) = res2 {
                        let _ = DestroyWindow(hr);
                    } else {
                        drop(Box::from_raw(routines_ptr));
                    }
                    let _ = tx.send(None);
                    CoUninitialize();
                    return;
                }
            };

            tasks_hwnd.store(ht.0 as isize, Ordering::SeqCst);
            routines_hwnd.store(hr.0 as isize, Ordering::SeqCst);

            (*tasks_ptr).hwnd = ht;
            (*routines_ptr).hwnd = hr;
            (*tasks_ptr).sync_from_snapshot(true);
            (*routines_ptr).sync_from_snapshot(true);

            let handle = NativeWidgetThreadHandle {
                thread_id,
                tasks_hwnd: Arc::clone(&tasks_hwnd),
                routines_hwnd: Arc::clone(&routines_hwnd),
            };
            let _ = tx.send(Some(handle));

            let mut msg = MSG::default();
            while GetMessageW(&mut msg, None, 0, 0).as_bool() {
                let _ = TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }

            let _ = DestroyWindow(ht);
            let _ = DestroyWindow(hr);
            CoUninitialize();
        })
        .ok()?;

    rx.recv().ok().flatten()
}

#[derive(Clone)]
struct RcRenderer {
    inner: std::rc::Rc<RefCell<D2DRenderer>>,
}

impl RcRenderer {
    fn new(d2d_factory: ID2D1Factory, dwrite_factory: IDWriteFactory) -> Self {
        Self {
            inner: std::rc::Rc::new(RefCell::new(D2DRenderer::new(d2d_factory, dwrite_factory))),
        }
    }
}

struct D2DRenderer {
    d2d_factory: ID2D1Factory,
    dwrite_factory: IDWriteFactory,
    dc_target: Option<ID2D1DCRenderTarget>,
    title_format: Option<IDWriteTextFormat>,
    row_format: Option<IDWriteTextFormat>,
    badge_format: Option<IDWriteTextFormat>,
    skip_format: Option<IDWriteTextFormat>,
    empty_format: Option<IDWriteTextFormat>,
}

impl D2DRenderer {
    fn new(d2d_factory: ID2D1Factory, dwrite_factory: IDWriteFactory) -> Self {
        let props = D2D1_RENDER_TARGET_PROPERTIES {
            r#type: D2D1_RENDER_TARGET_TYPE_DEFAULT,
            pixelFormat: D2D1_PIXEL_FORMAT {
                format: DXGI_FORMAT_B8G8R8A8_UNORM,
                alphaMode: D2D1_ALPHA_MODE_PREMULTIPLIED,
            },
            dpiX: 96.0,
            dpiY: 96.0,
            usage: D2D1_RENDER_TARGET_USAGE_NONE,
            minLevel: D2D1_FEATURE_LEVEL_DEFAULT,
        };
        let dc_target = unsafe { d2d_factory.CreateDCRenderTarget(&props).ok() };
        if let Some(ref rt) = dc_target {
            unsafe {
                rt.SetTextAntialiasMode(D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
            }
        }

        let title_format = Self::make_format(
            &dwrite_factory,
            12.5,
            DWRITE_FONT_WEIGHT_SEMI_BOLD,
            DWRITE_TEXT_ALIGNMENT_LEADING,
        );
        let row_format = Self::make_format(
            &dwrite_factory,
            12.5,
            DWRITE_FONT_WEIGHT_NORMAL,
            DWRITE_TEXT_ALIGNMENT_LEADING,
        );
        let badge_format = Self::make_format(
            &dwrite_factory,
            11.0,
            DWRITE_FONT_WEIGHT_MEDIUM,
            DWRITE_TEXT_ALIGNMENT_TRAILING,
        );
        let skip_format = Self::make_format(
            &dwrite_factory,
            10.5,
            DWRITE_FONT_WEIGHT_SEMI_BOLD,
            DWRITE_TEXT_ALIGNMENT_CENTER,
        );
        let empty_format = Self::make_format(
            &dwrite_factory,
            12.5,
            DWRITE_FONT_WEIGHT_NORMAL,
            DWRITE_TEXT_ALIGNMENT_LEADING,
        );

        Self {
            d2d_factory,
            dwrite_factory,
            dc_target,
            title_format,
            row_format,
            badge_format,
            skip_format,
            empty_format,
        }
    }

    fn make_format(
        factory: &IDWriteFactory,
        size: f32,
        weight: windows::Win32::Graphics::DirectWrite::DWRITE_FONT_WEIGHT,
        align: windows::Win32::Graphics::DirectWrite::DWRITE_TEXT_ALIGNMENT,
    ) -> Option<IDWriteTextFormat> {
        unsafe {
            let fmt = factory
                .CreateTextFormat(
                    w!("Segoe UI"),
                    None,
                    weight,
                    DWRITE_FONT_STYLE_NORMAL,
                    DWRITE_FONT_STRETCH_NORMAL,
                    size,
                    w!("tr-TR"),
                )
                .ok()?;
            let _ = fmt.SetTextAlignment(align);
            let _ = fmt.SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
            let _ = fmt.SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
            if let Ok(ellipsis) = factory.CreateEllipsisTrimmingSign(&fmt) {
                let trim = DWRITE_TRIMMING {
                    granularity: DWRITE_TRIMMING_GRANULARITY_CHARACTER,
                    delimiter: 0,
                    delimiterCount: 0,
                };
                let _ = fmt.SetTrimming(&trim, Some(&ellipsis));
            }
            Some(fmt)
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum HoverTarget {
    None,
    LockBtn,
    LayerBtn,
    Row(usize),
    RowSkip(usize),
}

struct DibSurface {
    hdc: HDC,
    hbmp: HBITMAP,
    old_obj: HGDIOBJ,
    width_px: i32,
    height_px: i32,
}

impl DibSurface {
    fn ensure(slot: &mut Option<DibSurface>, width_px: i32, height_px: i32) -> Option<&DibSurface> {
        let needs_new = match slot {
            Some(s) => s.width_px != width_px || s.height_px != height_px,
            None => true,
        };
        if needs_new {
            *slot = Self::create(width_px.max(1), height_px.max(1));
        }
        slot.as_ref()
    }

    fn create(width_px: i32, height_px: i32) -> Option<Self> {
        unsafe {
            let screen_dc = GetDC(None);
            let mem_dc = CreateCompatibleDC(screen_dc);
            let _ = ReleaseDC(None, screen_dc);
            if mem_dc.is_invalid() {
                return None;
            }
            let bmi = BITMAPINFO {
                bmiHeader: BITMAPINFOHEADER {
                    biSize: size_of::<BITMAPINFOHEADER>() as u32,
                    biWidth: width_px,
                    biHeight: -height_px,
                    biPlanes: 1,
                    biBitCount: 32,
                    biCompression: BI_RGB.0,
                    ..zeroed()
                },
                ..zeroed()
            };
            let mut bits: *mut c_void = null_mut();
            let hbmp = CreateDIBSection(mem_dc, &bmi, DIB_RGB_COLORS, &mut bits, None, 0).ok()?;
            let old_obj = SelectObject(mem_dc, hbmp);
            Some(Self {
                hdc: mem_dc,
                hbmp,
                old_obj,
                width_px,
                height_px,
            })
        }
    }
}

impl Drop for DibSurface {
    fn drop(&mut self) {
        unsafe {
            let _ = SelectObject(self.hdc, self.old_obj);
            let _ = DeleteObject(self.hbmp);
            let _ = DeleteDC(self.hdc);
        }
    }
}

struct WidgetWindowState {
    hwnd: HWND,
    sibling_hwnd: Arc<AtomicIsize>,
    kind: NativeWidgetKind,
    snapshots: Arc<Mutex<SharedWidgetSnapshots>>,
    docked_below: Arc<Mutex<Option<(NativeWidgetKind, NativeWidgetKind)>>>,
    on_action: Arc<dyn Fn(NativeWidgetAction) + Send + Sync>,
    renderer: RcRenderer,
    dib: Option<DibSurface>,
    scroll_offset_dip: f32,
    hover: HoverTarget,
    tracking_leave: bool,
    dragging: bool,
    drag_moved: bool,
    drag_start_cursor: POINT,
    drag_start_win_pos: POINT,
    last_visible: bool,
    last_layer: Option<WidgetLayerMode>,
    last_x: Option<i32>,
    last_y: Option<i32>,
    current_layer_mode: WidgetLayerMode,
    current_locked: bool,
}

impl WidgetWindowState {
    fn new(
        kind: NativeWidgetKind,
        sibling_hwnd: Arc<AtomicIsize>,
        snapshots: Arc<Mutex<SharedWidgetSnapshots>>,
        docked_below: Arc<Mutex<Option<(NativeWidgetKind, NativeWidgetKind)>>>,
        on_action: Arc<dyn Fn(NativeWidgetAction) + Send + Sync>,
        renderer: RcRenderer,
    ) -> Self {
        Self {
            hwnd: HWND(null_mut()),
            sibling_hwnd,
            kind,
            snapshots,
            docked_below,
            on_action,
            renderer,
            dib: None,
            scroll_offset_dip: 0.0,
            hover: HoverTarget::None,
            tracking_leave: false,
            dragging: false,
            drag_moved: false,
            drag_start_cursor: POINT::default(),
            drag_start_win_pos: POINT::default(),
            last_visible: false,
            last_layer: None,
            last_x: None,
            last_y: None,
            current_layer_mode: WidgetLayerMode::DesktopPinned,
            current_locked: false,
        }
    }

    fn snapshot(&self) -> NativeWidgetSnapshot {
        let guard = self.snapshots.lock().unwrap();
        match self.kind {
            NativeWidgetKind::Tasks => guard.tasks.clone(),
            NativeWidgetKind::Routines => guard.routines.clone(),
        }
    }

    fn dpi(&self) -> f32 {
        unsafe {
            let d = GetDpiForWindow(self.hwnd);
            if d == 0 {
                96.0
            } else {
                d as f32
            }
        }
    }

    fn work_area_rect(&self) -> RECT {
        unsafe {
            let hmon = MonitorFromWindow(self.hwnd, MONITOR_DEFAULTTONEAREST);
            if !hmon.is_invalid() {
                let mut info = MONITORINFO {
                    cbSize: size_of::<MONITORINFO>() as u32,
                    ..zeroed()
                };
                if GetMonitorInfoW(hmon, &mut info).as_bool() {
                    return info.rcWork;
                }
            }
            let mut rect = RECT::default();
            let _ = SystemParametersInfoW(
                SPI_GETWORKAREA,
                0,
                Some((&mut rect as *mut RECT).cast()),
                SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS(0),
            );
            rect
        }
    }

    fn snap_rect_in_place(&self, rect: &mut RECT) {
        unsafe {
            let alt_down = GetAsyncKeyState(VK_MENU.0 as i32) < 0;
            if alt_down {
                return;
            }
            let hmon = MonitorFromRect(rect, MONITOR_DEFAULTTONEAREST);
            let work_rc = if !hmon.is_invalid() {
                let mut info = MONITORINFO {
                    cbSize: size_of::<MONITORINFO>() as u32,
                    ..zeroed()
                };
                if GetMonitorInfoW(hmon, &mut info).as_bool() {
                    info.rcWork
                } else {
                    self.work_area_rect()
                }
            } else {
                self.work_area_rect()
            };

            let other_snap = self.sibling_visible_rect().map(|(_, _, sib_rc)| SnapRect {
                left: sib_rc.left,
                top: sib_rc.top,
                right: sib_rc.right,
                bottom: sib_rc.bottom,
            });

            let scale = self.dpi() / 96.0;
            let snapped = compute_snapped_rect(
                SnapRect {
                    left: rect.left,
                    top: rect.top,
                    right: rect.right,
                    bottom: rect.bottom,
                },
                SnapRect {
                    left: work_rc.left,
                    top: work_rc.top,
                    right: work_rc.right,
                    bottom: work_rc.bottom,
                },
                other_snap,
                scale,
                false,
            );
            rect.left = snapped.left;
            rect.top = snapped.top;
            rect.right = snapped.right;
            rect.bottom = snapped.bottom;
        }
    }

    fn sibling_visible_rect(&self) -> Option<(HWND, NativeWidgetKind, RECT)> {
        let sib_raw = self.sibling_hwnd.load(Ordering::Relaxed);
        if sib_raw == 0 {
            return None;
        }
        let sib = HWND(sib_raw as *mut c_void);
        unsafe {
            if !IsWindowVisible(sib).as_bool() {
                return None;
            }
            let mut sib_rc = RECT::default();
            if GetWindowRect(sib, &mut sib_rc).is_ok() {
                let sib_kind = match self.kind {
                    NativeWidgetKind::Tasks => NativeWidgetKind::Routines,
                    NativeWidgetKind::Routines => NativeWidgetKind::Tasks,
                };
                Some((sib, sib_kind, sib_rc))
            } else {
                None
            }
        }
    }

    fn finish_drag_and_update_dock(&mut self) {
        let mut wr = RECT::default();
        let got_self = unsafe { GetWindowRect(self.hwnd, &mut wr).is_ok() };
        if got_self {
            self.last_x = Some(wr.left);
            self.last_y = Some(wr.top);
            (self.on_action)(NativeWidgetAction::SavePosition(
                self.kind, wr.left, wr.top,
            ));
        }

        let next_dock = if got_self {
            if let Some((_, sib_kind, sib_rc)) = self.sibling_visible_rect() {
                let scale = self.dpi() / 96.0;
                let self_snap = SnapRect {
                    left: wr.left,
                    top: wr.top,
                    right: wr.right,
                    bottom: wr.bottom,
                };
                let sib_snap = SnapRect {
                    left: sib_rc.left,
                    top: sib_rc.top,
                    right: sib_rc.right,
                    bottom: sib_rc.bottom,
                };
                if is_vertically_docked(sib_snap, self_snap, scale) {
                    Some((sib_kind, self.kind))
                } else if is_vertically_docked(self_snap, sib_snap, scale) {
                    Some((self.kind, sib_kind))
                } else {
                    None
                }
            } else {
                None
            }
        } else {
            None
        };

        *self.docked_below.lock().unwrap() = next_dock;
    }

    fn apply_docked_reflow(&mut self, scale: f32, work: RECT) {
        let Some((upper_kind, lower_kind)) = *self.docked_below.lock().unwrap() else {
            return;
        };
        let Some((sib_hwnd, sib_kind, sib_rc)) = self.sibling_visible_rect() else {
            return;
        };
        let mut self_rc = RECT::default();
        if unsafe { !GetWindowRect(self.hwnd, &mut self_rc).is_ok() } {
            return;
        }
        let work_snap = SnapRect {
            left: work.left,
            top: work.top,
            right: work.right,
            bottom: work.bottom,
        };

        let (target_hwnd, target_rc, upper_bottom) =
            if self.kind == upper_kind && sib_kind == lower_kind {
                (sib_hwnd, sib_rc, self_rc.bottom)
            } else if self.kind == lower_kind && sib_kind == upper_kind {
                (self.hwnd, self_rc, sib_rc.bottom)
            } else {
                return;
            };

        let lower_h = (target_rc.bottom - target_rc.top).max(1);
        let new_y = compute_docked_below_y(upper_bottom, lower_h, work_snap, scale);
        if new_y != target_rc.top {
            unsafe {
                let _ = SetWindowPos(
                    target_hwnd,
                    None,
                    target_rc.left,
                    new_y,
                    0,
                    0,
                    SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE,
                );
            }
            if target_hwnd == self.hwnd {
                self.last_y = Some(new_y);
            }
            {
                let mut guard = self.snapshots.lock().unwrap();
                match lower_kind {
                    NativeWidgetKind::Tasks => guard.tasks.y = Some(new_y),
                    NativeWidgetKind::Routines => guard.routines.y = Some(new_y),
                }
            }
            (self.on_action)(NativeWidgetAction::SavePosition(
                lower_kind,
                target_rc.left,
                new_y,
            ));
        }
    }

    fn sync_from_snapshot(&mut self, initial_setup: bool) {
        let snap = self.snapshot();
        self.current_layer_mode = snap.layer_mode;
        self.current_locked = snap.locked;

        let dpi = self.dpi();
        let scale = dpi / 96.0;
        let work = self.work_area_rect();
        let work_h_dip = ((work.bottom - work.top).max(200) as f32) / scale;
        let layout = compute_widget_layout(snap.rows.len(), work_h_dip);
        self.scroll_offset_dip = self.scroll_offset_dip.clamp(0.0, layout.max_scroll_dip);

        let phys_w = (WIDGET_WIDTH_DIP * scale).round() as i32;
        let phys_h = (layout.height_dip * scale).round() as i32;

        // Position check (if none saved yet, dock cleanly near top-right work area)
        let (target_x, target_y) = match (snap.x, snap.y) {
            (Some(x), Some(y)) => (x, y),
            _ => {
                let margin = (18.0 * scale).round() as i32;
                let default_x = (work.right - phys_w - margin).max(work.left + margin);
                let default_y = match self.kind {
                    NativeWidgetKind::Tasks => work.top + margin,
                    NativeWidgetKind::Routines => work.top + margin + (220.0 * scale).round() as i32,
                };
                (default_x, default_y)
            }
        };

        if initial_setup || self.last_x != Some(target_x) || self.last_y != Some(target_y) {
            unsafe {
                let _ = SetWindowPos(
                    self.hwnd,
                    None,
                    target_x,
                    target_y,
                    phys_w,
                    phys_h,
                    SWP_NOZORDER | SWP_NOACTIVATE,
                );
            }
            self.last_x = Some(target_x);
            self.last_y = Some(target_y);
        } else {
            unsafe {
                let _ = SetWindowPos(
                    self.hwnd,
                    None,
                    0,
                    0,
                    phys_w,
                    phys_h,
                    SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE,
                );
            }
        }

        if initial_setup || self.last_layer != Some(snap.layer_mode) {
            apply_native_layer_style(self.hwnd, snap.layer_mode);
            self.last_layer = Some(snap.layer_mode);
        }

        if snap.visible {
            self.render_and_present(&snap, layout, dpi, phys_w, phys_h);
            if !self.last_visible || initial_setup {
                unsafe {
                    let _ = ShowWindow(self.hwnd, SW_SHOWNA);
                }
                apply_native_layer_style(self.hwnd, snap.layer_mode);
            }
            self.last_visible = true;
            if !initial_setup {
                self.apply_docked_reflow(scale, work);
            }
        } else {
            if self.last_visible || initial_setup {
                unsafe {
                    let _ = ShowWindow(self.hwnd, SW_HIDE);
                }
            }
            self.last_visible = false;
        }
    }

    fn repaint_only(&mut self) {
        let snap = self.snapshot();
        if !snap.visible {
            return;
        }
        let dpi = self.dpi();
        let scale = dpi / 96.0;
        let work = self.work_area_rect();
        let work_h_dip = ((work.bottom - work.top).max(200) as f32) / scale;
        let layout = compute_widget_layout(snap.rows.len(), work_h_dip);
        self.scroll_offset_dip = self.scroll_offset_dip.clamp(0.0, layout.max_scroll_dip);
        let phys_w = (WIDGET_WIDTH_DIP * scale).round() as i32;
        let phys_h = (layout.height_dip * scale).round() as i32;
        self.render_and_present(&snap, layout, dpi, phys_w, phys_h);
    }

    fn render_and_present(
        &mut self,
        snap: &NativeWidgetSnapshot,
        layout: super::layout::WidgetLayoutMetrics,
        dpi: f32,
        phys_w: i32,
        phys_h: i32,
    ) {
        let Some(surface) = DibSurface::ensure(&mut self.dib, phys_w, phys_h) else {
            return;
        };

        let renderer = self.renderer.inner.borrow_mut();
        let Some(rt) = renderer.dc_target.clone() else {
            return;
        };

        let bind_rect = RECT {
            left: 0,
            top: 0,
            right: phys_w,
            bottom: phys_h,
        };

        unsafe {
            if rt.BindDC(surface.hdc, &bind_rect).is_err() {
                return;
            }
            rt.SetDpi(dpi, dpi);
            rt.BeginDraw();
            rt.Clear(Some(&D2D1_COLOR_F {
                r: 0.0,
                g: 0.0,
                b: 0.0,
                a: 0.0,
            }));

            let is_dark = snap.theme == ThemeMode::Dark;
            let bg_color = if is_dark {
                rgba(18, 20, 23, 0.96)
            } else {
                rgba(255, 255, 255, 0.96)
            };
            let border_color = if is_dark {
                rgba(255, 255, 255, 0.08)
            } else {
                rgba(0, 0, 0, 0.08)
            };
            let divider_color = if is_dark {
                rgba(255, 255, 255, 0.055)
            } else {
                rgba(0, 0, 0, 0.055)
            };
            let text_color = if is_dark {
                rgba(232, 236, 240, 0.94)
            } else {
                rgba(24, 31, 40, 0.92)
            };
            let muted_text_color = if is_dark {
                rgba(176, 184, 196, 0.48)
            } else {
                rgba(82, 93, 107, 0.55)
            };
            let row_hover_color = if is_dark {
                rgba(255, 255, 255, 0.035)
            } else {
                rgba(0, 0, 0, 0.035)
            };
            let btn_hover_color = if is_dark {
                rgba(255, 255, 255, 0.07)
            } else {
                rgba(0, 0, 0, 0.06)
            };

            let accent_color = match self.kind {
                NativeWidgetKind::Tasks => rgba(46, 168, 242, 0.85),
                NativeWidgetKind::Routines => rgba(46, 184, 114, 0.85),
            };
            let dot_color = match self.kind {
                NativeWidgetKind::Tasks => rgba(46, 168, 242, 0.78),
                NativeWidgetKind::Routines => rgba(46, 184, 114, 0.78),
            };
            let check_icon_color = if matches!(self.kind, NativeWidgetKind::Tasks) && is_dark {
                rgba(6, 24, 36, 0.95)
            } else if matches!(self.kind, NativeWidgetKind::Routines) && is_dark {
                rgba(4, 28, 16, 0.95)
            } else {
                rgba(255, 255, 255, 0.98)
            };

            let w = WIDGET_WIDTH_DIP;
            let h = layout.height_dip;

            let bg_brush: Option<ID2D1SolidColorBrush> = rt.CreateSolidColorBrush(&bg_color, None).ok();
            let border_brush = rt.CreateSolidColorBrush(&border_color, None).ok();
            let divider_brush = rt.CreateSolidColorBrush(&divider_color, None).ok();
            let text_brush = rt.CreateSolidColorBrush(&text_color, None).ok();
            let muted_brush = rt.CreateSolidColorBrush(&muted_text_color, None).ok();
            let accent_brush = rt.CreateSolidColorBrush(&accent_color, None).ok();
            let dot_brush = rt.CreateSolidColorBrush(&dot_color, None).ok();
            let check_brush = rt.CreateSolidColorBrush(&check_icon_color, None).ok();
            let row_hover_brush = rt.CreateSolidColorBrush(&row_hover_color, None).ok();
            let btn_hover_brush = rt.CreateSolidColorBrush(&btn_hover_color, None).ok();
            let mini_dim_berry = rt.CreateSolidColorBrush(&rgba(138, 106, 106, 0.42), None).ok();
            let mini_dim_leaf = rt.CreateSolidColorBrush(&rgba(94, 116, 105, 0.42), None).ok();
            let mini_lit_berry = rt.CreateSolidColorBrush(&rgba(220, 38, 38, 1.0), None).ok();
            let mini_lit_leaf = rt.CreateSolidColorBrush(&rgba(46, 184, 114, 1.0), None).ok();
            let skip_active_fill = rt.CreateSolidColorBrush(
                &if is_dark { rgba(255, 255, 255, 0.10) } else { rgba(0, 0, 0, 0.08) },
                None,
            ).ok();

            let card_rect = D2D1_ROUNDED_RECT {
                rect: D2D_RECT_F {
                    left: 0.5,
                    top: 0.5,
                    right: w - 0.5,
                    bottom: h - 0.5,
                },
                radiusX: 12.0,
                radiusY: 12.0,
            };
            if let Some(ref b) = bg_brush {
                rt.FillRoundedRectangle(&card_rect, b);
            }
            if let Some(ref b) = border_brush {
                rt.DrawRoundedRectangle(&card_rect, b, 1.0, None);
            }

            // Header: 6px muted semantic dot + "Görevler" / "Rutinler"
            if let Some(ref b) = dot_brush {
                let dot = windows::Win32::Graphics::Direct2D::D2D1_ELLIPSE {
                    point: D2D_POINT_2F { x: 16.0, y: 19.0 },
                    radiusX: 3.0,
                    radiusY: 3.0,
                };
                rt.FillEllipse(&dot, b);
            }

            let title_str = match self.kind {
                NativeWidgetKind::Tasks => "Görevler",
                NativeWidgetKind::Routines => "Rutinler",
            };
            if let (Some(ref fmt), Some(ref tb)) = (&renderer.title_format, &text_brush) {
                let wide: Vec<u16> = title_str.encode_utf16().collect();
                rt.DrawText(
                    &wide,
                    fmt,
                    &D2D_RECT_F {
                        left: 26.0,
                        top: 6.0,
                        right: w - 66.0,
                        bottom: HEADER_HEIGHT_DIP - 4.0,
                    },
                    tb,
                    D2D1_DRAW_TEXT_OPTIONS_CLIP,
                    DWRITE_MEASURING_MODE_NATURAL,
                );
            }

            // Top-right ghost vector icons (lock & layer)
            let lock_center = D2D_POINT_2F { x: w - 42.0, y: 19.0 };
            let layer_center = D2D_POINT_2F { x: w - 19.0, y: 19.0 };

            if self.hover == HoverTarget::LockBtn {
                if let Some(ref b) = btn_hover_brush {
                    let pill = D2D1_ROUNDED_RECT {
                        rect: D2D_RECT_F {
                            left: lock_center.x - 10.0,
                            top: lock_center.y - 10.0,
                            right: lock_center.x + 10.0,
                            bottom: lock_center.y + 10.0,
                        },
                        radiusX: 6.0,
                        radiusY: 6.0,
                    };
                    rt.FillRoundedRectangle(&pill, b);
                }
            }
            if self.hover == HoverTarget::LayerBtn {
                if let Some(ref b) = btn_hover_brush {
                    let pill = D2D1_ROUNDED_RECT {
                        rect: D2D_RECT_F {
                            left: layer_center.x - 10.0,
                            top: layer_center.y - 10.0,
                            right: layer_center.x + 10.0,
                            bottom: layer_center.y + 10.0,
                        },
                        radiusX: 6.0,
                        radiusY: 6.0,
                    };
                    rt.FillRoundedRectangle(&pill, b);
                }
            }

            let lock_color = if snap.locked {
                rgba(245, 166, 35, if self.hover == HoverTarget::LockBtn { 0.95 } else { 0.82 })
            } else if is_dark {
                rgba(255, 255, 255, if self.hover == HoverTarget::LockBtn { 0.85 } else { 0.36 })
            } else {
                rgba(20, 24, 28, if self.hover == HoverTarget::LockBtn { 0.85 } else { 0.36 })
            };
            if let Ok(lb) = rt.CreateSolidColorBrush(&lock_color, None) {
                draw_lock_icon(&rt, &lb, lock_center, snap.locked);
            }

            let layer_color = if snap.layer_mode == WidgetLayerMode::AlwaysOnTop {
                match self.kind {
                    NativeWidgetKind::Tasks => rgba(46, 168, 242, 0.90),
                    NativeWidgetKind::Routines => rgba(46, 184, 114, 0.90),
                }
            } else if is_dark {
                rgba(255, 255, 255, if self.hover == HoverTarget::LayerBtn { 0.85 } else { 0.36 })
            } else {
                rgba(20, 24, 28, if self.hover == HoverTarget::LayerBtn { 0.85 } else { 0.36 })
            };
            if let Ok(lyb) = rt.CreateSolidColorBrush(&layer_color, None) {
                draw_layers_icon(&rt, &lyb, layer_center);
            }

            // Header divider
            if let Some(ref b) = divider_brush {
                rt.DrawLine(
                    D2D_POINT_2F { x: 12.0, y: HEADER_HEIGHT_DIP },
                    D2D_POINT_2F { x: w - 12.0, y: HEADER_HEIGHT_DIP },
                    b,
                    1.0,
                    None,
                );
            }

            // Rows viewport clipped
            let list_top = HEADER_HEIGHT_DIP + TOP_LIST_PAD_DIP;
            let list_bottom = h - BOTTOM_PAD_DIP;
            let clip_rect = D2D_RECT_F {
                left: 6.0,
                top: list_top,
                right: w - 6.0,
                bottom: list_bottom,
            };
            rt.PushAxisAlignedClip(&clip_rect, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);

            if snap.rows.is_empty() {
                if let (Some(ref fmt), Some(ref mb)) = (&renderer.empty_format, &muted_brush) {
                    let msg = if snap.is_off_day {
                        "Off-Day için işaretli adım yok"
                    } else {
                        "Bugünlük temiz"
                    };
                    let wide: Vec<u16> = msg.encode_utf16().collect();
                    rt.DrawText(
                        &wide,
                        fmt,
                        &D2D_RECT_F {
                            left: 14.0,
                            top: list_top,
                            right: w - 14.0,
                            bottom: list_bottom,
                        },
                        mb,
                        D2D1_DRAW_TEXT_OPTIONS_CLIP,
                        DWRITE_MEASURING_MODE_NATURAL,
                    );
                }
            } else {
                let checkbox_border_idle = if is_dark {
                    rgba(255, 255, 255, 0.28)
                } else {
                    rgba(0, 0, 0, 0.25)
                };
                let cb_idle_brush = rt.CreateSolidColorBrush(&checkbox_border_idle, None).ok();

                for (idx, row) in snap.rows.iter().enumerate() {
                    let row_top = list_top + (idx as f32) * ROW_HEIGHT_DIP - self.scroll_offset_dip;
                    let row_bot = row_top + ROW_HEIGHT_DIP;
                    if row_bot < list_top || row_top > list_bottom {
                        continue;
                    }

                    let is_row_hovered = matches!(self.hover, HoverTarget::Row(i) | HoverTarget::RowSkip(i) if i == idx);
                    if is_row_hovered {
                        if let Some(ref hb) = row_hover_brush {
                            let hrect = D2D1_ROUNDED_RECT {
                                rect: D2D_RECT_F {
                                    left: 7.0,
                                    top: row_top + 1.5,
                                    right: w - 7.0,
                                    bottom: row_bot - 1.5,
                                },
                                radiusX: 7.0,
                                radiusY: 7.0,
                            };
                            rt.FillRoundedRectangle(&hrect, hb);
                        }
                    }

                    if idx > 0 {
                        if let Some(ref db) = divider_brush {
                            rt.DrawLine(
                                D2D_POINT_2F { x: 14.0, y: row_top },
                                D2D_POINT_2F { x: w - 14.0, y: row_top },
                                db,
                                1.0,
                                None,
                            );
                        }
                    }

                    // 15x15px thin-bordered checkbox
                    let cy = row_top + ROW_HEIGHT_DIP * 0.5;
                    let cb_rect = D2D1_ROUNDED_RECT {
                        rect: D2D_RECT_F {
                            left: 14.0,
                            top: cy - 7.5,
                            right: 29.0,
                            bottom: cy + 7.5,
                        },
                        radiusX: 4.0,
                        radiusY: 4.0,
                    };
                    if row.completed {
                        if let Some(ref ab) = accent_brush {
                            rt.FillRoundedRectangle(&cb_rect, ab);
                        }
                        if let Some(ref cb) = check_brush {
                            rt.DrawLine(
                                D2D_POINT_2F { x: 17.6, y: cy + 0.3 },
                                D2D_POINT_2F { x: 20.3, y: cy + 3.0 },
                                cb,
                                1.6,
                                None,
                            );
                            rt.DrawLine(
                                D2D_POINT_2F { x: 20.3, y: cy + 3.0 },
                                D2D_POINT_2F { x: 25.4, y: cy - 2.6 },
                                cb,
                                1.6,
                                None,
                            );
                        }
                    } else if let Some(ref ib) = cb_idle_brush {
                        rt.DrawRoundedRectangle(&cb_rect, ib, 1.25, None);
                    }

                    // Title text via DirectWrite TextLayout (supports strikethrough + ellipsis)
                    let active_text_brush = if row.completed || row.skipped { &muted_brush } else { &text_brush };
                    if let (Some(ref fmt), Some(ref tb)) = (&renderer.row_format, active_text_brush) {
                        let wide: Vec<u16> = row.title.encode_utf16().collect();
                        let right_reserve = if row.is_shared {
                            if is_row_hovered || row.skipped { 70.0 } else { 42.0 }
                        } else if is_row_hovered || row.skipped {
                            54.0
                        } else {
                            44.0
                        };
                        let max_w = (w - 38.0 - right_reserve).max(40.0);
                        if let Ok(text_layout) = renderer.dwrite_factory.CreateTextLayout(
                            &wide,
                            fmt,
                            max_w,
                            ROW_HEIGHT_DIP,
                        ) {
                            if row.completed && !wide.is_empty() {
                                let _ = text_layout.SetStrikethrough(
                                    true,
                                    DWRITE_TEXT_RANGE {
                                        startPosition: 0,
                                        length: wide.len() as u32,
                                    },
                                );
                            }
                            rt.DrawTextLayout(
                                D2D_POINT_2F { x: 37.0, y: row_top },
                                &text_layout,
                                tb,
                                D2D1_DRAW_TEXT_OPTIONS_CLIP,
                            );
                        }
                    }

                    // Compact "Pas" button (shown on hover or when already skipped)
                    let show_skip = is_row_hovered || row.skipped;
                    if show_skip {
                        let (skip_l, skip_r) = if row.is_shared {
                            (w - 64.0, w - 35.0)
                        } else {
                            (w - 44.0, w - 13.0)
                        };
                        if self.hover == HoverTarget::RowSkip(idx) || row.skipped {
                            if let Some(ref sb) = skip_active_fill {
                                let pill = D2D1_ROUNDED_RECT {
                                    rect: D2D_RECT_F {
                                        left: skip_l,
                                        top: cy - 8.5,
                                        right: skip_r,
                                        bottom: cy + 8.5,
                                    },
                                    radiusX: 5.0,
                                    radiusY: 5.0,
                                };
                                rt.FillRoundedRectangle(&pill, sb);
                            }
                        }
                        if let (Some(ref fmt), Some(ref tb)) = (
                            &renderer.skip_format,
                            if self.hover == HoverTarget::RowSkip(idx) { &text_brush } else { &muted_brush },
                        ) {
                            let wide: Vec<u16> = "Pas".encode_utf16().collect();
                            rt.DrawText(
                                &wide,
                                fmt,
                                &D2D_RECT_F {
                                    left: skip_l,
                                    top: cy - 8.5,
                                    right: skip_r,
                                    bottom: cy + 8.5,
                                },
                                tb,
                                D2D1_DRAW_TEXT_OPTIONS_CLIP,
                                DWRITE_MEASURING_MODE_NATURAL,
                            );
                        }
                    }

                    // Right edge: pure Direct2D mini Kokina vector for shared items OR faint badge for personal items
                    if row.is_shared {
                        let cx = w - 21.0;
                        let berry_b = if row.partner_completed { &mini_lit_berry } else { &mini_dim_berry };
                        let leaf_b = if row.partner_completed { &mini_lit_leaf } else { &mini_dim_leaf };
                        if let (Some(bb), Some(lb)) = (berry_b.as_ref(), leaf_b.as_ref()) {
                            draw_mini_partner_kokina(&renderer.d2d_factory, &rt, bb, lb, cx, cy);
                        }
                    } else if !show_skip {
                        if let (Some(ref fmt), Some(ref mb)) = (&renderer.badge_format, &muted_brush) {
                            let wide: Vec<u16> = row.badge_text.encode_utf16().collect();
                            rt.DrawText(
                                &wide,
                                fmt,
                                &D2D_RECT_F {
                                    left: w - 48.0,
                                    top: row_top,
                                    right: w - 14.0,
                                    bottom: row_bot,
                                },
                                mb,
                                D2D1_DRAW_TEXT_OPTIONS_CLIP,
                                DWRITE_MEASURING_MODE_NATURAL,
                            );
                        }
                    }
                }
            }

            rt.PopAxisAlignedClip();

            let _ = rt.EndDraw(None, None);
        }

        // Present premultiplied DIB to layered HWND
        unsafe {
            let mut win_rect = RECT::default();
            let _ = GetWindowRect(self.hwnd, &mut win_rect);
            let pt_dst = POINT {
                x: win_rect.left,
                y: win_rect.top,
            };
            let pt_src = POINT { x: 0, y: 0 };
            let sz = SIZE {
                cx: phys_w,
                cy: phys_h,
            };
            let blend = BLENDFUNCTION {
                BlendOp: AC_SRC_OVER as u8,
                BlendFlags: 0,
                SourceConstantAlpha: 255,
                AlphaFormat: AC_SRC_ALPHA as u8,
            };
            let _ = UpdateLayeredWindow(
                self.hwnd,
                HDC::default(),
                Some(&pt_dst),
                Some(&sz),
                surface.hdc,
                Some(&pt_src),
                COLORREF(0),
                Some(&blend),
                ULW_ALPHA,
            );
        }
        let _ = &renderer.d2d_factory;
    }

    fn dip_from_client(&self, lparam: LPARAM) -> (f32, f32) {
        let px_x = (lparam.0 & 0xFFFF) as i16 as f32;
        let px_y = ((lparam.0 >> 16) & 0xFFFF) as i16 as f32;
        let scale = self.dpi() / 96.0;
        (px_x / scale, px_y / scale)
    }

    fn hit_test_hover(&self, x_dip: f32, y_dip: f32, snap: &NativeWidgetSnapshot, height_dip: f32) -> HoverTarget {
        if y_dip <= HEADER_HEIGHT_DIP {
            let lock_x = WIDGET_WIDTH_DIP - 42.0;
            let layer_x = WIDGET_WIDTH_DIP - 19.0;
            if (x_dip - lock_x).abs() <= 12.0 && (y_dip - 19.0).abs() <= 12.0 {
                return HoverTarget::LockBtn;
            }
            if (x_dip - layer_x).abs() <= 12.0 && (y_dip - 19.0).abs() <= 12.0 {
                return HoverTarget::LayerBtn;
            }
            return HoverTarget::None;
        }

        let list_top = HEADER_HEIGHT_DIP + TOP_LIST_PAD_DIP;
        let list_bottom = height_dip - BOTTOM_PAD_DIP;
        if y_dip >= list_top && y_dip <= list_bottom && !snap.rows.is_empty() {
            let idx_f = ((y_dip - list_top + self.scroll_offset_dip) / ROW_HEIGHT_DIP).floor();
            if idx_f >= 0.0 {
                let idx = idx_f as usize;
                if let Some(row) = snap.rows.get(idx) {
                    let (skip_l, skip_r) = if row.is_shared {
                        (WIDGET_WIDTH_DIP - 64.0, WIDGET_WIDTH_DIP - 35.0)
                    } else {
                        (WIDGET_WIDTH_DIP - 44.0, WIDGET_WIDTH_DIP - 13.0)
                    };
                    if x_dip >= skip_l && x_dip <= skip_r {
                        return HoverTarget::RowSkip(idx);
                    }
                    return HoverTarget::Row(idx);
                }
            }
        }
        HoverTarget::None
    }

    fn handle_mouse_move(&mut self, lparam: LPARAM) {
        if self.dragging {
            unsafe {
                let mut pt = POINT::default();
                if windows::Win32::UI::WindowsAndMessaging::GetCursorPos(&mut pt).is_ok() {
                    let dx = pt.x - self.drag_start_cursor.x;
                    let dy = pt.y - self.drag_start_cursor.y;
                    if dx.abs() >= 4 || dy.abs() >= 4 {
                        self.drag_moved = true;
                    }
                    if self.drag_moved {
                        let mut wr = RECT::default();
                        let _ = GetWindowRect(self.hwnd, &mut wr);
                        let cur_w = (wr.right - wr.left).max(1);
                        let cur_h = (wr.bottom - wr.top).max(1);
                        let nx = self.drag_start_win_pos.x + dx;
                        let ny = self.drag_start_win_pos.y + dy;
                        let mut proposed = RECT {
                            left: nx,
                            top: ny,
                            right: nx + cur_w,
                            bottom: ny + cur_h,
                        };
                        self.snap_rect_in_place(&mut proposed);
                        let _ = SetWindowPos(
                            self.hwnd,
                            None,
                            proposed.left,
                            proposed.top,
                            0,
                            0,
                            SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE,
                        );
                        self.last_x = Some(proposed.left);
                        self.last_y = Some(proposed.top);
                    }
                }
            }
            return;
        }

        if !self.tracking_leave {
            unsafe {
                let mut tme = TRACKMOUSEEVENT {
                    cbSize: size_of::<TRACKMOUSEEVENT>() as u32,
                    dwFlags: TME_LEAVE,
                    hwndTrack: self.hwnd,
                    dwHoverTime: 0,
                };
                if TrackMouseEvent(&mut tme).is_ok() {
                    self.tracking_leave = true;
                }
            }
        }

        let snap = self.snapshot();
        let dpi = self.dpi();
        let scale = dpi / 96.0;
        let work = self.work_area_rect();
        let work_h_dip = ((work.bottom - work.top).max(200) as f32) / scale;
        let layout = compute_widget_layout(snap.rows.len(), work_h_dip);
        let (x_dip, y_dip) = self.dip_from_client(lparam);
        let next_hover = self.hit_test_hover(x_dip, y_dip, &snap, layout.height_dip);
        if next_hover != self.hover {
            self.hover = next_hover;
            self.repaint_only();
        }
    }

    fn handle_lbutton_down(&mut self, lparam: LPARAM) {
        let (x_dip, y_dip) = self.dip_from_client(lparam);
        let snap = self.snapshot();
        let dpi = self.dpi();
        let scale = dpi / 96.0;
        let work = self.work_area_rect();
        let work_h_dip = ((work.bottom - work.top).max(200) as f32) / scale;
        let layout = compute_widget_layout(snap.rows.len(), work_h_dip);
        let hit = self.hit_test_hover(x_dip, y_dip, &snap, layout.height_dip);

        match hit {
            HoverTarget::LockBtn => {
                (self.on_action)(NativeWidgetAction::ToggleLock(self.kind));
                return;
            }
            HoverTarget::LayerBtn => {
                (self.on_action)(NativeWidgetAction::ToggleLayer(self.kind));
                return;
            }
            HoverTarget::None if y_dip <= HEADER_HEIGHT_DIP => {
                if !snap.locked {
                    unsafe {
                        let mut cur = POINT::default();
                        let _ = windows::Win32::UI::WindowsAndMessaging::GetCursorPos(&mut cur);
                        let mut wr = RECT::default();
                        let _ = GetWindowRect(self.hwnd, &mut wr);
                        self.dragging = true;
                        self.drag_moved = false;
                        self.drag_start_cursor = cur;
                        self.drag_start_win_pos = POINT { x: wr.left, y: wr.top };
                        SetCapture(self.hwnd);
                    }
                } else {
                    (self.on_action)(NativeWidgetAction::OpenPopover);
                }
                return;
            }
            HoverTarget::RowSkip(idx) => {
                if let Some(row) = snap.rows.get(idx) {
                    if let Some(ref shared_id) = row.shared_item_id {
                        let stype = row
                            .shared_item_type
                            .clone()
                            .unwrap_or_else(|| "task".to_string());
                        (self.on_action)(NativeWidgetAction::SkipSharedItem(
                            shared_id.clone(),
                            stype,
                        ));
                    } else {
                        (self.on_action)(NativeWidgetAction::SkipTask(row.task_id));
                    }
                }
                return;
            }
            HoverTarget::Row(idx) => {
                if let Some(row) = snap.rows.get(idx) {
                    if x_dip <= 36.0 {
                        if let Some(ref shared_id) = row.shared_item_id {
                            let stype = row
                                .shared_item_type
                                .clone()
                                .unwrap_or_else(|| "task".to_string());
                            (self.on_action)(NativeWidgetAction::ToggleSharedItem(
                                shared_id.clone(),
                                stype,
                            ));
                        } else {
                            (self.on_action)(NativeWidgetAction::ToggleTask(row.task_id));
                        }
                    } else {
                        (self.on_action)(NativeWidgetAction::OpenPopover);
                    }
                }
                return;
            }
            _ => {}
        }
    }

    fn handle_lbutton_up(&mut self) {
        if self.dragging {
            self.dragging = false;
            unsafe {
                let _ = ReleaseCapture();
            }
            if self.drag_moved {
                self.finish_drag_and_update_dock();
            } else {
                (self.on_action)(NativeWidgetAction::OpenPopover);
            }
            self.drag_moved = false;
        }
    }

    fn handle_mouse_wheel(&mut self, wparam: WPARAM) {
        let delta = ((wparam.0 >> 16) as i16) as f32;
        if delta.abs() < 1.0 {
            return;
        }
        let snap = self.snapshot();
        let dpi = self.dpi();
        let scale = dpi / 96.0;
        let work = self.work_area_rect();
        let work_h_dip = ((work.bottom - work.top).max(200) as f32) / scale;
        let layout = compute_widget_layout(snap.rows.len(), work_h_dip);
        if !layout.scrollable {
            return;
        }
        let step = (delta / 120.0) * 28.0;
        let next = (self.scroll_offset_dip - step).clamp(0.0, layout.max_scroll_dip);
        if (next - self.scroll_offset_dip).abs() > 0.1 {
            self.scroll_offset_dip = next;
            self.repaint_only();
        }
    }
}

fn rgba(r: u8, g: u8, b: u8, a: f32) -> D2D1_COLOR_F {
    D2D1_COLOR_F {
        r: (r as f32) / 255.0,
        g: (g as f32) / 255.0,
        b: (b as f32) / 255.0,
        a,
    }
}

unsafe fn draw_mini_partner_kokina(
    d2d_factory: &ID2D1Factory,
    rt: &ID2D1DCRenderTarget,
    berry_brush: &ID2D1SolidColorBrush,
    leaf_brush: &ID2D1SolidColorBrush,
    cx: f32,
    cy: f32,
) {
    // 18x18 DIP kare alanda saf Direct2D mini Kokina: üstte kırmızı meyve + altta sap ve iki minik zümrüt yaprak
    let s = 0.18_f32; // 100-unit viewbox -> 18px
    let ox = cx - 50.0 * s;
    let oy = cy - 50.0 * s;
    let px = |vx: f32, vy: f32| D2D_POINT_2F {
        x: ox + vx * s,
        y: oy + vy * s,
    };

    rt.DrawLine(px(50.0, 62.0), px(50.0, 82.0), leaf_brush, 1.35, None);

    if let Ok(geo) = d2d_factory.CreatePathGeometry() {
        if let Ok(sink) = geo.Open() {
            // Sol yaprak
            sink.BeginFigure(px(50.0, 77.0), D2D1_FIGURE_BEGIN_FILLED);
            sink.AddLine(px(36.0, 70.0));
            sink.AddLine(px(28.0, 77.0));
            sink.AddLine(px(16.0, 81.0));
            sink.AddLine(px(28.0, 87.0));
            sink.AddLine(px(36.0, 92.0));
            sink.AddLine(px(50.0, 83.0));
            sink.EndFigure(D2D1_FIGURE_END_CLOSED);

            // Sağ yaprak
            sink.BeginFigure(px(50.0, 77.0), D2D1_FIGURE_BEGIN_FILLED);
            sink.AddLine(px(64.0, 70.0));
            sink.AddLine(px(72.0, 77.0));
            sink.AddLine(px(84.0, 81.0));
            sink.AddLine(px(72.0, 87.0));
            sink.AddLine(px(64.0, 92.0));
            sink.AddLine(px(50.0, 83.0));
            sink.EndFigure(D2D1_FIGURE_END_CLOSED);

            let _ = sink.Close();
            rt.FillGeometry(&geo, leaf_brush, None);
        }
    }

    let berry = windows::Win32::Graphics::Direct2D::D2D1_ELLIPSE {
        point: px(50.0, 39.0),
        radiusX: 31.0 * s,
        radiusY: 31.0 * s,
    };
    rt.FillEllipse(&berry, berry_brush);
}

unsafe fn draw_lock_icon(
    rt: &ID2D1DCRenderTarget,
    brush: &ID2D1SolidColorBrush,
    center: D2D_POINT_2F,
    locked: bool,
) {
    let body = D2D1_ROUNDED_RECT {
        rect: D2D_RECT_F {
            left: center.x - 4.2,
            top: center.y - 0.5,
            right: center.x + 4.2,
            bottom: center.y + 5.2,
        },
        radiusX: 1.4,
        radiusY: 1.4,
    };
    rt.DrawRoundedRectangle(&body, brush, 1.3, None);

    // Shackle U-arc approximated cleanly with straight + angled anti-aliased strokes
    let left_x = center.x - 2.3;
    let right_x = center.x + 2.3;
    let base_y = center.y - 0.5;
    let top_y = center.y - 4.4;
    if locked {
        rt.DrawLine(
            D2D_POINT_2F { x: left_x, y: base_y },
            D2D_POINT_2F { x: left_x, y: top_y + 1.2 },
            brush,
            1.3,
            None,
        );
        rt.DrawLine(
            D2D_POINT_2F { x: left_x, y: top_y + 1.2 },
            D2D_POINT_2F { x: center.x, y: top_y },
            brush,
            1.3,
            None,
        );
        rt.DrawLine(
            D2D_POINT_2F { x: center.x, y: top_y },
            D2D_POINT_2F { x: right_x, y: top_y + 1.2 },
            brush,
            1.3,
            None,
        );
        rt.DrawLine(
            D2D_POINT_2F { x: right_x, y: top_y + 1.2 },
            D2D_POINT_2F { x: right_x, y: base_y },
            brush,
            1.3,
            None,
        );
    } else {
        rt.DrawLine(
            D2D_POINT_2F { x: left_x, y: base_y },
            D2D_POINT_2F { x: left_x, y: top_y + 1.2 },
            brush,
            1.3,
            None,
        );
        rt.DrawLine(
            D2D_POINT_2F { x: left_x, y: top_y + 1.2 },
            D2D_POINT_2F { x: center.x, y: top_y },
            brush,
            1.3,
            None,
        );
        rt.DrawLine(
            D2D_POINT_2F { x: center.x, y: top_y },
            D2D_POINT_2F { x: right_x, y: top_y + 1.2 },
            brush,
            1.3,
            None,
        );
    }
}

unsafe fn draw_layers_icon(
    rt: &ID2D1DCRenderTarget,
    brush: &ID2D1SolidColorBrush,
    center: D2D_POINT_2F,
) {
    let w = 5.2;
    let top = D2D_POINT_2F { x: center.x, y: center.y - 4.8 };
    let left = D2D_POINT_2F { x: center.x - w, y: center.y - 2.0 };
    let right = D2D_POINT_2F { x: center.x + w, y: center.y - 2.0 };
    let mid_b = D2D_POINT_2F { x: center.x, y: center.y + 0.8 };

    rt.DrawLine(top, right, brush, 1.25, None);
    rt.DrawLine(right, mid_b, brush, 1.25, None);
    rt.DrawLine(mid_b, left, brush, 1.25, None);
    rt.DrawLine(left, top, brush, 1.25, None);

    // Second layer chevron below
    rt.DrawLine(
        D2D_POINT_2F { x: center.x - w, y: center.y + 1.4 },
        D2D_POINT_2F { x: center.x, y: center.y + 4.2 },
        brush,
        1.25,
        None,
    );
    rt.DrawLine(
        D2D_POINT_2F { x: center.x, y: center.y + 4.2 },
        D2D_POINT_2F { x: center.x + w, y: center.y + 1.4 },
        brush,
        1.25,
        None,
    );
}

fn apply_native_layer_style(hwnd: HWND, mode: WidgetLayerMode) {
    unsafe {
        let corner_pref: DWM_WINDOW_CORNER_PREFERENCE = DWMWCP_DONOTROUND;
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_WINDOW_CORNER_PREFERENCE,
            (&corner_pref as *const DWM_WINDOW_CORNER_PREFERENCE).cast(),
            size_of::<DWM_WINDOW_CORNER_PREFERENCE>() as u32,
        );
        let no_border_color: u32 = 0xFFFFFFFE;
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_BORDER_COLOR,
            (&no_border_color as *const u32).cast(),
            size_of::<u32>() as u32,
        );

        let ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
        let cleaned = (ex & !(WS_EX_APPWINDOW.0 as isize))
            | (WS_EX_TOOLWINDOW.0 as isize)
            | (WS_EX_NOACTIVATE.0 as isize)
            | (WS_EX_LAYERED.0 as isize);
        SetWindowLongPtrW(hwnd, GWL_EXSTYLE, cleaned);

        match mode {
            WidgetLayerMode::DesktopPinned => {
                let progman_name: Vec<u16> = "Progman\0".encode_utf16().collect();
                let progman = FindWindowW(PCWSTR(progman_name.as_ptr()), PCWSTR::null())
                    .unwrap_or(HWND(null_mut()));
                if !progman.0.is_null() {
                    SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, progman.0 as isize);
                }
                let _ = SetWindowPos(
                    hwnd,
                    HWND_NOTOPMOST,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE,
                );
                let _ = SetWindowPos(
                    hwnd,
                    HWND_BOTTOM,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE,
                );
            }
            WidgetLayerMode::AlwaysOnTop => {
                SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, 0);
                let _ = SetWindowPos(
                    hwnd,
                    HWND_TOPMOST,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE,
                );
            }
        }
    }
}

unsafe extern "system" fn widget_wnd_proc(
    hwnd: HWND,
    msg: u32,
    wparam: WPARAM,
    lparam: LPARAM,
) -> LRESULT {
    if msg == windows::Win32::UI::WindowsAndMessaging::WM_NCCREATE {
        let cs = &*(lparam.0 as *const windows::Win32::UI::WindowsAndMessaging::CREATESTRUCTW);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, cs.lpCreateParams as isize);
        return DefWindowProcW(hwnd, msg, wparam, lparam);
    }

    let ptr = GetWindowLongPtrW(hwnd, GWLP_USERDATA) as *mut WidgetWindowState;
    if ptr.is_null() {
        return DefWindowProcW(hwnd, msg, wparam, lparam);
    }
    let state = &mut *ptr;

    match msg {
        WM_APP_SYNC => {
            state.sync_from_snapshot(false);
            LRESULT(0)
        }
        WM_DPICHANGED => {
            let suggested = &*(lparam.0 as *const RECT);
            let _ = SetWindowPos(
                hwnd,
                None,
                suggested.left,
                suggested.top,
                suggested.right - suggested.left,
                suggested.bottom - suggested.top,
                SWP_NOZORDER | SWP_NOACTIVATE,
            );
            state.sync_from_snapshot(false);
            LRESULT(0)
        }
        WM_MOVING => {
            if !state.current_locked {
                let rect = &mut *(lparam.0 as *mut RECT);
                state.snap_rect_in_place(rect);
                return LRESULT(1);
            }
            DefWindowProcW(hwnd, msg, wparam, lparam)
        }
        WM_EXITSIZEMOVE => {
            state.finish_drag_and_update_dock();
            LRESULT(0)
        }
        WM_WINDOWPOSCHANGING => {
            if state.current_layer_mode == WidgetLayerMode::DesktopPinned {
                let wp = &mut *(lparam.0 as *mut WINDOWPOS);
                if wp.hwndInsertAfter != HWND_BOTTOM && wp.hwndInsertAfter != HWND_NOTOPMOST {
                    wp.flags |= SWP_NOZORDER;
                }
            }
            DefWindowProcW(hwnd, msg, wparam, lparam)
        }
        WM_MOUSEMOVE => {
            state.handle_mouse_move(lparam);
            LRESULT(0)
        }
        WM_MOUSELEAVE => {
            state.tracking_leave = false;
            if state.hover != HoverTarget::None {
                state.hover = HoverTarget::None;
                state.repaint_only();
            }
            LRESULT(0)
        }
        WM_LBUTTONDOWN => {
            state.handle_lbutton_down(lparam);
            LRESULT(0)
        }
        WM_LBUTTONUP => {
            state.handle_lbutton_up();
            LRESULT(0)
        }
        WM_MOUSEWHEEL => {
            state.handle_mouse_wheel(wparam);
            LRESULT(0)
        }
        WM_NCDESTROY => {
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, 0);
            drop(Box::from_raw(ptr));
            LRESULT(0)
        }
        _ => DefWindowProcW(hwnd, msg, wparam, lparam),
    }
}
