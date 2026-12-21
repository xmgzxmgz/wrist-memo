#!/usr/bin/env python3
"""腕记服务端：接收手表分片、落盘、可选转发 ASR。

只用标准库，默认监听 0.0.0.0:8787。
  POST /upload    body=原始 opus 分片；头 X-File-Name 为 encodeURIComponent(文件名)
  GET  /files     列出已收分片
  GET  /health    健康检查
可选环境变量：
  WM_DATA_DIR=./data
  WM_ASR_URL=http://10.11.8.6:8101/v1/audio/transcriptions   （OpenAI 兼容）
  WM_ASR_KEY=...
"""
import json
import os
import subprocess
import sys
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DATA_DIR = Path(os.environ.get("WM_DATA_DIR", Path(__file__).parent / "data")).resolve()
DATA_DIR.mkdir(parents=True, exist_ok=True)


class Handler(BaseHTTPRequestHandler):
    server_version = "WristMemo/0.1"

    def _json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            return self._json(200, {"ok": True, "ts": int(time.time())})
        if self.path == "/files":
            items = sorted(
                ({"name": p.name, "size": p.stat().st_size} for p in DATA_DIR.glob("*.opus")),
                key=lambda x: x["name"],
            )
            return self._json(200, {"count": len(items), "files": items})
        return self._json(404, {"error": "not found"})

    def do_POST(self):
        if self.path != "/upload":
            return self._json(404, {"error": "not found"})
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if length <= 0 or length > 20 * 1024 * 1024:
            return self._json(400, {"error": "bad content-length"})
        raw_name = urllib.parse.unquote(self.headers.get("X-File-Name", ""))
        name = os.path.basename(raw_name) or f"chunk-{int(time.time() * 1000)}.opus"
        if not name.endswith(".opus"):
            name += ".opus"
        body = self.rfile.read(length)
        dst = DATA_DIR / name
        tmp = dst.with_suffix(".part")
        tmp.write_bytes(body)
        os.replace(tmp, dst)
        print(f"[recv] {name} {len(body)} bytes", flush=True)
        return self._json(200, {"ok": True, "name": name, "size": len(body)})

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.address_string(), fmt % args))


def maybe_transcribe(path: Path):
    """可选：把分片转写为文本，供后续纪要使用。"""
    asr_url = os.environ.get("WM_ASR_URL")
    if not asr_url:
        return None
    key = os.environ.get("WM_ASR_KEY", "")
    out = path.with_suffix(".txt")
    cmd = [
        "curl", "-sS", "-X", "POST", asr_url,
        "-H", f"Authorization: Bearer {key}" if key else "X-No-Auth: 1",
        "-F", f"file=@{path}",
        "-o", str(out),
    ]
    return subprocess.run(cmd, capture_output=True).returncode == 0


if __name__ == "__main__":
    port = int(os.environ.get("WM_PORT", "8787"))
    print(f"WristMemo server on http://0.0.0.0:{port} -> {DATA_DIR}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
