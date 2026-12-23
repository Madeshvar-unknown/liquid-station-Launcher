use std::time::{Duration, Instant};

#[derive(Default)]
pub struct Governor {
    last_input: Option<Instant>,
    offset: Option<f32>,
    accumulated: f32,
}

impl Governor {
    pub fn input(&mut self, now: Instant) {
        self.last_input = Some(now);
    }

    // Called only on visible, interactive display vsyncs. Zero delta means resume.
    pub fn due(&mut self, now: Instant, delta: f32, offset: f32) -> bool {
        let previous = self.offset.replace(offset);
        if delta == 0.0 || previous.is_none() {
            self.accumulated = 0.0;
            return true;
        }
        if previous != Some(offset) {
            self.input(now);
        }
        let burst = self
            .last_input
            .is_some_and(|t| now.duration_since(t) < Duration::from_millis(600));
        let interval = if burst { 1.0 / 120.0 } else { 1.0 / 30.0 };
        self.accumulated += delta;
        if self.accumulated + 0.0001 < interval {
            return false;
        }
        // Keep fractional vsync time, but never queue catch-up frames after a stall.
        self.accumulated = (self.accumulated - interval).clamp(0.0, interval - 0.0001);
        if delta >= interval - 0.0001 {
            self.accumulated = 0.0;
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ambient_and_touch_at_different_refresh_rates() {
        for hz in [60, 90, 120, 144] {
            let mut g = Governor::default();
            let now = Instant::now();
            let dt = 1.0 / hz as f32;
            assert!(g.due(now, 0.0, 0.5));
            let count = |g: &mut Governor| (0..hz).filter(|_| g.due(now, dt, 0.5)).count();
            assert_eq!(count(&mut g), 30);
            g.input(now);
            assert_eq!(count(&mut g), hz.min(120));
        }
    }

    #[test]
    fn scroll_renews_burst_until_600ms_then_resume_draws_immediately() {
        let mut g = Governor::default();
        let now = Instant::now();
        let dt = 1.0 / 120.0;
        g.due(now, 0.0, 0.0);
        assert!(g.due(now, dt, 0.1));
        assert!(g.due(now + Duration::from_millis(599), dt, 0.1));
        assert!(!g.due(now + Duration::from_millis(600), dt, 0.1));
        assert!(g.due(now + Duration::from_secs(5), 0.0, 0.1));
    }
}
