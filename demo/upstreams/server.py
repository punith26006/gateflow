"""Deterministic fixture for the local demo. Use on the isolated demo network."""

import json
import os
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit


class EchoHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 10

    def log_message(self, *args):
        pass

    def handle_request(self):
        target = urlsplit(self.path)
        cacheable_path = "/cached/" in target.path
        length = int(self.headers.get("Content-Length", 0))
        if length > 1_048_576:
            self.send_error(413)
            self.close_connection = True
            return
        body = self.rfile.read(length)
        status = 201 if self.command == "POST" else 200
        if target.path.endswith("/slow"):
            time.sleep(1.6)
        if target.path.endswith("/missing"):
            status = 404
        upstream = os.environ.get("UPSTREAM_NAME", "upstream-local")
        data = (b"x" * 1_100_000 if target.path.endswith("/blob") else json.dumps({
            "upstream": upstream,
            "method": self.command,
            "path": target.path,
            "query": target.query,
            "body": body.decode("utf-8", errors="replace"),
            "identity": self.headers.get("X-GateFlow-Identity"),
            "clientHeader": None if cacheable_path else self.headers.get("X-Demo-Client"),
            "credentialsPresent": any(self.headers.get(header) is not None for header in
                                      ("Authorization", "X-Api-Key", "Proxy-Authorization", "Cookie")),
            "untrustedContextPresent": any(self.headers.get(header) is not None for header in
                                           ("Forwarded", "X-Forwarded-For", "X-Demo-Hop"))
        }, separators=(",", ":")).encode())
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("X-Demo-Upstream", upstream)
        if cacheable_path:
            self.send_header("Cache-Control", "public, max-age=1")
            self.send_header("Vary", "Accept-Language")
        if target.path.endswith("/private"):
            self.send_header("Cache-Control", "private, no-store")
        if target.path.endswith("/cookie"):
            self.send_header("Set-Cookie", "fixture=not-forwarded")
        if target.path.endswith("/unknown-vary"):
            self.send_header("Vary", "X-Demo-Client")
        self.send_header("Connection", "X-Demo-Response-Hop")
        self.send_header("X-Demo-Response-Hop", "remove")
        self.end_headers()
        if self.command != "HEAD":
            try:
                self.wfile.write(data)
            except (BrokenPipeError, ConnectionResetError):
                pass

    do_GET = do_HEAD = do_POST = do_PUT = do_PATCH = do_DELETE = do_OPTIONS = handle_request


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", 8000), EchoHandler).serve_forever()
