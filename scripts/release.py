#!/usr/bin/env python3
"""Build release metadata and publish an immutable signed APK from GitHub Actions."""

import argparse
import base64
from datetime import datetime, timezone
import hashlib
from http.client import HTTPException
import json
import os
from pathlib import Path
import re
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
from apk_delta import BASE_COUNT, build_deltas
from package_runtimes import require_small_apk, runtime_assets
from release_backoff import github_json, github_response

REPOSITORY = "wozhenbang2004/MangaFlow"
API = f"https://api.github.com/repos/{REPOSITORY}"
ROOT = Path(__file__).resolve().parents[1]
DIST = ROOT / "dist"
PLAN = ROOT / "release-plan.json"
TRANSIENT = {408, 429, 500, 502, 503, 504}


def request(url, method="GET", data=None, binary=False, content_type=None):
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme != "https" or parsed.hostname not in {"api.github.com", "uploads.github.com"}:
        raise RuntimeError("Release requests must stay on GitHub's API hosts")
    headers = {
        "Authorization": "Bearer " + os.environ["GH_TOKEN"],
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "MangaFlow-Release",
    }
    if data is not None and not binary:
        data = json.dumps(data).encode()
        content_type = "application/json"
    if content_type:
        headers["Content-Type"] = content_type
    req = urllib.request.Request(url, method=method, headers=headers, data=data)
    # Only reads are safe to repeat without reconciling remote state.
    attempts = 4 if method == "GET" else 1
    for attempt in range(attempts):
        try:
            with github_response(req, 45 if method == "GET" else 180) as response:
                return github_json(response)
        except urllib.error.HTTPError as error:
            if error.code not in TRANSIENT or attempt + 1 == attempts:
                raise
        except (OSError, HTTPException):
            if attempt + 1 == attempts:
                raise
        time.sleep(2 ** attempt)


def optional(url):
    try:
        return request(url)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def environment(values):
    target = os.environ.get("GITHUB_ENV")
    if target:
        with open(target, "a", encoding="utf-8") as file:
            for key, value in values.items():
                if "\n" in str(value):
                    raise RuntimeError("Invalid environment value")
                file.write(f"{key}={value}\n")


class ReleaseSuperseded(RuntimeError):
    """A skipped revision must never replace a newer public release."""


def forward_changes(source, head, limit=1):
    if source == head:
        return []
    comparison = request(f"{API}/compare/{source}...{head}?per_page={limit}")
    if (comparison["status"] != "ahead" or comparison["behind_by"] != 0
            or comparison["merge_base_commit"]["sha"] != source):
        return None
    return comparison["commits"]


def require_main_revision(sha, *, publishing=False):
    # Admission still requires the actual tip. After admission, the serialized
    # release job owns this revision even if another ordinary push gets queued.
    if (os.environ["GITHUB_REPOSITORY"] != REPOSITORY or os.environ["GITHUB_REF"] != "refs/heads/main"
            or sha != os.environ["GITHUB_SHA"] or not re.fullmatch(r"[a-f0-9]{40}", sha)):
        raise RuntimeError("Release source does not match this main workflow")
    if os.environ["GITHUB_EVENT_NAME"] == "push":
        event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
        if event["forced"] or event["deleted"] or event["after"] != sha:
            raise RuntimeError("A rewritten or deleted branch cannot publish an automatic update")
    head = request(API + "/git/ref/heads/main")["object"]["sha"]
    if head == sha:
        return
    if publishing and os.environ.get("GITHUB_EVENT_NAME") == "push":
        # Pin both endpoints. A branch reset or an unrelated history must stop
        # publication, even when the release number is still unused.
        if forward_changes(sha, head) is not None:
            return
    raise ReleaseSuperseded(f"Skipping {sha} with main at {head}. No release was published.")


def require_version_advance(number, *, check_lineage=False):
    latest = optional(API + "/releases/latest")
    if latest is None:
        return
    match = re.fullmatch(r"v0\.1\.(\d+)", latest["tag_name"])
    if not match or int(match.group(1)) >= number:
        raise RuntimeError("Release numbering would not advance; preserve the workflow's run counter.")
    if check_lineage:
        previous = ref_commit(latest["tag_name"])
        changes = forward_changes(previous, os.environ["GITHUB_SHA"], 12) if previous else None
        if changes is None:
            raise RuntimeError("The candidate does not include the previous public release")
        return changes


