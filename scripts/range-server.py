#!/usr/bin/env python3
"""A small web server for CI's network test (Settings › Playback › Network): serves one folder with byte ranges, as a
debrid or media server does, and says for each request which range it asked for and how many were open at once.

    python3 -I scripts/range-server.py FOLDER PORT

Each line: the time, the range asked for (or "whole"), the answer, and the requests open at that moment; the most open
at once so far ends the line. Only the made-up test video is served; nothing private passes through it.
"""
import os
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

FOLDER, PORT = sys.argv[1], int(sys.argv[2])
lock = threading.Lock()
state = {'open': 0, 'most': 0, 'count': 0}
START = time.time()


def note(text):
    with lock:
        print('%7.2f s  %s  open=%d  most=%d  requests=%d' % (time.time() - START, text, state['open'], state['most'], state['count']), flush=True)


class Handler(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def log_message(self, *args):
        pass

    def do_GET(self):
        path = os.path.join(FOLDER, os.path.basename(self.path.split('?')[0]))
        if not os.path.isfile(path):
            self.send_error(404)
            return
        size = os.path.getsize(path)
        wanted = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range', ''))
        start, end = 0, size - 1
        if wanted:
            start = int(wanted.group(1))
            end = min(int(wanted.group(2)), size - 1) if wanted.group(2) else size - 1
        with lock:
            state['open'] += 1
            state['count'] += 1
            state['most'] = max(state['most'], state['open'])
        try:
            note('%s %s' % ('range %d-%d' % (start, end) if wanted else 'whole', '206' if wanted else '200'))
            self.send_response(206 if wanted else 200)
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('Content-Type', 'video/x-matroska')
            self.send_header('Content-Length', str(end - start + 1))
            if wanted:
                self.send_header('Content-Range', 'bytes %d-%d/%d' % (start, end, size))
            self.end_headers()
            with open(path, 'rb') as fh:
                fh.seek(start)
                left = end - start + 1
                while left > 0:
                    piece = fh.read(min(65536, left))
                    if not piece:
                        break
                    # about 2 MB/s a connection, as a debrid server that caps each one: more connections, more speed
                    time.sleep(len(piece) / (2 * 1024 * 1024))
                    self.wfile.write(piece)
                    left -= len(piece)
        except (BrokenPipeError, ConnectionResetError):
            note('closed by Prism TV')
        finally:
            with lock:
                state['open'] -= 1


ThreadingHTTPServer.daemon_threads = True
ThreadingHTTPServer(('0.0.0.0', PORT), Handler).serve_forever()
