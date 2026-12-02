"""Publishing models for the app: the three categories, the check before an upload, and the upload to GitHub.

The app downloads its detection models from the releases of a repository of their own (NOCKED_MODELS_REPO,
e.g. NoDiskNoFun/nocked-models). Every publication is one release: the model ZIPs that are new, and
models.json, the list the app reads. The list names one model per category with its download address, size,
checksum, training date and what the trainer measured, so the app can show all that before it downloads
anything. A category that was not published anew keeps its entry, pointing at the ZIP of the earlier release.

The app reads <repo>/releases/latest/download/models.json. A release is therefore built as a draft and only
made public when everything is uploaded: the app never sees a half-filled one.

Needs NOCKED_GITHUB_TOKEN: a fine-grained token for that one repository with "Contents: read and write".
"""
import hashlib
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

# What "Train for release" trains. fast: small and quick, also on a phone's CPU. medium: clearly more exact, a
# download of some tens of MB. strong: the most exact the trainer offers, large and slow on older phones.
CATEGORIES = {
    "fast": {"size": "n", "imgsz": 640, "precision": "int8"},
    "medium": {"size": "s", "imgsz": 640, "precision": "fp32"},
    "strong": {"size": "m", "imgsz": 800, "precision": "fp32"},
}
ORDER = ["fast", "medium", "strong"]
INDEX = "models.json"
FORMAT = 1
KEEP = 3                    # releases kept besides the ones the list still points at
MIN_SHARE = 0.6             # a model that finds less than this share on the validation photos has clearly failed


def configured():
    """(repository, None) when publishing is set up, else (None, what is missing)."""
    repo = (os.environ.get("NOCKED_MODELS_REPO") or "").strip()
    token = (os.environ.get("NOCKED_GITHUB_TOKEN") or "").strip()
    missing = [n for n, v in (("NOCKED_MODELS_REPO", repo), ("NOCKED_GITHUB_TOKEN", token)) if not v]
    if missing:
        return None, " and ".join(missing) + " not set (a file .env next to docker-compose.yml, see README)"
    if repo.count("/") != 1:
        return None, f"NOCKED_MODELS_REPO must look like owner/name, not {repo!r}"
    return repo, None


def gate(summary, has_zip=True):
    """Why a run must not be published without asking: an empty list means it may.

    Only clear failures count, judged by the trainer's own numbers on the validation photos: a model that
    finds little, raises more false alarms than there are arrows, or has no face finder. A model that is
    merely a little worse than the last one passes; the app shows its numbers next to the installed ones."""
    why = []
    ev = summary.get("eval") or {}
    if summary.get("mock"):
        why.append("a mock run (stand-in models)")
    if not has_zip:
        why.append("no model was exported")
    arrows = ev.get("arrows") or 0
    if arrows > 0:
        found = ev.get("found") or 0
        if found < MIN_SHARE * arrows:
            why.append(f"the arrow detector found only {found} of {arrows} arrows")
        if (ev.get("false_alarms") or 0) > arrows:
            why.append(f"{ev.get('false_alarms')} false alarms on {arrows} arrows")
    else:
        why.append("no arrows to check the arrow detector on")
    if not summary.get("face_model"):
        why.append("no face finder in this run")
    elif (ev.get("face_photos") or 0) > 0 and (ev.get("face_found") or 0) < MIN_SHARE * ev["face_photos"]:
        why.append(f"the face finder found the face on only {ev.get('face_found') or 0} of {ev['face_photos']} photos")
    return why


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


EVAL_KEYS = ("arrows", "found", "false_alarms", "recall", "mm_error_median", "ring_accuracy",
             "face_photos", "face_found", "face_center_mm_median", "face_ring_accuracy")