def release_notes(sha, subject, changes):
    # A queued main push can be superseded before it gets its own APK. Include those
    # changes in the next signed update, without adding a second comparison request.
    lead = subject.strip() or "阅读体验与稳定性改进"
    lines = [lead]
    for item in reversed(changes or []):
        if item["sha"] == sha or len(item["parents"]) > 1:
            continue
        title = item["commit"]["message"].partition("\n")[0].strip()
        if title and title not in lines:
            lines.append(title)
    if len(lines) == 1:
        return lead[:2000]
    return "\n".join("• " + title[:150] for title in lines)[:2000]


def ref_commit(tag):
    ref = optional(API + "/git/ref/tags/" + urllib.parse.quote(tag, safe=""))
    if ref is None:
        return None
    item = ref["object"]
    for _ in range(4):
        if item["type"] == "commit":
            return item["sha"]
        if item["type"] != "tag":
            raise RuntimeError("Unexpected release tag object")
        item = request(API + "/git/tags/" + item["sha"])["object"]
    raise RuntimeError("Nested release tag depth exceeded")


def require_tag_commit(tag, sha, missing_error=None):
    # A successful ref creation must still be confirmed by a read. Retry only absence.
    for delay in (0, 1, 2, 4, 8):
        if delay:
            time.sleep(delay)
        tagged = ref_commit(tag)
        if tagged == sha:
            return
        if tagged is not None:
            raise RuntimeError(f"Release tag {tag} points to {tagged}; expected {sha}")
    if missing_error is not None:
        raise missing_error
    raise RuntimeError(f"Release tag {tag} is still unavailable after confirmation retries; expected {sha}")


def reserve_tag(tag, sha):
    tagged = ref_commit(tag)
    if tagged is None:
        creation_error = None
        try:
            created = request(API + "/git/refs", "POST", {"ref": "refs/tags/" + tag, "sha": sha})
        except (OSError, HTTPException) as error:
            if isinstance(error, urllib.error.HTTPError) and error.code not in TRANSIENT | {409, 422}:
                raise
            # Check the exact ref even if creation succeeded but its reply was lost.
            creation_error = error
        else:
            item = created.get("object") or {}
            if created.get("ref") != "refs/tags/" + tag or item.get("type") != "commit" or item.get("sha") != sha:
                raise RuntimeError("GitHub did not confirm creation of the requested release tag")
        require_tag_commit(tag, sha, missing_error=creation_error)
    elif tagged != sha:
        raise RuntimeError(f"Release tag {tag} points to {tagged}; expected {sha}")


def plan():
    if os.environ["GITHUB_REPOSITORY"] != REPOSITORY or os.environ["GITHUB_REF"] != "refs/heads/main":
        raise RuntimeError("Only this repository's main branch can publish")
    number = int(os.environ["GITHUB_RUN_NUMBER"])
    code = 10000 + number
    if not 10000 < code <= 2_100_000_000:
        raise RuntimeError("Version code exceeds Android's supported range")
    name = f"0.1.{number}"
    tag = "v" + name
    sha = os.environ["GITHUB_SHA"]
    if not re.fullmatch(r"[a-f0-9]{40}", sha):
        raise RuntimeError("Invalid source revision")
    existing = optional(API + "/releases/tags/" + tag)
    tagged = ref_commit(tag)
    if tagged is not None and tagged != sha:
        raise RuntimeError("This release tag is already reserved for a different revision")
    if existing and not existing["draft"]:
        if tagged != sha:
            raise RuntimeError("Published release does not point to the selected revision")
        environment({"RELEASE_ALREADY_PUBLISHED": "true", "RELEASE_TAG": tag})
        print(f"{tag} was already published from this commit; keeping its assets unchanged.")
        return
    if existing and existing["target_commitish"] != sha:
        raise RuntimeError("Existing draft belongs to a different source revision")
    require_main_revision(sha)
    changes = require_version_advance(number, check_lineage=True)
    message = subprocess.check_output(["git", "show", "-s", "--format=%s", sha], cwd=ROOT, text=True).strip()
    timestamp = int(subprocess.check_output(["git", "show", "-s", "--format=%ct", sha], cwd=ROOT, text=True).strip())
    notes = release_notes(sha, message, changes)
    value = {
        "tag": tag, "versionCode": code, "versionName": name,
        "sourceCommit": sha, "notes": notes,
        "publishedAt": datetime.fromtimestamp(timestamp, timezone.utc).isoformat(),
    }
    PLAN.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    environment({
        "RELEASE_ALREADY_PUBLISHED": "false", "RELEASE_TAG": tag,
        "RELEASE_VERSION_CODE": code, "RELEASE_VERSION_NAME": name,
    })
    print(f"Preparing {tag} ({code}) from {sha[:12]}")


