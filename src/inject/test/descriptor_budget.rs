//! Test-only observation of actual descriptor I/O and Rust heap requests.
//! The caller creates the payload and checks the output outside the probe.
use std::alloc::{GlobalAlloc, Layout, System};
use std::cell::Cell;
use std::fs::File;
use std::os::unix::fs::FileExt;

const CHUNK: usize = 64 * 1024;

#[derive(Default, Clone, Copy)]
struct Sample {
    allocated: usize,
    largest_read: usize,
    bytes: usize,
    eof: bool,
}

thread_local! {
    static ACTIVE: Cell<Option<Sample>> = const { Cell::new(None) };
}

struct CountingAllocator;

#[global_allocator]
static ALLOCATOR: CountingAllocator = CountingAllocator;

// No allocation, locking, formatting or panicking inside the allocator. Default
// alloc_zeroed/realloc delegate to alloc; count cumulative requests, not RSS.
unsafe impl GlobalAlloc for CountingAllocator {
    unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
        let _ = ACTIVE.try_with(|slot| {
            if let Some(mut sample) = slot.get() {
                sample.allocated = sample.allocated.saturating_add(layout.size());
                slot.set(Some(sample));
            }
        });
        unsafe { System.alloc(layout) }
    }

    unsafe fn dealloc(&self, ptr: *mut u8, layout: Layout) {
        unsafe { System.dealloc(ptr, layout) }
    }
}

pub(super) struct Observed(pub File);

impl std::ops::Deref for Observed {
    type Target = File;
    fn deref(&self) -> &File {
        &self.0
    }
}

impl Observed {
    pub(super) fn read_at(&self, buffer: &mut [u8], offset: u64) -> std::io::Result<usize> {
        let n = self.0.read_at(buffer, offset)?;
        if let Some(mut sample) = ACTIVE.get() {
            assert_eq!(offset, sample.bytes as u64);
            sample.largest_read = sample.largest_read.max(buffer.len());
            sample.bytes += n;
            sample.eof = n == 0;
            ACTIVE.set(Some(sample));
        }
        Ok(n)
    }
}

pub(super) fn check(size: usize, transfer: impl FnOnce()) {
    assert!(size > CHUNK * 2);
    ACTIVE.set(Some(Sample::default()));
    transfer();
    let sample = ACTIVE.take().unwrap();
    assert_eq!(sample.bytes, size);
    assert!(sample.eof);
    assert_eq!(sample.largest_read, CHUNK);
    assert!(
        sample.allocated <= CHUNK,
        "{} bytes allocated",
        sample.allocated
    );
}