def entry(category, run_dir, summary, file_name, url):
    """What models.json says about one published model."""
    run_dir = Path(run_dir)
    info = json.loads((run_dir / "model.json").read_text())
    ev = summary.get("eval") or {}
    p = summary.get("params") or {}
    return {
        "category": category, "file": file_name, "url": url,
        "size": (run_dir / "model.zip").stat().st_size, "sha256": sha256(run_dir / "model.zip"),
        "trained": info.get("trained"), "run": summary.get("name"),
        "model": {"size": p.get("size"), "imgsz": p.get("imgsz"), "precision": p.get("precision")},
        "train_photos": summary.get("train_photos"), "val_photos": summary.get("val_photos"),
        "face": bool(summary.get("face_model")),
        "eval": {k: ev.get(k) for k in EVAL_KEYS if ev.get(k) is not None},
    }


class GitHubError(RuntimeError):
    pass


class GitHub:
    """The few calls of the GitHub REST API a publication needs. The addresses can be pointed elsewhere for tests."""

    def __init__(self, repo, token, api=None, uploads=None, web=None):
        self.repo = repo
        self.token = token
        self.api = (api or os.environ.get("NOCKED_GITHUB_API") or "https://api.github.com").rstrip("/")
        self.uploads = (uploads or os.environ.get("NOCKED_GITHUB_UPLOADS") or "https://uploads.github.com").rstrip("/")
        self.web = (web or os.environ.get("NOCKED_GITHUB_WEB") or "https://github.com").rstrip("/")

    def call(self, method, url, body=None, data=None, headers=None, raw=False, ok404=False, timeout=60):
        h = {"Authorization": f"Bearer {self.token}", "Accept": "application/vnd.github+json",
             "X-GitHub-Api-Version": "2022-11-28", "User-Agent": "nocked-trainer"}
        if body is not None:
            data = json.dumps(body).encode(); h["Content-Type"] = "application/json"
        h.update(headers or {})
        req = urllib.request.Request(url, data=data, method=method, headers=h)
        try:
            with urllib.request.urlopen(req, timeout=timeout) as r:
                out = r.read()
        except urllib.error.HTTPError as e:
            if e.code == 404 and ok404:
                return None
            text = e.read().decode("utf-8", "replace")[:400]
            hint = {401: " (the token is wrong or has expired)", 403: " (the token may not do this: it needs Contents: read and write for this repository)",
                    404: " (repository not found, or the token has no access to it)"}.get(e.code, "")
            # never the token, and no header of the request, in a message
            raise GitHubError(f"GitHub answered {e.code} to {method} {urllib.parse.urlparse(url).path}{hint}: {text}") from None
        except urllib.error.URLError as e:
            raise GitHubError(f"GitHub could not be reached: {e.reason}") from None
        if raw:
            return out
        return json.loads(out) if out else None

    def download_url(self, tag, name):
        """Where the app finds a file of a published release."""
        return f"{self.web}/{self.repo}/releases/download/{urllib.parse.quote(tag)}/{urllib.parse.quote(name)}"

    def ensure_initialised(self):
        """A release needs a commit to hang its tag on: a repository created empty gets a README."""
        if self.call("GET", f"{self.api}/repos/{self.repo}/contents/README.md", ok404=True) is not None:
            return False
        text = ("# Nocked detection models\n\nThe models the Nocked app downloads: every release holds the model ZIPs "
                "published that day and `models.json`, the list the app reads. Published by the trainer "
                "(`training/` in the app's repository); nothing here is edited by hand.\n")
        import base64
        self.call("PUT", f"{self.api}/repos/{self.repo}/contents/README.md",
                  body={"message": "Start the model repository", "content": base64.b64encode(text.encode()).decode()})
        return True

    def releases(self):
        out = []
        page = 1
        while True:
            got = self.call("GET", f"{self.api}/repos/{self.repo}/releases?per_page=100&page={page}") or []
            out.extend(got)
            if len(got) < 100:
                return out
            page += 1

    def latest_index(self):
        """models.json of the newest public release, or None when nothing was published yet."""
        rel = self.call("GET", f"{self.api}/repos/{self.repo}/releases/latest", ok404=True)
        if not rel:
            return None
        asset = next((a for a in rel.get("assets") or [] if a.get("name") == INDEX), None)
        if not asset:
            return None
        raw = self.call("GET", asset["url"], headers={"Accept": "application/octet-stream"}, raw=True)
        try:
            return json.loads(raw)
        except ValueError:
            return None

    def create_draft(self, tag, name, body):
        return self.call("POST", f"{self.api}/repos/{self.repo}/releases", body={"tag_name": tag, "name": name, "body": body, "draft": True})

    def upload(self, release, path, name, content_type):
        size = Path(path).stat().st_size
        with open(path, "rb") as f:
            return self.call("POST", f"{self.uploads}/repos/{self.repo}/releases/{release['id']}/assets?name={urllib.parse.quote(name)}",
                             data=f, headers={"Content-Type": content_type, "Content-Length": str(size)}, timeout=3600)

    def make_public(self, release):
        return self.call("PATCH", f"{self.api}/repos/{self.repo}/releases/{release['id']}", body={"draft": False, "make_latest": "true"})

    def delete_release(self, release):
        self.call("DELETE", f"{self.api}/repos/{self.repo}/releases/{release['id']}", ok404=True)
        if release.get("tag_name"):
            self.call("DELETE", f"{self.api}/repos/{self.repo}/git/refs/tags/{urllib.parse.quote(release['tag_name'])}", ok404=True)


