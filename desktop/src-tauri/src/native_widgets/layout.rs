pub const WIDGET_WIDTH_DIP: f32 = 272.0;
pub const HEADER_HEIGHT_DIP: f32 = 38.0;
pub const TOP_LIST_PAD_DIP: f32 = 4.0;
pub const BOTTOM_PAD_DIP: f32 = 10.0;
pub const ROW_HEIGHT_DIP: f32 = 34.0;
pub const EMPTY_ROW_HEIGHT_DIP: f32 = 32.0;
pub const MIN_WIDGET_HEIGHT_DIP: f32 = 84.0;
pub const DEFAULT_MAX_WIDGET_HEIGHT_DIP: f32 = 480.0;
pub const MAX_WORK_AREA_RATIO: f32 = 0.65;

pub const SNAP_THRESHOLD_DIP: f32 = 18.0;
pub const EDGE_MARGIN_DIP: f32 = 12.0;
pub const WIDGET_GAP_DIP: f32 = 10.0;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SnapRect {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

impl SnapRect {
    pub fn from_pos_size(left: i32, top: i32, width: i32, height: i32) -> Self {
        Self {
            left,
            top,
            right: left + width,
            bottom: top + height,
        }
    }

    pub fn width(self) -> i32 {
        (self.right - self.left).max(0)
    }

    pub fn height(self) -> i32 {
        (self.bottom - self.top).max(0)
    }
}

/// Sıfır heap allocation ile ekran kenar/köşe yapışması ve widget↔widget kenetlenme/eksen hizalama hesaplar.
pub fn compute_snapped_rect(
    proposed: SnapRect,
    work_area: SnapRect,
    other_widget: Option<SnapRect>,
    dpi_scale: f32,
    disable_snap: bool,
) -> SnapRect {
    if disable_snap {
        return proposed;
    }

    let scale = dpi_scale.max(0.5);
    let threshold = (SNAP_THRESHOLD_DIP * scale).round() as i32;
    let margin = (EDGE_MARGIN_DIP * scale).round() as i32;
    let gap = (WIDGET_GAP_DIP * scale).round() as i32;

    let w = proposed.width();
    let h = proposed.height();
    let mut best_x = proposed.left;
    let mut best_dx = threshold + 1;
    let mut best_y = proposed.top;
    let mut best_dy = threshold + 1;

    // 1. Ekran çalışma alanı kenar & köşe yapışması
    let left_target = work_area.left + margin;
    let right_target = work_area.right - margin - w;
    let top_target = work_area.top + margin;
    let bottom_target = work_area.bottom - margin - h;

    for target in [left_target, right_target] {
        let d = (proposed.left - target).abs();
        if d <= threshold && d < best_dx {
            best_dx = d;
            best_x = target;
        }
    }
    for target in [top_target, bottom_target] {
        let d = (proposed.top - target).abs();
        if d <= threshold && d < best_dy {
            best_dy = d;
            best_y = target;
        }
    }

    // 2. Diğer açık widget ile kenetlenme & eksen hizalama
    if let Some(other) = other_widget {
        let horiz_overlap = proposed.right + threshold >= other.left
            && proposed.left - threshold <= other.right;
        let vert_overlap = proposed.bottom + threshold >= other.top
            && proposed.top - threshold <= other.bottom;

        // Alt-alta kenetlenme (WIDGET_GAP) + sol/sağ kenar hizalama
        if horiz_overlap {
            let below_y = other.bottom + gap;
            let d_below = (proposed.top - below_y).abs();
            if d_below <= threshold && d_below < best_dy {
                best_dy = d_below;
                best_y = below_y;
            }
            let above_y = other.top - gap - h;
            let d_above = (proposed.top - above_y).abs();
            if d_above <= threshold && d_above < best_dy {
                best_dy = d_above;
                best_y = above_y;
            }
            for align_x in [other.left, other.right - w] {
                let d_align = (proposed.left - align_x).abs();
                if d_align <= threshold && d_align < best_dx {
                    best_dx = d_align;
                    best_x = align_x;
                }
            }
        }

        // Yan-yana kenetlenme (WIDGET_GAP) + üst/alt kenar hizalama
        if vert_overlap {
            let right_x = other.right + gap;
            let d_right = (proposed.left - right_x).abs();
            if d_right <= threshold && d_right < best_dx {
                best_dx = d_right;
                best_x = right_x;
            }
            let left_x = other.left - gap - w;
            let d_left = (proposed.left - left_x).abs();
            if d_left <= threshold && d_left < best_dx {
                best_x = left_x;
            }
            for align_y in [other.top, other.bottom - h] {
                let d_align = (proposed.top - align_y).abs();
                if d_align <= threshold && d_align < best_dy {
                    best_dy = d_align;
                    best_y = align_y;
                }
            }
        }
    }

    SnapRect::from_pos_size(best_x, best_y, w, h)
}

/// İki pencerenin alt alta `WIDGET_GAP` boşluğu ve hizalı `X` kenarıyla kenetlenip kenetlenmediğini denetler.
pub fn is_vertically_docked(upper: SnapRect, lower: SnapRect, dpi_scale: f32) -> bool {
    let scale = dpi_scale.max(0.5);
    let gap = (WIDGET_GAP_DIP * scale).round() as i32;
    let gap_ok = (lower.top - (upper.bottom + gap)).abs() <= 2;
    let x_aligned = (lower.left - upper.left).abs() <= 2 || (lower.right - upper.right).abs() <= 2;
    gap_ok && x_aligned
}

/// Kenetli alt widget'ın `Y` konumunu `upper_bottom + gap` olarak hesaplar ve `work_area.bottom` sınırını aşmamasını sağlar.
pub fn compute_docked_below_y(
    upper_bottom: i32,
    lower_height: i32,
    work_area: SnapRect,
    dpi_scale: f32,
) -> i32 {
    let scale = dpi_scale.max(0.5);
    let gap = (WIDGET_GAP_DIP * scale).round() as i32;
    let ideal_y = upper_bottom + gap;
    let max_y = (work_area.bottom - lower_height).max(work_area.top);
    ideal_y.clamp(work_area.top, max_y)
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub struct WidgetLayoutMetrics {
    pub height_dip: f32,
    pub max_height_dip: f32,
    pub content_height_dip: f32,
    pub viewport_height_dip: f32,
    pub max_scroll_dip: f32,
    pub scrollable: bool,
}

pub fn compute_widget_layout(item_count: usize, work_area_height_dip: f32) -> WidgetLayoutMetrics {
    let max_height_dip = DEFAULT_MAX_WIDGET_HEIGHT_DIP
        .min((work_area_height_dip * MAX_WORK_AREA_RATIO).max(MIN_WIDGET_HEIGHT_DIP));

    let content_height_dip = if item_count == 0 {
        EMPTY_ROW_HEIGHT_DIP
    } else {
        (item_count as f32) * ROW_HEIGHT_DIP
    };

    let raw_height = HEADER_HEIGHT_DIP + TOP_LIST_PAD_DIP + content_height_dip + BOTTOM_PAD_DIP;
    let height_dip = raw_height.clamp(MIN_WIDGET_HEIGHT_DIP, max_height_dip);
    let viewport_height_dip =
        (height_dip - HEADER_HEIGHT_DIP - TOP_LIST_PAD_DIP - BOTTOM_PAD_DIP).max(0.0);
    let max_scroll_dip = (content_height_dip - viewport_height_dip).max(0.0);
    let scrollable = max_scroll_dip > 0.5;

    WidgetLayoutMetrics {
        height_dip,
        max_height_dip,
        content_height_dip,
        viewport_height_dip,
        max_scroll_dip,
        scrollable,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_state_clamps_to_min_height() {
        let m = compute_widget_layout(0, 1040.0);
        assert_eq!(m.height_dip, MIN_WIDGET_HEIGHT_DIP);
        assert!(!m.scrollable);
        assert_eq!(m.max_scroll_dip, 0.0);
    }

    #[test]
    fn normal_list_grows_proportionally_without_scroll() {
        let m = compute_widget_layout(4, 1040.0);
        // 38 + 4 + (4 * 34) + 10 = 188.0
        assert_eq!(m.height_dip, 188.0);
        assert!(!m.scrollable);
        assert_eq!(m.max_scroll_dip, 0.0);
    }

    #[test]
    fn overflow_list_clamps_to_480_and_enables_scroll() {
        let m = compute_widget_layout(20, 1040.0);
        assert_eq!(m.height_dip, DEFAULT_MAX_WIDGET_HEIGHT_DIP);
        assert!(m.scrollable);
        assert!(m.max_scroll_dip > 0.0);
    }

    #[test]
    fn smaller_display_clamps_to_65_percent_of_work_area() {
        let m = compute_widget_layout(20, 600.0);
        assert_eq!(m.max_height_dip, 390.0);
        assert_eq!(m.height_dip, 390.0);
        assert!(m.scrollable);
    }

    #[test]
    fn snap_top_left_corner_with_edge_margin() {
        let work = SnapRect { left: 0, top: 0, right: 1920, bottom: 1040 };
        let proposed = SnapRect::from_pos_size(22, 24, 272, 200);
        let snapped = compute_snapped_rect(proposed, work, None, 1.0, false);
        assert_eq!(snapped.left, 12);
        assert_eq!(snapped.top, 12);
        assert_eq!(snapped.width(), 272);
        assert_eq!(snapped.height(), 200);
    }

    #[test]
    fn snap_vertical_stack_with_widget_gap_and_left_edge_alignment() {
        let work = SnapRect { left: 0, top: 0, right: 1920, bottom: 1040 };
        let top_widget = SnapRect::from_pos_size(120, 80, 272, 160); // bottom = 240
        // Below other (240 + 10 = 250) and left aligned (120)
        let proposed = SnapRect::from_pos_size(131, 258, 272, 180);
        let snapped = compute_snapped_rect(proposed, work, Some(top_widget), 1.0, false);
        assert_eq!(snapped.left, 120);
        assert_eq!(snapped.top, 250);
    }

    #[test]
    fn snap_side_by_side_with_widget_gap_and_top_edge_alignment() {
        let work = SnapRect { left: 0, top: 0, right: 1920, bottom: 1040 };
        let left_widget = SnapRect::from_pos_size(120, 80, 272, 160); // right = 392
        // Right of other (392 + 10 = 402) and top aligned (80)
        let proposed = SnapRect::from_pos_size(410, 92, 272, 180);
        let snapped = compute_snapped_rect(proposed, work, Some(left_widget), 1.0, false);
        assert_eq!(snapped.left, 402);
        assert_eq!(snapped.top, 80);
    }

    #[test]
    fn alt_disable_snap_leaves_proposed_rect_untouched() {
        let work = SnapRect { left: 0, top: 0, right: 1920, bottom: 1040 };
        let proposed = SnapRect::from_pos_size(22, 24, 272, 200);
        let snapped = compute_snapped_rect(proposed, work, None, 1.0, true);
        assert_eq!(snapped, proposed);
    }

    #[test]
    fn docked_reflow_pushes_and_pulls_lower_widget() {
        let work = SnapRect { left: 0, top: 0, right: 1920, bottom: 500 };
        let upper = SnapRect::from_pos_size(120, 80, 272, 160); // bottom = 240
        let lower = SnapRect::from_pos_size(120, 250, 272, 180); // gap = 10, X aligned

        // 1. Kenetlenme algılanır
        assert!(is_vertically_docked(upper, lower, 1.0));

        // 2. Üst widget uzayınca alttaki widget aşağı itilir (240 -> 300, yeni Y = 310)
        let pushed_y = compute_docked_below_y(300, lower.height(), work, 1.0);
        assert_eq!(pushed_y, 310);

        // 3. Üst widget kısalınca alttaki widget yukarı geri çekilir (300 -> 240, yeni Y = 250)
        let pulled_y = compute_docked_below_y(240, lower.height(), work, 1.0);
        assert_eq!(pulled_y, 250);

        // 4. Aktif monitör çalışma alanı alt sınırını (rcWork.bottom = 500) aşmaz
        let clamped_y = compute_docked_below_y(380, lower.height(), work, 1.0);
        assert_eq!(clamped_y, 320); // 320 + 180 == 500

        // 5. Alttaki widget kullanıcı tarafından başka yere sürüklenince kenetlenme bozulur
        let detached = SnapRect::from_pos_size(500, 300, 272, 180);
        assert!(!is_vertically_docked(upper, detached, 1.0));
    }
}
