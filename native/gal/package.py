#!/usr/bin/env python3
"""Build Kayo's two ARM64 Android companions from pinned, published native payloads."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tarfile
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
KIRI_REV = "33b54398057fd9647a9156cebe374f1221fb6b7a"
ONS_REV = "08f744b31cc1907b66a15f0402e62321a131ed81"
KIRI_REPO = "mytop-project/enginehost-kirikiri-plugin"
ONS_REPO = "YuriSizuku/OnscripterYuri"
KIRI_ASSET = "https://github.com/" + KIRI_REPO + "/releases/download/kirikiri-v1-build.151/dev.enginehost.kirikiri.v1.enginehost.tar.xz"
ONS_ASSET = "https://github.com/" + ONS_REPO + "/releases/download/v0.7.7beta/onsyuri_v0.7.7beta_android.apk"
VERSION = 1
NATIVE = {
    "kirikiri": {"libkrkr2yuri.so"},
    "ons": {"libSDL2.so", "libSDL2_image.so", "libSDL2_mixer.so", "libSDL2_ttf.so",
            "libbz2.so", "libjpeg.so", "liblua.so", "libonsyuri.so"},
}


def run(*args, cwd=None):
    subprocess.run([str(a) for a in args], cwd=cwd, check=True)


def fetch(url, destination, digest):
    run("curl", "--fail", "--location", "--proto", "=https", "--retry", "4", "--output", destination, url)
    with destination.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
            raise ValueError("Unexpected upstream artifact: " + url)


def checkout(repo, revision, destination):
    run("git", "init", "-q", destination)
    run("git", "remote", "add", "origin", "https://github.com/" + repo + ".git", cwd=destination)
    run("git", "fetch", "-q", "--depth=1", "origin", revision, cwd=destination)
    run("git", "checkout", "-q", "--detach", "FETCH_HEAD", cwd=destination)
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=destination, text=True).strip()
    if head != revision:
        raise ValueError("Source checkout identity changed")


def app_manifest(kind, version):
    engine = "com.yuri.kirikiri2.MainActivity" if kind == "kirikiri" else "com.yuri.onscripter.ONScripter"
    return f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
        package="dev.mangaflow.gal.{kind}" android:versionCode="{version}" android:versionName="{version}.0">
      <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35"/>
      <uses-permission android:name="dev.mangaflow.permission.GAL_NATIVE"/>
      <queries><provider android:authorities="dev.mangaflow.gal.native"/></queries>
      <uses-feature android:glEsVersion="0x00020000" android:required="true"/>
      <application android:name="dev.mangaflow.nativegal.GameApplication" android:allowBackup="false"
          android:extractNativeLibs="true" android:usesCleartextTraffic="false"
          android:label="Kayo · {'吉里吉里' if kind == 'kirikiri' else 'ONScripter'}" android:theme="@android:style/Theme.Material.NoActionBar.Fullscreen">
        <meta-data android:name="android.app.lib_name" android:value="{'krkr2yuri' if kind == 'kirikiri' else 'onsyuri'}"/>
        <activity android:name="dev.mangaflow.nativegal.SessionActivity" android:exported="true"
            android:permission="dev.mangaflow.permission.GAL_NATIVE" android:taskAffinity=""
            android:screenOrientation="sensorLandscape" android:configChanges="keyboard|keyboardHidden|orientation|screenSize|screenLayout|uiMode"/>
        <activity android:name="{engine}" android:exported="false" android:process=":game" android:taskAffinity=""
            android:screenOrientation="sensorLandscape" android:windowSoftInputMode="adjustPan"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|screenLayout|uiMode"/>
      </application>
    </manifest>'''


def build(kind, base_apk, source, workspace, output, extra_licenses, *, version=VERSION, kiri16_library=None):
    stage = workspace / kind
    stage.mkdir()
    sdk = Path(os.environ["ANDROID_HOME"])
    tools = sdk / "build-tools/36.0.0"
    android = sdk / "platforms/android-35/android.jar"
    xml = stage / "AndroidManifest.xml"
    xml.write_text(app_manifest(kind, version))
    fresh = stage / "manifest.apk"
    run(tools / "aapt2", "link", "-I", android, "--manifest", xml, "-o", fresh)

    java = list((ROOT / "src").rglob("*.java"))
    if kind == "ons":
        sdl = stage / "sdl"
        shutil.copytree(source / "src/onsyuri_android/app/java/org/libsdl/app", sdl)
        activity = sdl / "SDLActivity.java"
        body = activity.read_text()
        if body.count("import androidx.appcompat.app.AppCompatActivity;") != 1 or body.count("extends AppCompatActivity") != 1:
            raise ValueError("Pinned SDL Android host changed")
        activity.write_text(body.replace("import androidx.appcompat.app.AppCompatActivity;", "import android.app.Activity;")
                            .replace("extends AppCompatActivity", "extends Activity"))
        java += list(sdl.glob("*.java")) + list((ROOT / "ons").rglob("*.java"))
    classes = stage / "classes"
    classes.mkdir()
    run("javac", "-encoding", "UTF-8", "-source", "1.8", "-target", "1.8", "-classpath", android, "-d", classes, *java)
    dex = stage / "dex"
    dex.mkdir()
    run(tools / "d8", "--release", "--lib", android, "--min-api", "26", "--output", dex, *classes.rglob("*.class"))

    raw = stage / "unsigned.apk"
    with zipfile.ZipFile(base_apk) as upstream, zipfile.ZipFile(fresh) as manifest, zipfile.ZipFile(raw, "w") as apk:
        apk.writestr("AndroidManifest.xml", manifest.read("AndroidManifest.xml"))
        prefix = "lib/arm64-v8a/"
        native = {name[len(prefix):] for name in upstream.namelist() if name.startswith(prefix) and name.endswith(".so")}
        if native != NATIVE[kind]:
            raise ValueError(f"{kind}: unexpected ELF libraries {native}")
        for lib in sorted(native):
            data = kiri16_library.read_bytes() if kiri16_library is not None and lib == "libkrkr2yuri.so" else upstream.read(prefix + lib)
            if data[:6] != b"\x7fELF\x02\x01" or int.from_bytes(data[18:20], "little") != 183:
                raise ValueError("Not an ARM64 shared object: " + lib)
            # Android maps ELF segments independently of the ZIP entry alignment.
            phoff = struct.unpack_from("<Q", data, 32)[0]
            entsize, total = struct.unpack_from("<HH", data, 54)
            if entsize != 56 or total == 0 or phoff + total * entsize > len(data):
                raise ValueError("Invalid ARM64 program headers: " + lib)
            page = 4096 if kind == "kirikiri" and kiri16_library is None else 16384
            loaded = 0
            for i in range(total):
                typ, flags, offset, vaddr, physical, filesz, memsz, align = struct.unpack_from("<II6Q", data, phoff + i * entsize)
                if typ == 1:
                    loaded += 1
                    if align < page or align & (align - 1) or offset % align != vaddr % align or filesz > memsz or offset + filesz > len(data):
                        raise ValueError(f"{lib}: invalid PT_LOAD alignment or extent for {page} byte pages")
            if not loaded:
                raise ValueError("No loadable segments: " + lib)
            apk.writestr(prefix + lib, data, compress_type=zipfile.ZIP_STORED)
        next_dex = 1
        if kind == "kirikiri":
            # Keep Cocos' compiled resource IDs, original assets, JPEG fonts and all real JNI-facing
            # DEX classes. The only binary manifest in the new APK is this package's permission-limited one.
            dexes = sorted(n for n in upstream.namelist() if re.fullmatch(r"classes\d*\.dex", n))
            if dexes != ["classes.dex", "classes2.dex", "classes3.dex", "classes4.dex", "classes5.dex"]:
                raise ValueError("Unexpected KiriKiri class inventory")
            for n in upstream.namelist():
                if n in dexes or n == "resources.arsc" or n.startswith(("assets/", "res/")) and not n.endswith("/"):
                    info = upstream.getinfo(n)
                    apk.writestr(n, upstream.read(n), compress_type=info.compress_type)
            next_dex += len(dexes)
        apk.write(dex / "classes.dex", "classes.dex" if next_dex == 1 else f"classes{next_dex}.dex")
        for file in [ROOT / "NOTICE.md", source / "LICENSE", *extra_licenses]:
            apk.write(file, "assets/kayo-licenses/" + file.name, compress_type=zipfile.ZIP_DEFLATED)
    suffix = "-16k" if kiri16_library is not None else ""
    dest = output / f"Kayo-gal-{kind}-arm64{suffix}-v{version}.apk"
    run(tools / "zipalign", "-P", "16", "-f", "4", raw, dest)


def get_kiri_payload(work, source):
    archive = work / "kiri.tar.xz"
    fetch(KIRI_ASSET, archive, "beb3dd0f85cb1c7ff0e30faf7dfbd912948e266b84d05a7212051f9ee7768229")
    wanted = {name: work / name for name in ("runtime.apk", "LICENSES.md", "LICENSE.ffmpeg.txt")}
    with tarfile.open(archive, "r:xz") as bundle:
        for item in bundle:
            if item.name in wanted:
                if not item.isfile() or not 0 < item.size < 256 * 1024**2:
                    raise ValueError("Invalid Kiri runtime")
                with wanted[item.name].open("wb") as out:
                    shutil.copyfileobj(bundle.extractfile(item), out)
    return wanted["runtime.apk"], [wanted["LICENSES.md"], wanted["LICENSE.ffmpeg.txt"],
            source / "NOTICE", source / "LICENSE.kirikiri", source / "THIRD_PARTY.md"]


def ons_dependencies(sources):
    libs = sources / "ONS-dependency-sources"
    libs.mkdir()
    specs = {
        "SDL": "adf31f6ec0be0f9ba562889398f71172c7941023",
        "SDL_image": "d3c6d5963dbe438bcae0e2b6f3d7cfea23d02829",
        "SDL_mixer": "6103316427a8479e5027e41ab9948bebfc1c3c19",
        "SDL_ttf": "89d1692fd8fe91a679bb943d377bfbd709b52c23",
    }
    for name, revision in specs.items():
        target = libs / name
        checkout("libsdl-org/" + name, revision, target)
        run("git", "submodule", "update", "--init", "--recursive", "--depth", "1", cwd=target)
    for name, url, sha in [
        ("lua-5.4.4.tar.gz", "https://www.lua.org/ftp/lua-5.4.4.tar.gz", "164c7849653b80ae67bec4b7473b884bf5cc8d2dca05653475ec2ed27b9ebf61"),
        ("bzip2-1.0.8.tar.gz", "https://sourceware.org/pub/bzip2/bzip2-1.0.8.tar.gz", "ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269"),
    ]:
        fetch(url, libs / name, sha)

    for name, license_path in [("lua-5.4.4", "doc/readme.html"), ("bzip2-1.0.8", "LICENSE")]:
        with tarfile.open(libs / (name + ".tar.gz")) as src:
            (libs / (name + "-LICENSE.txt")).write_bytes(src.extractfile(name + "/" + license_path).read())
    licenses = sources / "ONS-dependency-licenses.zip"
    with zipfile.ZipFile(licenses, "w", zipfile.ZIP_DEFLATED) as notices:
        for file in sorted(libs.rglob("*")):
            if ".git" in file.relative_to(libs).parts or file.is_symlink() or not file.is_file():
                continue
            name = file.name.lower()
            if ("license" in name or name.startswith(("copying", "copyright", "notice"))
                    or name in {"ftl.txt", "readme.ijg", "readme.ansi"} or name == "readme" and "jpeg" in str(file).lower()):
                notices.write(file, file.relative_to(libs))
    return licenses


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path)
    parser.add_argument("--sources", action="store_true", help="also produce accompanying source for publication")
    args = parser.parse_args()
    out = args.output.absolute()
    out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        ons = work / "ons.apk"
        fetch(ONS_ASSET, ons, "cc88fa0efd3ff47b8e7b564b14ad210d724ca494ea6a914e5bc8330b925dad9c")
        sources = work / "sources"
        sources.mkdir()
        kiri_source, ons_source = sources / "Kirikiroid2Yuri-Enginehost", sources / "OnscripterYuri"
        checkout(KIRI_REPO, KIRI_REV, kiri_source)
        checkout(ONS_REPO, ONS_REV, ons_source)
        runtime, notices = get_kiri_payload(work, kiri_source)
        build("kirikiri", runtime, kiri_source, work, out, notices)
        ons_licenses = ons_dependencies(sources)
        build("ons", ons, ons_source, work, out, [ons_source / "src/onsyuri/COPYING", ons_licenses])
        if args.sources:
            # Ship the corresponding source, including the C/C++ ports used by the published
            # Kiri binary. Its versioned companion asset is separate to stay below release file limits.
            ports = out / "Kayo-Kiri-v1-thirdparty-source.tar.gz"
            fetch("https://github.com/YuriSizuku/Kirikiroid2Yuri/releases/download/deps/thirdparty_port.tar.gz", ports,
                  "ba188338d8ca4e9b73854523fe39febca276b5cad2b89227010853ca88119d8a")
            shutil.copytree(ROOT, sources / "Kayo")
            shutil.copy2(ROOT.parents[1] / ".github/workflows/gal-native.yml", sources / "Kayo/gal-native.yml")
            with tarfile.open(out / "Kayo-gal-native-v1-source.tar.gz", "w:gz", compresslevel=3) as archive:
                archive.add(sources, "sources", filter=lambda entry: None if ".git" in Path(entry.name).parts else entry)


if __name__ == "__main__":
    main()
