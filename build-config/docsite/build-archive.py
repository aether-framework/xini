#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Build the documentation site of an earlier release from its tag, for the archive of older versions.

Usage:
  build-archive.py --tag TAG --version X.Y.Z --out DIR [--current X.Y.Z]
  build-archive.py --self-test

The tag's own docs and build tooling are extracted into a fresh temporary directory, so the pages and the search
cases fit that version. A small overlay moves the site below archive/X.Y.Z, points its API links at the archived
JavaDoc, joins it to the version switcher, keeps it out of search results without canonicals or a sitemap, and turns
its banner into a note that a newer version exists. A tag that tracks a version list gets the one of this checkout,
where the archived version has its archive address. The tag's build-site.py then builds and checks the site. The
build-site.py of this checkout finally removes the frontend's request to another server, which a tag's own script may
not yet remove, and checks that the site names no unreviewed host.

The command exits with 0 after a clean site, 1 after a failed overlay or build, and 2 for malformed arguments.
"""
from __future__ import annotations

import argparse
import importlib.util
import io
import json
import re
import shutil
import signal
import subprocess
import sys
import tarfile
import tempfile
from pathlib import Path
from types import ModuleType
from urllib.parse import urlsplit

USER_BASE = "https://docs.splatgames.de/user/aether/xini"
JAVA_BASE = "https://docs.splatgames.de/java/aether/xini"
PRODUCT_ID = "xini"
VERSION_RE = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+")
TAG_RE = re.compile(r"v[0-9]+\.[0-9]+\.[0-9]+")
VERSIONS_FILE = "build-config/docsite/versions.json"
# The check of a later build script that reads the product id and the switcher from the docs themselves.
SCRIPT_READS_CONFIG = "def check_config(site: Path, root: Path)"
BANNER_RE = re.compile(r"<custom-banner\b[^>]*>[^<]*</custom-banner>")
ARCHIVED_PATHS = ("docs", "build-config/docsite")
INTERRUPT_GRACE_SECONDS = 120


class OverlayError(Exception):
    """An overlay replacement that did not find its text exactly once."""


def replace_once(name: str, text: str, old: str, new: str) -> str:
    """Replace one exact text, and stop when it is missing or appears more than once."""
    count = text.count(old)
    if count != 1:
        raise OverlayError(f"{name}: expected {old!r} once, found it {count} times")
    return text.replace(old, new)


def replace_pattern_once(name: str, text: str, pattern: re.Pattern[str], new: str) -> str:
    """Replace the one match of a pattern, and stop when it matches zero or several times."""
    matches = pattern.findall(text)
    if len(matches) != 1:
        raise OverlayError(f"{name}: expected one match of {pattern.pattern!r}, found {len(matches)}")
    return pattern.sub(lambda _: new, text)


def banner(version: str, current: str | None) -> str:
    """Return the native banner of an archived site, which links the current documentation."""
    newer = f"XINI {current} is the current version." if current else "A newer version is available."
    return (
        f'<custom-banner bg-theme="default" link="{USER_BASE}/home.html" label="Older version">'
        f"XINI {version} documentation. {newer}</custom-banner>"
    )


def overlay_config(text: str, version: str) -> str:
    """Give the help instance the product id the version switcher asks for, once."""
    instance = re.search(r"<instance\b[^>]*>", text)
    if instance is None or f'version="{version}"' not in instance.group(0):
        found = instance.group(0) if instance else "no <instance>"
        raise OverlayError(f"writerside.cfg: the tag does not build version {version}: {found}")
    if re.search(r'\sid="', instance.group(0)):
        if f' id="{PRODUCT_ID}"' not in instance.group(0):
            raise OverlayError(f"writerside.cfg: the instance has an id other than {PRODUCT_ID}: {instance.group(0)}")
        return text
    return replace_once("writerside.cfg", text, "<instance src=", f'<instance id="{PRODUCT_ID}" src=')


def overlay_variables(text: str, version: str) -> str:
    """Point the API links of the documentation at the archived JavaDoc of its version."""
    archived = f'<var name="api" value="{JAVA_BASE}/archive/{version}"/>'
    if archived in text:
        return text
    return replace_once("v.list", text, f'<var name="api" value="{JAVA_BASE}"/>', archived)


def overlay_profile(text: str, version: str, current: str | None) -> str:
    """Move the site below archive/VERSION, join it to the switcher and keep it out of search results.

    The 0.1 releases name no web-root, no switcher and no sitemap and are already built without index and canonicals;
    a later release names all of them for its current address, and each is set in place.
    """
    name = "buildprofiles.xml"
    switcher = f"<versions-switcher>{USER_BASE}/versions.json</versions-switcher>"
    if "<versions-switcher>" in text:
        text = replace_pattern_once(name, text, re.compile(r"<versions-switcher>[^<]*</versions-switcher>"), switcher)
    else:
        text = replace_once(name, text, "<variables>", f"<variables>\n        {switcher}")
    if "<web-root>" in text:
        text = replace_pattern_once(
            name, text, re.compile(re.escape(f"<web-root>{USER_BASE}") + r"(?:/archive/[0-9.]+)?</web-root>"),
            f"<web-root>{USER_BASE}/archive/{version}</web-root>",
        )
    text = replace_pattern_once(name, text, re.compile(r"<noindex-content>[a-z]+</noindex-content>"), "<noindex-content>true</noindex-content>")
    if "<generate-canonicals>" in text:
        text = replace_pattern_once(
            name, text, re.compile(r"<generate-canonicals>[a-z]+</generate-canonicals>"), "<generate-canonicals>false</generate-canonicals>",
        )
    if "<sitemap" in text:
        text = replace_pattern_once(name, text, re.compile(r"\n[ \t]*<sitemap\b[^>]*/>"), "")
    return replace_pattern_once(name, text, BANNER_RE, banner(version, current))


def overlay_script(text: str) -> str:
    """Let a 0.1 build script accept the product id and the switcher; a later one reads both from the docs itself."""
    if '"productId": "",' in text:
        text = replace_once(
            "build-site.py", text, '"productId": "",', f'"productId": "{PRODUCT_ID}",\n        "versionsService": "{USER_BASE}/versions.json",',
        )
        return replace_once("build-site.py", text, '"feedbackUrl", "versionsService",', '"feedbackUrl",')
    if f'"productId": "{PRODUCT_ID}",\n        "versionsService": "{USER_BASE}/versions.json",' in text or SCRIPT_READS_CONFIG in text:
        return text
    raise OverlayError("build-site.py: neither the 0.1 configuration check nor the check that reads the docs was found")


def apply_overlay(root: Path, version: str, current: str | None, versions: bytes | None) -> None:
    """Rewrite the extracted tag so that its site is built for the archive address of its version.

    Every change is computed before the first file is written, so a failed overlay leaves the tree as it was. Applied
    twice, it changes nothing the second time. A tag that tracks its own version list gets the given one, the list of
    the newest release, in which the archived version has its archive address.
    """
    changes = {
        "docs/writerside.cfg": lambda text: overlay_config(text, version),
        "docs/v.list": lambda text: overlay_variables(text, version),
        "docs/cfg/buildprofiles.xml": lambda text: overlay_profile(text, version, current),
        "build-config/docsite/build-site.py": overlay_script,
    }
    written = {relative: change((root / relative).read_text(encoding="utf-8")) for relative, change in changes.items()}
    list_path = root / VERSIONS_FILE
    if list_path.exists() and versions is None:
        raise OverlayError(f"{VERSIONS_FILE}: the tag tracks a version list, but none was given to replace it")
    for relative, text in written.items():
        (root / relative).write_text(text, encoding="utf-8")
    if list_path.exists() and versions is not None:
        list_path.write_bytes(versions)


def extract(repository: Path, tag: str, target: Path) -> None:
    """Extract the docs and the documentation tooling of a tag into an empty directory."""
    archive = subprocess.run(
        ["git", "archive", "--format=tar", tag, "--", *ARCHIVED_PATHS],
        cwd=repository, capture_output=True, timeout=120, check=False,
    )
    if archive.returncode != 0:
        raise OverlayError(f"git archive {tag} failed: {archive.stderr.decode(errors='replace').strip()}")
    with tarfile.open(fileobj=io.BytesIO(archive.stdout)) as bundle:
        bundle.extractall(target, filter="data")


def interrupt(_signum: int, _frame: object) -> None:
    """Turn a termination into the same interruption as Ctrl-C, so that the temporary root is removed."""
    raise KeyboardInterrupt()


def run_build(root: Path, output: Path) -> int:
    """Run the tag's own site build and pass on its status; an interruption waits for the build to clean up."""
    process = subprocess.Popen([sys.executable, str(root / "build-config/docsite/build-site.py"), "--out", str(output)], cwd=root)
    try:
        return process.wait()
    except KeyboardInterrupt:
        # Ctrl-C reaches the build too; a termination is passed on. Further interruptions are ignored until the build
        # has removed its own scratch, so that the temporary root is never deleted under a running build.
        previous = {number: signal.signal(number, signal.SIG_IGN) for number in (signal.SIGINT, signal.SIGTERM)}
        try:
            if process.poll() is None:
                process.terminate()
            try:
                status = process.wait(timeout=INTERRUPT_GRACE_SECONDS)
            except subprocess.TimeoutExpired:
                process.kill()
                status = process.wait()
        finally:
            for number, handler in previous.items():
                signal.signal(number, handler)
        return status if status != 0 else 130


