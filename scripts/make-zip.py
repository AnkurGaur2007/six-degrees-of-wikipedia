"""Zips the files staged in dist/stage into dist/sixdegrees-1.0.0.zip.

    py -3 scripts/make-zip.py

Refuses to run when dist/stage is missing, so a stale or empty zip is never written.
"""
import os
import sys
import zipfile

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
stage = os.path.join(root, "dist", "stage")
out = os.path.join(root, "dist", "sixdegrees-1.0.0.zip")

if not os.path.isdir(stage):
    sys.exit(f"nothing staged: {stage} is missing")

if os.path.exists(out):
    os.remove(out)
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for base, _dirs, files in os.walk(stage):
        for name in sorted(files):
            path = os.path.join(base, name)
            rel = os.path.relpath(path, stage).replace(os.sep, "/")
            z.write(path, rel)
print(f"{os.path.getsize(out):,} bytes")
