#![cfg(all(feature = "desktop", unix))]

use std::process::{Command, Output, Stdio};
use std::time::{Duration, Instant};

// An unbundled Cargo executable has no signed closure. Leave stdin open but
// empty: a prompt or a window event loop must not turn into a successful test.
fn launch(args: &[&str], code: i32) -> Output {
    let mut child = Command::new(env!("CARGO_BIN_EXE_voboost-installer"))
        .args(args)
        .env_remove("DISPLAY")
        .env_remove("WAYLAND_DISPLAY")
        .env("PATH", "")
        .env("VOBOOST_LOG", "error")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .unwrap();
    let started = Instant::now();
    while child.try_wait().unwrap().is_none() {
        if started.elapsed() > Duration::from_secs(10) {
            let _ = child.kill();
            let _ = child.wait();
            panic!("headless launch blocked: {args:?}");
        }
        std::thread::sleep(Duration::from_millis(10));
    }
    let output = child.wait_with_output().unwrap();
    assert_eq!(output.status.code(), Some(code), "{args:?}");
    output
}

#[test]
fn dry_runs_emit_one_result_without_interaction() {
    for (flag, label) in [
        ("--restore", "Restore"),
        ("--uninstall", "Uninstall"),
        ("--status", "Status"),
        ("--mode=hidden", "Startup mode"),
        ("--logs=/nonexistent", "Logs"),
    ] {
        let output = launch(&[flag, "--dry-run"], 0);
        assert!(output.stderr.is_empty());
        assert_eq!(
            String::from_utf8(output.stdout).unwrap(),
            format!("{label} dry-run completed; no ADB binary was resolved and no device operation was performed.\n")
        );
    }
}

#[test]
fn absent_package_and_invalid_arguments_fail_on_the_diagnostic_channel() {
    for (args, code) in [
        (vec!["--verify-package"], 1),
        (vec!["--install", "--dry-run"], 1),
        (vec!["--verify-package", "--dry-run"], 1),
        (vec!["--install", "--restore"], 2),
        (vec!["--install", "--descriptor=install.json"], 2),
    ] {
        let output = launch(&args, code);
        assert!(output.stdout.is_empty());
        let record: serde_json::Value = serde_json::from_slice(&output.stderr).unwrap();
        assert_eq!(record["level"], "error");
        assert_eq!(record["source"]["kind"], "installer");
        assert!(!record["message"].as_str().unwrap().is_empty());
    }
}
