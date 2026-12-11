pub const WIDGET_WIDTH_DIP: f32 = 272.0;
pub const HEADER_HEIGHT_DIP: f32 = 38.0;
pub const TOP_LIST_PAD_DIP: f32 = 4.0;
pub const BOTTOM_PAD_DIP: f32 = 10.0;
pub const ROW_HEIGHT_DIP: f32 = 34.0;
pub const EMPTY_ROW_HEIGHT_DIP: f32 = 32.0;
pub const MIN_WIDGET_HEIGHT_DIP: f32 = 84.0;
pub const DEFAULT_MAX_WIDGET_HEIGHT_DIP: f32 = 480.0;
pub const MAX_WORK_AREA_RATIO: f32 = 0.65;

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
}
