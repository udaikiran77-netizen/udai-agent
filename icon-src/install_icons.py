#!/usr/bin/env python3
"""Launcher icon installer for CI: icon-src/res-icons-*.b64 chunks ko jodkar
decode karta hai aur PNG icons ko app/src/main/res/ mein daal deta hai."""
import base64
import io
import os
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ICON_DIR = os.path.join(ROOT, "icon-src")
RES_DIR = os.path.join(ROOT, "app", "src", "main", "res")

chunks = sorted(
    f for f in os.listdir(ICON_DIR)
    if f.startswith("res-icons-") and f.endswith(".b64")
)
if not chunks:
    raise SystemExit("install_icons: koi chunk nahi mila")

data = "".join(open(os.path.join(ICON_DIR, f)).read() for f in chunks)
raw = base64.b64decode(data)
archive = zipfile.ZipFile(io.BytesIO(raw))
count = 0
for name in archive.namelist():
    target = os.path.join(RES_DIR, name)
    os.makedirs(os.path.dirname(target), exist_ok=True)
    with open(target, "wb") as out:
        out.write(archive.read(name))
    count += 1
print(f"install_icons: {count} icon files installed")
