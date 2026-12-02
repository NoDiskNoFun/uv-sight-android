"""Tests of the publication: the check before an upload, and the upload against a stand-in for GitHub.

    python3 -m unittest test_release
"""
import json
import os
import re
import tempfile
import threading
import time
import unittest
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import release

# the stand-in for GitHub listens on this machine: no proxy in between
os.environ["NO_PROXY"] = os.environ["no_proxy"] = "127.0.0.1,localhost"


class FakeGitHub:
    """Just enough of GitHub's REST API, in memory: contents, releases, assets, tags."""

    def __init__(self, empty=True):
        self.readme = None if empty else "x"
        self.releases = []          # dicts with id, tag_name, draft, assets: [{id, name, data}]
        self.next_id = 1
        self.calls = []
        self.tokens = set()
        fake = self

        class H(BaseHTTPRequestHandler):
            def log_message(self, *a):
                pass

            def answer(self, code, obj=None, raw=None):
                data = raw if raw is not None else (json.dumps(obj).encode() if obj is not None else b"")
                self.send_response(code); self.send_header("content-length", str(len(data))); self.end_headers(); self.wfile.write(data)

            def handle_any(self, method):
                n = int(self.headers.get("content-length", "0")); body = self.rfile.read(n) if n else b""
                fake.calls.append((method, self.path)); fake.tokens.add(self.headers.get("Authorization"))
                path = self.path.split("?")[0]
                m = re.fullmatch(r"/repos/o/r/contents/README\.md", path)
                if m and method == "GET":
                    return self.answer(200, {"name": "README.md"}) if fake.readme else self.answer(404, {"message": "Not Found"})
                if m and method == "PUT":
                    fake.readme = json.loads(body)["content"]; return self.answer(201, {})
                if path == "/repos/o/r/releases/latest" and method == "GET":
                    pub = [r for r in fake.releases if not r["draft"]]
                    return self.answer(200, fake.view(max(pub, key=lambda r: r["published"]))) if pub else self.answer(404, {"message": "Not Found"})
                if path == "/repos/o/r/releases" and method == "GET":
                    return self.answer(200, [fake.view(r) for r in fake.releases])
                if path == "/repos/o/r/releases" and method == "POST":
                    if not fake.readme:
                        return self.answer(422, {"message": "Repository is empty."})
                    b = json.loads(body)
                    r = {"id": fake.next_id, "tag_name": b["tag_name"], "name": b["name"], "draft": b.get("draft", False), "assets": [], "published": 0}
                    fake.next_id += 1; fake.releases.append(r); return self.answer(201, fake.view(r))
                m = re.fullmatch(r"/repos/o/r/releases/(\d+)/assets", path)
                if m and method == "POST":
                    r = next(x for x in fake.releases if x["id"] == int(m.group(1)))
                    name = self.path.split("name=")[1]
                    a = {"id": fake.next_id, "name": name, "data": body}; fake.next_id += 1; r["assets"].append(a)
                    return self.answer(201, {"id": a["id"], "name": name})
                m = re.fullmatch(r"/repos/o/r/releases/assets/(\d+)", path)
                if m and method == "GET":
                    a = next(a for r in fake.releases for a in r["assets"] if a["id"] == int(m.group(1)))
                    return self.answer(200, raw=a["data"])
                m = re.fullmatch(r"/repos/o/r/releases/(\d+)", path)
                if m and method == "PATCH":
                    r = next(x for x in fake.releases if x["id"] == int(m.group(1)))
                    r["draft"] = json.loads(body).get("draft", r["draft"]); r["published"] = time.time(); return self.answer(200, fake.view(r))
                if m and method == "DELETE":
                    fake.releases = [x for x in fake.releases if x["id"] != int(m.group(1))]; return self.answer(204)
                if path.startswith("/repos/o/r/git/refs/tags/") and method == "DELETE":
                    return self.answer(204)
                self.answer(500, {"message": f"unexpected {method} {self.path}"})

            def do_GET(self): self.handle_any("GET")
            def do_POST(self): self.handle_any("POST")
            def do_PUT(self): self.handle_any("PUT")
            def do_PATCH(self): self.handle_any("PATCH")
            def do_DELETE(self): self.handle_any("DELETE")

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), H)
        self.url = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def view(self, r):
        return {"id": r["id"], "tag_name": r["tag_name"], "draft": r["draft"],
                "assets": [{"id": a["id"], "name": a["name"], "url": f"{self.url}/repos/o/r/releases/assets/{a['id']}"} for a in r["assets"]]}

    def client(self):
        return release.GitHub("o/r", "secret-token", api=self.url, uploads=self.url, web="https://github.example")

    def close(self):
        self.server.shutdown(); self.server.server_close()


