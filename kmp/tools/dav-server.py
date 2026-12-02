#!/usr/bin/env python3
"""A tiny WebDAV server for local verification (PROPFIND/GET/PUT/DELETE/MKCOL/MOVE)."""
import os
import posixpath
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.environ.get("DAV_ROOT", "/tmp/agentreader-dav")
os.makedirs(ROOT, exist_ok=True)


def fs_path(url_path: str) -> str:
    clean = urllib.parse.unquote(posixpath.normpath(url_path))
    return os.path.join(ROOT, clean.lstrip("/"))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def _propfind(self, path: str, depth: str):
        entries = []
        if os.path.isdir(path):
            entries.append(path)
            if depth != "0":
                for name in sorted(os.listdir(path)):
                    entries.append(os.path.join(path, name))
        elif os.path.exists(path):
            entries.append(path)

        parts = ['<?xml version="1.0" encoding="utf-8"?>', '<D:multistatus xmlns:D="DAV:">']
        for entry in entries:
            rel = "/" + os.path.relpath(entry, ROOT).replace(os.sep, "/")
            if rel == "/.":
                rel = "/"
            href = urllib.parse.quote(rel if rel.endswith("/") or os.path.isdir(entry) else rel)
            if os.path.isdir(entry) and not href.endswith("/"):
                href += "/"
            parts.append("<D:response><D:href>" + href + "</D:href><D:propstat><D:prop>")
            if os.path.isdir(entry):
                parts.append("<D:resourcetype><D:collection/></D:resourcetype>")
            else:
                parts.append(
                    "<D:resourcetype/><D:getcontentlength>%d</D:getcontentlength>" % os.path.getsize(entry)
                )
                parts.append('<D:getetag>"%d"</D:getetag>' % int(os.path.getmtime(entry)))
            parts.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>")
        parts.append("</D:multistatus>")
        body = "".join(parts).encode()
        self.send_response(207)
        self.send_header("Content-Type", "application/xml; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _drain(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        if length > 0:
            self.rfile.read(length)

    def do_PROPFIND(self):
        self._drain()
        self._propfind(fs_path(self.path), self.headers.get("Depth", "1"))

    def do_GET(self):
        path = fs_path(self.path)
        if not os.path.isfile(path):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        with open(path, "rb") as handle:
            body = handle.read()
        self.send_response(200)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("ETag", '"%d"' % int(os.path.getmtime(path)))
        self.end_headers()
        self.wfile.write(body)

    def do_PUT(self):
        path = fs_path(self.path)
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        if_match = self.headers.get("If-Match")
        if if_match is not None and os.path.isfile(path):
            current = '"%d"' % int(os.path.getmtime(path))
            if current != if_match:
                self.send_response(412)
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as handle:
            handle.write(body)
        self.send_response(201)
        self.send_header("ETag", '"%d"' % int(os.path.getmtime(path)))
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_MKCOL(self):
        self._drain()
        path = fs_path(self.path)
        if os.path.isdir(path):
            self.send_response(405)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        os.makedirs(path, exist_ok=True)
        self.send_response(201)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_DELETE(self):
        path = fs_path(self.path)
        if os.path.isdir(path):
            import shutil

            shutil.rmtree(path, ignore_errors=True)
        elif os.path.exists(path):
            os.remove(path)
        else:
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(204)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_MOVE(self):
        source = fs_path(self.path)
        destination = fs_path(urllib.parse.urlparse(self.headers.get("Destination", "")).path)
        os.makedirs(os.path.dirname(destination), exist_ok=True)
        if os.path.exists(destination):
            os.remove(destination)
        os.rename(source, destination)
        self.send_response(201)
        self.send_header("Content-Length", "0")
        self.end_headers()


if __name__ == "__main__":
    port = int(os.environ.get("DAV_PORT", "8080"))
    print(f"serving {ROOT} on http://127.0.0.1:{port}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
