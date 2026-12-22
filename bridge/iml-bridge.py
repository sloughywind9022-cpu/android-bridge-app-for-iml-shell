#!/usr/bin/env python3
import json
import socket
import subprocess
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

prev_idle = 0
prev_total = 0

def get_cpu_percent():
    global prev_idle, prev_total
    try:
        with open("/proc/stat", "r") as f:
            parts = f.readline().split()[1:]
        vals = [int(x) for x in parts]
        idle = vals[3] + (vals[4] if len(vals) > 4 else 0)
        total = sum(vals)
        diff_idle = idle - prev_idle
        diff_total = total - prev_total
        prev_idle, prev_total = idle, total
        if diff_total <= 0:
            return 0
        return max(0, min(100, int(100 * (1.0 - diff_idle / diff_total))))
    except Exception:
        return 0

def get_ram_percent():
    try:
        mem = {}
        with open("/proc/meminfo", "r") as f:
            for line in f:
                k, v = line.split(":", 1)
                mem[k] = int(v.strip().split()[0])
        total = mem.get("MemTotal", 1)
        avail = mem.get("MemAvailable", total)
        return max(0, min(100, int(100 * (total - avail) / total)))
    except Exception:
        return 0

def get_media():
    try:
        out = subprocess.check_output(
            ["playerctl", "metadata", "--format", "{{status}}|||{{title}}|||{{artist}}"],
            stderr=subprocess.DEVNULL,
            text=True,
            timeout=0.5,
        ).strip()
        parts = out.split("|||")
        status = parts[0] if len(parts) > 0 else "Stopped"
        title = parts[1] if len(parts) > 1 and parts[1] else "No Active Track"
        artist = parts[2] if len(parts) > 2 and parts[2] else "Linux MPRIS"
        return {"playing": status == "Playing", "title": title, "artist": artist}
    except Exception:
        return {"playing": False, "title": "No Player Active", "artist": "Linux MPRIS"}

def udp_discovery():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("0.0.0.0", 8766))
    while True:
        try:
            data, addr = sock.recvfrom(256)
            if data.strip() == b"IML_BRIDGE_DISCOVER":
                sock.sendto(b"IML_BRIDGE_HERE:8765", addr)
        except Exception:
            pass

class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def _send_json(self, code, data):
        body = json.dumps(data).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/status":
            self._send_json(200, {
                "cpu": get_cpu_percent(),
                "ram": get_ram_percent(),
                "media": get_media(),
            })
        else:
            self._send_json(404, {"error": "not found"})

    def do_POST(self):
        if self.path.startswith("/media/"):
            action = self.path.split("/media/", 1)[1]
            if action in ("play-pause", "next", "previous"):
                subprocess.Popen(
                    ["playerctl", action],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                )
                self._send_json(200, {"ok": True, "action": action})
                return
        self._send_json(400, {"error": "bad request"})

if __name__ == "__main__":
    get_cpu_percent()
    threading.Thread(target=udp_discovery, daemon=True).start()
    server = ThreadingHTTPServer(("0.0.0.0", 8765), Handler)
    server.serve_forever()