def signed_envelope(payload, private_key):
    encoded = json.dumps(payload, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()
    signature = subprocess.run(
        ["openssl", "dgst", "-sha256", "-sign", str(private_key)],
        input=encoded, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True,
    ).stdout
    return {
        "algorithm": "SHA256withRSA",
        "payload": base64.b64encode(encoded).decode(),
        "signature": base64.b64encode(signature).decode(),
    }


def runtime_payload(value, packages):
    return {
        "schema": 1, "packageName": "dev.mangaflow", "versionCode": value["versionCode"],
        "versionName": value["versionName"], "sourceCommit": value["sourceCommit"],
        "runtimes": [{**item, "archive": {
            **item["archive"],
            "url": f"https://github.com/{REPOSITORY}/releases/download/{value['tag']}/{item['archive']['name']}",
        }} for item in packages],
    }


def manifest(apk, private_key, runtime_dir):
    value = json.loads(PLAN.read_text(encoding="utf-8"))
    DIST.mkdir(exist_ok=True)
    target = DIST / f"MangaFlow-{value['versionName']}.apk"
    if apk.resolve() != target.resolve():
        target.write_bytes(apk.read_bytes())
    require_small_apk(target, ROOT / "app/build/outputs/inference-aars")
    packages, runtime_paths = runtime_assets(runtime_dir)
    catalog = DIST / "runtime-catalog.json"
    catalog.write_text(json.dumps(signed_envelope(runtime_payload(value, packages), private_key),
                                  separators=(",", ":")) + "\n", encoding="utf-8")
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    payload = {
        "schema": 1, "packageName": "dev.mangaflow", "versionCode": value["versionCode"],
        "versionName": value["versionName"], "minSdk": 26, "notes": value["notes"],
        "sourceCommit": value["sourceCommit"], "publishedAt": value["publishedAt"],
        "apk": {
            "url": f"https://github.com/{REPOSITORY}/releases/download/{value['tag']}/{target.name}",
            "bytes": target.stat().st_size, "sha256": digest,
        },
    }
    try:
        prior_releases = request(f"{API}/releases?per_page={BASE_COUNT + 4}")
    except (OSError, HTTPException) as failure:
        print(f"::warning::Could not list Android delta bases: {failure}")
        prior_releases = []
    deltas = build_deltas(prior_releases, target, DIST, REPOSITORY, value["tag"])
    if deltas:
        payload["apkDeltas"] = deltas
    # The same private key signs the APK and these exact payload bytes.
    envelope = signed_envelope(payload, private_key)
    (DIST / "latest.json").write_text(json.dumps(envelope, separators=(",", ":")) + "\n", encoding="utf-8")
    sums = []
    for item in (target, DIST / "latest.json", catalog, *runtime_paths,
                 *(DIST / entry["url"].rsplit("/", 1)[1] for entry in deltas)):
        sums.append(hashlib.sha256(item.read_bytes()).hexdigest() + "  " + item.name)
    (DIST / "SHA256SUMS").write_text("\n".join(sums) + "\n", encoding="utf-8")
    print(f"Prepared {target.name}, signed update/runtime catalogs, {len(runtime_paths)} optional components and SHA256SUMS")


def release_assets(release_id):
    inventory = {}
    for page in range(1, 16):
        batch = request(f"{API}/releases/{release_id}/assets?per_page=100&page={page}")
        for asset in batch:
            if asset["name"] in inventory:
                raise RuntimeError("Duplicate release asset name")
            inventory[asset["name"]] = asset
        if len(batch) < 100:
            return inventory
    raise RuntimeError("Too many assets to reconcile a draft release")


def upload_asset(url, release_id, name, data):
    # The server may have stored a complete asset before the connection dropped.
    # Reconcile by name before any retry. The caller verifies size, digest and state.
    for attempt in range(4):
        try:
            return request(url, "POST", data, binary=True, content_type="application/octet-stream")
        except (OSError, HTTPException) as failure:
            status = failure.code if isinstance(failure, urllib.error.HTTPError) else None
            if status is not None and status not in TRANSIENT and status not in (409, 422):
                raise
            existing = release_assets(release_id).get(name)
            if existing is not None:
                return existing
            if status in (409, 422) or attempt == 3:
                raise
            time.sleep(2 ** attempt)


def open_draft(value, body):
    tag = value["tag"]
    sha = value["sourceCommit"]
    # A draft with no tag ref can be absent from the by-tag endpoint, including
    # on a rerun after an interrupted POST. Discover it with the writer token.
    def find_current():
        matches = [item for item in request(API + "/releases?per_page=10") if item["tag_name"] == tag]
        if len(matches) > 1:
            raise RuntimeError("Multiple release drafts use the planned tag")
        return matches[0] if matches else None

    draft = find_current()
    if draft is None:
        try:
            draft = request(API + "/releases", "POST", {
                "tag_name": tag, "target_commitish": sha,
                "name": "Kayo " + value["versionName"], "body": body,
                "draft": True, "prerelease": False,
            })
        except (OSError, HTTPException) as error:
            if isinstance(error, urllib.error.HTTPError) and error.code not in TRANSIENT | {409, 422}:
                raise
            # Never create another draft after an ambiguous response.
            for delay in (1, 3, 8):
                time.sleep(delay)
                draft = find_current()
                if draft is not None:
                    break
            if draft is None:
                raise
    if (not draft["draft"] or draft["prerelease"] or draft["tag_name"] != tag
            or draft["target_commitish"] != sha):
        raise RuntimeError("The release draft does not belong to this main revision")
    return draft


def publish_draft(release_id, tag, sha, inventory):
    url = f"{API}/releases/{release_id}"

    def is_public(item):
        if not isinstance(item, dict) or not {"id", "tag_name", "target_commitish", "prerelease"} <= item.keys():
            return False
        if (item["id"] != release_id or item["tag_name"] != tag
                or item["target_commitish"] != sha or item["prerelease"] is not False):
            raise RuntimeError("Release ownership changed during publication")
        return item.get("draft") is False and bool(item.get("published_at") and item.get("html_url"))

    try:
        result = request(url, "PATCH", {"draft": False, "make_latest": "true"})
    except (OSError, HTTPException) as error:
        if isinstance(error, urllib.error.HTTPError) and error.code not in TRANSIENT - {429}:
            raise
    else:
        if is_public(result):
            return result

    # GitHub may have committed the PATCH before its response was lost.
    # Only read the original release. Never replay the write or promote another tag.
    for delay in (1, 3, 8):
        time.sleep(delay)
        current = optional(url)
        if not is_public(current):
            continue
        assets = release_assets(release_id)
        for name, expected in inventory.items():
            asset = assets.get(name, {})
            if any(asset.get(field) != expected[field] for field in ("id", "state", "size", "digest")):
                raise RuntimeError("Missing or changed published asset: " + name)
        # Windows can start attaching files as soon as the release becomes visible.
        for name in assets.keys() - inventory.keys():
            if not re.fullmatch(r"MangaFlow-file-[a-f0-9]{64}\.bin", name) and not re.fullmatch(
                    rf"MangaFlow-{re.escape(tag[1:])}-windows-x64\.(?:exe|msi|update(?:-v2)?\.json)", name):
                raise RuntimeError("Unexpected published asset: " + name)
        return current
    raise RuntimeError("GitHub did not confirm publication of " + tag)


def publish():
    value = json.loads(PLAN.read_text(encoding="utf-8"))
    number = int(os.environ["GITHUB_RUN_NUMBER"])
    tag = value["tag"]
    if (tag != f"v0.1.{number}" or value["versionName"] != tag[1:]
            or value["versionCode"] != 10000 + number):
        raise RuntimeError("Release plan does not belong to this run")
    require_main_revision(value["sourceCommit"], publishing=True)
    release = optional(API + "/releases/tags/" + tag)
    tagged = ref_commit(tag)
    if tagged is not None and tagged != value["sourceCommit"]:
        raise RuntimeError("Release tag belongs to a different source revision")
    if release and not release["draft"]:
        if tagged != value["sourceCommit"]:
            raise RuntimeError("Published release tag changed")
        print(f"{tag} is already published; assets remain unchanged.")
        return
    if release and release["target_commitish"] != value["sourceCommit"]:
        raise RuntimeError("Existing draft belongs to a different source revision")
    require_version_advance(number)
    body = (
        f"{value['notes']}\n\n"
        f"Android 8.0+ · versionCode {value['versionCode']}\n\n"
        f"[下载 Kayo 安卓安装包]({payload_url(value)})。已安装旧版的用户可在应用内检查更新，直接覆盖升级。\n\n"
        "AI 识别组件在应用中按需下载，仅获取当前设备架构所需文件。\n\n"
        f"Source: `{value['sourceCommit']}`\n\n"
        "本流水线只编译、签名和发布安装包，未运行测试。"
    )
    if release is None:
        # Keep the release hidden until every public asset is uploaded.
        release = open_draft(value, body)
    packages, runtime_paths = runtime_assets(DIST / "runtime-assets")
    catalog = DIST / "runtime-catalog.json"
    wrapper = json.loads(catalog.read_text(encoding="utf-8"))
    if wrapper.get("algorithm") != "SHA256withRSA" or not 256 <= len(base64.b64decode(wrapper["signature"], validate=True)) <= 1024:
        raise RuntimeError("Runtime catalog signing envelope is invalid")
    if json.loads(base64.b64decode(wrapper["payload"], validate=True)) != runtime_payload(value, packages):
        raise RuntimeError("Runtime catalog does not match this release's verified component assets")
    existing = release_assets(release["id"])
    update_wrapper = json.loads((DIST / "latest.json").read_text(encoding="utf-8"))
    update = json.loads(base64.b64decode(update_wrapper["payload"], validate=True))
    apk = DIST / f"MangaFlow-{value['versionName']}.apk"
    if (any(update.get(key) != value[key] for key in ("versionName", "versionCode", "sourceCommit"))
            or update["apk"] != {"url": payload_url(value), "bytes": apk.stat().st_size,
                                "sha256": hashlib.sha256(apk.read_bytes()).hexdigest()}):
        raise RuntimeError("Signed update metadata and the APK do not describe the same release")
    delta_files = []
    for delta in update.get("apkDeltas", []):
        name = delta["url"].rsplit("/", 1)[1]
        if not re.fullmatch(r"MangaFlow-0\.1\.\d+-to-" + re.escape(value["versionName"]) + r"\.apk\.delta", name):
            raise RuntimeError("Invalid Android delta asset name")
        if delta["url"] != f"https://github.com/{REPOSITORY}/releases/download/{tag}/{name}":
            raise RuntimeError("Android delta URL belongs to a different release")
        file = DIST / name
        if file.stat().st_size != delta["bytes"] or hashlib.sha256(file.read_bytes()).hexdigest() != delta["sha256"]:
            raise RuntimeError("Android delta bytes differ from the signed manifest")
        delta_files.append(file)
    files = [apk, *delta_files, catalog,
             DIST / "SHA256SUMS", *runtime_paths, DIST / "latest.json"]
    sums_file = DIST / "SHA256SUMS"
    sums = set(sums_file.read_text(encoding="utf-8").splitlines())
    expected_assets = {}
    for file in files:
        data = file.read_bytes()
        digest = hashlib.sha256(data).hexdigest()
        if file != sums_file:
            line = digest + "  " + file.name
            if line not in sums:
                raise RuntimeError("Release checksum mismatch: " + file.name)
            sums.remove(line)
        expected = "sha256:" + digest
        expected_assets[file.name] = (len(data), expected)
        previous = existing.get(file.name)
        if previous:
            if (previous.get("state") != "uploaded" or previous.get("digest") != expected
                    or previous["size"] != len(data)):
                raise RuntimeError("An existing draft asset has different bytes; it will not be replaced: " + file.name)
            continue
        params = {"name": file.name}
        if file.suffix == ".apk":
            params["label"] = f"Kayo {value['versionName']} · Android APK"
        upload = release["upload_url"].split("{", 1)[0] + "?" + urllib.parse.urlencode(params)
        uploaded = upload_asset(upload, release["id"], file.name, data)
        if uploaded.get("digest") is None:
            uploaded = request(API + "/releases/assets/" + str(uploaded["id"]))
        if uploaded.get("state") != "uploaded" or uploaded.get("size") != len(data) or uploaded.get("digest") != expected:
            raise RuntimeError("GitHub did not confirm the complete release asset: " + file.name)
    # Re-read the draft, including all pages of assets. A leftover APK or manifest
    # from an interrupted attempt must never be exposed with this release.
    draft = request(f"{API}/releases/{release['id']}")
    if (draft["id"] != release["id"] or not draft["draft"] or draft["prerelease"] or draft["tag_name"] != tag
            or draft["target_commitish"] != value["sourceCommit"]):
        raise RuntimeError("Release ownership changed during upload")
    inventory = release_assets(release["id"])
    if sums or inventory.keys() != expected_assets.keys():
        raise RuntimeError("Draft inventory does not match this release")
    for name, asset in inventory.items():
        if asset["state"] != "uploaded" or (asset["size"], asset.get("digest")) != expected_assets[name]:
            raise RuntimeError("Incomplete or changed draft asset: " + name)
    require_main_revision(value["sourceCommit"], publishing=True)
    require_version_advance(number)
    reserve_tag(tag, value["sourceCommit"])
    require_main_revision(value["sourceCommit"], publishing=True)
    require_version_advance(number)
    result = publish_draft(release["id"], tag, value["sourceCommit"], inventory)
    require_tag_commit(tag, value["sourceCommit"])
    print(result["html_url"])
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as file:
            file.write(f"## Kayo {value['versionName']}\n\n[下载 APK]({payload_url(value)}) · [Release]({result['html_url']})\n\n已编译、签名并发布。未运行测试。\n")


def payload_url(value):
    return f"https://github.com/{REPOSITORY}/releases/download/{value['tag']}/MangaFlow-{value['versionName']}.apk"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="mode", required=True)
    modes.add_parser("plan")
    metadata = modes.add_parser("manifest")
    metadata.add_argument("--apk", type=Path, required=True)
    metadata.add_argument("--private-key", type=Path, required=True)
    metadata.add_argument("--runtime-dir", type=Path, required=True)
    modes.add_parser("publish")
    args = parser.parse_args()
    try:
        if args.mode == "plan":
            plan()
        elif args.mode == "manifest":
            manifest(args.apk, args.private_key, args.runtime_dir)
        else:
            publish()
    except ReleaseSuperseded as error:
        # Only an ineligible source revision is a successful skip. API, signing,
        # asset, tag and publication errors must still fail the workflow.
        environment({"RELEASE_SUPERSEDED": "true"})
        print(f"::warning title=Android release skipped::{error}")
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            with open(summary, "a", encoding="utf-8") as file:
                number = int(os.environ["GITHUB_RUN_NUMBER"])
                file.write(f"## 0.1.{number} 已跳过 · 未发布新包\n\n{error}\n\n"
                           "请以最新公开版为准。主线构建完成后，手机才能发现已签名的更新。\n\n"
                           f"[查看已发布版本](https://github.com/{REPOSITORY}/releases/latest)\n")


if __name__ == "__main__":
    main()