def make_run(folder, name, size="n", found=18, arrows=20, face=True, mock=False):
    """A finished run as the trainer leaves it: model.zip, model.json and its summary."""
    run = Path(folder) / name
    run.mkdir(parents=True)
    (run / "model.json").write_text(json.dumps({"name": name, "trained": 1796210669.0, "imgsz": 640}))
    with zipfile.ZipFile(run / "model.zip", "w") as z:
        z.writestr("arrows.tflite", name.encode() * 50)
        z.write(run / "model.json", "model.json")
    summary = {"name": name, "params": {"size": size, "imgsz": 640, "precision": "int8"}, "train_photos": 100, "val_photos": 20,
               "face_model": face, "mock": mock,
               "eval": {"arrows": arrows, "found": found, "false_alarms": 2, "recall": found / arrows, "ring_accuracy": 0.9,
                        "face_photos": 20, "face_found": 20 if face else 0, "per_image": [1, 2, 3]}}
    return run, summary


class GateTest(unittest.TestCase):
    def test_a_sound_run_passes(self):
        with tempfile.TemporaryDirectory() as d:
            _, s = make_run(d, "a")
            self.assertEqual([], release.gate(s))

    def test_clear_failures_are_held(self):
        with tempfile.TemporaryDirectory() as d:
            _, s = make_run(d, "few", found=5)
            self.assertTrue(any("5 of 20" in w for w in release.gate(s)))
            _, s = make_run(d, "noface", face=False)
            self.assertTrue(any("face finder" in w for w in release.gate(s)))
            _, s = make_run(d, "mock", mock=True)
            self.assertTrue(any("mock" in w for w in release.gate(s)))
            _, s = make_run(d, "alarms"); s["eval"]["false_alarms"] = 30
            self.assertTrue(any("false alarms" in w for w in release.gate(s)))
            _, s = make_run(d, "blind"); s["eval"]["face_found"] = 3
            self.assertTrue(any("3 of 20" in w for w in release.gate(s)))
            _, s = make_run(d, "nozip")
            self.assertTrue(any("exported" in w for w in release.gate(s, has_zip=False)))
            # a little worse than perfect is not a failure
            _, s = make_run(d, "ok", found=13)
            self.assertEqual([], release.gate(s))


class PublishTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeGitHub()
        self.tmp = tempfile.TemporaryDirectory()
        self.said = []

    def tearDown(self):
        self.fake.close(); self.tmp.cleanup()

    def test_three_categories_then_one_anew(self):
        gh = self.fake.client()
        runs = {c: make_run(self.tmp.name, f"run-{c}", size=release.CATEGORIES[c]["size"]) for c in release.ORDER}
        index = release.publish(gh, runs, say=self.said.append)
        # the empty repository got its first commit, one public release holds three ZIPs and the list
        self.assertTrue(self.fake.readme)
        rel = self.fake.releases[0]
        self.assertFalse(rel["draft"]); self.assertTrue(rel["tag_name"].startswith("models-"))
        self.assertEqual(4, len(rel["assets"])); self.assertEqual(release.INDEX, rel["assets"][-1]["name"])
        self.assertEqual(release.ORDER, [e["category"] for e in index["models"]])
        stored = json.loads(rel["assets"][-1]["data"])
        self.assertEqual(index, stored)
        fast = stored["models"][0]
        self.assertEqual(f"https://github.example/o/r/releases/download/{rel['tag_name']}/{fast['file']}", fast["url"])
        self.assertEqual(release.sha256(runs["fast"][0] / "model.zip"), fast["sha256"])
        self.assertEqual((runs["fast"][0] / "model.zip").stat().st_size, fast["size"])
        self.assertEqual(rel["assets"][0]["data"], (runs["fast"][0] / "model.zip").read_bytes())      # the upload is the file, byte for byte
        self.assertEqual(18, fast["eval"]["found"]); self.assertNotIn("per_image", fast["eval"]); self.assertEqual(1796210669.0, fast["trained"])
        self.assertEqual({"Bearer secret-token"}, self.fake.tokens)
        # one category anew: a second release with one ZIP; the other two keep pointing at the first
        time.sleep(1.1)     # the tag carries the second
        again = make_run(self.tmp.name, "run-strong-2", size="m", found=19)
        index2 = release.publish(gh, {"strong": again}, say=self.said.append)
        self.assertEqual(2, len(self.fake.releases))
        rel2 = self.fake.releases[1]
        self.assertEqual(2, len(rel2["assets"]))
        self.assertEqual(release.ORDER, [e["category"] for e in index2["models"]])
        self.assertIn(rel["tag_name"], index2["models"][0]["url"]); self.assertIn(rel2["tag_name"], index2["models"][2]["url"])
        self.assertEqual(19, index2["models"][2]["eval"]["found"])
        self.assertEqual(index2, gh.latest_index())

    def test_old_releases_go_unless_the_list_points_at_them(self):
        gh = self.fake.client()
        first = release.publish(gh, {c: make_run(self.tmp.name, f"a-{c}") for c in release.ORDER}, say=self.said.append)
        first_tag = first["release"]
        for i in range(release.KEEP + 1):
            time.sleep(1.1)
            release.publish(gh, {"fast": make_run(self.tmp.name, f"fast-{i}")}, say=self.said.append)
        tags = [r["tag_name"] for r in self.fake.releases]
        # medium and strong still live in the first release: it stays; of the later ones the newest KEEP stay
        self.assertIn(first_tag, tags)
        self.assertEqual(release.KEEP + 1, len(tags))
        self.assertTrue(any("older releases removed" in s for s in self.said))

    def test_a_failed_upload_leaves_no_draft(self):
        gh = self.fake.client()
        run, s = make_run(self.tmp.name, "gone")
        (run / "model.zip").unlink()
        with self.assertRaises(Exception):
            release.publish(gh, {"fast": (run, s)}, say=self.said.append, workdir=self.tmp.name)
        self.assertEqual([], self.fake.releases)

    def test_errors_name_the_cause_not_the_token(self):
        gh = release.GitHub("o/missing", "secret-token", api=self.fake.url, uploads=self.fake.url)
        with self.assertRaises(release.GitHubError) as c:
            gh.releases()
        self.assertNotIn("secret-token", str(c.exception)); self.assertIn("500", str(c.exception))

    def test_configuration(self):
        old = {k: os.environ.pop(k, None) for k in ("NOCKED_MODELS_REPO", "NOCKED_GITHUB_TOKEN")}
        try:
            self.assertEqual(None, release.configured()[0]); self.assertIn("NOCKED_MODELS_REPO", release.configured()[1])
            os.environ["NOCKED_MODELS_REPO"] = "NoDiskNoFun/nocked-models"
            self.assertIn("NOCKED_GITHUB_TOKEN", release.configured()[1]); self.assertNotIn("NOCKED_MODELS_REPO and", release.configured()[1])
            os.environ["NOCKED_GITHUB_TOKEN"] = "t"
            self.assertEqual(("NoDiskNoFun/nocked-models", None), release.configured())
            os.environ["NOCKED_MODELS_REPO"] = "nocked-models"
            self.assertEqual(None, release.configured()[0])
        finally:
            for k, v in old.items():
                os.environ.pop(k, None)
                if v is not None:
                    os.environ[k] = v


if __name__ == "__main__":
    unittest.main()
