//! Fixed-endpoint, deadline-bound transport; qconn never receives arbitrary shell text.
use std::io::{self, Read, Write};
use std::net::{SocketAddr, TcpStream};
use std::time::{Duration, Instant};
use voboost_qconn::{protected, Error, TypedQconn};

type Result<T> = std::result::Result<T, String>;
type TransferResult<T> = std::result::Result<T, Error>;
const ENDPOINT: &str = "172.16.100.22:8000";

trait TimedIo: Read + Write {
    fn read_limit(&self, timeout: Duration) -> io::Result<()>;
    fn write_limit(&self, timeout: Duration) -> io::Result<()>;
}

impl TimedIo for TcpStream {
    fn read_limit(&self, timeout: Duration) -> io::Result<()> {
        self.set_read_timeout(Some(timeout))
    }
    fn write_limit(&self, timeout: Duration) -> io::Result<()> {
        self.set_write_timeout(Some(timeout))
    }
}

struct BoundedStream<S = TcpStream> {
    stream: S,
    deadline: Instant,
}
impl<S> BoundedStream<S> {
    fn remaining(&self) -> io::Result<Duration> {
        self.deadline
            .checked_duration_since(Instant::now())
            .filter(|d| !d.is_zero())
            .map(|d| d.min(Duration::from_secs(5)))
            .ok_or_else(|| io::Error::new(io::ErrorKind::TimedOut, "Cluster transfer deadline"))
    }
}
impl<S: TimedIo> Read for BoundedStream<S> {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        self.stream.read_limit(self.remaining()?)?;
        self.stream.read(out)
    }
}
impl<S: TimedIo> Write for BoundedStream<S> {
    fn write(&mut self, bytes: &[u8]) -> io::Result<usize> {
        self.stream.write_limit(self.remaining()?)?;
        self.stream.write(bytes)
    }
    fn flush(&mut self) -> io::Result<()> {
        self.stream.flush()
    }
}

pub(crate) struct Transport {
    deadline: Instant,
    cancelled: Option<Box<dyn Fn() -> bool>>,
}
pub(crate) const CANCELLED: &str = "Cluster install interrupted; authority retained";
pub(crate) const TRANSFER_DEADLINE: &str = "Cluster transfer deadline exceeded; authority retained";

impl Transport {
    pub(crate) fn new(budget: Duration) -> Self {
        Self {
            deadline: Instant::now() + budget,
            cancelled: None,
        }
    }
    pub(crate) fn cancel_when(&mut self, cancelled: impl Fn() -> bool + 'static) {
        self.cancelled = Some(Box::new(cancelled));
    }
    pub(crate) fn remaining(&self) -> Result<Duration> {
        self.remaining_typed().map_err(String::from)
    }

    pub(crate) fn remaining_typed(&self) -> TransferResult<Duration> {
        if self.cancelled.as_ref().is_some_and(|cancelled| cancelled()) {
            return Err(Error::io(io::ErrorKind::Interrupted, CANCELLED));
        }
        self.deadline
            .checked_duration_since(Instant::now())
            .filter(|d| !d.is_zero())
            .ok_or_else(|| Error::io(io::ErrorKind::TimedOut, TRANSFER_DEADLINE))
    }

    fn dial<S>(
        &self,
        open: impl FnOnce(&SocketAddr, Duration) -> io::Result<S>,
    ) -> TransferResult<S> {
        let address: SocketAddr = ENDPOINT
            .parse()
            .map_err(|_| Error::rejected("fixed Cluster endpoint invalid"))?;
        open(
            &address,
            self.remaining_typed()?.min(Duration::from_secs(2)),
        )
        .map_err(|error| Error::from(error).context("Cluster qconn connect"))
    }

    fn connect(&self) -> TransferResult<TypedQconn<BoundedStream, BoundedStream>> {
        let stream = self.dial(TcpStream::connect_timeout)?;
        let writer = stream
            .try_clone()
            .map_err(|error| Error::from(error).context("Cluster qconn clone socket"))?;
        Ok(TypedQconn::new(
            BoundedStream {
                stream,
                deadline: self.deadline,
            },
            BoundedStream {
                stream: writer,
                deadline: self.deadline,
            },
        ))
    }

    pub(crate) fn receipt(&self, executable: &str, argv: &[&str]) -> Result<Vec<u8>> {
        self.receipt_typed(executable, argv).map_err(String::from)
    }

    pub(crate) fn receipt_typed(&self, executable: &str, argv: &[&str]) -> TransferResult<Vec<u8>> {
        self.connect()?.launch_receipt(executable, argv)
    }

    pub(crate) fn absent(&self, path: &str) -> Result<bool> {
        self.absent_typed(path).map_err(String::from)
    }

