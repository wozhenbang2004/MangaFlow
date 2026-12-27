"""Attach Windows installers to the exact Android release for this source commit."""
from __future__ import annotations

import hashlib
import json
import os
import re
from pathlib import Path
import shutil
import sys
import time
import zlib
from http.client import HTTPException
from urllib.error import HTTPError
from urllib.parse import quote
from urllib.request import Request, urlopen
from release_backoff import github_json, github_response


PUBLISH_REPOSITORY = "wozhenbang2004/MangaFlow"
REPOSITORY = os.environ.get("GITHUB_REPOSITORY", PUBLISH_REPOSITORY)
API = f"https://api.github.com/repos/{REPOSITORY}"
DOWNLOAD = f"https://github.com/{REPOSITORY}/releases/download/"


class ReleaseHttpError(RuntimeError):
    def __init__(self, code: int):
        super().__init__(f"GitHub release operation failed (HTTP {code})")
        self.code = code


def request_json(url: str, *, data: bytes | None = None, content_type: str = "application/json",
                 missing: bool = False, deadline: float | None = None):
    token = os.environ["GH_TOKEN"]
    request = Request(url, data=data, headers={
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "Content-Type": content_type,
        "User-Agent": "MangaFlow-release",
    })
    # Reading can be retried safely. Uploads must be reconciled by asset name
    # before retrying because GitHub may have accepted their bytes already.
    attempts = 4 if data is None else 1
    for attempt in range(attempts):
        timeout = 45 if data is None else 180
        if deadline is not None:
            timeout = min(timeout, deadline - time.monotonic())
            if timeout <= 0:
                raise TimeoutError("Android release handoff timed out. Windows installers remain in workflow artifacts.")
        try:
            with github_response(request, timeout, deadline) as response:
                return github_json(response)
        except HTTPError as error:
            if missing and error.code == 404:
                return None
            if data is not None or error.code not in {408, 429, 500, 502, 503, 504} or attempt == attempts - 1:
                raise ReleaseHttpError(error.code) from None
        except (OSError, HTTPException):
            if attempt == attempts - 1:
                raise
        delay = 2 ** attempt
        time.sleep(delay if deadline is None else min(delay, max(0, deadline - time.monotonic())))


def plan() -> None:
    sha = os.environ["GITHUB_SHA"]
    if not re.fullmatch(r"[a-f0-9]{40}", sha):
        raise RuntimeError("Invalid native source revision")
    version = None
    # A manual Android run for the same SHA can start while Windows is packaging.
    # The attachment job must keep the version already embedded in its installers.
    staged_numbers = set()
    for path in Path("dist/native").glob("MangaFlow-*-windows-x64.*"):
        match = re.fullmatch(r"MangaFlow-0\.1\.(\d+)-windows-x64\.(?:exe|msi)", path.name)
        if match:
            staged_numbers.add(int(match.group(1)))
    if len(staged_numbers) > 1:
        raise RuntimeError("Windows artifacts belong to different release numbers")
    push = os.environ["GITHUB_EVENT_NAME"] == "push"
    url = f"{API}/actions/workflows/android-release.yml/runs?head_sha={sha}&branch=main&per_page=100"
    for attempt in range(20):
        runs = request_json(url + ("&event=push" if push else ""))
        matching = [run for run in runs["workflow_runs"]
                    if run["head_sha"] == sha and run["head_branch"] == "main"
                    and (run["event"] == "push" or not push and run["event"] == "workflow_dispatch")
                    and (not staged_numbers or run["run_number"] in staged_numbers)]
        if matching:
            run = max(matching, key=lambda item: item["id"])
            number = int(run["run_number"])
            version = f"0.1.{number}"
            break
        if attempt != 19:
            time.sleep(3)
    if version is None:
        raise RuntimeError("No matching main Android release run exists for this exact source commit")
    with Path(os.environ["GITHUB_ENV"]).open("a", encoding="utf-8") as output:
        output.write(f"MANGA_VERSION={version}\nMANGA_TAG=v{version}\nMANGA_BUILD_NUMBER={number}\n")
        output.write(f"MANGA_ANDROID_RUN_ID={int(run['id'])}\n")
    print(f"Native application version: {version}; source: {sha}")