def finish_site(repository: Path, site: Path) -> int:
    """Remove the frontend's webinar request with this checkout's build step and check the site for other servers.

    A tag's own build may already have removed the request; the step then leaves the frontend as it is. The status is
    0 for a clean site and 1 when the frontend has changed or a script names an unreviewed host.
    """
    script = load_module(repository / "build-config/docsite/build-site.py", "checkout_build_site")
    try:
        script.neutralise_webinars(site)
    except (ValueError, OSError) as error:
        print(f"build-archive: {error}", file=sys.stderr)
        return 1
    findings = script.check_fetch_hosts(site, script.bundle_hosts(repository))
    for check, message in findings:
        print(f"build-archive: {check}: {message}", file=sys.stderr)
    return 1 if findings else 0


def build(tag: str, version: str, output: Path, current: str | None) -> int:
    """Extract, overlay and build one archived site; the temporary root is removed on every path."""
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        print(f"build-archive: output directory is not empty: {output}", file=sys.stderr)
        return 1
    repository = Path(__file__).resolve().parents[2]
    versions = (repository / VERSIONS_FILE).read_bytes()
    previous_term = signal.signal(signal.SIGTERM, interrupt)
    try:
        work = tempfile.mkdtemp(prefix="xini-docs-archive-")
        try:
            root = Path(work)
            extract(repository, tag, root)
            apply_overlay(root, version, current, versions)
            status = run_build(root, output)
            return status if status != 0 else finish_site(repository, output / "site")
        except (OverlayError, OSError, tarfile.TarError, subprocess.TimeoutExpired) as error:
            print(f"build-archive: {error}", file=sys.stderr)
            return 1
        finally:
            shutil.rmtree(work)
    except KeyboardInterrupt:
        print("build-archive: interrupted", file=sys.stderr)
        return 130
    finally:
        signal.signal(signal.SIGTERM, previous_term)


