"""Non-mandatory GitHub Release version checker for Columbina Desktop Pet."""

from __future__ import annotations

import json
import re
import urllib.error
import urllib.request
from dataclasses import dataclass

APP_VERSION = "2.0.0"
GITHUB_RELEASES_API = "https://api.github.com/repos/pqnlyx/columbina-desktop-pet/releases/latest"
DEFAULT_RELEASE_PAGE = "https://github.com/pqnlyx/columbina-desktop-pet/releases"


@dataclass(frozen=True)
class ReleaseInfo:
    tag_name: str
    version: str
    body: str
    html_url: str
    windows_download_url: str


def parse_semver(version_str: str) -> tuple[int, int, int]:
    """Parse a semantic version string (e.g. 'v2.0.1-beta') into (major, minor, patch)."""
    cleaned = version_str.strip().lstrip("vV")
    core = cleaned.split("-", 1)[0].split("+", 1)[0]
    parts = re.findall(r"\d+", core)
    major = int(parts[0]) if len(parts) > 0 else 0
    minor = int(parts[1]) if len(parts) > 1 else 0
    patch = int(parts[2]) if len(parts) > 2 else 0
    return (major, minor, patch)


def is_newer_version(current: str, remote: str) -> bool:
    """Return True if remote semantic version is strictly greater than current."""
    return parse_semver(remote) > parse_semver(current)


def fetch_latest_release(timeout_sec: float = 6.0) -> ReleaseInfo:
    """Fetch latest GitHub release metadata synchronously (call from a background thread)."""
    req = urllib.request.Request(
        GITHUB_RELEASES_API,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": f"ColumbinaDesktopPet/{APP_VERSION}",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
        data = json.loads(resp.read().decode("utf-8"))

    tag_name = str(data.get("tag_name") or "").strip()
    version = tag_name.lstrip("vV") or APP_VERSION
    body = str(data.get("body") or "").strip() or "暂无更新说明。"
    html_url = str(data.get("html_url") or DEFAULT_RELEASE_PAGE).strip()

    win_url = html_url
    for asset in data.get("assets") or []:
        name = str(asset.get("name") or "").lower()
        dl = str(asset.get("browser_download_url") or "").strip()
        if dl and (name.endswith(".exe") or "windows" in name):
            win_url = dl
            break

    return ReleaseInfo(
        tag_name=tag_name or f"v{version}",
        version=version,
        body=body,
        html_url=html_url,
        windows_download_url=win_url,
    )
