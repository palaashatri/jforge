#!/usr/bin/env python3
"""Build a native jpackage installer (or app-image) for JForge.

Produces an unsigned MSI on Windows, DMG on macOS and DEB on Linux when the
host tooling supports it, plus an app-image ZIP that works everywhere.

The native installer is best effort: when it cannot be built the app-image
ZIP is still produced and the exit status is 0. Pass --require-native to make
a missing native installer a failure.

    python scripts/package-installer.py --jar target/jforge-1.0.0-SNAPSHOT.jar --version 1.0.0 --dest dist
"""

from __future__ import annotations

import argparse
import os
import platform
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path


def jpackage_bin() -> str:
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home) / "bin" / ("jpackage.exe" if os.name == "nt" else "jpackage")
        if candidate.exists():
            return str(candidate)
    found = shutil.which("jpackage")
    if not found:
        raise SystemExit("jpackage not found; run with JDK 21+ on PATH or set JAVA_HOME")
    return found


def run(cmd: list[str]) -> None:
    print("+", " ".join(cmd), flush=True)
    subprocess.run(cmd, check=True)


def zip_dir(source: Path, zip_path: Path) -> None:
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as archive:
        for path in source.rglob("*"):
            if path.is_file():
                archive.write(path, path.relative_to(source.parent))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--dest", required=True, type=Path)
    parser.add_argument("--name", default="JForge")
    parser.add_argument("--main-class", default="atri.palaash.jforge.app.JForgeApp")
    parser.add_argument(
        "--require-native",
        action="store_true",
        help="fail when the native installer cannot be built (it is best effort by default)",
    )
    args = parser.parse_args()

    jar = args.jar.resolve()
    if not jar.is_file():
        raise SystemExit(f"jar not found: {jar}")

    dest = args.dest.resolve()
    dest.mkdir(parents=True, exist_ok=True)
    staging = dest / "jpackage-input"
    shutil.rmtree(staging, ignore_errors=True)
    staging.mkdir(parents=True)
    shutil.copy2(jar, staging / jar.name)

    system = platform.system().lower()
    native_type = {"darwin": "dmg", "linux": "deb", "windows": "msi"}.get(system, "app-image")

    common = [
        jpackage_bin(),
        "--name", args.name,
        "--app-version", args.version,
        "--input", str(staging),
        "--main-jar", jar.name,
        "--main-class", args.main_class,
        "--dest", str(dest),
        "--vendor", "Palaash Atri",
        "--description", "Local-first generative media workstation",
        "--copyright", "Copyright (c) Palaash Atri",
        "--java-options", "-Xmx4g",
    ]

    image_dir = dest / "app-image"
    shutil.rmtree(image_dir, ignore_errors=True)
    image_dir.mkdir()
    run(common + ["--type", "app-image", "--dest", str(image_dir)])
    produced = next(image_dir.iterdir())
    zip_path = dest / f"{args.name}-{args.version}-{system}-app-image.zip"
    zip_dir(produced, zip_path)
    print(f"Wrote {zip_path}")

    try:
        run(common + ["--type", native_type])
        print(f"Wrote native installer type {native_type} under {dest}")
    except subprocess.CalledProcessError as error:
        if args.require_native:
            print(f"Native installer ({native_type}) failed: {error}", file=sys.stderr)
            return 1
        print(
            f"NOT built: the native installer ({native_type}, exit {error.returncode}). "
            f"Only {zip_path.name} was produced.",
            file=sys.stderr,
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
