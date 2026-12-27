"""Bounded GitHub release throttling shared by Android and desktop publication."""
import json
import os
import re
import time
from email.utils import parsedate_to_datetime
from http.client import HTTPException
from math import ceil
from urllib.error import HTTPError
from urllib.request import urlopen


def github_json(response):
    # These endpoints always return JSON objects or arrays, including writes.
    # An empty/truncated 2xx body is ambiguous. Let the caller retry a read or
    # reconcile a write without logging the body or replaying a mutation.
    try:
        result = json.load(response)
    except (json.JSONDecodeError, UnicodeDecodeError):
        raise HTTPException("Incomplete GitHub release response") from None
    if not isinstance(result, (dict, list)):
        raise HTTPException("Unexpected GitHub release response")
    return result


def _integer(headers, name):
    value = headers.get(name, "").strip()
    return int(value) if re.fullmatch(r"[0-9]{1,12}", value) else None


def _date(headers, name):
    value = headers.get(name, "").strip()
    if not value or len(value) > 128:
        return None
    try:
        parsed = parsedate_to_datetime(value)
        return parsed.timestamp() if parsed.tzinfo is not None else None
    except (OSError, OverflowError, TypeError, ValueError):
        return None


def _server_now(headers):
    date = _date(headers, "Date")
    return date if date is not None else time.time()


def _retry_after(headers):
    seconds = _integer(headers, "Retry-After")
    if seconds is not None:
        return seconds
    target = _date(headers, "Retry-After")
    return None if target is None else max(0, ceil(target - _server_now(headers)))


def _throttle(error, attempt):
    headers = error.headers
    retry = _retry_after(headers)
    exhausted = _integer(headers, "X-RateLimit-Remaining") == 0
    reset = _integer(headers, "X-RateLimit-Reset") if exhausted else None
    try:
        payload = json.loads(error.read(8192))
    except (OSError, HTTPException, ValueError):
        payload = {}
    message = str(payload.get("message", "")).lower() if isinstance(payload, dict) else ""
    if error.code == 403 and not (exhausted or retry is not None or "rate limit" in message
                                 or "abuse detection" in message):
        return None
    # Server deadlines specify a floor, not a base for exponential multiplication.
    # Repeated short / already expired values must not allow an immediate retry loop.
    minimum = retry if retry is not None else 60 * (2 ** attempt)
    if reset is not None:
        minimum = max(minimum, ceil(reset - _server_now(headers)) + 1)
    return max(2 ** attempt, minimum)


def github_response(request, timeout, deadline=None):
    # Only an explicit rejection is retried here. Ambiguous responses and
    # transport failures go to the caller for operation-specific reconciliation.
    for attempt in range(4):
        remaining = timeout if deadline is None else min(timeout, deadline - time.monotonic())
        if remaining <= 0:
            raise TimeoutError("Release handoff deadline reached")
        try:
            return urlopen(request, timeout=remaining)
        except HTTPError as error:
            throttled = error.code in (403, 429)
            if throttled:
                try:
                    wait = _throttle(error, attempt)
                finally:
                    error.close()
            elif error.code in (408, 500, 502, 503, 504):
                wait = _retry_after(error.headers)
                if not wait:
                    raise
                error.close()
            else:
                raise
            # Neither private headers nor the response body belong in build logs.
            trace = re.sub(r"[^A-Za-z0-9:_-]", "", error.headers.get("X-GitHub-Request-Id", ""))[:80]
            info = f"HTTP {error.code}, {request.get_method()}, id={trace or 'unknown'}"
            if wait is None or wait > 300 or attempt == 3 or (
                    deadline is not None and time.monotonic() + wait >= deadline):
                reason = ("Access refused without a rate-limit signal. Check workflow permissions and repository rules."
                          if wait is None else f"Server delay exceeds retry budget (next delay {wait}s).")
                print(f"::error::{info}. {reason}")
                summary = os.environ.get("GITHUB_STEP_SUMMARY")
                if summary:
                    with open(summary, "a", encoding="utf-8") as file:
                        file.write(f"\n### Release request refused\n\n{info}\n\n{reason}\n")
                # Stop outer transient retry loops too, including those for uploads.
                raise RuntimeError(f"GitHub release request stopped. {reason}") from None
            if not throttled:
                # Even an error can follow an accepted upload. Respect the server pause
                # before the caller checks the inventory; never retry the write here.
                print(f"::warning::{info}. Waiting {wait}s before recovery.")
                time.sleep(wait)
                raise
            print(f"::warning::{info}. Rate limited, waiting {wait}s before attempt {attempt + 2}.")
            time.sleep(wait)