    pub(crate) fn absent_typed(&self, path: &str) -> TransferResult<bool> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        wire.probe_absent(path, protected::NOFOLLOW)
    }

    pub(crate) fn reboot(&self) -> Result<()> {
        self.reboot_typed().map_err(String::from)
    }

    pub(crate) fn reboot_typed(&self) -> TransferResult<()> {
        Self::dispatch_shutdown(|executable, argv| self.connect()?.launch(executable, argv))
    }

    fn dispatch_shutdown(
        launch: impl FnOnce(&str, &[&str]) -> TransferResult<u32>,
    ) -> TransferResult<()> {
        launch("/bin/shutdown", &["/bin/shutdown", "-S", "reboot"]).map(|_| ())
    }

    pub(crate) fn read(&self, path: &str, maximum: usize) -> Result<Vec<u8>> {
        self.read_typed(path, maximum).map_err(String::from)
    }

    pub(crate) fn read_typed(&self, path: &str, maximum: usize) -> TransferResult<Vec<u8>> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        protected::read_file_typed(&mut wire, path, maximum)
    }

    pub(crate) fn upload_typed(&self, path: &str, bytes: &[u8], mode: u32) -> TransferResult<()> {
        let maximum = crate::config::MAX_NATIVE_EXECUTABLE_BYTES;
        if bytes.is_empty() || bytes.len() > maximum || !matches!(mode, 0o600 | 0o700) {
            return Err(Error::rejected("Cluster upload outside bound"));
        }
        let mut wire = self.connect()?;
        wire.begin_file()?;
        protected::upload_resumable_typed(&mut wire, path, bytes, mode, maximum)
    }

    pub(crate) fn rename(&self, from: &str, to: &str) -> Result<()> {
        self.rename_typed(from, to).map_err(String::from)
    }

    pub(crate) fn rename_typed(&self, from: &str, to: &str) -> TransferResult<()> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        wire.rename(from, to)
    }
}

impl voboost_qconn::bootstrap::Transport for Transport {
    fn protect_bootstrap_staging(&mut self) -> Result<()> {
        let readonly =
            voboost_qconn::install_staging::verify(|command, args| self.receipt(command, args))?;
        if readonly {
            let mut wire = self.connect()?;
            wire.begin_file()?;
            wire.probe_readonly_startup()?;
        }
        Ok(())
    }

