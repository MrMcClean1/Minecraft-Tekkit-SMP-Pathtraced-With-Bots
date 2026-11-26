"""Local test double. Advertise the installed model and let every inference request time out."""
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import subprocess
import threading
import time


class StalledModel(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/api/tags":
            self.send_error(404)
            return
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps({"models": [{"name": "qwen3.5:4b"}]}).encode())

    def do_POST(self):
        request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if any("You decide what a Minecraft bot does next" in m.get("content", "")
               for m in request.get("messages", [])):
            self.server.planner_requested.set()
        time.sleep(12)
        self.close_connection = True


if __name__ == "__main__":
    game = Path.home() / "Desktop/MultiMC/instances/CompanionLab/.minecraft"
    if not (game / "companion-test-copy").is_file():
        raise SystemExit("Disposable CompanionLab is missing")
    cfg = game / "config/tekkitbots.cfg"
    original = cfg.read_bytes()
    local = b"S:url=http://localhost:11434"
    if local not in original:
        raise SystemExit("Expected the local Ollama profile")
    runner = Path(__file__).with_name("companion-test.ps1")
    with ThreadingHTTPServer(("127.0.0.1", 11435), StalledModel) as server:
        server.planner_requested = threading.Event()
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            cfg.write_bytes(original.replace(local, b"S:url=http://127.0.0.1:11435", 1))
            result = subprocess.run(["pwsh", "-NoProfile", "-File",
                                     str(runner), "-StalledModel", "-Vision", "-CachedLaunch", "-Tracer", "off"])
        finally:
            cfg.write_bytes(original)
            server.shutdown()
    if result.returncode == 0:
        if not server.planner_requested.is_set():
            raise SystemExit("No planner request reached the stalled backend")
        log = (game / "logs/latest.log").read_text(encoding="utf-8", errors="replace")
        if not any("Bot-eye inference Ash " in line and "discarded null" in line for line in log.splitlines()):
            raise SystemExit("The stalled backend did not exercise a failed image request")
    raise SystemExit(result.returncode)
