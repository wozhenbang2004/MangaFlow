#!/usr/bin/env python3
"""Build Kayo's optional Kirikiroid2Yuri ARM64 big-page release without building either v1 engine."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "gal"))
import package as host

PORTS = "ba188338d8ca4e9b73854523fe39febca276b5cad2b89227010853ca88119d8a"
ARCHIVES = "99edcfefc9685b14fe8a7cc2a63aa90be2d4f4652ae6843cd189490eb49f9729"
DEPS = "https://github.com/YuriSizuku/Kirikiroid2Yuri/releases/download/deps/"


def android_jni(elf, tools):
    exports = subprocess.check_output([tools / "llvm-nm", "-D", "--defined-only", "-j", elf], text=True)
    return {name for name in exports.splitlines() if name.startswith(("Java_", "JNI_On"))}


def android_needed(elf, tools):
    dynamic = subprocess.check_output([tools / "llvm-readelf", "--dynamic", elf], text=True)
    if "(TEXTREL)" in dynamic or not re.search(r"\(SONAME\).*\[libkrkr2yuri\.so\]", dynamic):
        raise ValueError("Unexpected runtime SONAME or text relocations")
    return set(re.findall(r"\(NEEDED\).*?\[(.*?)\]", dynamic))


def check_ffmpeg(archives):
    for name in ["avcodec", "avformat", "avfilter", "avutil", "swresample", "swscale"]:
        # These are the actual archive files linked by the pinned CMake tree. The upstream NOTICE
        # requires the reported FFmpeg configuration to agree with the accompanying LGPL notices.
        data = (archives / ("lib" + name + ".a")).read_bytes()
        marker = re.compile(rb"lib" + name.encode() + rb" license: [^\x00\r\n]+")
        if set(marker.findall(data)) != {("lib" + name + " license: LGPL version 2.1 or later").encode()}:
            raise ValueError("Unexpected FFmpeg license in " + name)


def publish_source(output, work, source, ports):
    # Keep the unmodified upstream sources, distribution patches and relink recipe together. Avoid
    # archiving the local CMake object tree. The complete upstream ports are a separate release asset.
    sources = work / "corresponding"
    (sources / "native").mkdir(parents=True)
    upstream = sources / "Kirikiroid2Yuri-Enginehost.tar"
    host.run("git", "archive", "--output", upstream, host.KIRI_REV, cwd=source)
    shutil.copytree(host.ROOT, sources / "native/gal", ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
    shutil.copytree(HERE, sources / "native/gal-kiri16", ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
    workflows = sources / ".github/workflows"
    workflows.mkdir(parents=True)
    shutil.copy2(HERE.parents[1] / ".github/workflows/gal-kiri16.yml", workflows)
    with tarfile.open(output / "Kayo-kirikiri-16k-v2-source.tar.gz", "w:gz", compresslevel=3) as archive:
        archive.add(sources, "sources")
    shutil.move(ports, output / "Kayo-kirikiri-16k-v2-ports-source.tar.gz")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("--sources", action="store_true")
    args = parser.parse_args()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    sdk = Path(os.environ["ANDROID_HOME"])
    ndk = sdk / "ndk/25.2.9519653"
    tools = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    cmake = sdk / "cmake/3.22.1/bin"
    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        src = work / "upstream"
        host.checkout(host.KIRI_REPO, host.KIRI_REV, src)
        base, notices = host.get_kiri_payload(work, src)
        ports, archives = work / "ports.tar.gz", work / "archives.tar.gz"
        host.fetch(DEPS + "thirdparty_port.tar.gz", ports, PORTS)
        host.fetch(DEPS + "thirdparty_build.tar.gz", archives, ARCHIVES)
        # These authenticated distributions have the layout consumed by upstream's android-plugin
        # workflow. CMake needs only the Cocos port headers and the single ARM64 static tree.
        for tar, subtree in [(ports, "thirdparty/port/cocos2d-x"), (archives, "thirdparty/build/arch_androida64")]:
            host.run("tar", "-xzf", tar, "--no-same-owner", "--wildcards", "--wildcards-match-slash",
                     "--transform=s,^\\./,,", "-C", src, "--", "*" + subtree + "/*")
            if not (src / subtree).is_dir():
                raise ValueError("Pinned dependency archive lacks " + subtree)
        check_ffmpeg(src / "thirdparty/build/arch_androida64/lib")
        # Apply at the actual shared target so neither the NDK toolchain defaults nor a parent
        # CMake subdirectory can discard the requested linker page sizes.
        with (src / "CMakeLists.txt").open("a") as root:
            root.write('\ntarget_link_options(krkr2yuri PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")\n')
        objects, libs = work / "objects", work / "linked"
        host.run(cmake / "cmake", "-S", src / "project/android/app/cpp", "-B", objects, "-G", "Ninja",
                 "-DCMAKE_MAKE_PROGRAM=" + str(cmake / "ninja"),
                 "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
                 "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-22", "-DANDROID_STL=c++_static",
                 "-DANDROID_TOOLCHAIN=clang", "-DANDROID_ARM_NEON=TRUE", "-DCMAKE_FIND_ROOT_PATH=",
                 "-DCMAKE_BUILD_TYPE=Debug", "-DCMAKE_CXX_FLAGS=-frtti -fexceptions -fsigned-char",
                 "-DCMAKE_LIBRARY_OUTPUT_DIRECTORY=" + str(libs))
        host.run(cmake / "cmake", "--build", objects, "--target", "krkr2yuri", "--parallel", "2")
        rebuilt = work / "libkrkr2yuri.so"
        host.run(tools / "llvm-strip", "--strip-unneeded", "-o", rebuilt, libs / rebuilt.name)
        with zipfile.ZipFile(base) as apk:
            original = work / "reference.so"
            original.write_bytes(apk.read("lib/arm64-v8a/libkrkr2yuri.so"))
        reference_jni = android_jni(original, tools)
        if not {"JNI_OnLoad", "Java_org_tvp_kirikiri2_KR2Activity_nativeSetStartupPath",
                "Java_org_cocos2dx_lib_Cocos2dxRenderer_nativeRender",
                "Java_org_tvp_kirikiri2_KR2Activity_nativeTouchesBegin"}.issubset(reference_jni):
            raise ValueError("Pinned reference does not include the expected game JNI")
        if android_jni(rebuilt, tools) != reference_jni or android_needed(rebuilt, tools) != android_needed(original, tools):
            raise ValueError("The relinked ARM64 runtime differs from the verified DEX JNI or system dependencies")
        # host.build physically checks every PT_LOAD for 16 KiB including offsets/virtual addresses;
        # all DEX and resources come from the pinned upstream package. Storage and IPC names stay v1.
        host.build("kirikiri", base, src, work, output, [*notices, HERE / "NOTICE-16k.md"],
                   version=2, kiri16_library=rebuilt)
        if args.sources:
            publish_source(output, work, src, ports)


if __name__ == "__main__":
    main()