def load_module(path: Path, name: str) -> ModuleType:
    """Load a build script from a file, for the self-test that checks an overlaid tree with its own checks."""
    spec = importlib.util.spec_from_file_location(name, path)
    if spec is None or spec.loader is None:
        raise AssertionError(f"cannot load {path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def copy_current_tree(repository: Path, target: Path) -> None:
    """Copy the tracked docs and documentation tooling of the working tree, as a later release tag would hold them."""
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--", *ARCHIVED_PATHS], cwd=repository, capture_output=True, timeout=60, check=True,
    )
    for relative in filter(None, listed.stdout.decode("utf-8").split("\0")):
        source = repository / relative
        if source.is_file():
            (target / relative).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target / relative)


def self_test_current_tree(repository: Path, temporary: Path) -> None:
    """Overlay a copy of the current tree and check it with its own build script, as a later archive build would."""
    root = temporary / "current-tree"
    copy_current_tree(repository, root)
    version = re.search(r'<instance\b[^>]*\sversion="([^"]+)"', (root / "docs/writerside.cfg").read_text(encoding="utf-8"))
    if version is None:
        raise AssertionError("the current writerside.cfg names no version")
    built = version.group(1)
    # The list of a later release: the built version moved below archive/, a newer one is current.
    entries = json.loads((root / VERSIONS_FILE).read_text(encoding="utf-8"))
    entries = [{**entry, "isCurrent": False} for entry in entries if entry["version"] != built]
    entries += [
        {"version": built, "url": f"{urlsplit(USER_BASE).path}/archive/{built}/", "isCurrent": False},
        {"version": "99.0.0", "url": f"{urlsplit(USER_BASE).path}/", "isCurrent": True},
    ]
    versions = (json.dumps(entries, indent=2) + "\n").encode("utf-8")
    try:
        apply_overlay(root, built, None, None)
    except OverlayError as error:
        if VERSIONS_FILE not in str(error):
            raise AssertionError(f"a tree with a version list was overlaid without one: {error}") from error
    else:
        raise AssertionError("a tree with a version list was overlaid without one")
    apply_overlay(root, built, "99.0.0", versions)
    snapshot = {path: path.read_bytes() for path in sorted(root.rglob("*")) if path.is_file()}
    apply_overlay(root, built, "99.0.0", versions)
    if snapshot != {path: path.read_bytes() for path in sorted(root.rglob("*")) if path.is_file()}:
        raise AssertionError("a second overlay of the current tree changed it")
    profile = (root / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8")
    if profile.count("<versions-switcher>") != 1 or "<sitemap" in profile:
        raise AssertionError(f"the overlaid current profile is wrong: {profile}")
    script = load_module(root / "build-config/docsite/build-site.py", "overlaid_build_site")
    checks = {
        "versions": script.check_versions(root, None),
        "profile": script.check_archive_profile(root, True),
    }
    if any(checks.values()):
        raise AssertionError(f"the overlaid current tree fails its own checks: {checks}")
    if script.is_current_version(root):
        raise AssertionError("the overlaid current tree is still built as the current version")
    if script.published_base(root) != f"{USER_BASE}/archive/{built}":
        raise AssertionError(f"the overlaid current tree is published at {script.published_base(root)}")
    if script.instance_attributes(root).get("id") != PRODUCT_ID or script.versions_service(root) != f"{USER_BASE}/versions.json":
        raise AssertionError("the overlaid current tree lost its product id or its switcher")


def self_test_finish_site(repository: Path, temporary: Path) -> None:
    """Check that a built archive loses the webinar request once and fails on an unknown frontend or host."""
    script = load_module(repository / "build-config/docsite/build-site.py", "finish_build_site")
    site = temporary / "finished-site"
    (site / "frontend").mkdir(parents=True)
    app = site / "frontend/app.js"
    app.write_text("var a=1;" + script.WEBINAR_REQUEST, encoding="utf-8")
    if finish_site(repository, site) != 0 or "resources.jetbrains" in app.read_text(encoding="utf-8"):
        raise AssertionError("a built archive kept its webinar request")
    patched = app.read_text(encoding="utf-8")
    if finish_site(repository, site) != 0 or app.read_text(encoding="utf-8") != patched:
        raise AssertionError("a site whose own build removed the request was not accepted unchanged")
    for text in ("var a=1;", 'var a=1;c="";return(0,e.useEffect)((function(){!1?(l(!0),fetch("https://cdn.example.org/")'):
        app.write_text(text, encoding="utf-8")
        if finish_site(repository, site) != 1:
            raise AssertionError(f"an archive with an unknown frontend or host was accepted: {text!r}")


def self_test() -> int:
    """Run the overlay on miniature 0.1 files and on a copy of the current tree, without Writerside."""
    files = {
        "docs/writerside.cfg": '<ihp>\n    <instance src="xini.tree" web-path="/" version="0.1.1" keymaps-mode="none"/>\n</ihp>\n',
        "docs/v.list": f'<vars>\n    <var name="api" value="{JAVA_BASE}"/>\n</vars>\n',
        "docs/cfg/buildprofiles.xml": (
            f"<buildprofiles>\n    <variables>\n        <noindex-content>true</noindex-content>\n"
            f"        <web-root>{USER_BASE}</web-root>\n"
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
        apply_overlay(clean, "0.1.1", None, None)
        expected = {
            "docs/writerside.cfg": '<instance id="xini" src="xini.tree" web-path="/" version="0.1.1"',
            "docs/v.list": f'value="{JAVA_BASE}/archive/0.1.1"/>',
            "docs/cfg/buildprofiles.xml": f"<variables>\n        <versions-switcher>{USER_BASE}/versions.json</versions-switcher>\n"
            f"        <noindex-content>true</noindex-content>\n        <web-root>{USER_BASE}/archive/0.1.1</web-root>",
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
        overlaid = {relative: (clean / relative).read_bytes() for relative in files}
        apply_overlay(clean, "0.1.1", None, None)
        if overlaid != {relative: (clean / relative).read_bytes() for relative in files}:
            raise AssertionError("a second overlay of a 0.1 tree changed it")
        rootless = miniature("rootless", {"docs/cfg/buildprofiles.xml": (f"        <web-root>{USER_BASE}</web-root>\n", "")})
        apply_overlay(rootless, "0.1.1", None, None)
        rootless_profile = (rootless / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8")
        if "<web-root>" in rootless_profile or f"<versions-switcher>{USER_BASE}/versions.json</versions-switcher>" not in rootless_profile:
            raise AssertionError(f"a profile without web-root was overlaid wrongly: {rootless_profile}")
        current = miniature("current", {})
        apply_overlay(current, "0.1.1", "0.2.0", None)
        if "XINI 0.1.1 documentation. XINI 0.2.0 is the current version." not in (current / "docs/cfg/buildprofiles.xml").read_text(encoding="utf-8"):
            raise AssertionError("overlay banner does not name the current version")
        failing = {
            "missing": ({"docs/v.list": ("/java/aether/xini", "/java/other")}, "0.1.1", "v.list"),
            "doubled": ({"docs/cfg/buildprofiles.xml": ("</variables>", f"<web-root>{USER_BASE}</web-root></variables>")}, "0.1.1", "web-root"),
            "foreign": ({"docs/cfg/buildprofiles.xml": (f"<web-root>{USER_BASE}", "<web-root>https://other.example.org")}, "0.1.1", "web-root"),
            "banner": ({"docs/cfg/buildprofiles.xml": ("</variables>", "<custom-banner>two</custom-banner></variables>")}, "0.1.1", "custom-banner"),
            "noindex": ({"docs/cfg/buildprofiles.xml": ("<noindex-content>true</noindex-content>", "")}, "0.1.1", "noindex-content"),
            "script": ({"build-config/docsite/build-site.py": ('"productId": "",', '"productId": "x",')}, "0.1.1", "build-site.py"),
            "id": ({"docs/writerside.cfg": ("<instance src=", '<instance id="other" src=')}, "0.1.1", "id other than"),
            "version": ({}, "0.1.0", "does not build version 0.1.0"),
        }
        for name, (changes, version, message) in failing.items():
            root = miniature(name, changes)
            before = {relative: (root / relative).read_bytes() for relative in files}
            try:
                apply_overlay(root, version, None, None)
            except OverlayError as error:
                if message not in str(error):
                    raise AssertionError(f"{name}: unexpected overlay error {error}") from error
            else:
                raise AssertionError(f"{name}: the overlay was accepted")
            if before != {relative: (root / relative).read_bytes() for relative in files}:
                raise AssertionError(f"{name}: a failed overlay changed files before it stopped")
        self_test_current_tree(Path(__file__).resolve().parents[2], Path(temporary))
        self_test_finish_site(Path(__file__).resolve().parents[2], Path(temporary))
    if parse_tag("v0.1.1") != "v0.1.1" or any(parse_tag(tag) for tag in ("0.1.1", "v0.1", "--output=x", "v0.1.1^{}", "v0.1.1\n")):
        raise AssertionError("the tag pattern accepts or rejects the wrong names")
    print("build-archive: self-test passed")
    return 0


def parse_tag(tag: str) -> str | None:
    """Return a release tag of the form vX.Y.Z, or None for anything else, which git could read as an option."""
    return tag if TAG_RE.fullmatch(tag) else None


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
        if parse_tag(options.tag) is None:
            parser.error(f"not a release tag of the form vX.Y.Z: {options.tag!r}")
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
