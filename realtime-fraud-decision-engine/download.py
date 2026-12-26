"""Fetch the pinned PaySim CSV outside Git. Requires only Python 3."""
import hashlib
from pathlib import Path
from urllib.request import urlopen

url = ("https://huggingface.co/datasets/kohdified/synthetic-financial-data/"
       "resolve/835d36a4506e938c34d66566bae18d887d2510f5/paysim.csv")
expected = "16910f90577b0d981bf8ff289714510bb89bc71bff7d3f220f024e287e4eea6b"
target = Path("data/paysim.csv")
target.parent.mkdir(exist_ok=True)
partial = target.with_suffix(".part")
if not target.exists():
    with urlopen(url, timeout=120) as source, partial.open("wb") as out:
        while chunk := source.read(1024 * 1024):
            out.write(chunk)
candidate = target if target.exists() else partial
digest = hashlib.sha256()
with candidate.open("rb") as data:
    while chunk := data.read(1024 * 1024):
        digest.update(chunk)
if digest.hexdigest() != expected:
    raise SystemExit(f"Unexpected checksum for {candidate}. Check the source before replay.")
if candidate == partial:
    partial.replace(target)
print("Verified", target)
