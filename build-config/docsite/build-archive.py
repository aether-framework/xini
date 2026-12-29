#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Build the documentation site of an earlier release from its tag, for the archive of older versions.

Usage:
  build-archive.py --tag TAG --version X.Y.Z --out DIR [--current X.Y.Z]
  build-archive.py --self-test

The tag's own docs and build tooling are extracted into a fresh temporary directory, so the pages and the search
cases fit that version. A small overlay moves the site below archive/X.Y.Z, points its API links at the archived
JavaDoc, joins it to the version switcher and turns its banner into a note that a newer version exists. The tag's
build-site.py then builds and checks the site, and its exit status is passed on.

The command exits with 0 after a clean site, 1 after a failed overlay or build, and 2 for malformed arguments.
"""
from __future__ import annotations

import argparse
import io
import re
import shutil
import signal
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path

USER_BASE = "https://docs.splatgames.de/user/aether/xini"
JAVA_BASE = "https://docs.splatgames.de/java/aether/xini"
PRODUCT_ID = "xini"
VERSION_RE = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+")
BANNER_RE = re.compile(r"<custom-banner\b[^>]*>[^<]*</custom-banner>")
ARCHIVED_PATHS = ("docs", "build-config/docsite")
INTERRUPT_GRACE_SECONDS = 120


class OverlayError(Exception):
    """An overlay replacement that did not find its text exactly once."""


def replace_once(path: Path, old: str, new: str) -> None:
    """Replace one exact text in a file, and stop when it is missing or appears more than once."""
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if count != 1:
        raise OverlayError(f"{path.name}: expected {old!r} once, found it {count} times")
    path.write_text(text.replace(old, new), encoding="utf-8")


def replace_pattern_once(path: Path, pattern: re.Pattern[str], new: str) -> None:
    """Replace the one match of a pattern in a file, and stop when it matches zero or several times."""
    text = path.read_text(encoding="utf-8")
    matches = pattern.findall(text)
    if len(matches) != 1:
        raise OverlayError(f"{path.name}: expected one match of {pattern.pattern!r}, found {len(matches)}")
    path.write_text(pattern.sub(lambda _: new, text), encoding="utf-8")


def banner(version: str, current: str | None) -> str:
    """Return the native banner of an archived site, which links the current documentation."""
    newer = f"XINI {current} is the current version." if current else "A newer version is available."
    return (
        f'<custom-banner bg-theme="default" link="{USER_BASE}/home.html" label="Older version">'
        f"XINI {version} documentation. {newer}</custom-banner>"
    )


def apply_overlay(root: Path, version: str, current: str | None) -> None:
    """Rewrite the extracted tag so that its site is built for the archive address of its version."""
    config = root / "docs/writerside.cfg"
    instance = re.search(r"<instance\b[^>]*>", config.read_text(encoding="utf-8"))
    if instance is None or f'version="{version}"' not in instance.group(0):
        found = instance.group(0) if instance else "no <instance>"
        raise OverlayError(f"{config.name}: the tag does not build version {version}: {found}")
    replace_once(config, "<instance src=", f'<instance id="{PRODUCT_ID}" src=')
    replace_once(
        root / "docs/v.list",
        f'<var name="api" value="{JAVA_BASE}"/>',
        f'<var name="api" value="{JAVA_BASE}/archive/{version}"/>',
    )
    profile = root / "docs/cfg/buildprofiles.xml"
    replace_once(profile, "<variables>", f"<variables>\n        <versions-switcher>{USER_BASE}/versions.json</versions-switcher>")
    # The 0.1 releases name no web-root and are built without canonicals; a later release names the current address.
    if "<web-root>" in profile.read_text(encoding="utf-8"):
        replace_once(profile, f"<web-root>{USER_BASE}</web-root>", f"<web-root>{USER_BASE}/archive/{version}</web-root>")
    replace_pattern_once(profile, BANNER_RE, banner(version, current))
    script = root / "build-config/docsite/build-site.py"
    replace_once(
        script, '"productId": "",', f'"productId": "{PRODUCT_ID}",\n        "versionsService": "{USER_BASE}/versions.json",',
    )
    replace_once(script, '"feedbackUrl", "versionsService",', '"feedbackUrl",')


def extract(repository: Path, tag: str, target: Path) -> None:
    """Extract the docs and the documentation tooling of a tag into an empty directory."""
    archive = subprocess.run(
        ["git", "archive", "--format=tar", tag, *ARCHIVED_PATHS],
        cwd=repository, capture_output=True, timeout=120, check=False,
    )
    if archive.returncode != 0:
        raise OverlayError(f"git archive {tag} failed: {archive.stderr.decode(errors='replace').strip()}")
    with tarfile.open(fileobj=io.BytesIO(archive.stdout)) as bundle:
        bundle.extractall(target, filter="data")


def run_build(root: Path, output: Path) -> int:
    """Run the tag's own site build and pass on its status; an interruption waits for the build to clean up."""
    process = subprocess.Popen([sys.executable, str(root / "build-config/docsite/build-site.py"), "--out", str(output)], cwd=root)

    def forward(_signum: int, _frame: object) -> None:
        raise KeyboardInterrupt()

    previous_term = signal.signal(signal.SIGTERM, forward)
    try:
        return process.wait()
    except KeyboardInterrupt:
        # Ctrl-C reaches the build too; a termination is passed on. Either way the build removes its own scratch.
        if process.poll() is None:
            process.terminate()
        try:
            status = process.wait(timeout=INTERRUPT_GRACE_SECONDS)
        except subprocess.TimeoutExpired:
            process.kill()
            status = process.wait()
        return status if status != 0 else 130
    finally:
        signal.signal(signal.SIGTERM, previous_term)