    fn remove_owned_file(&mut self, path: &str) -> Result<()> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        wire.remove(path).map_err(String::from)
    }

    fn probe_absent(&mut self, path: &str) -> Result<bool> {
        self.absent(path)
    }

    fn read(&mut self, path: &str, maximum: usize) -> Result<Vec<u8>> {
        Transport::read(self, path, maximum)
    }

    fn read_boot_identity(&mut self, path: &str) -> Result<Vec<u8>> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        protected::read_boot_identity_typed(&mut wire, path).map_err(String::from)
    }

    fn upload(&mut self, path: &str, bytes: &[u8], mode: u32) -> Result<()> {
        let mut wire = self.connect()?;
        wire.begin_file()?;
        protected::upload_resumable_typed(
            &mut wire,
            path,
            bytes,
            mode,
            protected::MAX_BOOTSTRAP_ARTIFACT,
        )
        .map_err(String::from)
    }

    fn rename(&mut self, from: &str, to: &str) -> Result<()> {
        Transport::rename(self, from, to)
    }

    fn launch(&mut self, executable: &str, argv: &[&str]) -> Result<()> {
        self.connect()?
            .launch_complete(executable, argv)
            .map(|_| ())
            .map_err(String::from)
    }

    fn dispatch_reboot(&mut self) -> Result<()> {
        self.reboot()
    }

    fn launch_receipt(&mut self, executable: &str, argv: &[&str]) -> Result<Vec<u8>> {
        self.receipt(executable, argv)
    }

    fn cancelled(&self) -> bool {
        self.remaining().is_err()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn policy_upload_checks_bounds_before_dial() {
        use std::{cell::Cell, rc::Rc};
        use voboost_qconn::ErrorKind;

        // Stop at the budget check, before even a valid upload opens a socket.
        let checks = Rc::new(Cell::new(0));
        let observed = checks.clone();
        let mut transport = Transport::new(Duration::ZERO);
        transport.cancel_when(move || {
            observed.set(observed.get() + 1);
            true
        });
        let bytes = vec![0; crate::config::MAX_NATIVE_EXECUTABLE_BYTES + 1];
        let upload = |size, mode| {
            checks.set(0);
            let error = transport
                .upload_typed("/var/helper", &bytes[..size], mode)
                .unwrap_err();
            (error.kind(), checks.get())
        };
        for mode in [0o600, 0o700] {
            for size in [1, bytes.len() - 1] {
                assert_eq!(
                    upload(size, mode),
                    (ErrorKind::Io(io::ErrorKind::Interrupted), 1)
                );
            }
            for size in [0, bytes.len()] {
                assert_eq!(upload(size, mode), (ErrorKind::Rejected, 0));
            }
        }
        assert_eq!(upload(1, 0o701), (ErrorKind::Rejected, 0));
    }

    #[test]
    fn policy_shutdown_lost_ack_is_not_success() {
        for ack in [true, false] {
            let mut reply = b"QCONN\r\nOK\r\n<qconn-launcher> ".to_vec();
            if ack {
                reply.extend_from_slice(b"OK 123\r\n");
            }
            let mut sent = Vec::new();
            let result = Transport::dispatch_shutdown(|program, args| {
                TypedQconn::new(reply.as_slice(), &mut sent).launch(program, args)
            });
            assert_eq!(
                sent,
                b"service launcher\nstart /bin/shutdown /bin/shutdown -S reboot\n"
            );
            if ack {
                result.unwrap();
            } else {
                assert_eq!(
                    result.unwrap_err().kind(),
                    voboost_qconn::ErrorKind::Io(io::ErrorKind::UnexpectedEof)
                );
            }
        }
    }

    #[test]
    fn policy_qconn_fixed_shutdown() {
        Transport::dispatch_shutdown(|program, args| {
            assert_eq!(program, "/bin/shutdown");
            assert_eq!(args, ["/bin/shutdown", "-S", "reboot"]);
            Ok(42)
        })
        .unwrap();
        let error =
            Transport::dispatch_shutdown(|_, _| Err(Error::rejected("refused"))).unwrap_err();
        assert_eq!(error.kind(), voboost_qconn::ErrorKind::Rejected);
    }

    #[test]
    fn policy_qconn_endpoint_and_deadlines() {
        let mut transport = Transport::new(Duration::from_secs(60));
        let timeout = transport
            .dial(|address, timeout| {
                assert_eq!(*address, SocketAddr::from(([172, 16, 100, 22], 8000)));
                Ok(timeout)
            })
            .unwrap();
        assert_eq!(timeout, Duration::from_secs(2));
        transport.cancel_when(|| true);
        assert_eq!(
            transport
                .dial::<()>(|_, _| panic!("cancelled dial"))
                .map_err(String::from),
            Err(CANCELLED.into())
        );
        let expired = Transport::new(Duration::ZERO);
        assert_eq!(
            expired
                .dial::<()>(|_, _| panic!("expired dial"))
                .map_err(String::from),
            Err(TRANSFER_DEADLINE.into())
        );
        let short = Transport::new(Duration::from_secs(1));
        short
            .dial(|_, duration| {
                assert!(!duration.is_zero() && duration <= Duration::from_secs(1));
                Ok(())
            })
            .unwrap();
    }

    #[derive(Default)]
    struct Probe(std::cell::RefCell<Vec<(&'static str, Duration)>>);
    impl TimedIo for Probe {
        fn read_limit(&self, timeout: Duration) -> io::Result<()> {
            self.0.borrow_mut().push(("read", timeout));
            Ok(())
        }
        fn write_limit(&self, timeout: Duration) -> io::Result<()> {
            self.0.borrow_mut().push(("write", timeout));
            Ok(())
        }
    }
    impl Read for Probe {
        fn read(&mut self, _: &mut [u8]) -> io::Result<usize> {
            assert_eq!(self.0.borrow().last().unwrap().0, "read");
            Ok(0)
        }
    }
    impl Write for Probe {
        fn write(&mut self, bytes: &[u8]) -> io::Result<usize> {
            assert_eq!(self.0.borrow().last().unwrap().0, "write");
            Ok(bytes.len())
        }
        fn flush(&mut self) -> io::Result<()> {
            Ok(())
        }
    }

    #[test]
    fn policy_qconn_io_limits() {
        let mut bounded = BoundedStream {
            stream: Probe::default(),
            deadline: Instant::now() + Duration::from_secs(60),
        };
        assert_eq!(bounded.read(&mut [0]).unwrap(), 0);
        bounded.write_all(b"x").unwrap();
        let cap = Duration::from_secs(5);
        assert_eq!(*bounded.stream.0.borrow(), [("read", cap), ("write", cap)]);
        bounded.deadline = Instant::now();
        assert_eq!(
            bounded.read(&mut [0]).unwrap_err().kind(),
            io::ErrorKind::TimedOut
        );
        assert_eq!(
            bounded.write_all(b"x").unwrap_err().kind(),
            io::ErrorKind::TimedOut
        );
        assert_eq!(bounded.stream.0.borrow().len(), 2);
    }

    #[test]
    fn expired_budget_never_connects() {
        let transport = Transport {
            deadline: Instant::now() - Duration::from_secs(1),
            cancelled: None,
        };
        assert!(transport.remaining().is_err());
        assert!(transport.connect().is_err());
    }
}
