pub const POPOVER_IDLE_DESTROY_SECS: u64 = 30;
pub const POPOVER_IDLE_DESTROY_MS: i64 = 30_000;

/// Tracks `main-popover` idle time after hiding so its WebView2 instance can be
/// cleanly destroyed after 30s without terminating the Rust background runtime.
#[derive(Debug, Default)]
pub struct PopoverIdleTracker {
    generation: u64,
    hidden_since_ms: Option<i64>,
}

impl PopoverIdleTracker {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn on_shown(&mut self) -> u64 {
        self.generation = self.generation.wrapping_add(1);
        self.hidden_since_ms = None;
        self.generation
    }

    pub fn on_hidden(&mut self, now_ms: i64, pinned: bool) -> Option<u64> {
        self.generation = self.generation.wrapping_add(1);
        if pinned {
            self.hidden_since_ms = None;
            None
        } else {
            self.hidden_since_ms = Some(now_ms);
            Some(self.generation)
        }
    }

    pub fn on_pin_changed(&mut self, pinned: bool, is_visible: bool, now_ms: i64) -> Option<u64> {
        self.generation = self.generation.wrapping_add(1);
        if pinned {
            self.hidden_since_ms = None;
            None
        } else if !is_visible {
            self.hidden_since_ms = Some(now_ms);
            Some(self.generation)
        } else {
            self.hidden_since_ms = None;
            None
        }
    }

    pub fn should_destroy(
        &self,
        expected_generation: u64,
        now_ms: i64,
        pinned: bool,
        is_visible: bool,
        timeout_ms: i64,
    ) -> bool {
        if pinned || is_visible || self.generation != expected_generation {
            return false;
        }
        match self.hidden_since_ms {
            Some(hidden_at) => now_ms.saturating_sub(hidden_at) >= timeout_ms,
            None => false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn destroys_after_30s_when_hidden_and_unpinned() {
        let mut tracker = PopoverIdleTracker::new();
        let gen = tracker.on_hidden(1_000, false).expect("timer generation");

        assert!(!tracker.should_destroy(gen, 29_999, false, false, POPOVER_IDLE_DESTROY_MS));
        assert!(tracker.should_destroy(gen, 31_000, false, false, POPOVER_IDLE_DESTROY_MS));
    }

    #[test]
    fn does_not_destroy_if_reopened_before_30s() {
        let mut tracker = PopoverIdleTracker::new();
        let gen = tracker.on_hidden(1_000, false).expect("timer generation");
        let _shown_gen = tracker.on_shown();

        assert!(!tracker.should_destroy(gen, 40_000, false, false, POPOVER_IDLE_DESTROY_MS));
        assert!(!tracker.should_destroy(gen, 40_000, false, true, POPOVER_IDLE_DESTROY_MS));
    }

    #[test]
    fn does_not_destroy_when_pinned() {
        let mut tracker = PopoverIdleTracker::new();
        assert!(tracker.on_hidden(1_000, true).is_none());

        let gen = tracker.on_hidden(2_000, false).expect("timer generation");
        assert!(tracker.on_pin_changed(true, false, 3_000).is_none());
        assert!(!tracker.should_destroy(gen, 50_000, true, false, POPOVER_IDLE_DESTROY_MS));
        assert!(!tracker.should_destroy(gen, 50_000, false, false, POPOVER_IDLE_DESTROY_MS));
    }

    #[test]
    fn unpinning_while_hidden_schedules_destruction() {
        let mut tracker = PopoverIdleTracker::new();
        assert!(tracker.on_hidden(1_000, true).is_none());

        let gen = tracker
            .on_pin_changed(false, false, 5_000)
            .expect("should schedule after unpin");
        assert!(!tracker.should_destroy(gen, 34_999, false, false, POPOVER_IDLE_DESTROY_MS));
        assert!(tracker.should_destroy(gen, 35_000, false, false, POPOVER_IDLE_DESTROY_MS));
    }
}