def build(tag: str, version: str, output: Path, current: str | None) -> int:
    """Extract, overlay and build one archived site; the temporary root is removed on every path."""
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        print(f"build-archive: output directory is not empty: {output}", file=sys.stderr)
        return 1
    repository = Path(__file__).resolve().parents[2]
    work = tempfile.mkdtemp(prefix="xini-docs-archive-")
    try:
        root = Path(work)
        extract(repository, tag, root)
        apply_overlay(root, version, current)
        return run_build(root, output)
    except (OverlayError, OSError, tarfile.TarError, subprocess.TimeoutExpired) as error:
        print(f"build-archive: {error}", file=sys.stderr)
        return 1
    finally:
        shutil.rmtree(work)


def self_test() -> int:
    """Run the overlay on miniature files: a clean one, a missing text, a doubled text and a version mismatch."""
    files = {
        "docs/writerside.cfg": '<ihp>\n    <instance src="xini.tree" web-path="/" version="0.1.1" keymaps-mode="none"/>\n</ihp>\n',
        "docs/v.list": f'<vars>\n    <var name="api" value="{JAVA_BASE}"/>\n</vars>\n',
        "docs/cfg/buildprofiles.xml": (
            f"<buildprofiles>\n    <variables>\n        <web-root>{USER_BASE}</web-root>\n"
            '        <custom-banner bg-theme="default" link="a.html" label="Preview">XINI 0.1.1: text</custom-banner>\n'
            "</variables></buildprofiles>\n"
        ),
        "build-config/docsite/build-site.py": (
            'FORBIDDEN = {\n    "feedbackUrl", "versionsService",\n}\nEXPECTED = {\n        "productId": "",\n}\n'
        ),
    }
    with tempfile.TemporaryDirectory(prefix="xini-docs-archive-selftest-") as temporary:

        def miniature(name: str, changes: dict[str, tuple[str, str]]) -> Path:
            root = Path(temporary) / name
            for relative, text in files.items():
                path = root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                old, new = changes.get(relative, ("", ""))
                path.write_text(text.replace(old, new) if old else text, encoding="utf-8")
            return root

        clean = miniature("clean", {})
        apply_overlay(clean, "0.1.1", None)
        expected = {
            "docs/writerside.cfg": '<instance id="xini" src="xini.tree" web-path="/" version="0.1.1"',
            "docs/v.list": f'value="{JAVA_BASE}/archive/0.1.1"/>',
            "docs/cfg/buildprofiles.xml": f"<variables>\n        <versions-switcher>{USER_BASE}/versions.json</versions-switcher>\n"
            f"        <web-root>{USER_BASE}/archive/0.1.1</web-root>",
            "build-config/docsite/build-site.py": f'"productId": "xini",\n        "versionsService": "{USER_BASE}/versions.json",',
        }
        for relative, text in expected.items():
            if text not in (clean / relative).read_text(encoding="utf-8"):
                raise AssertionError(f"overlay of {relative} lacks {text!r}")
        profile = (clean / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8")
        if 'label="Older version">XINI 0.1.1 documentation. A newer version is available.</custom-banner>' not in profile:
            raise AssertionError(f"overlay banner is wrong: {profile}")
        if '"versionsService",' in (clean / "build-config/docsite/build-site.py").read_text(encoding="utf-8").split("EXPECTED")[0]:
            raise AssertionError("versionsService is still forbidden after the overlay")
        rootless = miniature("rootless", {"docs/cfg/buildprofiles.xml": (f"        <web-root>{USER_BASE}</web-root>\n", "")})
        apply_overlay(rootless, "0.1.1", None)
        rootless_profile = (rootless / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8")
        if "<web-root>" in rootless_profile or f"<versions-switcher>{USER_BASE}/versions.json</versions-switcher>" not in rootless_profile:
            raise AssertionError(f"a profile without web-root was overlaid wrongly: {rootless_profile}")
        current = miniature("current", {})
        apply_overlay(current, "0.1.1", "0.2.0")
        if "XINI 0.1.1 documentation. XINI 0.2.0 is the current version." not in (current / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8"):
            raise AssertionError("overlay banner does not name the current version")
        failing = {
            "missing": ({"docs/v.list": ("/java/aether/xini", "/java/other")}, "0.1.1", "v.list"),
            "doubled": ({"docs/cfg/buildprofiles.xml": ("</variables>", f"<web-root>{USER_BASE}</web-root></variables>")}, "0.1.1", "web-root"),
            "foreign": ({"docs/cfg/buildprofiles.xml": (f"<web-root>{USER_BASE}", "<web-root>https://other.example.org")}, "0.1.1", "web-root"),
            "banner": ({"docs/cfg/buildprofiles.xml": ("</variables>", "<custom-banner>two</custom-banner></variables>")}, "0.1.1", "custom-banner"),
            "script": ({"build-config/docsite/build-site.py": ('"productId": "",', '"productId": "x",')}, "0.1.1", "productId"),
            "version": ({}, "0.1.0", "does not build version 0.1.0"),
        }
        for name, (changes, version, message) in failing.items():
            root = miniature(name, changes)
            try:
                apply_overlay(root, version, None)
            except OverlayError as error:
                if message not in str(error):
                    raise AssertionError(f"{name}: unexpected overlay error {error}") from error
            else:
                raise AssertionError(f"{name}: the overlay was accepted")
        version_root = miniature("untouched", {})
        try:
            apply_overlay(version_root, "0.1.0", None)
        except OverlayError:
            pass
        if (version_root / "docs/v.list").read_text(encoding="utf-8") != files["docs/v.list"]:
            raise AssertionError("a version mismatch changed files before it stopped")
    print("build-archive: self-test passed")
    return 0


def parse_args(arguments: list[str]) -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--tag", help="the release tag whose docs are built, for example v0.1.1")
    parser.add_argument("--version", help="the version that tag documents, for example 0.1.1")
    parser.add_argument("--out", type=Path, help="empty or absent directory that receives site, report.json and build.log")
    parser.add_argument("--current", help="the current version, named in the banner; without it the banner names none")
    parser.add_argument("--self-test", action="store_true", help="run the overlay tests without Writerside")
    options = parser.parse_args(arguments)
    if not options.self_test:
        if not (options.tag and options.version and options.out):
            parser.error("--tag, --version and --out are required")
        for value in (options.version, options.current):
            if value is not None and not VERSION_RE.fullmatch(value):
                parser.error(f"not a version: {value!r}")
    return options


def main(arguments: list[str]) -> int:
    """Build one archived site or run the self-test."""
    options = parse_args(arguments)
    if options.self_test:
        return self_test()
    return build(options.tag, options.version, options.out.resolve(), options.current)


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
