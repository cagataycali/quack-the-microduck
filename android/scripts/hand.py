"""Does for a test in the emulator what it cannot do by itself: /pause stops the process of the private dashboard and
/wake lets it go on, /ring lets the phone ring and /quiet ends that.

scripts/taps.sh starts it with a port and the file that holds the dashboard's process number, and ends it with the run.
"""

import os
import signal
import subprocess
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path


def dashboard(way):
    os.kill(int(Path(sys.argv[2]).read_text()), way)


def phone(*words):
    subprocess.run(["adb", "emu", "gsm", *words, "5550100"], check=True, stdout=subprocess.DEVNULL)


WAYS = {
    "/pause": lambda: dashboard(signal.SIGSTOP),
    "/wake": lambda: dashboard(signal.SIGCONT),
    "/ring": lambda: phone("call"),
    "/quiet": lambda: phone("cancel"),
}


class Hand(BaseHTTPRequestHandler):
    def do_GET(self):
        way = WAYS.get(self.path)
        if way:
            way()
        self.send_response(200 if way else 404)
        self.end_headers()

    def log_message(self, *_):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Hand).serve_forever()
