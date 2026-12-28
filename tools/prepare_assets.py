"""Fetch the two large speech dependencies omitted from Git. Python 3.9+."""
import argparse
import hashlib
import shutil
import tarfile
import tempfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RELEASES = "https://github.com/k2-fsa/sherpa-onnx/releases/download/"
RUNTIME = "sherpa-onnx-1.12.26.aar"
PACKAGE = "sherpa-onnx-paraformer-zh-small-2024-03-09"
MODEL = "model.int8.onnx"
ARCHIVE_SHA = "da92b3db5218c5be53aad53e57d1b6e63e7fc98a0e054fbdd6dbe18e9c6b1450"
RUNTIME_SHA = "166b107c707771ceb9a97b9d02e07d47ddd116d1ae22e72aa7ffcbb1f735408f"
MODEL_SHA = "3ef6c19369b912f7caf3cef8e545c5ccd1a33d9d7ec792a46668dc41c4b229ec"


def verify(path, expected):
    sha = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            sha.update(block)
    if sha.hexdigest() != expected:
        raise SystemExit(f"SHA-256 mismatch for {path}. Check the file before retrying.")


def download(url, path, expected):
    print(f"Downloading {url}", flush=True)
    with urllib.request.urlopen(url, timeout=120) as source, path.open("wb") as out:
        shutil.copyfileobj(source, out)
    verify(path, expected)


def extract_model(archive, path):
    with tarfile.open(archive, "r:bz2") as bundle:
        member = bundle.getmember(f"{PACKAGE}/{MODEL}")
        if not member.isfile():
            raise SystemExit("Expected a regular ONNX file in the upstream archive.")
        with bundle.extractfile(member) as source, path.open("wb") as out:
            shutil.copyfileobj(source, out)
    verify(path, MODEL_SHA)


def prepare(path, expected, check_only):
    if path.exists():
        verify(path, expected)
    elif check_only:
        raise SystemExit(f"Missing {path}. Run this script without --check.")
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=path.parent) as scratch:
            temp = Path(scratch) / path.name
            if path.name == MODEL:
                archive = Path(scratch) / f"{PACKAGE}.tar.bz2"
                download(RELEASES + "asr-models/" + archive.name, archive, ARCHIVE_SHA)
                extract_model(archive, temp)
            else:
                download(RELEASES + "v1.12.26/" + RUNTIME, temp, expected)
            temp.replace(path)
    print(f"Verified {path.name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Verify local files without downloading")
    args = parser.parse_args()
    prepare(ROOT / "app/libs" / RUNTIME, RUNTIME_SHA, args.check)
    prepare(ROOT / "app/src/main/assets/speech" / MODEL, MODEL_SHA, args.check)


if __name__ == "__main__":
    main()
