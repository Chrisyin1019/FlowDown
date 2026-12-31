// SPDX-License-Identifier: GPL-3.0-only
#![cfg_attr(not(test), no_std)]

#[cfg(not(test))]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! {
    extern "C" { fn abort() -> !; }
    unsafe { abort() }
}

// Negative plans ask for confirmation before touching the partial file.
// Positive plans are the split and max-connection-per-server limits.
#[no_mangle]
pub extern "C" fn flow_plan(requested: i32, length: i64, flags: u32) -> i32 {
    const RANGE: u32 = 1;
    const PARTIAL: u32 = 2;
    const SAME_RESOURCE: u32 = 4;
    const CONTROL: u32 = 8;
    if flags & PARTIAL != 0 {
        if flags & RANGE == 0 { return -1; }
        if flags & SAME_RESOURCE == 0 { return -2; }
        // File length cannot tell us which holes have been filled.
        if flags & CONTROL == 0 { return -3; }
    }
    if flags & RANGE == 0 || length <= 0 { return 1; }
    let pieces = (1 + (length - 1) / 1_048_576).min(16) as i32;
    requested.clamp(1, pieces)
}

// aria2 numbers the bits in each byte from the most significant down.
// Check the two inclusive edges before scanning a potentially large interior.
fn received(raw: &[u8], first: usize, last: usize) -> bool {
    let (left, right) = (first / 8, last / 8);
    let head = 0xffu8 >> (first % 8);
    let tail = 0xffu8 << (7 - last % 8);
    if left == right {
        let mask = head & tail;
        return raw[left] & mask == mask;
    }
    if raw[left] & head != head || raw[right] & tail != tail { return false; }
    let mut words = raw[left + 1..right].chunks_exact(8);
    words.all(|word| word == [0xff; 8]) && words.remainder().iter().all(|&byte| byte == 0xff)
}

/// Packed 32-cell map of fully received pieces. A bit is set only when
/// every piece overlapping that display cell has been written by aria2.
/// # Safety
/// `data` must be readable for `bytes` bytes when non-null.
#[no_mangle]
pub unsafe extern "C" fn flow_map(data: *const u8, bytes: usize, pieces: i32) -> u32 {
    if data.is_null() || pieces <= 0 { return 0; }
    let n = pieces as u64;
    let len = n.div_ceil(8) as usize;
    if bytes < len { return 0; }
    let raw = core::slice::from_raw_parts(data, len);
    let mut out = 0;
    for i in 0..32 {
        let first = (n * i / 32) as usize;
        let last = ((n * (i + 1) - 1) / 32) as usize;
        if received(raw, first, last) { out |= 1 << i; }
    }
    out
}

#[no_mangle]
pub extern "C" fn flow_retry(error: i32, attempts: i32) -> i32 {
    match (error, attempts) {
        (2 | 5 | 6 | 19 | 29, 0..=3) => 3 << attempts,
        _ => -1
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn protect_partials() {
        assert_eq!(flow_plan(8, 50_000_000, 2), -1);
        assert_eq!(flow_plan(8, 50_000_000, 11), -2);
        assert_eq!(flow_plan(8, 50_000_000, 7), -3);
        assert_eq!(flow_plan(8, 50_000_000, 15), 8);
    }
    #[test] fn limits() {
        assert_eq!(flow_plan(16, 50_000_000, 0), 1);
        assert_eq!(flow_plan(16, 100, 1), 1);
        assert_eq!(flow_plan(8, 3_145_728, 1), 3);
        assert_eq!(flow_plan(80, i64::MAX, 1), 16);
    }
    #[test] fn piece_order() {
        unsafe {
            assert_eq!(flow_map(core::ptr::null(),1,8),0);
            assert_eq!(flow_map([0xff].as_ptr(),1,0),0);
            assert_eq!(flow_map([0xff].as_ptr(),1,-1),0);
            assert_eq!(flow_map([0x80].as_ptr(),1,2),0xffff);
            assert_eq!(flow_map([0x81].as_ptr(),1,8),0xf000000f);
            assert_eq!(flow_map([0xff].as_ptr(),1,9),0);
            assert_eq!(flow_map([0xff;8].as_ptr(),8,64),u32::MAX);
        }
    }
    fn check_map(raw: &[u8], n: usize) {
        // Independent per-piece reference, including cells that share a piece.
        let mut expected = 0u32;
        for i in 0..32 {
            let mut range = n * i / 32..(n * (i + 1)).div_ceil(32);
            if range.all(|p| raw[p / 8] & (0x80 >> (p % 8)) != 0) {
                expected |= 1 << i;
            }
        }
        assert_eq!(unsafe { flow_map(raw.as_ptr(),raw.len(),n as i32) },expected,"{n} pieces");
    }
    #[test] fn map_matches_individual_bits() {
        let mut seed = 1u32;
        for n in (1usize..=513).chain([2049,4095,8193,1_048_579]) {
            let mut raw = vec![0xff; n.div_ceil(8)];
            *raw.last_mut().unwrap() <<= (8 - n % 8) % 8; // Zero padding is not a gap.
            check_map(&raw,n);
            for p in (0..n).step_by((n / 67).max(1)) {
                let bit = 0x80 >> (p % 8);
                raw[p / 8] ^= bit;
                check_map(&raw,n);
                raw[p / 8] ^= bit;
            }
            for byte in &mut raw {
                seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
                *byte = (seed >> 24) as u8;
            }
            check_map(&raw,n);
        }
    }
    #[test] fn retry_limits() {
        assert_eq!(flow_retry(2, 3),24);
        assert_eq!(flow_retry(2, 4),-1);
        assert_eq!(flow_retry(3, 1),-1);
    }
}
