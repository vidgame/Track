"""Tests du calcul des badges du README (tools/readme-status.py), sans appel réseau."""
import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

SCRIPT = Path(__file__).resolve().parents[1] / "readme-status.py"
spec = importlib.util.spec_from_file_location("readme_status", SCRIPT)
status = importlib.util.module_from_spec(spec)
spec.loader.exec_module(status)


def release(tag, published="2026-10-01T10:00:00Z", assets=(), draft=False, prerelease=False):
    return {"tag_name": tag, "published_at": published, "draft": draft, "prerelease": prerelease,
            "assets": [{"name": name, "download_count": count} for name, count in assets]}


def is_apk(name):
    return name.lower().endswith(".apk")


class VersionKeyTest(unittest.TestCase):
    def test_numeric_order(self):
        tags = ["v1.9", "v1.10", "v1.2", "v2", "pc-v1.0.0"]
        self.assertEqual(sorted(tags, key=status.version_key), ["pc-v1.0.0", "v1.2", "v1.9", "v1.10", "v2"])

    def test_tag_without_number(self):
        self.assertEqual(status.version_key("beta"), ())
        self.assertEqual(status.version_key("v3-rc1"), (3,))


class FrenchDateTest(unittest.TestCase):
    def test_brussels_time_zone(self):
        self.assertEqual(status.french_date("2026-12-31T23:30:00Z"), "1 janv. 2027")
        self.assertEqual(status.french_date("2026-08-15T10:00:00Z"), "15 août 2026")
        self.assertEqual(status.french_date("2026-02-01T00:00:00+00:00"), "1 févr. 2026")


class PlatformBadgesTest(unittest.TestCase):
    def test_no_release(self):
        badges = status.platform_badges([], is_apk, status.GREEN)
        self.assertEqual(badges["version"]["message"], "pas encore publiée")
        self.assertEqual({b["color"] for b in badges.values()}, {status.GREY})

    def test_drafts_and_prereleases_are_ignored(self):
        releases = [release("v9", draft=True, assets=[("a.apk", 100)]),
                    release("v8", prerelease=True, assets=[("a.apk", 100)])]
        self.assertEqual(status.platform_badges(releases, is_apk, status.GREEN)["version"]["message"], "pas encore publiée")

    def test_latest_version_and_total_downloads(self):
        releases = [
            release("v1.9", "2026-09-01T10:00:00Z", [("track.apk", 10), ("notes.txt", 500)]),
            release("v1.10", "2026-08-01T10:00:00Z", [("track.APK", 5)]),
            release("v2.0", "2026-10-01T10:00:00Z", [("track.apk", 1)], prerelease=True),
        ]
        badges = status.platform_badges(releases, is_apk, status.GREEN)
        self.assertEqual(badges["version"]["message"], "v1.10", "ordre numérique, pas chronologique")
        self.assertEqual(badges["date"]["message"], "1 août 2026")
        self.assertEqual(badges["downloads"]["message"], "15", "seuls les APK publiés comptent")
        for b in badges.values():
            self.assertEqual(b["schemaVersion"], 1)
            self.assertEqual(b["color"], status.GREEN)

    def test_pc_prefix_is_removed_and_v_added(self):
        badges = status.platform_badges([release("pc-2.0.0", assets=[("x.exe", 3)])], lambda _: True, status.BLUE)
        self.assertEqual(badges["version"]["message"], "v2.0.0")
        badges = status.platform_badges([release("pc-v2.1.0")], lambda _: True, status.BLUE)
        self.assertEqual(badges["version"]["message"], "v2.1.0")


class MainTest(unittest.TestCase):
    def test_writes_six_badge_files_split_by_platform(self):
        releases = [
            release("v1.2", assets=[("track.apk", 7)]),
            release("v1.3", assets=[("source.zip", 1)]),  # sans APK : pas une release Android
            release("pc-v2.0.0", assets=[("track-analytics.exe", 4)]),
        ]
        with tempfile.TemporaryDirectory() as out, \
                mock.patch.object(status, "fetch_releases", return_value=releases), \
                mock.patch.dict(os.environ, {"GITHUB_REPOSITORY": "o/r", "GITHUB_TOKEN": "t"}), \
                mock.patch("sys.argv", ["readme-status.py", out]), \
                mock.patch("builtins.print"):
            status.main()
            files = sorted(p.name for p in Path(out).iterdir())
            self.assertEqual(files, sorted(f"{p}-{k}.json" for p in ("android", "pc") for k in ("version", "date", "downloads")))
            read = lambda name: json.loads((Path(out) / name).read_text(encoding="utf-8"))
            self.assertEqual(read("android-version.json")["message"], "v1.2")
            self.assertEqual(read("android-downloads.json")["message"], "7")
            self.assertEqual(read("pc-version.json")["message"], "v2.0.0")
            self.assertEqual(read("pc-downloads.json")["message"], "4")


class FetchReleasesTest(unittest.TestCase):
    def test_follows_pages_until_a_short_one(self):
        pages = [[{"n": i} for i in range(100)], [{"n": 100}]]
        urls = []

        class Response:
            def __init__(self, data):
                self.data = json.dumps(data).encode()

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

            def read(self, *args):
                return self.data

        def urlopen(request, timeout):
            urls.append(request.full_url)
            self.assertEqual(request.get_header("Authorization"), "Bearer secret")
            return Response(pages[len(urls) - 1])

        with mock.patch.object(status.urllib.request, "urlopen", urlopen):
            self.assertEqual(len(status.fetch_releases("o/r", "secret")), 101)
        self.assertEqual(len(urls), 2)
        self.assertTrue(urls[1].endswith("page=2"))


if __name__ == "__main__":
    unittest.main()