def file_sha(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def runtime_fingerprint(entries: list[dict]) -> str:
    # Use the same relative paths and digests on both runners without reading the JRE twice.
    digest = hashlib.sha256()
    for entry in sorted(entries, key=lambda item: item["path"]):
        if entry["path"].startswith("runtime/"):
            relative = entry["path"].removeprefix("runtime/")
            digest.update((relative + "\0" + entry["sha256"] + "\n").encode("utf-8"))
    return digest.hexdigest()


def file_build(entry: dict) -> int:
    digest = entry.get("sha256", "")
    if not re.fullmatch(r"[a-f0-9]{64}", digest):
        return 0
    match = re.fullmatch(re.escape(DOWNLOAD) + r"v0\.1\.([1-9]\d*)/MangaFlow-file-" + digest + r"\.bin",
                         entry.get("url", ""))
    return int(match.group(1)) if match else 0


def previous_file_assets() -> dict[str, dict]:
    """Reuse immutable content-addressed assets from the newest published file inventory.

    Protocol 2 covers app, runtime and launcher; protocol 1 remains for older
    installed clients. Never reuse unverified or non-content-addressed URLs.
    """
    number = int(os.environ["MANGA_BUILD_NUMBER"])
    releases = request_json(f"{API}/releases?per_page=20")
    for release in releases:
        if release.get("draft") or release.get("prerelease") or release["tag_name"] == os.environ["MANGA_TAG"]:
            continue
        candidates = sorted(
            (item for item in release["assets"] if item["name"].endswith(
                ("-windows-x64.update-v2.json", "-windows-x64.update.json"))),
            key=lambda item: not item["name"].endswith("-windows-x64.update-v2.json"),
        )
        for asset in candidates:
            if not (asset.get("digest") or "").startswith("sha256:") or not 0 < asset["size"] <= 2 * 1024 * 1024:
                continue
            try:
                request = Request(asset["browser_download_url"], headers={"User-Agent": "MangaFlow-release"})
                with urlopen(request, timeout=45) as response:
                    data = response.read(2 * 1024 * 1024 + 1)
                if len(data) != asset["size"] or "sha256:" + hashlib.sha256(data).hexdigest() != asset["digest"]:
                    continue
                manifest = json.loads(data)
                if manifest.get("protocol") not in (1, 2):
                    continue
                previous = {
                    entry["sha256"]: entry for entry in manifest["files"]
                    if 0 < file_build(entry) < number and isinstance(entry.get("size"), int)
                }
                if previous:
                    return previous
            except (OSError, ValueError, KeyError, TypeError):
                continue
    return {}


def stage_incremental(image: Path, destination: Path, version: str) -> None:
    """Stage a legacy app-only manifest and a complete target-state manifest.

    A version 18 client can download files from version 30 directly when its
    runtime is unchanged. Newer clients can also replace changed runtime and
    launcher files without downloading intermediate release packages.
    """
    app = image / "app"
    runtime = image / "runtime"
    launcher = image / "MangaFlow.exe"
    if not (app / "MangaFlow.cfg").is_file() or not runtime.is_dir() or not launcher.is_file():
        raise RuntimeError(f"The jpackage application image is incomplete at {image}; "
                           "run :desktopApp:createReleaseDistributable before staging incremental files")
    candidates = [launcher]
    for directory in (app, runtime):
        for path in directory.rglob("*"):
            if path.is_symlink():
                raise RuntimeError(f"Incremental package contains a symbolic link: {path}")
            if path.is_file():
                candidates.append(path)
    if not 3 <= len(candidates) <= 4000:
        raise RuntimeError("Packaged file inventory exceeds the updater's supported bounds")

    prior = previous_file_assets()
    entries = []
    new_assets = set()
    for path in sorted(candidates, key=lambda item: item.relative_to(image).as_posix()):
        relative = path.relative_to(image).as_posix()
        digest = file_sha(path)
        checksum = 1
        with path.open("rb") as stream:
            for block in iter(lambda: stream.read(1024 * 1024), b""):
                checksum = zlib.adler32(block, checksum)
        previous = prior.get(digest)
        if previous and previous.get("size") == path.stat().st_size:
            url = previous["url"]
        else:
            name = f"MangaFlow-file-{digest}.bin"
            url = f"{DOWNLOAD}{os.environ['MANGA_TAG']}/{name}"
            if name not in new_assets:
                shutil.copy2(path, destination / name)
                new_assets.add(name)
        entries.append({"path": relative, "size": path.stat().st_size, "sha256": digest,
                        "checksum": format(checksum & 0xffffffff, "x"), "url": url})

    fingerprint = runtime_fingerprint(entries)
    common = {"version": version, "sourceCommit": os.environ["GITHUB_SHA"]}
    legacy = {**common, "protocol": 1, "runtimeFingerprint": fingerprint,
              "files": [entry for entry in entries if entry["path"].startswith("app/")]}
    complete = {**common, "protocol": 2, "runtimeFingerprint": fingerprint, "files": entries}
    for name, manifest in (
        (f"MangaFlow-{version}-windows-x64.update.json", legacy),
        (f"MangaFlow-{version}-windows-x64.update-v2.json", complete),
    ):
        (destination / name).write_text(
            json.dumps(manifest, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"Staged legacy app inventory ({len(legacy['files'])} files) and "
          f"cross-version v2 inventory ({len(entries)} files), "
          f"{len(new_assets)} newly published content-addressed assets")


def stage() -> None:
    version = os.environ["MANGA_VERSION"]
    root = Path("desktopApp/build/compose/binaries/main-release")
    destination = Path("dist/native")
    destination.mkdir(parents=True, exist_ok=True)
    files = sorted([*(root / "exe").glob("*.exe"), *(root / "msi").glob("*.msi")])
    if not files or len({path.suffix.lower() for path in files}) != len(files):
        raise RuntimeError("Expected one unambiguous installer per Windows package type")
    for path in files:
        name = f"MangaFlow-{version}-windows-x64{path.suffix.lower()}"
        shutil.copy2(path, destination / name)
        print(f"Staged {name} ({path.stat().st_size} bytes)")
    stage_incremental(root / "app" / "MangaFlow", destination, version)


def release_summary(tag: str, sha: str, detail: str) -> None:
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if not summary:
        return
    url = f"https://github.com/{PUBLISH_REPOSITORY}"
    android = int(os.environ["MANGA_ANDROID_RUN_ID"])
    native = int(os.environ["GITHUB_RUN_ID"])
    with open(summary, "a", encoding="utf-8") as file:
        file.write(f"## Kayo {tag} · Windows · `{sha[:12]}`\n\n{detail}\n\n"
                   f"[Android 发布记录]({url}/actions/runs/{android}) · "
                   f"[本次 Windows 构建产物]({url}/actions/runs/{native}#artifacts)\n")


def wait_for_release(tag: str, sha: str, number: int) -> int | None:
    """Follow the admitted Android run even after another ordinary push to main."""
    # One admitted build may still own the release slot. Each Android job can take 60 min.
    deadline = time.monotonic() + 125 * 60
    run_id = int(os.environ["MANGA_ANDROID_RUN_ID"])
    completed_reads = 0
    while time.monotonic() < deadline:
        release = request_json(f"{API}/releases/tags/{tag}", missing=True, deadline=deadline)
        if release is not None and not release["draft"]:
            return release["id"]
        run = request_json(f"{API}/actions/runs/{run_id}", deadline=deadline)
        if run["id"] != run_id or run["head_sha"] != sha or run["run_number"] != number or run["head_branch"] != "main":
            raise RuntimeError("Android handoff no longer matches the staged Windows build")
        # Allow the tag endpoint to catch up after completion. Superseded Android
        # runs may finish successfully without publishing anything.
        completed_reads = completed_reads + 1 if run["status"] == "completed" else 0
        if completed_reads >= 4:
            print(f"::warning::Android run {run_id} ended ({run['conclusion']}) without publishing {tag}. "
                  "Windows installers remain in workflow artifacts.")
            release_summary(tag, sha, f"**未发布到 Release**。同一提交的 Android 流程已结束"
                            f"（`{run['conclusion']}`），没有公开对应版本。Windows 安装包保留在本次构建产物中。")
            return None
        time.sleep(min(5 if completed_reads else 30, max(0, deadline - time.monotonic())))
    raise TimeoutError("Android release handoff timed out. Windows installers remain in workflow artifacts.")


def all_release_assets(release_id: int) -> dict[str, dict]:
    """The release's embedded assets may be truncated; paginate for safe reruns."""
    assets: dict[str, dict] = {}
    for page in range(1, 46):  # up to 4000 staged files plus the Android assets
        batch = request_json(f"{API}/releases/{release_id}/assets?per_page=100&page={page}")
        for asset in batch:
            if asset["name"] in assets:
                raise RuntimeError("Ambiguous release attachment list")
            assets[asset["name"]] = asset
        if len(batch) < 100:
            return assets
    raise RuntimeError("Release asset list exceeds the supported pagination limit")


def verify_native_asset(asset: dict, path: Path, digest: str) -> None:
    if (asset.get("state") != "uploaded" or asset.get("name") != path.name
            or asset["size"] != path.stat().st_size or asset.get("digest") != digest):
        raise RuntimeError(f"An immutable native asset exists without a matching size and SHA-256: {path.name}")


def upload_native_asset(release_id: int, path: Path, digest: str) -> dict:
    content = path.read_bytes()
    if "sha256:" + hashlib.sha256(content).hexdigest() != digest:
        raise RuntimeError(f"Staged asset changed before upload: {path.name}")
    url = (f"https://uploads.github.com/repos/{REPOSITORY}/releases/{release_id}/assets"
           f"?name={quote(path.name)}")
    if path.suffix in {".msi", ".exe"}:
        label = f"Kayo {os.environ['MANGA_VERSION']} · Windows x64 ({path.suffix[1:].upper()})"
        url += "&label=" + quote(label, safe="")
    content_type = "application/json" if path.suffix == ".json" else "application/octet-stream"
    for attempt in range(5):
        try:
            uploaded = request_json(url, data=content, content_type=content_type)
        except (ReleaseHttpError, OSError, HTTPException) as failure:
            # A dropped connection may happen *after* GitHub stores an asset.
            # Never blindly resend bytes and fail on a duplicate filename.
            if isinstance(failure, ReleaseHttpError) and failure.code not in {
                408, 409, 422, 429, 500, 502, 503, 504
            }:
                raise
            existing = all_release_assets(release_id).get(path.name)
            if existing is not None:
                verify_native_asset(existing, path, digest)
                print(f"Recovered confirmed native asset after interrupted upload: {path.name}")
                return existing
            if isinstance(failure, ReleaseHttpError) and failure.code in {409, 422}:
                raise
            if attempt == 4:
                raise RuntimeError(f"Unable to publish {path.name} after five attempts") from failure
            time.sleep(3 * (2 ** attempt))
            continue
        if uploaded.get("digest") is None:
            uploaded = request_json(f"{API}/releases/assets/{uploaded['id']}")
        verify_native_asset(uploaded, path, digest)
        return uploaded
    raise AssertionError("Upload retry loop exhausted")


def staged_files(version: str, sha: str, number: int) -> dict[Path, str]:
    """Validate the complete flat artifact before writing any public attachment."""
    root = Path("dist/native")
    stem = f"MangaFlow-{version}-windows-x64"
    files = {path.name: path for path in root.iterdir()}
    installers = files.keys() & {stem + ".exe", stem + ".msi"}
    legacy, complete = stem + ".update.json", stem + ".update-v2.json"
    if (not installers or not {legacy, complete} <= files.keys()
            or any(path.is_symlink() or not path.is_file() for path in files.values())
            or any(files[name].stat().st_size == 0 for name in installers)):
        raise RuntimeError("Windows installer or update catalogs are missing or invalid")
    manifest = json.loads(files[complete].read_text(encoding="utf-8"))
    entries = manifest["files"]
    if (manifest["version"] != version or manifest["sourceCommit"] != sha
            or manifest["protocol"] != 2 or not 3 <= len(entries) <= 4000
            or manifest["runtimeFingerprint"] != runtime_fingerprint(entries)):
        raise RuntimeError("Windows inventory does not belong to this run")
    app = [item for item in entries if item["path"].startswith("app/")]
    if json.loads(files[legacy].read_text(encoding="utf-8")) != {**manifest, "protocol": 1, "files": app}:
        raise RuntimeError("Legacy Windows inventory does not match the complete inventory")
    expected = installers | {legacy, complete}
    paths = set()
    for entry in entries:
        path = entry["path"]
        owner = file_build(entry)
        if (not 0 < owner <= number or path.casefold() in paths or "\\" in path or ":" in path
                or type(entry["size"]) is not int or entry["size"] < 0
                or not re.fullmatch(r"[a-f0-9]{1,8}", entry["checksum"])
                or any(part in {"", ".", ".."} for part in path.split("/"))
                or not (path == "MangaFlow.exe" or path.startswith(("app/", "runtime/")))):
            raise RuntimeError("Invalid Windows incremental file reference")
        paths.add(path.casefold())
        if owner == number:
            name = f"MangaFlow-file-{entry['sha256']}.bin"
            if name not in files or files[name].stat().st_size != entry["size"]:
                raise RuntimeError(f"Missing or truncated Windows file asset: {name}")
            expected.add(name)
    if (expected != files.keys() or not {"mangaflow.exe", "app/mangaflow.cfg"} <= paths
            or not any(path.startswith("runtime/") for path in paths)):
        raise RuntimeError("Incomplete Windows inventory or unexpected staged attachments")
    digests = {}
    for path in files.values():
        digest = file_sha(path)
        if path.suffix == ".bin" and path.name != f"MangaFlow-file-{digest}.bin":
            raise RuntimeError("Incremental file asset name does not match its SHA-256")
        digests[path] = "sha256:" + digest
    return digests


def android_assets(release_id: int, tag: str, sha: str) -> dict[str, dict]:
    release = request_json(f"{API}/releases/tags/{tag}")
    if (release["id"] != release_id or release["tag_name"] != tag or release["target_commitish"] != sha
            or release["draft"] or release["prerelease"]):
        raise RuntimeError("The matching Android release changed or is not public")
    reference = request_json(f"{API}/git/ref/tags/{tag}")["object"]
    for _ in range(4):
        if reference["type"] != "tag":
            break
        reference = request_json(f"{API}/git/tags/{reference['sha']}")["object"]
    if reference["type"] != "commit" or reference["sha"] != sha:
        raise RuntimeError("Release tag does not match the native application's exact source commit")
    assets = all_release_assets(release_id)
    for name in (f"MangaFlow-{tag[1:]}.apk", "latest.json"):
        asset = assets.get(name, {})
        if (asset.get("state") != "uploaded" or asset["size"] <= 0
                or not re.fullmatch(r"sha256:[a-f0-9]{64}", asset.get("digest") or "")):
            raise RuntimeError(f"Android release lacks a confirmed attachment: {name}")
    return assets


def publish() -> None:
    number = int(os.environ["MANGA_BUILD_NUMBER"])
    version, tag, sha = os.environ["MANGA_VERSION"], os.environ["MANGA_TAG"], os.environ["GITHUB_SHA"]
    if (os.environ["GITHUB_REPOSITORY"] != PUBLISH_REPOSITORY or os.environ["GITHUB_REF"] != "refs/heads/main"
            or version != f"0.1.{number}" or tag != f"v{version}" or not re.fullmatch(r"[a-f0-9]{40}", sha)):
        raise RuntimeError("Native release plan does not match this main workflow")
    files = staged_files(version, sha, number)
    release_id = wait_for_release(tag, sha, number)
    if release_id is None:
        return

    # Verify all prior attachments before the first write, then read back installers
    # and file blobs before exposing the inventories. Never replace existing bytes.
    expected = {path.name for path in files}
    required = set()
    for phase in ("payload", "catalog", "confirm"):
        existing = android_assets(release_id, tag, sha)
        native = {name for name in existing if name.startswith("MangaFlow-file-") or "-windows-x64." in name}
        if not required <= native <= expected:
            raise RuntimeError("Unexpected or missing Windows attachments on this release")
        for path, digest in files.items():
            if path.name in existing:
                verify_native_asset(existing[path.name], path, digest)
        if phase == "confirm":
            break
        for path in sorted(files):
            if (path.suffix == ".json") != (phase == "catalog"):
                continue
            required.add(path.name)
            if path.name not in existing:
                uploaded = upload_native_asset(release_id, path, files[path])
                print(f"Published {uploaded['browser_download_url']}")
    print(f"Confirmed {len(files)} Windows release assets for {tag} at {sha}")
    release_summary(tag, sha, f"**已发布并核验 {len(files)} 个 Windows 文件** · "
                    f"[打开对应版本](https://github.com/{PUBLISH_REPOSITORY}/releases/tag/{tag})")



if __name__ == "__main__":
    actions = {"plan": plan, "stage": stage, "publish": publish}
    if len(sys.argv) != 2 or sys.argv[1] not in actions:
        raise SystemExit("Usage: native_release.py plan|stage|publish")
    actions[sys.argv[1]]()
