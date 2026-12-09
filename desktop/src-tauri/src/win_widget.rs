use crate::models::WidgetLayerMode;
use tauri::WebviewWindow;

/// Windows 11'in zorunlu 8px DWM köşe kırpmasını (`DWMWCP_DONOTROUND`) ve
/// ince gri çerçeve çizgisini (`DWMWA_BORDER_COLOR = DWMWA_COLOR_NONE`) kapatır.
/// Eski Windows 10 sürümlerinde hata dönerse sessizce yoksayar.
#[cfg(windows)]
pub fn disable_dwm_rounding_and_border(window: &WebviewWindow) {
    use windows::Win32::Foundation::HWND;
    use windows::Win32::Graphics::Dwm::{
        DwmSetWindowAttribute, DWMWCP_DONOTROUND, DWMWA_BORDER_COLOR,
        DWMWA_WINDOW_CORNER_PREFERENCE, DWM_WINDOW_CORNER_PREFERENCE,
    };

    let Ok(raw_hwnd) = window.hwnd() else {
        return;
    };
    let hwnd = HWND(raw_hwnd.0);

    unsafe {
        let corner_pref: DWM_WINDOW_CORNER_PREFERENCE = DWMWCP_DONOTROUND;
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_WINDOW_CORNER_PREFERENCE,
            (&corner_pref as *const DWM_WINDOW_CORNER_PREFERENCE).cast(),
            std::mem::size_of::<DWM_WINDOW_CORNER_PREFERENCE>() as u32,
        );

        let no_border_color: u32 = 0xFFFFFFFE; // DWMWA_COLOR_NONE
        let _ = DwmSetWindowAttribute(
            hwnd,
            DWMWA_BORDER_COLOR,
            (&no_border_color as *const u32).cast(),
            std::mem::size_of::<u32>() as u32,
        );
    }
}

#[cfg(not(windows))]
pub fn disable_dwm_rounding_and_border(_window: &WebviewWindow) {}

/// Windows'ta widget penceresine `WS_EX_TOOLWINDOW` (Alt+Tab'da görünmez, görev çubuğunda gizli)
/// uygular ve `DesktopPinned` modunda `Win+D` ile kaybolmaması için pencereyi masaüstü katmanına
/// (`Progman` / `WorkerW` altına veya `HWND_BOTTOM`) sabitler; `AlwaysOnTop` modunda üste alır.
#[cfg(windows)]
pub fn apply_widget_window_style(window: &WebviewWindow, mode: WidgetLayerMode) {
    disable_dwm_rounding_and_border(window);
    use windows::Win32::Foundation::HWND;
    use windows::Win32::UI::WindowsAndMessaging::{
        FindWindowW, GetWindowLongPtrW, SetWindowLongPtrW, SetWindowPos, GWL_EXSTYLE,
        GWLP_HWNDPARENT, HWND_BOTTOM, HWND_NOTOPMOST, HWND_TOPMOST, SWP_NOACTIVATE, SWP_NOMOVE,
        SWP_NOSIZE, WS_EX_APPWINDOW, WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW,
    };

    let Ok(raw_hwnd) = window.hwnd() else {
        return;
    };
    let hwnd = HWND(raw_hwnd.0);

    unsafe {
        let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
        let cleaned = (ex_style & !(WS_EX_APPWINDOW.0 as isize))
            | (WS_EX_TOOLWINDOW.0 as isize)
            | (WS_EX_NOACTIVATE.0 as isize);
        SetWindowLongPtrW(hwnd, GWL_EXSTYLE, cleaned);

        match mode {
            WidgetLayerMode::DesktopPinned => {
                // Progman'ı owner (GWLP_HWNDPARENT) olarak atamak Win+D (Masaüstünü Göster)
                // sırasında pencerenin küçülmesini engeller ve masaüstü katmanında kalmasını sağlar.
                let progman_name: Vec<u16> = "Progman\0".encode_utf16().collect();
                let progman = FindWindowW(
                    windows::core::PCWSTR(progman_name.as_ptr()),
                    windows::core::PCWSTR::null(),
                )
                .unwrap_or(HWND(std::ptr::null_mut()));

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

#[cfg(not(windows))]
pub fn apply_widget_window_style(_window: &WebviewWindow, _mode: WidgetLayerMode) {}

/// Popover penceresini Windows görev çubuğunun hemen üstüne (sağ alt köşeye) konumlandırır.
#[cfg(windows)]
pub fn position_popover_near_tray(window: &WebviewWindow, width: i32, height: i32) {
    use windows::Win32::Foundation::RECT;
    use windows::Win32::UI::WindowsAndMessaging::{
        SystemParametersInfoW, SPI_GETWORKAREA, SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS,
    };

    unsafe {
        let mut rect = RECT::default();
        let ok = SystemParametersInfoW(
            SPI_GETWORKAREA,
            0,
            Some((&mut rect as *mut RECT).cast()),
            SYSTEM_PARAMETERS_INFO_UPDATE_FLAGS(0),
        )
        .is_ok();

        if ok {
            let scale = window.scale_factor().unwrap_or(1.0);
            let phys_w = (width as f64 * scale).round() as i32;
            let phys_h = (height as f64 * scale).round() as i32;
            let margin = (12.0 * scale).round() as i32;

            let x = (rect.right - phys_w - margin).max(rect.left + margin);
            let y = (rect.bottom - phys_h - margin).max(rect.top + margin);
            let _ = window.set_position(tauri::Position::Physical(tauri::PhysicalPosition { x, y }));
        }
    }
}

#[cfg(not(windows))]
pub fn position_popover_near_tray(_window: &WebviewWindow, _width: i32, _height: i32) {}
