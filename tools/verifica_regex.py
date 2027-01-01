#!/usr/bin/env python3
"""Controlla che tutte le espressioni regolari dell'app siano accettate da ICU, il motore usato da Android.

Java sul computer è più permissivo: una parentesi non protetta passa i test ma chiude l'app sul telefono.
"""
import ctypes
import glob
import re
import sys

libs = sorted(glob.glob("/usr/lib/*/libicui18n.so.*"))
if not libs:
    sys.exit("ICU non trovato: installa libicu")
version = libs[-1].split(".so.")[1].split(".")[0]
icu = ctypes.CDLL(libs[-1])
open_regex = getattr(icu, f"uregex_open_{version}")
open_regex.restype = ctypes.c_void_p
open_regex.argtypes = [ctypes.c_char_p, ctypes.c_int32, ctypes.c_uint32, ctypes.c_void_p, ctypes.POINTER(ctypes.c_int)]


def accepted(pattern: str) -> bool:
    data = pattern.encode("utf-16-le")
    status, where = ctypes.c_int(0), (ctypes.c_int32 * 40)()
    open_regex(data + b"\0\0", len(data) // 2, 0, where, ctypes.byref(status))
    return status.value <= 0


def unescape(s: str) -> str:
    simple = {"n": "\n", "t": "\t", "r": "\r", "b": "\b"}
    return re.sub(
        r"\\(u[0-9a-fA-F]{4}|.)",
        lambda m: chr(int(m[1][1:], 16)) if len(m[1]) == 5 else simple.get(m[1], m[1]), s,
    )


assert accepted(r"\{[^}]*\}") and not accepted(r"\{[^}]*}"), "il controllo non funziona"

literal = re.compile(r'(?:Regex|Pattern\.compile)\(\s*(?:"""(.*?)"""|"((?:[^"\\]|\\.)*)")', re.S)
count, bad = 0, []
for path in sorted(glob.glob("app/src/main/java/**/*.kt", recursive=True)):
    text = open(path, encoding="utf-8").read()
    for m in literal.finditer(text):
        pattern = m[1] if m[1] is not None else unescape(m[2])
        pattern = re.sub(r"\$\{[^}]*\}|\$[A-Za-z_]\w*", "x", pattern)  # variabili di Kotlin dentro il testo
        count += 1
        if not accepted(pattern):
            bad.append(f"{path}:{text.count(chr(10), 0, m.start()) + 1}: {pattern}")
print(f"Espressioni regolari controllate con ICU {version}: {count}, non valide su Android: {len(bad)}")
for b in bad:
    print(f"::error::{b}")
sys.exit(1 if bad or count < 10 else 0)
