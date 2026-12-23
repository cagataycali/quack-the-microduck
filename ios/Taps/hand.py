"""Lets a test take the dashboard away and give it back: /pause stops its process, /wake lets it go on.

A test inside the simulator cannot do that by itself. scripts/taps.sh starts this with a port and the file that holds
the process number of its own private dashboard, and ends it with the run.
"""

import os
import signal
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

WAYS = {"/pause": signal.SIGSTOP, "/wake": signal.SIGCONT}


class Hand(BaseHTTPRequestHandler):
    def do_GET(self):
        way = WAYS.get(self.path)
        if way:
            os.kill(int(Path(sys.argv[2]).read_text()), way)
        self.send_response(200 if way else 404)
        self.end_headers()

    def log_message(self, *_):
        pass


HTTPServer(("127.0.0.1", int(sys.argv[1])), Hand).serve_forever()
