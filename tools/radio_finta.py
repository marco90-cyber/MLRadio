#!/usr/bin/env python3
"""Radio finta sul computer che compila: MP3 di silenzio in diretta. /stacca chiude tutti, /conta dice quanti collegamenti."""
import socket
import sys
import threading
import time

FRAME = bytes([0xFF, 0xFB, 0x90]) + bytes(414)
clients, count, lock = set(), 0, threading.Lock()


def serve(c):
    global count
    try:
        path = c.recv(4096).split(b" ")[1]
        if path == b"/conta":
            c.sendall(b"HTTP/1.0 200 OK\r\n\r\n%d" % count)
            return
        if path == b"/stacca":
            with lock:
                old = list(clients)
            for o in old:
                o.shutdown(socket.SHUT_RDWR)
            c.sendall(b"HTTP/1.0 200 OK\r\n\r\n%d" % len(old))
            return
        with lock:
            clients.add(c)
            count += 1
        c.sendall(b"HTTP/1.0 200 OK\r\nContent-Type: audio/mpeg\r\nicy-name: Prova\r\nicy-br: 128\r\n\r\n")
        t0, n = time.time(), 0
        while True:
            c.sendall(FRAME * 10)
            n += 10
            ahead = n * 1152 / 44100 - (time.time() - t0) - 6
            if ahead > 0.05:
                time.sleep(ahead)
    except (OSError, IndexError):
        pass
    finally:
        with lock:
            clients.discard(c)
        c.close()


s = socket.socket()
s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
s.bind(("127.0.0.1", int(sys.argv[1])))
s.listen(50)
while True:
    conn, _ = s.accept()
    threading.Thread(target=serve, args=(conn,), daemon=True).start()
