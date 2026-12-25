// KeepConnect Pro — Rust Fast Parallel TCP Endpoint Latency Scanner
// High-throughput zero-allocation TCP connect scanner for CDN & VPN endpoint benchmarking.
// Licensed under GPL-3.0-or-later (https://github.com/KeepC-Pro/KeepConnect-Pro-Windows)

use std::env;
use std::net::{SocketAddr, TcpStream, ToSocketAddrs};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, Instant};

#[derive(Debug, Clone)]
struct ScanResult {
    endpoint: String,
    rtt_ms: u128,
}

fn probe_tcp(endpoint: &str, timeout: Duration) -> Option<ScanResult> {
    let addr: SocketAddr = endpoint.to_socket_addrs().ok()?.next()?;
    let start = Instant::now();
    if TcpStream::connect_timeout(&addr, timeout).is_ok() {
        Some(ScanResult {
            endpoint: endpoint.to_string(),
            rtt_ms: start.elapsed().as_millis(),
        })
    } else {
        None
    }
}

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    if args.is_empty() {
        eprintln!("KeepConnect Pro Rust Endpoint Scanner v1.2.0");
        eprintln!("Usage: kpc_scanner <ip:port> [ip:port ...]");
        std::process::exit(1);
    }

    let timeout = Duration::from_millis(2000);
    let results = Arc::new(Mutex::new(Vec::<ScanResult>::new()));
    let mut handles = Vec::with_capacity(args.len());

    for target in args {
        let out = Arc::clone(&results);
        handles.push(thread::spawn(move || {
            if let Some(res) = probe_tcp(&target, timeout) {
                if let Ok(mut guard) = out.lock() {
                    guard.push(res);
                }
            }
        }));
    }

    for h in handles {
        let _ = h.join();
    }

    let mut list = results.lock().unwrap().clone();
    list.sort_by_key(|r| r.rtt_ms);
    for item in list {
        println!("{}\t{}ms", item.endpoint, item.rtt_ms);
    }
}
