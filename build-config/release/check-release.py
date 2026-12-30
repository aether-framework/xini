#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Build and check everything an XINI release contains, without releasing anything.

Run the full gate first: this command builds the release artifacts with the tests skipped. It checks the documentation,
the artifacts, the aggregated JavaDoc and the links into it, builds the documentation site, and prints what is left to
the owner. It never installs, deploys, signs or publishes anything and reads no key, token or settings file.

Usage:
  check-release.py [--skip-site] [--keep]
  check-release.py --self-test

A finding is printed as `step: path: message`. The command stops after the first step with findings.

The command exits with 0 after every selected check passed, 1 after findings, and 2 for malformed arguments or an
environment it cannot run in. A termination signal (SIGTERM, SIGINT, SIGHUP) stops the running step and exits with
128 plus the signal number.
"""
from __future__ import annotations

import argparse
from collections.abc import Callable, Iterator
from contextlib import contextmanager, redirect_stderr, redirect_stdout
from dataclasses import dataclass
from html import unescape
from html.parser import HTMLParser
import io
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from urllib.parse import unquote
import xml.etree.ElementTree as ET
import zipfile
import zlib

SNIPPETS_TIMEOUT_SECONDS = 60
PAGES_TIMEOUT_SECONDS = 120
# These bounds end a hang. They leave a slow machine, such as a hosted runner, enough time.
MAVEN_TIMEOUT_SECONDS = 1_800
SITE_TIMEOUT_SECONDS = 1_800
GIT_TIMEOUT_SECONDS = 30
# The site builder stops a process group of its own on SIGTERM, which takes it up to 20 seconds.
STOP_GRACE_SECONDS = 30
POLL_SECONDS = 0.05

PROJECT_GROUP = "de.splatgames.aether.xini"
CENTRAL_PLUGIN = "central-publishing-maven-plugin"
# The modules whose self-contained jar is attached beside the ordinary one.
ALL_JAR_MODULES = ("xini-cli", "xini-lsp")
# The modules every release has: the facade and the two with a self-contained jar.
REQUIRED_MODULES = ("xini", *ALL_JAR_MODULES)
# Published modules whose main jar legitimately holds no class. None does today; name one here when it is meant.
CLASSLESS_MODULES: tuple[str, ...] = ()
# Packages that the self-contained jar must carry classes of: the framework and the first layer module.
FRAMEWORK_PACKAGE = "de/splatgames/aether/nodes/"
SYNTAX_PACKAGE = "de/splatgames/aether/xini/syntax/"
APIDOCS = "target/reports/apidocs"
MAVEN = [
    "mvn", "-B", "-Daether.syncContext.named.factory=file-lock", "-Daether.syncContext.named.nameMapper=file-gav",
]

API_LINK_RE = re.compile(r"""%api%([^"'<>\s]*)""")
SNAPSHOT_RE = re.compile(r"\d-SNAPSHOT\b")
# Files that keep the version of their time.
SNAPSHOT_EXCLUSIONS = ("ai-docs/", "build-config/implementation/")

# The signal that asked this run to stop. The handler only records it, so no cleanup is ever cut short.
stop_signal: int | None = None


class Stopped(Exception):
    """Ends the run after a termination signal."""


@dataclass(frozen=True)
class Step:
    """One step: a bounded command, a check that returns findings, or the command followed by the check."""

    name: str
    command: list[str] | None = None
    timeout: float = 0
    check: Callable[[], list[str]] | None = None


def repository_root() -> Path:
    """Return the project root containing this script."""
    return Path(__file__).resolve().parents[2]


def report(message: str) -> None:
    """Print one line at once, so that output and errors keep their order in a log."""
    print(message, flush=True)


def report_error(message: str) -> None:
    """Print one line to the error stream."""
    print(message, file=sys.stderr, flush=True)


# --- Processes -------------------------------------------------------------------------------------------------------


def record_signal(signum: int, frame: object) -> None:
    """Remember the first termination signal; the waiting loops act on it."""
    del frame
    global stop_signal
    if stop_signal is None:
        stop_signal = signum


def exit_awaited(process: subprocess.Popen[bytes], timeout: float, stoppable: bool) -> bool:
    """Wait for a process to exit without reaping it, and return whether it did before the bound or a signal."""
    deadline = time.monotonic() + timeout
    while os.waitid(os.P_PID, process.pid, os.WEXITED | os.WNOHANG | os.WNOWAIT) is None:
        if time.monotonic() >= deadline or (stoppable and stop_signal is not None):
            return False
        time.sleep(POLL_SECONDS)
    return True


def stop_process_group(process: subprocess.Popen[bytes], grace: float = STOP_GRACE_SECONDS) -> None:
    """Terminate and then kill exactly one child process group, and reap its leader.

    The leader is reaped last: until then its process id, which is also the id of the group, cannot be given to another
    process.
    """
    os.killpg(process.pid, signal.SIGTERM)
    exit_awaited(process, grace, stoppable=False)
    os.killpg(process.pid, signal.SIGKILL)
    process.wait(timeout=10)


def run_bounded(
    command: list[str],
    cwd: Path,
    timeout: float,
    log: Path,
    environment: dict[str, str] | None = None,
    grace: float = STOP_GRACE_SECONDS,
) -> str | None:
    """Run one command in a process group of its own and return what went wrong, or nothing after success."""
    with log.open("wb") as stream:
        try:
            process = subprocess.Popen(
                command, cwd=cwd, env=environment, stdin=subprocess.DEVNULL, stdout=stream, stderr=subprocess.STDOUT,
                start_new_session=True,
            )
        except OSError as error:
            return f"cannot start: {error}"
        if not exit_awaited(process, timeout, stoppable=True):
            stop_process_group(process, grace)
            if stop_signal is not None:
                raise Stopped()
            return f"exceeded {timeout:g} s"
        # A step that ended by itself may have left children behind; the group goes with the step. The leader is not
        # reaped yet, so its process id still names this group and no other.
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        status = process.wait()
    return None if status == 0 else f"exited with status {status}"


def print_log_tail(log: Path) -> None:
    """Print the last forty lines of a failed command log."""
    lines = log.read_text(encoding="utf-8", errors="replace").splitlines()
    if lines:
        report_error("--- command log (last 40 lines) ---")
        report_error("\n".join(lines[-40:]))


def run_step(step: Step, root: Path, scratch: Path) -> bool:
    """Run and report one step."""
    started = time.monotonic()
    findings: list[str] = []
    if step.command is not None:
        environment = {"MAVEN_OPTS": "-Xmx2g", **os.environ}
        log = scratch / f"{step.name}.log"
        problem = run_bounded(step.command, root, step.timeout, log, environment)
        if problem is not None:
            print_log_tail(log)
            findings.append(f"{step.name}: {step.command[0]}: {problem}")
    if not findings and step.check is not None:
        findings = step.check()
    if stop_signal is not None:
        raise Stopped()
    elapsed = time.monotonic() - started
    for finding in findings:
        report_error(finding)
    if findings:
        report_error(f"check-release: {step.name}: FAILED ({elapsed:.1f} s)")
        return False
    report(f"check-release: {step.name}: ok ({elapsed:.1f} s)")
    return True


# --- POMs ------------------------------------------------------------------------------------------------------------


def local_name(tag: str) -> str:
    """Return an XML tag without its optional namespace."""
    return tag.rsplit("}", 1)[-1]


def child(element: ET.Element | None, *names: str) -> ET.Element | None:
    """Follow the first direct child of each local name."""
    for name in names:
        if element is None:
            return None
        element = next((item for item in element if local_name(item.tag) == name), None)
    return element


def children(element: ET.Element | None, name: str) -> list[ET.Element]:
    """Return every direct child with a local name."""
    return [] if element is None else [item for item in element if local_name(item.tag) == name]


def child_text(element: ET.Element | None, *names: str) -> str | None:
    """Return the stripped text of a nested child, or nothing when it is absent or blank."""
    found = child(element, *names)
    return None if found is None or found.text is None else found.text.strip() or None


def parse_pom(path: Path) -> ET.Element:
    """Parse one POM of the project and return its project element."""
    try:
        return ET.parse(path).getroot()
    except (OSError, ET.ParseError) as error:
        raise ValueError(f"cannot parse {path}: {error}") from error


def publication_exclusions(project: ET.Element) -> set[str]:
    """Return the artifact ids the release profile's publishing plugin leaves out."""
    return {
        item.text.strip()
        for profile in children(child(project, "profiles"), "profile") if child_text(profile, "id") == "release"
        for plugin in children(child(profile, "build", "plugins"), "plugin")
        if child_text(plugin, "artifactId") == CENTRAL_PLUGIN
        for item in children(child(plugin, "configuration", "excludeArtifacts"), "excludeArtifact")
        if item.text is not None and item.text.strip()
    }


def published_jar_modules(root: Path) -> list[tuple[str, str, ET.Element]]:
    """Return directory, artifact id and POM of every published jar module in reactor order."""
    project = parse_pom(root / "pom.xml")
    excluded = publication_exclusions(project)
    result: list[tuple[str, str, ET.Element]] = []
    for module in children(child(project, "modules"), "module"):
        name = (module.text or "").strip()
        pom = parse_pom(root / name / "pom.xml")
        artifact = child_text(pom, "artifactId") or name
        if artifact not in excluded and (child_text(pom, "packaging") or "jar") == "jar":
            result.append((name, artifact, pom))
    return result


# --- Artifacts -------------------------------------------------------------------------------------------------------


def jar_problem(path: Path) -> str | None:
    """Return why a path is no readable jar with content, or nothing when it is one."""
    if not path.is_file():
        return "is missing"
    if path.stat().st_size == 0:
        return "is empty"
    try:
        with zipfile.ZipFile(path) as archive:
            damaged = archive.testzip()
            if damaged is not None:
                return f"is corrupt: {damaged}"
            return None if archive.namelist() else "is empty"
    except (OSError, EOFError, RuntimeError, zipfile.BadZipFile, zlib.error) as error:
        return f"is corrupt: {error}"


def jar_entries(path: Path) -> list[str]:
    """Return the entry names of a valid jar."""
    with zipfile.ZipFile(path) as archive:
        return archive.namelist()


def manifest_value(path: Path, name: str) -> str | None:
    """Return one main attribute of a valid jar's manifest, or nothing without a readable manifest or attribute."""
    try:
        with zipfile.ZipFile(path) as archive:
            text = archive.read("META-INF/MANIFEST.MF").decode("utf-8", errors="strict")
    except (KeyError, UnicodeError):
        return None
    main_section = text.replace("\r\n", "\n").replace("\n ", "").split("\n\n", 1)[0]
    for line in main_section.split("\n"):
        key, separator, value = line.partition(":")
        if separator and key.lower() == name.lower():
            return value.strip() or None
    return None


def expected_module_name(artifact: str) -> str:
    """Return the module name of a published artifact: the facade alone carries the group, the rest sits below it."""
    return PROJECT_GROUP if artifact == "xini" else f"{PROJECT_GROUP}.{artifact.removeprefix('xini-')}"


def managed_artifacts(root: Path) -> set[str]:
    """Return the artifact ids the bill of materials manages."""
    bom = parse_pom(root / "xini-bom/pom.xml")
    return {
        name for dependency in children(child(bom, "dependencyManagement", "dependencies"), "dependency")
        if (name := child_text(dependency, "artifactId")) is not None
    }


def skipped_api_modules(modules: list[tuple[str, str, ET.Element]]) -> list[str]:
    """Return the published modules whose API comparison is switched off."""
    return [name for name, _, pom in modules if child_text(pom, "properties", "japicmp.skip") == "true"]


def artifact_findings(root: Path) -> list[str]:
    """Return the findings of every published module's jars and of its API comparison."""
    findings: list[str] = []
    root_version = child_text(parse_pom(root / "pom.xml"), "version")
    modules = published_jar_modules(root)
    if not modules:
        return ["artifacts: pom.xml: no published jar module"]
    published = {artifact for _, artifact, _ in modules}
    absent = [name for name in REQUIRED_MODULES if name not in published]
    findings.extend(f"artifacts: {name}: is not a published module" for name in absent)
    try:
        managed = managed_artifacts(root)
    except ValueError as error:
        findings.append(f"artifacts: xini-bom/pom.xml: {error}")
        managed = published
    findings.extend(
        f"artifacts: xini-bom/pom.xml: {name} is managed but no published jar module"
        for name in sorted(managed - published - set(absent))
    )
    findings.extend(
        f"artifacts: {name}: is published but not managed in xini-bom/pom.xml" for name in sorted(published - managed)
    )
    counted: dict[str, int] = {}
    for _, artifact, _ in modules:
        counted[artifact] = counted.get(artifact, 0) + 1
    findings.extend(
        f"artifacts: {name}: is published by {count} modules" for name, count in counted.items() if count > 1
    )
    if len(skipped_api_modules(modules)) == len(modules):
        findings.append("artifacts: pom.xml: the API comparison is skipped for every published module")
    names: dict[str, str] = {}

    for module, artifact, pom in modules:
        version = child_text(pom, "version") or child_text(pom, "parent", "version") or root_version
        base = f"{module}/target/{artifact}-{version}"
        usable: dict[str, Path] = {}
        suffixes = ["", "-sources", "-javadoc", *(["-all"] if artifact in ALL_JAR_MODULES else [])]
        for suffix in suffixes:
            problem = jar_problem(root / f"{base}{suffix}.jar")
            if problem is None:
                usable[suffix] = root / f"{base}{suffix}.jar"
            else:
                findings.append(f"artifacts: {base}{suffix}.jar: {problem}")
        if "" in usable:
            name = manifest_value(usable[""], "Automatic-Module-Name")
            if name != expected_module_name(artifact):
                findings.append(f"artifacts: {base}.jar: wrong or missing Automatic-Module-Name: {name}")
            elif name in names:
                findings.append(
                    f"artifacts: {base}.jar: Automatic-Module-Name {name} is also the name of {names[name]}"
                )
            else:
                names[name] = artifact
            classes = [item for item in jar_entries(usable[""]) if item.endswith(".class")]
            if artifact not in CLASSLESS_MODULES and not classes:
                findings.append(f"artifacts: {base}.jar: contains no class")
        if "-sources" in usable and not any(name.endswith(".java") for name in jar_entries(usable["-sources"])):
            findings.append(f"artifacts: {base}-sources.jar: contains no .java file")
        if "-javadoc" in usable and "index.html" not in jar_entries(usable["-javadoc"]):
            findings.append(f"artifacts: {base}-javadoc.jar: contains no index.html")
        if "-all" in usable:
            main_class = manifest_value(usable["-all"], "Main-Class")
            if main_class is None or main_class.replace(".", "/") + ".class" not in jar_entries(usable["-all"]):
                findings.append(f"artifacts: {base}-all.jar: wrong or missing Main-Class: {main_class}")
            for label, package in (("the framework", FRAMEWORK_PACKAGE), ("xini-syntax", SYNTAX_PACKAGE)):
                entries = jar_entries(usable["-all"])
                if not any(item.startswith(package) and item.endswith(".class") for item in entries):
                    findings.append(f"artifacts: {base}-all.jar: contains no class of {label}")
        if child_text(pom, "properties", "japicmp.skip") != "true":
            diff = root / module / "target/japicmp/api-self-check.diff"
            if not diff.is_file() or "No changes." not in diff.read_text(encoding="utf-8", errors="replace"):
                findings.append(f"artifacts: {diff.relative_to(root)}: is missing or reports changes")
    return findings


def artifacts_step(root: Path) -> list[str]:
    """Check the artifacts and say which modules go without an API comparison."""
    findings = artifact_findings(root)
    skipped = skipped_api_modules(published_jar_modules(root))
    if skipped:
        report(f"check-release: API comparison is skipped for: {', '.join(skipped)}")
    return findings


# --- Links into the JavaDoc ------------------------------------------------------------------------------------------


class IdCollector(HTMLParser):
    """Collects the ids of one HTML page."""

    def __init__(self) -> None:
        """Start without ids."""
        super().__init__(convert_charrefs=True)
        self.ids: set[str] = set()

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        """Record the id of one element."""
        del tag
        self.ids.update(value for name, value in attrs if name == "id" and value)


def page_ids(page: Path) -> set[str]:
    """Return every id of one HTML page."""
    collector = IdCollector()
    collector.feed(page.read_text(encoding="utf-8", errors="replace"))
    collector.close()
    return collector.ids


def javadoc_link_findings(docs: Path, apidocs: Path) -> list[str]:
    """Return a finding for every `%api%` link of the documentation that leads to no page or anchor of the JavaDoc."""
    if not apidocs.is_dir() or not any(apidocs.iterdir()):
        return [f"javadoc: {apidocs}: the aggregated JavaDoc is missing or empty"]
    sources = [path for name in ("topics", "cfg") for path in sorted((docs / name).rglob("*")) if path.is_file()]
    if (docs / "v.list").is_file():
        sources.append(docs / "v.list")

    findings: list[str] = []
    ids: dict[Path, set[str]] = {}
    links = 0
    base = apidocs.resolve()
    for source in sources:
        for number, line in enumerate(source.read_text(encoding="utf-8", errors="replace").splitlines(), start=1):
            for match in API_LINK_RE.finditer(line):
                links += 1
                where = f"javadoc: {source.relative_to(docs.parent)}:{number}"
                raw_path, _, raw_fragment = unescape(match.group(1)).partition("#")
                path, fragment = unquote(raw_path.partition("?")[0]), unquote(raw_fragment)
                if "\0" in path or (path and not path.startswith("/")):
                    findings.append(f"{where}: malformed link {match.group(0)}")
                    continue
                page = (base / path.lstrip("/")).resolve()
                if page.is_dir():
                    page /= "index.html"
                if not page.is_relative_to(base) or not page.is_file():
                    findings.append(f"{where}: no such page: {match.group(0)}")
                    continue
                if fragment:
                    if page not in ids:
                        ids[page] = page_ids(page)
                    if fragment not in ids[page]:
                        findings.append(f"{where}: no such anchor: {match.group(0)}")
    if links == 0:
        findings.append(f"javadoc: {docs.name}: contains no %api% link")
    return findings


def apidocs_findings(root: Path) -> list[str]:
    """Return what is wrong with the aggregated JavaDoc as a whole.

    That is a missing start page, an internal package, and a published module without a page.
    """
    apidocs = root / APIDOCS
    if not apidocs.is_dir() or not any(apidocs.iterdir()):
        return []
    findings: list[str] = []
    if not (apidocs / "index.html").is_file():
        findings.append(f"javadoc: {APIDOCS}/index.html: is missing")
    findings.extend(
        f"javadoc: {path.relative_to(root)}: documents an internal package"
        for path in sorted(apidocs.rglob("internal")) if path.is_dir()
    )
    for _, artifact, _ in published_jar_modules(root):
        page = apidocs / expected_module_name(artifact).replace(".", "/") / "package-summary.html"
        if not page.is_file():
            findings.append(f"javadoc: {page.relative_to(root)}: no page of the published module {artifact}")
    return findings


# --- What is left to the owner ---------------------------------------------------------------------------------------


def snapshot_places(root: Path) -> list[str]:
    """Return `path:line` of every snapshot version in a tracked file, or raise when git cannot list the files."""
    listed = subprocess.run(
        ["git", "ls-files", "-z", "--", "."], cwd=root, capture_output=True, timeout=GIT_TIMEOUT_SECONDS, check=True,
    )
    places: list[str] = []
    for name in sorted(os.fsdecode(item) for item in listed.stdout.split(b"\0") if item):
        path = root / name
        if name.startswith(SNAPSHOT_EXCLUSIONS) or path.is_symlink() or not path.is_file():
            continue
        lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
        places.extend(f"{name}:{number}" for number, line in enumerate(lines, start=1) if SNAPSHOT_RE.search(line))
    return places


def owner_actions(root: Path) -> list[str]:
    """Return the actions this run leaves to the owner; none of them is a failure."""
    actions: list[str] = []
    try:
        places = snapshot_places(root)
        actions.extend(f"{place}: snapshot version; replace it where it is the current one" for place in places)
    except (OSError, subprocess.SubprocessError) as error:
        actions.append(f"look for snapshot versions by hand, git did not list the files: {error}")
    actions.append("publish Aether Nodes on Maven Central first; until then no build outside this machine can pass")
    if (root / "build-config/install-nodes.sh").is_file():
        actions.append("build-config/install-nodes.sh: remove it and its mentions when XINI has its own repository")
    if (root / ".github/workflows").is_dir():
        actions.append(".github/workflows: active from the first push; give every job a timeout-minutes")
    for path in sorted((root / "xini-conformance/src/test/resources").rglob("provisional.tsv")):
        actions.append(f"{path.relative_to(root)}: confirm the provisional cases on Windows")
    for path in sorted((root / "xini-benchmarks/results").glob("*-provisional.json")):
        actions.append(f"{path.relative_to(root)}: repeat the measurement on a quiet machine or leave it out")
    actions.append("decide which files stay out of the public repository")
    actions.append("sign the artifacts (skipped here)")
    actions.append("inspect the publication bundle (-DskipPublishing=true) and publish it")
    actions.append(
        "publish the documentation site and the aggregated JavaDoc at the addresses of docs/v.list, keeping their archive/ folders;"
        " build-config/docsite/build-archive.py builds the site of the previous release for archive/<version>;"
        " .github/RELEASING.md lists the files that name the version"
    )
    return actions


# --- The run ---------------------------------------------------------------------------------------------------------


def release_steps(root: Path, scratch: Path, skip_site: bool) -> list[Step]:
    """Return the steps in their order.

    The release profile cleans the root's `target`, so the JavaDoc that is checked is built after it.
    """
    docsite = "build-config/docsite"
    steps = [
        Step("snippets", [sys.executable, f"{docsite}/extract-snippets.py", "--check"], SNIPPETS_TIMEOUT_SECONDS),
        Step("pages", [sys.executable, f"{docsite}/check-pages.py"], PAGES_TIMEOUT_SECONDS),
        Step(
            "release-profile",
            [*MAVEN, "-Prelease,api-self-check", "-DskipTests", "-Dgpg.skip=true", "clean", "verify"],
            MAVEN_TIMEOUT_SECONDS,
        ),
        Step("artifacts", check=lambda: artifacts_step(root)),
        Step(
            "javadoc", [*MAVEN, "-Pjavadoc-site", "validate"], MAVEN_TIMEOUT_SECONDS,
            lambda: apidocs_findings(root) + javadoc_link_findings(root / "docs", root / APIDOCS),
        ),
    ]
    if not skip_site:
        command = [sys.executable, f"{docsite}/build-site.py", "--lock-wait", "0", "--out", str(scratch / "site")]
        steps.append(Step("site", command, SITE_TIMEOUT_SECONDS))
    return steps


def missing_tools(skip_site: bool) -> list[str]:
    """Return the programs the selected steps need and the search path does not hold."""
    tools = ["git", "mvn", *([] if skip_site else ["node", "writerside"])]
    return [tool for tool in tools if shutil.which(tool) is None]


def parse_arguments(arguments: list[str]) -> argparse.Namespace:
    """Parse the command line."""
    parser = argparse.ArgumentParser(description="Build and check everything a release contains; publish nothing.")
    parser.add_argument("--skip-site", action="store_true", help="skip only the build of the documentation site")
    parser.add_argument("--keep", action="store_true", help="keep the temporary directory with the logs and the site")
    parser.add_argument("--self-test", action="store_true", help="run the tests of this script and exit")
    parsed = parser.parse_args(arguments)
    if parsed.self_test and (parsed.skip_site or parsed.keep):
        parser.error("--self-test cannot be combined with --skip-site or --keep")
    return parsed


def main(arguments: list[str]) -> int:
    """Run the selected checks and return the documented exit status."""
    options = parse_arguments(arguments)
    if options.self_test:
        return self_test()
    missing = missing_tools(options.skip_site)
    if missing:
        report_error(f"check-release: not on the search path: {', '.join(missing)}")
        return 2
    root = repository_root()
    previous = {
        signum: signal.signal(signum, record_signal) for signum in (signal.SIGTERM, signal.SIGINT, signal.SIGHUP)
    }
    scratch: Path | None = None
    try:
        scratch = Path(tempfile.mkdtemp(prefix="xini-release-"))
        for step in release_steps(root, scratch, options.skip_site):
            if not run_step(step, root, scratch):
                return 1
        actions = owner_actions(root)
        if stop_signal is not None:
            raise Stopped()
        for action in actions:
            report(f"owner action: {action}")
        if stop_signal is not None:
            raise Stopped()
        report("check-release: passed" + (" without the site build" if options.skip_site else ""))
        return 0
    except Stopped:
        report_error(f"check-release: stopped by signal {stop_signal}")
        return 128 + stop_signal
    except (OSError, ValueError) as error:
        report_error(f"check-release: {error}")
        return 2
    finally:
        if scratch is not None and options.keep:
            report(f"check-release: kept {scratch}")
        elif scratch is not None:
            shutil.rmtree(scratch, ignore_errors=True)
        for signum, handler in previous.items():
            signal.signal(signum, handler)


# --- Self-test -------------------------------------------------------------------------------------------------------


def expect(label: str, actual: object, expected: object) -> None:
    """Fail the self-test when a result differs from the literal it must be."""
    if actual != expected:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")


def write_text(path: Path, text: str) -> None:
    """Write one fixture file with its directories."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def write_jar(path: Path, entries: dict[str, str]) -> None:
    """Write one fixture jar."""
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w") as archive:
        for name, content in entries.items():
            archive.writestr(name, content)


def running(pid: int) -> bool:
    """Return whether a process exists and is no zombie."""
    try:
        return Path(f"/proc/{pid}/stat").read_text(encoding="utf-8").rpartition(")")[2].split()[0] != "Z"
    except (FileNotFoundError, ProcessLookupError):
        return False


def await_until(condition: Callable[[], bool], message: str) -> None:
    """Wait at most ten seconds for a condition."""
    deadline = time.monotonic() + 10
    while not condition():
        if time.monotonic() >= deadline:
            raise AssertionError(message)
        time.sleep(POLL_SECONDS)


FIXTURE_MODULES = {"xini": "", "xini-cli": ".cli", "xini-lsp": ".lsp"}
FIXTURE_ROOT_POM = (
    "<project><version>1</version><modules>{}<module>xini-hidden</module><module>xini-bom</module></modules>"
    "<profiles><profile><id>release</id><build><plugins><plugin>"
    "<artifactId>central-publishing-maven-plugin</artifactId><configuration><excludeArtifacts>"
    "<excludeArtifact>xini-hidden</excludeArtifact></excludeArtifacts></configuration></plugin></plugins></build>"
    "</profile></profiles></project>"
)
FIXTURE_ALL_JAR = {
    "META-INF/MANIFEST.MF": "Main-Class: p.Main\n", "p/Main.class": "x",
    FRAMEWORK_PACKAGE + "N.class": "x", SYNTAX_PACKAGE + "S.class": "x",
}


def fixture_pom(name: str, extra: str = "") -> str:
    """Return the POM of one fixture module."""
    return f"<project><parent><version>1</version></parent><artifactId>{name}</artifactId>{extra}</project>"


def fixture_bom(names: list[str]) -> str:
    """Return a bill of materials that manages the named artifacts."""
    managed = "".join(f"<dependency><artifactId>{name}</artifactId></dependency>" for name in names)
    return fixture_pom("xini-bom", f"<packaging>pom</packaging><dependencyManagement><dependencies>{managed}"
                                    "</dependencies></dependencyManagement>")


def build_reactor(root: Path) -> None:
    """Write a complete synthetic reactor: three published modules, one hidden one and a bill of materials."""
    shutil.rmtree(root, ignore_errors=True)
    modules = "".join(f"<module>{name}</module>" for name in FIXTURE_MODULES)
    write_text(root / "pom.xml", FIXTURE_ROOT_POM.format(modules))
    write_text(root / "xini-hidden/pom.xml", fixture_pom("xini-hidden"))
    write_text(root / "xini-bom/pom.xml", fixture_bom(list(FIXTURE_MODULES)))
    for name, suffix in FIXTURE_MODULES.items():
        skip = "<properties><japicmp.skip>true</japicmp.skip></properties>" if name == "xini-lsp" else ""
        write_text(root / name / "pom.xml", fixture_pom(name, skip))
        target = root / name / "target"
        manifest = f"Manifest-Version: 1.0\r\nAutomatic-Module-Name: de.splatgames.aether\r\n .xini{suffix}\r\n\r\n"
        write_jar(target / f"{name}-1.jar", {"META-INF/MANIFEST.MF": manifest, "p/A.class": "x"})
        write_jar(target / f"{name}-1-sources.jar", {"p/A.java": "class A {}"})
        write_jar(target / f"{name}-1-javadoc.jar", {"index.html": "ok"})
        if suffix:
            write_jar(target / f"{name}-1-all.jar", FIXTURE_ALL_JAR)
        if not skip:
            write_text(target / "japicmp/api-self-check.diff", "No changes.\n")


@contextmanager
def patched(**replacements: object) -> Iterator[None]:
    """Replace module-level names of this script for the length of a block."""
    names = globals()
    saved = {name: names[name] for name in replacements}
    names.update(replacements)
    try:
        yield
    finally:
        names.update(saved)


def self_test_artifacts(base: Path) -> None:
    """Check one finding per broken artifact on a synthetic reactor."""
    root = base / "reactor"
    root_pom = FIXTURE_ROOT_POM
    complete = lambda: build_reactor(root)  # noqa: E731
    target = root / "xini/target"
    manifest = "META-INF/MANIFEST.MF"
    wrong_name = "artifacts: xini/target/xini-1.jar: wrong or missing Automatic-Module-Name: "
    no_diff = "artifacts: xini/target/japicmp/api-self-check.diff: is missing or reports changes"
    other_name = "Automatic-Module-Name: de.splatgames.aether.xinix\n"
    wrong_section = "Manifest-Version: 1.0\n\nName: p\nAutomatic-Module-Name: de.splatgames.aether.xini\n"
    all_jar = root / "xini-cli/target/xini-cli-1-all.jar"
    cases: list[tuple[str, Callable[[], object], list[str]]] = [
        ("complete", lambda: None, []),
        ("missing jar", (target / "xini-1.jar").unlink, ["artifacts: xini/target/xini-1.jar: is missing"]),
        ("missing sources", (target / "xini-1-sources.jar").unlink,
         ["artifacts: xini/target/xini-1-sources.jar: is missing"]),
        ("missing javadoc", (target / "xini-1-javadoc.jar").unlink,
         ["artifacts: xini/target/xini-1-javadoc.jar: is missing"]),
        ("empty file", lambda: write_text(target / "xini-1.jar", ""), ["artifacts: xini/target/xini-1.jar: is empty"]),
        ("jar without entries", lambda: write_jar(target / "xini-1.jar", {}),
         ["artifacts: xini/target/xini-1.jar: is empty"]),
        ("no zip", lambda: write_text(target / "xini-1.jar", "text"),
         ["artifacts: xini/target/xini-1.jar: is corrupt: File is not a zip file"]),
        ("damaged entry", lambda: (target / "xini-1-sources.jar").write_bytes(
            (target / "xini-1-sources.jar").read_bytes().replace(b"class A", b"class B")),
         ["artifacts: xini/target/xini-1-sources.jar: is corrupt: p/A.java"]),
        ("no manifest", lambda: write_jar(target / "xini-1.jar", {"p/A.class": "x"}), [wrong_name + "None"]),
        ("other module name", lambda: write_jar(target / "xini-1.jar", {manifest: other_name, "p/A.class": "x"}),
         [wrong_name + "de.splatgames.aether.xinix"]),
        ("facade named like a module",
         lambda: write_jar(target / "xini-1.jar", {manifest: "Automatic-Module-Name: de.splatgames.aether.xini.x\n",
                                                   "p/A.class": "x"}),
         [wrong_name + "de.splatgames.aether.xini.x"]),
        ("module named like the facade",
         lambda: write_jar(root / "xini-cli/target/xini-cli-1.jar",
                           {manifest: "Automatic-Module-Name: de.splatgames.aether.xini\n", "p/A.class": "x"}),
         ["artifacts: xini-cli/target/xini-cli-1.jar: wrong or missing Automatic-Module-Name: "
          "de.splatgames.aether.xini"]),
        ("name outside the main section",
         lambda: write_jar(target / "xini-1.jar", {manifest: wrong_section, "p/A.class": "x"}),
         [wrong_name + "None"]),
        ("jar without a class", lambda: write_jar(target / "xini-1.jar", {
            manifest: "Automatic-Module-Name: de.splatgames.aether.xini\n"}),
         ["artifacts: xini/target/xini-1.jar: contains no class"]),

        ("sources without source", lambda: write_jar(target / "xini-1-sources.jar", {"readme.txt": "x"}),
         ["artifacts: xini/target/xini-1-sources.jar: contains no .java file"]),
        ("javadoc without index", lambda: write_jar(target / "xini-1-javadoc.jar", {"a.html": "x"}),
         ["artifacts: xini/target/xini-1-javadoc.jar: contains no index.html"]),
        ("API changes", lambda: write_text(target / "japicmp/api-self-check.diff", "Changed.\n"), [no_diff]),
        ("no API comparison", (target / "japicmp/api-self-check.diff").unlink, [no_diff]),
        ("missing all jar", all_jar.unlink, ["artifacts: xini-cli/target/xini-cli-1-all.jar: is missing"]),
        ("all jar without main class",
         lambda: write_jar(all_jar, {**FIXTURE_ALL_JAR, "p/Main.class": "x", manifest: "Main-Class: p.Other\n"}),
         ["artifacts: xini-cli/target/xini-cli-1-all.jar: wrong or missing Main-Class: p.Other"]),
        ("all jar without framework", lambda: write_jar(
            all_jar, {key: value for key, value in FIXTURE_ALL_JAR.items() if key != FRAMEWORK_PACKAGE + "N.class"}),
         ["artifacts: xini-cli/target/xini-cli-1-all.jar: contains no class of the framework"]),
        ("all jar without syntax", lambda: write_jar(
            all_jar, {key: value for key, value in FIXTURE_ALL_JAR.items() if key != SYNTAX_PACKAGE + "S.class"}),
         ["artifacts: xini-cli/target/xini-cli-1-all.jar: contains no class of xini-syntax"]),
        ("no published module", lambda: write_text(root / "pom.xml", root_pom.format("")),
         ["artifacts: pom.xml: no published jar module"]),
        ("tools not published", lambda: write_text(root / "pom.xml", root_pom.format("<module>xini</module>")),
         ["artifacts: xini-cli: is not a published module", "artifacts: xini-lsp: is not a published module"]),
        ("facade not published", lambda: write_text(
            root / "pom.xml", root_pom.format("<module>xini-cli</module><module>xini-lsp</module>")),
         ["artifacts: xini: is not a published module"]),
        ("facade dropped from both", lambda: (
            write_text(root / "pom.xml", root_pom.format("<module>xini-cli</module><module>xini-lsp</module>")),
            write_text(root / "xini-bom/pom.xml", fixture_bom(["xini-cli", "xini-lsp"]))),
         ["artifacts: xini: is not a published module"]),
        ("module wrongly excluded", lambda: write_text(
            root / "pom.xml", root_pom.replace("xini-hidden</excludeArtifact>",
                                               "xini-hidden</excludeArtifact><excludeArtifact>xini-cli"
                                               "</excludeArtifact>").format("".join(
                f"<module>{name}</module>" for name in FIXTURE_MODULES))),
         ["artifacts: xini-cli: is not a published module"]),
        ("module not in the bill of materials", lambda: write_text(
            root / "xini-bom/pom.xml", fixture_bom(["xini", "xini-cli"])),
         ["artifacts: xini-lsp: is published but not managed in xini-bom/pom.xml"]),
        ("managed but not a module", lambda: write_text(
            root / "xini-bom/pom.xml", fixture_bom([*FIXTURE_MODULES, "xini-ghost"])),
         ["artifacts: xini-bom/pom.xml: xini-ghost is managed but no published jar module"]),
        ("API comparison skipped everywhere", lambda: [
            write_text(root / name / "pom.xml", fixture_pom(name, "<properties><japicmp.skip>true</japicmp.skip>"
                                                                  "</properties>")) for name in FIXTURE_MODULES],
         ["artifacts: pom.xml: the API comparison is skipped for every published module"]),
        ("same artifact twice", lambda: (
            write_text(root / "dup/pom.xml", fixture_pom("xini-cli")),
            shutil.copytree(root / "xini-cli/target", root / "dup/target"),
            write_text(root / "pom.xml", root_pom.format(
                "".join(f"<module>{name}</module>" for name in FIXTURE_MODULES) + "<module>dup</module>"))),
         ["artifacts: xini-cli: is published by 2 modules",
          "artifacts: dup/target/xini-cli-1.jar: Automatic-Module-Name de.splatgames.aether.xini.cli is also the "
          "name of xini-cli"]),
    ]
    for label, change, expected in cases:
        complete()
        change()
        expect(label, artifact_findings(root), expected)


def self_test_links(base: Path) -> None:
    """Check the links into a synthetic JavaDoc tree."""
    docs = base / "links/docs"
    apidocs = base / "links/apidocs"
    topic = docs / "topics/guide/a.topic"

    def findings(text: str) -> list[str]:
        write_text(topic, text)
        return [item.replace(str(apidocs), "apidocs") for item in javadoc_link_findings(docs, apidocs)]

    good = '<a href="%api%/p/A.html">A</a>'
    missing = ["javadoc: apidocs: the aggregated JavaDoc is missing or empty"]
    expect("missing apidocs", findings(good), missing)
    apidocs.mkdir()
    expect("empty apidocs", findings(good), missing)
    write_text(apidocs / "index.html", "<p>all</p>")
    write_text(
        apidocs / "p/A.html",
        '<section id="load(java.util.List,int[])"></section><section id="&lt;init&gt;()"></section><p>id="text"</p>',
    )
    write_text(base / "links/outside.html", "<p>outside</p>")
    write_text(docs / "v.list", '<vars><var name="api" value="https://docs.example.org/java"/></vars>')
    where = "javadoc: docs/topics/guide/a.topic:1: "
    for label, link, expected in [
        ("page", "/p/A.html", []),
        ("root", "", []),
        ("directory", "/", []),
        ("anchor", "/p/A.html#load(java.util.List,int[])", []),
        ("URL-encoded anchor", "/p/A.html#%3Cinit%3E()", []),
        ("HTML-encoded anchor", "/p/A.html#&lt;init&gt;()", []),
        ("broken path", "/p/B.html", [where + "no such page: %api%/p/B.html"]),
        ("broken anchor", "/p/A.html#save()", [where + "no such anchor: %api%/p/A.html#save()"]),
        ("anchor in text only", "/p/A.html#text", [where + "no such anchor: %api%/p/A.html#text"]),
        ("directory without index", "/p/", [where + "no such page: %api%/p/"]),
        ("outside", "/../outside.html", [where + "no such page: %api%/../outside.html"]),
        ("no separator", "p/A.html", [where + "malformed link %api%p/A.html"]),
        ("null character", "/p/A%00.html", [where + "malformed link %api%/p/A%00.html"]),
    ]:
        expect(label, findings(f'<a href="%api%{link}">x</a>'), expected)
    expect("no link", findings("<p>none</p>"), ["javadoc: docs: contains no %api% link"])
    write_text(docs / "cfg/footer.html", '\n<a href="%api%/q.html">q</a>')
    write_text(docs / "v.list", '<var name="x" value="%api%/r.html"/>')
    expect("cfg and v.list", findings(good), [
        "javadoc: docs/cfg/footer.html:2: no such page: %api%/q.html",
        "javadoc: docs/v.list:1: no such page: %api%/r.html",
    ])


def self_test_apidocs(base: Path) -> None:
    """Check the whole-tree findings of the aggregated JavaDoc on a synthetic reactor."""
    root = base / "apidocs-reactor"
    build_reactor(root)
    apidocs = root / APIDOCS
    expect("no apidocs", apidocs_findings(root), [])
    for name in FIXTURE_MODULES:
        write_text(apidocs / expected_module_name(name).replace(".", "/") / "package-summary.html", "<p>x</p>")
    write_text(apidocs / "index.html", "<p>all</p>")
    expect("complete apidocs", apidocs_findings(root), [])
    where = "javadoc: target/reports/apidocs"
    write_text(apidocs / "de/splatgames/aether/xini/cli/internal/X.html", "<p>x</p>")
    expect("internal package", apidocs_findings(root), [f"{where}/de/splatgames/aether/xini/cli/internal: "
                                                       "documents an internal package"])
    shutil.rmtree(apidocs / "de/splatgames/aether/xini/cli/internal")
    (apidocs / "index.html").unlink()
    expect("no index", apidocs_findings(root), [f"{where}/index.html: is missing"])
    write_text(apidocs / "index.html", "<p>all</p>")
    (apidocs / "de/splatgames/aether/xini/lsp/package-summary.html").unlink()
    expect("module without page", apidocs_findings(root), [
        f"{where}/de/splatgames/aether/xini/lsp/package-summary.html: no page of the published module xini-lsp"])


def self_test_owner_actions(base: Path) -> None:
    """Check that snapshot versions of tracked files are listed and that a tree without git is no failure."""
    root = base / "owner"
    write_text(root / "pom.xml", "<project>\n<version>0.1.0-SNAPSHOT</version></project>")
    write_text(root / "A.java", "Queries.SNAPSHOT;")
    write_text(root / "ai-docs/a.md", "0.1.0-SNAPSHOT")
    write_text(root / "build-config/implementation/a.md", "0.1.0-SNAPSHOT")
    environment = {**os.environ, "GIT_CEILING_DIRECTORIES": str(base)}
    for arguments in (["init", "-q"], ["add", "."]):
        subprocess.run(["git", *arguments], cwd=root, env=environment, check=True, timeout=GIT_TIMEOUT_SECONDS)
    write_text(root / "untracked.txt", "0.1.0-SNAPSHOT")
    expect("snapshot places", snapshot_places(root), ["pom.xml:2"])
    expect("snapshot action", owner_actions(root)[0],
           "pom.xml:2: snapshot version; replace it where it is the current one")
    shutil.rmtree(root / ".git")
    write_text(root / ".git", "gitdir: nowhere")
    if not owner_actions(root)[0].startswith("look for snapshot versions by hand"):
        raise AssertionError("a tree git cannot read gave no action")


def self_test_steps(base: Path) -> None:
    """Check order, bounds and flags of the steps, and how a step reports."""
    steps = release_steps(base, base, skip_site=False)
    expect("step order", [(step.name, step.timeout) for step in steps], [
        ("snippets", 60), ("pages", 120), ("release-profile", 1_800), ("artifacts", 0), ("javadoc", 1_800),
        ("site", 1_800),
    ])
    expect("without site", [step.name for step in release_steps(base, base, skip_site=True)],
           ["snippets", "pages", "release-profile", "artifacts", "javadoc"])
    goals = {"clean", "verify", "validate"}
    for step in steps:
        if step.command is not None and step.command[0] == "mvn":
            expect(step.name, {item for item in step.command[1:] if not item.startswith("-")} - goals, set())
    docsite = "build-config/docsite"
    expect("maven", MAVEN, [
        "mvn", "-B", "-Daether.syncContext.named.factory=file-lock", "-Daether.syncContext.named.nameMapper=file-gav",
    ])
    expect("commands", [step.command for step in steps], [
        [sys.executable, f"{docsite}/extract-snippets.py", "--check"],
        [sys.executable, f"{docsite}/check-pages.py"],
        [*MAVEN, "-Prelease,api-self-check", "-DskipTests", "-Dgpg.skip=true", "clean", "verify"],
        None,
        [*MAVEN, "-Pjavadoc-site", "validate"],
        [sys.executable, f"{docsite}/build-site.py", "--lock-wait", "0", "--out", str(base / "site")],
    ])
    expect("checks", [step.check is not None for step in steps], [False, False, False, True, True, False])

    root = base / "steps-reactor"
    build_reactor(root)
    steps = release_steps(root, base, skip_site=True)
    skipped = io.StringIO()
    with redirect_stdout(skipped):
        expect("sound artifacts", steps[3].check(), [])
        (root / "xini/target/xini-1.jar").unlink()
        expect("broken artifacts", steps[3].check(), ["artifacts: xini/target/xini-1.jar: is missing"])
    expect("missing javadoc", steps[4].check(), [
        f"javadoc: {root / APIDOCS}: the aggregated JavaDoc is missing or empty"])
    expect("skipped comparisons", skipped.getvalue(), "check-release: API comparison is skipped for: xini-lsp\n" * 2)

    marker = base / "ran-after-failure"
    python = [sys.executable, "-c"]
    failing = Step("failing", [*python, "raise SystemExit(3)"], 10)
    finding = Step("finding", check=lambda: ["finding: x: broken"])
    good = Step("good", [*python, "pass"], 10, lambda: [])
    after = Step("after", [*python, f"import pathlib; pathlib.Path({str(marker)!r}).write_text('x')"], 10)
    for label, sequence, status, reaches_last in (
        ("failing command", [good, failing, after], 1, False),
        ("failing check", [good, finding, after], 1, False),
        ("failing command with check", [Step("both", [*python, "raise SystemExit(1)"], 10, lambda: []), after], 1,
         False),
        ("clean", [good, after], 0, True),
    ):
        marker.unlink(missing_ok=True)
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()), patched(
            missing_tools=lambda skip_site: [], release_steps=lambda root, scratch, skip_site, s=sequence: s,
            owner_actions=lambda root: [],
        ):
            expect(label, main(["--skip-site"]), status)
        expect(f"{label}: later step", marker.exists(), reaches_last)
    python = [sys.executable, "-c"]
    expect("status", run_bounded([*python, "raise SystemExit(3)"], base, 10, base / "a.log"), "exited with status 3")
    expect("success", run_bounded([*python, "print('done')"], base, 10, base / "a.log"), None)
    expect("log", (base / "a.log").read_text(encoding="utf-8"), "done\n")
    survivor = base / "survivor.pid"
    spawner = (
        "import pathlib, subprocess, sys\n"
        "child = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(60)'])\n"
        f"pathlib.Path({str(survivor)!r}).write_text(str(child.pid))\n"
    )
    expect("step that leaves a child", run_bounded([*python, spawner], base, 10, base / "a.log"), None)
    await_until(lambda: not running(int(survivor.read_text(encoding="utf-8"))), "a finished step left a child running")
    problem = run_bounded([str(base / "no-such-program")], base, 10, base / "a.log")
    if problem is None or not problem.startswith("cannot start: "):
        raise AssertionError(f"a missing program was not reported: {problem}")


# Starts a child that ignores SIGTERM, then waits; both process ids go to the file named by the argument.
SLEEPER = """
import os, pathlib, signal, subprocess, sys, time
child = subprocess.Popen([sys.executable, "-c",
    "import signal, time; signal.signal(signal.SIGTERM, signal.SIG_IGN); print(flush=True); time.sleep(60)"],
    stdout=subprocess.PIPE)
child.stdout.readline()
target = pathlib.Path(sys.argv[1])
target.with_suffix(".part").write_text(f"{os.getpid()} {child.pid}")
target.with_suffix(".part").replace(target)
time.sleep(60)
"""

# Runs the real main function with the sleeper as its only step.
PROBE = """
import importlib.util, sys
specification = importlib.util.spec_from_file_location("check_release", sys.argv[1])
module = importlib.util.module_from_spec(specification)
sys.modules["check_release"] = module
specification.loader.exec_module(module)
module.missing_tools = lambda skip_site: []
module.release_steps = lambda root, scratch, skip_site: [
    module.Step("probe", [sys.executable, "-c", module.SLEEPER, sys.argv[2]], 50)]
raise SystemExit(module.main(["--skip-site"]))
"""


def self_test_stopping(base: Path) -> None:
    """Check that a bound, SIGTERM and SIGINT stop the whole process group and leave no scratch directory."""
    def stopped(pid_file: Path, label: str) -> None:
        for pid in map(int, pid_file.read_text(encoding="utf-8").split()):
            await_until(lambda: not running(pid), f"{label} left a process running")

    pids = base / "bound.pid"
    problem = run_bounded([sys.executable, "-c", SLEEPER, str(pids)], base, 4, base / "bound.log")
    expect("bound", problem, "exceeded 4 s")
    stopped(pids, "a step over its bound")

    stubborn = "import signal, time; signal.signal(signal.SIGTERM, signal.SIG_IGN); time.sleep(60)"
    started = time.monotonic()
    expect("ignored SIGTERM", run_bounded([sys.executable, "-c", stubborn], base, 1, base / "bound.log", grace=0.5),
           "exceeded 1 s")
    if time.monotonic() - started > 10:
        raise AssertionError("a process that ignores SIGTERM was not killed")

    for signum, status in ((signal.SIGTERM, 143), (signal.SIGINT, 130), (signal.SIGHUP, 129)):
        pids = base / f"probe-{signum}.pid"
        temporary = base / f"probe-{signum}"
        temporary.mkdir()
        probe = subprocess.Popen(
            [sys.executable, "-c", PROBE, str(Path(__file__).resolve()), str(pids)], cwd=base,
            env={**os.environ, "TMPDIR": str(temporary), "PYTHONDONTWRITEBYTECODE": "1"},
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        try:
            await_until(lambda: pids.is_file() or probe.poll() is not None, "the probe did not start its step")
            expect("scratch directories of a running probe", len(list(temporary.iterdir())), 1)
            probe.send_signal(signum)
            expect(f"exit status after signal {signum}", probe.wait(timeout=20), status)
        finally:
            if probe.poll() is None:
                probe.terminate()
                probe.wait(timeout=40)
        stopped(pids, f"signal {signum}")
        expect("scratch directories of a stopped probe", list(temporary.iterdir()), [])


def self_test_owner_signal(base: Path) -> None:
    """Check that a signal during the owner actions ends the run with 128 plus its number."""
    del base
    for signum in (signal.SIGTERM, signal.SIGHUP):
        def actions(root: Path, number: int = signum) -> list[str]:
            del root
            os.kill(os.getpid(), number)
            time.sleep(0.2)
            return ["an action"]

        printed = io.StringIO()
        with redirect_stdout(printed), redirect_stderr(io.StringIO()), patched(
            missing_tools=lambda skip_site: [], release_steps=lambda root, scratch, skip_site: [],
            owner_actions=actions,
        ):
            expect(f"signal {signum} during owner actions", main(["--skip-site"]), 128 + signum)
        expect("no pass after a signal", "passed" in printed.getvalue(), False)
        expect("no owner action after a signal", "owner action" in printed.getvalue(), False)
        globals()["stop_signal"] = None


def self_test_command_line(base: Path) -> None:
    """Check the exit status of malformed arguments and of a missing program."""
    (base / "empty").mkdir()
    for arguments, environment in (
        (["--bogus"], {}), (["--self-test", "--keep"], {}), (["--skip-site"], {"PATH": str(base / "empty")}),
    ):
        completed = subprocess.run(
            [sys.executable, str(Path(__file__).resolve()), *arguments], env={**os.environ, **environment},
            capture_output=True, timeout=20, check=False,
        )
        expect(f"exit status of {arguments}", completed.returncode, 2)


def self_test() -> int:
    """Run every test of this script on synthetic input."""
    with tempfile.TemporaryDirectory(prefix="xini-release-selftest-") as temporary:
        base = Path(temporary)
        try:
            for test in (
                self_test_artifacts, self_test_links, self_test_apidocs, self_test_owner_actions, self_test_steps,
                self_test_stopping, self_test_owner_signal, self_test_command_line,
            ):
                test(base)
        except (AssertionError, OSError, ValueError, subprocess.SubprocessError) as error:
            report_error(f"check-release: self-test: FAILED ({error})")
            return 1
    report("check-release: self-test: ok")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