def publish(gh, items, say=print, workdir=None):
    """Publishes runs as categories: items maps a category to (run folder, the run's summary).

    Returns the new models.json. Categories not in items keep the entry they have."""
    for cat in items:
        if cat not in CATEGORIES:
            raise ValueError(f"unknown category {cat!r}")
    if gh.ensure_initialised():
        say(f"{gh.repo} was empty: a README was added so releases can be made")
    old = gh.latest_index() or {}
    entries = {e["category"]: e for e in old.get("models") or [] if e.get("category") in CATEGORIES}
    stamp = time.strftime("%Y%m%d-%H%M%S")
    tag = f"models-{stamp}"
    names = ", ".join(c for c in ORDER if c in items)
    release = gh.create_draft(tag, f"Models {time.strftime('%Y-%m-%d %H:%M')}",
                              f"Published by the Nocked trainer: {names}. The app reads `{INDEX}`.")
    try:
        for cat in [c for c in ORDER if c in items]:
            run_dir, summary = items[cat]
            name = f"nocked-model-{cat}-{stamp}.zip"
            say(f"uploading {cat}: {name} ({(Path(run_dir) / 'model.zip').stat().st_size / 1048576:.1f} MB)")
            gh.upload(release, Path(run_dir) / "model.zip", name, "application/zip")
            entries[cat] = entry(cat, run_dir, summary, name, gh.download_url(tag, name))
        index = {"format": FORMAT, "published": time.time(), "release": tag, "models": [entries[c] for c in ORDER if c in entries]}
        tmp = Path(workdir or Path(next(iter(items.values()))[0])) / f"{INDEX}.upload"
        tmp.write_text(json.dumps(index, indent=1))
        try:
            gh.upload(release, tmp, INDEX, "application/json")
        finally:
            tmp.unlink(missing_ok=True)
        gh.make_public(release)
    except Exception:
        # a draft nobody will finish is only clutter
        try:
            gh.delete_release(release)
        except Exception:
            pass
        raise
    say(f"published as {tag}: " + ", ".join(e["category"] for e in index["models"]))
    removed = prune(gh, index)
    if removed:
        say("older releases removed: " + ", ".join(removed))
    return index


def prune(gh, index):
    """Removes model releases beyond the newest KEEP, except those the list still points at. Returns their tags."""
    used = {urllib.parse.unquote(e["url"].rsplit("/", 2)[-2]) for e in index.get("models") or [] if e.get("url")}
    ours = [r for r in gh.releases() if (r.get("tag_name") or "").startswith("models-") and not r.get("draft")]
    ours.sort(key=lambda r: r.get("tag_name"), reverse=True)      # the tag carries the date
    removed = []
    for r in ours[KEEP:]:
        if r["tag_name"] in used:
            continue
        gh.delete_release(r)
        removed.append(r["tag_name"])
    return removed
