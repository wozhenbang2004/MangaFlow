#!/usr/bin/env python3
"""Reuse a byte-pinned Vulkan build on main when its native inputs are unchanged."""

import hashlib
from http.client import HTTPException
from io import BytesIO
import os
import subprocess
from urllib.request import urlopen
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile

import build_cugan
from package_runtimes import ABIS, SPECS, archive_name, require_elf

# Source and outputs are a single lock. The build script pins the NDK, CMake,
# ABI flags and API level. The native tree includes the ncnn commit and shaders.
# When these change, build from source until new published digests are reviewed.
BASE = "https://github.com/wozhenbang2004/MangaFlow/releases/download/v0.1.642/"
INPUTS = {
    "native/enhancement": "5fcdfa6343c29c39626f8898652d62f116696f5f",
    "scripts/build_cugan.py": "e5bdc3dba8397f808844c9187bbf154699ba328f",
    "scripts/package_runtimes.py": "7fcf1b4c9653a39ce40ce69e9de06e07d1d19ac5",
}
ARCHIVES = {
    "arm64-v8a": (2908059, "ea0d25c0f070f1ad741b86733b76487e778cc7d5bc96ea8b2d78062454e8805b"),
    "armeabi-v7a": (2481092, "f167a7e15100be81f2b3939be28c4a56fdd59297a73fb80105353598dffb9967"),
    "x86": (3091898, "e60103166a06a98d7d11ccb346e49a7cdea0aec8e62228c72074345c2735cc83"),
    "x86_64": (3212281, "504208cd19aa62e3e919f9145802911b434c0a1ac38dc1802631761c8b14e0d5"),
}


def unchanged_inputs():
    if (os.environ.get("GITHUB_EVENT_NAME") != "push"
            or os.environ.get("GITHUB_REPOSITORY") != "wozhenbang2004/MangaFlow"
            or os.environ.get("GITHUB_REF") != "refs/heads/main"):
        return False
    root = build_cugan.ROOT
    ids = subprocess.check_output(
        ["git", "rev-parse", "HEAD", *(f"HEAD:{path}" for path in INPUTS)], cwd=root, text=True
    ).splitlines()
    if ids != [os.environ["GITHUB_SHA"], *INPUTS.values()]:
        return False
    changes = subprocess.check_output(["git", "status", "--porcelain", "--untracked-files=all", "--", *INPUTS],
                                      cwd=root)
    return not changes


def restore():
    spec = next(item for item in SPECS if item["id"] == "CUGAN")
    destination = build_cugan.ROOT / "app/build/outputs/inference-aars" / spec["aar"]
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(".reuse.tmp")
    library = build_cugan.LIBRARY
    try:
        with ZipFile(temporary, "w", ZIP_DEFLATED) as output:
            for abi in ABIS:
                size, digest = ARCHIVES[abi]
                name = archive_name(spec, abi)
                with urlopen(BASE + name, timeout=15) as response:
                    data = response.read(size + 1)
                # No archive parsing, extraction or execution before the exact byte check.
                if len(data) != size or hashlib.sha256(data).hexdigest() != digest:
                    raise ValueError("Pinned digest mismatch for " + name)
                with ZipFile(BytesIO(data)) as archive:
                    binary = archive.read(library)
                require_elf(binary, abi, library)
                output.writestr(f"jni/{abi}/{library}", binary)
        # Publish all four together. Licensing, catalog generation, signing and
        # final verification continue to run on the current sources as usual.
        temporary.replace(destination)
    finally:
        temporary.unlink(missing_ok=True)


def main():
    try:
        if unchanged_inputs():
            restore()
            print("Reused four verified Vulkan libraries from v0.1.642")
            return
    except (OSError, HTTPException, subprocess.CalledProcessError, BadZipFile, ValueError, KeyError, RuntimeError) as error:
        print(f"::warning::Vulkan reuse unavailable ({type(error).__name__}). Compiling from source.")
    build_cugan.build()


if __name__ == "__main__":
    main()
