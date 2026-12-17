//! Linux host tests use the real receiver with a receive-only syscall surface.
//! The owned descriptor is a scratch file, never a socket or device.
pub(super) use libc::{
    c_int, iovec, msghdr, sa_family_t, sockaddr_nl, socklen_t, AF_NETLINK, MSG_CTRUNC,
    MSG_DONTWAIT, MSG_TRUNC, SOCK_CLOEXEC, SOCK_DGRAM, SOCK_NONBLOCK, SOL_SOCKET, SO_RCVBUF,
};
use std::{cell::Cell, io, mem::size_of, os::fd::IntoRawFd, path::Path};

thread_local! {
    static STEP: Cell<u8> = const { Cell::new(0) };
    static FD: Cell<i32> = const { Cell::new(-1) };
}

pub(super) fn probe(path: &Path) -> io::Result<()> {
    assert_eq!(path, Path::new("/dev/cis_can"));
    if STEP.get() == 0 {
        return Err(io::ErrorKind::NotFound.into());
    }
    assert_eq!(STEP.replace(2), 1);
    Ok(())
}

pub(super) unsafe fn socket(domain: i32, flags: i32, protocol: i32) -> i32 {
    assert_eq!(STEP.replace(3), 2);
    assert_eq!((domain, protocol), (AF_NETLINK, 21));
    assert_eq!(flags, SOCK_DGRAM | SOCK_CLOEXEC | SOCK_NONBLOCK);
    let file = tempfile::tempfile_in(env!("CARGO_MANIFEST_DIR")).unwrap();
    FD.set(file.into_raw_fd());
    FD.get()
}

pub(super) unsafe fn setsockopt(
    fd: i32,
    level: i32,
    option: i32,
    value: *const libc::c_void,
    len: socklen_t,
) -> i32 {
    assert_eq!(STEP.replace(4), 3);
    assert_eq!((fd, level, option), (FD.get(), SOL_SOCKET, SO_RCVBUF));
    assert_eq!(len as usize, size_of::<i32>());
    assert_eq!(unsafe { *value.cast::<i32>() }, 256 * 1024);
    0
}

pub(super) unsafe fn getsockopt(
    fd: i32,
    level: i32,
    option: i32,
    value: *mut libc::c_void,
    len: *mut socklen_t,
) -> i32 {
    assert_eq!(STEP.replace(5), 4);
    assert_eq!((fd, level, option), (FD.get(), SOL_SOCKET, SO_RCVBUF));
    assert_eq!(unsafe { *len } as usize, size_of::<i32>());
    unsafe { *value.cast::<i32>() = 524288 };
    0
}

pub(super) unsafe fn getpid() -> i32 {
    42
}

pub(super) unsafe fn bind(fd: i32, addr: *const libc::sockaddr, len: socklen_t) -> i32 {
    assert_eq!(STEP.replace(6), 5);
    assert_eq!(fd, FD.get());
    assert_eq!(len as usize, size_of::<sockaddr_nl>());
    let address = unsafe { &*addr.cast::<sockaddr_nl>() };
    assert_eq!(address.nl_family as i32, AF_NETLINK);
    assert_eq!((address.nl_pid, address.nl_groups), (42, 1));
    0
}

pub(super) unsafe fn recvmsg(fd: i32, msg: *mut msghdr, flags: i32) -> isize {
    assert_eq!(fd, FD.get());
    assert_eq!(flags, MSG_DONTWAIT | MSG_TRUNC);
    let msg = unsafe { &mut *msg };
    assert_eq!(msg.msg_namelen as usize, size_of::<sockaddr_nl>());
    assert_eq!(msg.msg_iovlen, 1);
    let sender = unsafe { &mut *msg.msg_name.cast::<sockaddr_nl>() };
    sender.nl_family = AF_NETLINK as sa_family_t;
    sender.nl_groups = 1;
    let vector = unsafe { &mut *msg.msg_iov };
    assert_eq!(vector.iov_len, 65536);
    unsafe { vector.iov_base.cast::<[u8; 3]>().write([0x71, 1, 7]) };
    match STEP.replace(STEP.get() + 1) {
        6 => (),
        7 => sender.nl_pid = 1,
        8 => sender.nl_groups = 2,
        9 => msg.msg_namelen -= 1,
        10 => sender.nl_family = 0,
        11 => msg.msg_flags = MSG_TRUNC,
        12 => msg.msg_flags = MSG_CTRUNC,
        13 => return 65537,
        _ => panic!("unexpected receive"),
    }
    3
}

#[test]
fn policy_passive_receiver() {
    use super::{Received, Receiver};
    assert!(Receiver::open().err().unwrap().pending());
    STEP.set(1);
    let mut receiver = Receiver::open().unwrap();
    let mut captured = 0;
    let mut read = || {
        receiver.receive(|raw| {
            captured += 1;
            assert_eq!(raw.socket_buffer_bytes, 524288);
            assert_eq!(&raw.bytes[..3], &[0x71, 1, 7]);
            assert_eq!(raw.bytes.len(), raw.reported_bytes.min(65536));
        })
    };
    assert_eq!(read().unwrap(), Received::Frame(vec![0x71, 1, 7]));
    for reason in ["invalid OEM CAN sender", "invalid OEM CAN sender address"] {
        for _ in 0..2 {
            assert_eq!(read().unwrap_err().to_string(), reason);
        }
    }
    for _ in 0..3 {
        assert_eq!(read().unwrap(), Received::Unsupported);
    }
    assert_eq!(captured, 8);
    assert_eq!(STEP.replace(0), 14);
}
