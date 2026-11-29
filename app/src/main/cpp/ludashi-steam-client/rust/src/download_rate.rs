use std::sync::{
    atomic::{AtomicBool, Ordering},
    Mutex,
};
use std::time::{Duration, Instant};

/// One byte budget shared by every connection and depot in an installation.
/// No thread, polling, or allocation on the unlimited path.
pub struct DownloadRate {
    bytes_per_second: u64,
    next: Mutex<Instant>,
}
impl DownloadRate {
    pub fn new(bytes_per_second: u64) -> Self {
        Self {
            bytes_per_second,
            next: Mutex::new(Instant::now()),
        }
    }
    fn reserve(&self, bytes: usize, now: Instant) -> Instant {
        let mut next = self.next.lock().unwrap();
        let duration = Duration::from_secs_f64(bytes as f64 / self.bytes_per_second.max(1) as f64);
        *next = (*next).max(now) + duration;
        *next
    }
    pub async fn consume(&self, bytes: usize, cancel: Option<&AtomicBool>) -> bool {
        let until = self.reserve(bytes, Instant::now());
        loop {
            if cancel.is_some_and(|c| c.load(Ordering::Relaxed)) {
                return false;
            }
            let remaining = until.saturating_duration_since(Instant::now());
            if remaining.is_zero() {
                return true;
            }
            tokio::time::sleep(remaining.min(Duration::from_millis(50))).await;
        }
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn aggregate_budget_and_idle_do_not_allow_bursts() {
        let rate = DownloadRate::new(1000);
        let now = Instant::now();
        assert_eq!(rate.reserve(250, now) - now, Duration::from_millis(250));
        assert_eq!(rate.reserve(750, now) - now, Duration::from_secs(1));
        let later = now + Duration::from_secs(5);
        assert_eq!(rate.reserve(100, later) - later, Duration::from_millis(100));
    }
    #[test]
    fn cancellation_interrupts_a_very_low_limit() {
        let rt = tokio::runtime::Builder::new_current_thread()
            .enable_time()
            .build()
            .unwrap();
        rt.block_on(async {
            let cancel = AtomicBool::new(false);
            let rate = DownloadRate::new(1);
            let start = Instant::now();
            let wait = rate.consume(10000, Some(&cancel));
            let cancel_task = async {
                tokio::time::sleep(Duration::from_millis(20)).await;
                cancel.store(true, Ordering::Relaxed);
            };
            let (ok, _) = futures_util::future::join(wait, cancel_task).await;
            assert!(!ok);
            assert!(start.elapsed() < Duration::from_millis(500));
        });
    }
}
