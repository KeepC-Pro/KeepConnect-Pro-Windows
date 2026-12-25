// KeepConnect Pro — Go TLS/SNI & Clean-IP Probe Utility
// Lightweight CLI probe for verifying TLS 1.3 + ALPN h2 Reality SNI targets and Cloudflare/Fastly edge RTT.
// Licensed under GPL-3.0-or-later (https://github.com/KeepC-Pro/KeepConnect-Pro-Windows)

package main

import (
	"crypto/tls"
	"encoding/json"
	"flag"
	"fmt"
	"net"
	"os"
	"time"
)

type ProbeResult struct {
	Host       string `json:"host"`
	Port       int    `json:"port"`
	SNI        string `json:"sni"`
	Reachable  bool   `json:"reachable"`
	RttMs      int64  `json:"rtt_ms"`
	TLSVersion string `json:"tls_version,omitempty"`
	ALPN       string `json:"alpn,omitempty"`
	CertCN     string `json:"cert_cn,omitempty"`
	Error      string `json:"error,omitempty"`
}

func tlsVersionName(v uint16) string {
	switch v {
	case tls.VersionTLS13:
		return "TLSv1.3"
	case tls.VersionTLS12:
		return "TLSv1.2"
	default:
		return fmt.Sprintf("0x%04x", v)
	}
}

func main() {
	host := flag.String("host", "1.1.1.1", "Target IP or hostname")
	port := flag.Int("port", 443, "Target TLS port")
	sni := flag.String("sni", "www.cloudflare.com", "TLS Server Name Indication (SNI)")
	timeoutMs := flag.Int("timeout", 3500, "Timeout in milliseconds")
	flag.Parse()

	res := ProbeResult{Host: *host, Port: *port, SNI: *sni}
	dialer := &net.Dialer{Timeout: time.Duration(*timeoutMs) * time.Millisecond}
	cfg := &tls.Config{
		ServerName:         *sni,
		InsecureSkipVerify: true,
		NextProtos:         []string{"h2", "http/1.1"},
	}

	start := time.Now()
	conn, err := tls.DialWithDialer(dialer, "tcp", net.JoinHostPort(*host, fmt.Sprintf("%d", *port)), cfg)
	if err != nil {
		res.Error = err.Error()
		_ = json.NewEncoder(os.Stdout).Encode(res)
		os.Exit(1)
	}
	defer conn.Close()

	state := conn.ConnectionState()
	res.Reachable = true
	res.RttMs = time.Since(start).Milliseconds()
	res.TLSVersion = tlsVersionName(state.Version)
	res.ALPN = state.NegotiatedProtocol
	if len(state.PeerCertificates) > 0 {
		res.CertCN = state.PeerCertificates[0].Subject.CommonName
	}
	_ = json.NewEncoder(os.Stdout).Encode(res)
}
