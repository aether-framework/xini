#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Extract documentation code from compiled example sources.

Usage:
  extract-snippets.py [--root DIR]
  extract-snippets.py --check [--root DIR]
  extract-snippets.py --report [--root DIR]
  extract-snippets.py --self-test

A samples.tsv row whose source is a *.corpus file selects one case: region case:<name> copies its input, region
case:<name>:expected its expectation. Both are copied verbatim, never normalized.

The command exits with 0 on success, 1 when --check finds drift, and 2 for malformed source or manifests.
"""
from __future__ import annotations

import argparse
from contextlib import redirect_stderr
from dataclasses import dataclass
from pathlib import Path
import io
import re
import sys
import tempfile

if str(Path(__file__).resolve().parent) not in sys.path:
    sys.path.insert(0, str(Path(__file__).resolve().parent))
from corpus import corpus_cases  # noqa: E402  (the shared corpus parser lives beside this script)

START_RE = re.compile(r'^\s*// @start region="?([A-Za-z0-9_-]+)"?\s*$')
END_RE = re.compile(r'^\s*// @end(?:\s+region="?([A-Za-z0-9_-]+)"?)?\s*$')
DOC_LINE_RE = re.compile(r'^\s*(?:/\*\*.*|\*.*|\*/)\s*$')
SAMPLE_ID_RE = re.compile(r"^[a-z0-9-]+$")
SAMPLE_EXTENSIONS = {
    "xml": ".xml",
    "plain text": ".txt",
    "json": ".json",
    "c": ".c",
    "wasm": ".wat",
    "properties": ".properties",
    "kotlin": ".kts",
    "java": ".java",
    "ini": ".ini",
    "xini": ".xini",
}
SAMPLE_COLUMNS = ("id", "source", "region", "lang", "evidence")
EXAMPLES_SOURCES = "xini-examples/src"
# Sample roots below which a parent directory name, such as a conformance group, may serve as the evidence's proof.
SAMPLE_CORPUS_ROOTS = (
    "xini-examples/src/test/resources/examples",
    "xini-conformance/src/test/resources/conformance",
)
CASE_REGION_PREFIX = "case:"
CASE_EXPECTED_SUFFIX = ":expected"
CASE_INPUT_LANGUAGES = {"xini", "ini"}
CASE_EXPECTED_LANGUAGES = {"plain text"}
COMMAND_COLUMNS = ("id", "evidence", "checked")
INDEX_COLUMNS = ("path", "kind", "source", "start_line", "lines", "max_width")


@dataclass(frozen=True)
class Extracted:
    """One generated snippet and its provenance."""

    path: str
    kind: str
    source: str
    start_line: int
    content: str

    @property
    def line_count(self) -> int:
        """Return the number of content lines."""
        return len(self.content.rstrip("\n").split("\n"))

    @property
    def max_width(self) -> int:
        """Return the widest content line in Unicode code points."""
        return max((len(line) for line in self.content.rstrip("\n").split("\n")), default=0)


def repository_root() -> Path:
    """Return the repository root containing the extractor."""
    return Path(__file__).resolve().parents[2]


def normalize(lines: list[str], *, drop_documentation: bool) -> str:
    """Normalize a marked region exactly as the compiled snippet consistency check does.

    The corresponding Java implementation is
    ``xini-architecture-tests/.../SnippetConsistencyTest.normalize``. The implementations stay separate
    because one validates JavaDoc inside the reactor and this script prepares Writerside input outside it.
    """
    stripped = [line.rstrip() for line in lines]
    if drop_documentation:
        stripped = [line for line in stripped if not DOC_LINE_RE.fullmatch(line)]
    collapsed: list[str] = []
    blank = False
    for line in stripped:
        if not line.strip():
            if not blank:
                collapsed.append("")
            blank = True
        else:
            collapsed.append(line)
            blank = False
    while collapsed and not collapsed[0]:
        collapsed.pop(0)
    while collapsed and not collapsed[-1]:
        collapsed.pop()
    if not collapsed:
        return ""
    indentation = min(len(line) - len(line.lstrip(" ")) for line in collapsed if line)
    normalized = [line[indentation:] if line else "" for line in collapsed]
    return "\n".join(normalized) + "\n"


def read_utf8(path: Path) -> str:
    """Read one source as strict UTF-8."""
    try:
        return path.read_bytes().decode("utf-8", errors="strict")
    except (OSError, UnicodeError) as error:
        raise ValueError(f"{path}: cannot read as UTF-8: {error}") from error


def extract_regions(root: Path) -> list[Extracted]:
    """Extract all unique Java regions from example main and test sources."""
    base = root / EXAMPLES_SOURCES
    sources: list[Path] = []
    for source_set in ("main/java", "test/java"):
        directory = base / source_set
        if directory.is_dir():
            sources.extend(directory.rglob("*.java"))
    sources.sort(key=lambda path: path.relative_to(root).as_posix())
    extracted: list[Extracted] = []
    declared: dict[str, tuple[Path, int]] = {}
    folded: dict[str, str] = {}
    for source in sources:
        lines = read_utf8(source).splitlines()
        active_id: str | None = None
        active_start = 0
        active_lines: list[str] = []
        for number, line in enumerate(lines, start=1):
            start = START_RE.fullmatch(line)
            end = END_RE.fullmatch(line)
            if start is not None:
                if active_id is not None:
                    raise ValueError(f"{source}:{number}: region {start.group(1)!r} starts inside {active_id!r}")
                identifier = start.group(1)
                if identifier in declared:
                    previous, previous_line = declared[identifier]
                    raise ValueError(
                        f"{source}:{number}: duplicate region {identifier!r}; first declared at {previous}:{previous_line}"
                    )
                folded_id = identifier.casefold()
                if folded_id in folded:
                    raise ValueError(
                        f"{source}:{number}: region {identifier!r} equals {folded[folded_id]!r} ignoring case"
                    )
                active_id = identifier
                active_start = number + 1
                active_lines = []
                declared[identifier] = (source, number)
                folded[folded_id] = identifier
                continue
            if end is not None:
                if active_id is None:
                    raise ValueError(f"{source}:{number}: region end has no start")
                if end.group(1) is not None and end.group(1) != active_id:
                    raise ValueError(
                        f"{source}:{number}: region end names {end.group(1)!r}, expected {active_id!r}"
                    )
                if any("\t" in region_line for region_line in active_lines):
                    raise ValueError(f"{source}:{active_start}: region {active_id!r} contains a tab")
                content = normalize(active_lines, drop_documentation=True)
                if not content:
                    raise ValueError(f"{source}:{active_start}: region {active_id!r} is empty after normalization")
                extracted.append(
                    Extracted(
                        f"regions/{active_id}.java",
                        "region",
                        source.relative_to(root).as_posix(),
                        active_start,
                        content,
                    )
                )
                active_id = None
                active_start = 0
                active_lines = []
                continue
            if active_id is not None:
                active_lines.append(line)
        if active_id is not None:
            raise ValueError(f"{source}:{len(lines)}: region {active_id!r} is not closed")
    return extracted


def read_manifest(path: Path, columns: tuple[str, ...]) -> list[tuple[int, dict[str, str]]]:
    """Read a strict manifest with no empty cells."""
    lines = read_utf8(path).splitlines()
    if not lines or tuple(lines[0].split("\t")) != columns:
        raise ValueError(f"{path}: header must be {' '.join(columns)}")
    rows: list[tuple[int, dict[str, str]]] = []
    for number, line in enumerate(lines[1:], start=2):
        if not line:
            continue
        cells = line.split("\t")
        if len(cells) != len(columns) or any(cell == "" for cell in cells):
            raise ValueError(f"{path}:{number}: expected {len(columns)} non-empty cells")
        rows.append((number, dict(zip(columns, cells, strict=True))))
    return rows


def marked_sample(source: Path, region: str) -> tuple[list[str], int]:
    """Extract one XML- or hash-comment region from a sample file."""
    lines = read_utf8(source).splitlines()
    suffix = source.suffix.lower()
    if suffix == ".xml":
        start_re = re.compile(r'^\s*<!-- @start region="' + re.escape(region) + r'" -->\s*$')
        end_re = re.compile(r"^\s*<!-- @end -->\s*$")
    else:
        start_re = re.compile(r'^\s*# @start region="' + re.escape(region) + r'"\s*$')
        end_re = re.compile(r"^\s*# @end\s*$")
    start: int | None = None
    content: list[str] = []
    for number, line in enumerate(lines, start=1):
        if start is None and start_re.fullmatch(line):
            start = number + 1
            continue
        if start is not None and end_re.fullmatch(line):
            return content, start
        if start is not None:
            content.append(line)
    raise ValueError(f"{source}: sample region {region!r} is missing or unclosed")


def corpus_case_sample(source: Path, region: str, language: str, where: str) -> tuple[str, int, str]:
    """Copy the input or the expectation of one corpus case verbatim.

    ``region`` is ``case:<name>`` for the input or ``case:<name>:expected`` for the expectation. The input keeps
    every line as written, blanks and blank lines included; the expectation drops only the trailing blank lines the
    corpus runner ignores. Returns the content, the first line of the copied text in the corpus, and the case name.
    """
    if not source.name.endswith(".corpus"):
        raise ValueError(f"{where}: region {region!r} needs a .corpus source")
    selector = region[len(CASE_REGION_PREFIX):]
    expected = selector.endswith(CASE_EXPECTED_SUFFIX)
    name = selector[:-len(CASE_EXPECTED_SUFFIX)] if expected else selector
    if not name:
        raise ValueError(f"{where}: region {region!r} names no case")
    allowed = CASE_EXPECTED_LANGUAGES if expected else CASE_INPUT_LANGUAGES
    if language not in allowed:
        raise ValueError(f"{where}: region {region!r} must have language {' or '.join(sorted(allowed))}")
    try:
        matches = [case for case in corpus_cases(source) if case.name == name]
    except ValueError as error:
        raise ValueError(f"{where}: {error}") from error
    if len(matches) != 1:
        raise ValueError(f"{where}: corpus names case {name!r} {len(matches)} times, expected once")
    case = matches[0]
    if expected:
        lines = list(case.expected)
        while lines and lines[-1] == "":
            lines.pop()
        start_line = case.expected_start
    else:
        lines = case.input
        start_line = case.input_start
    if not any(line.strip() for line in lines):
        part = "expectation" if expected else "input"
        raise ValueError(f"{where}: case {name!r} has an empty {part}; name the case instead of showing it")
    return "\n".join(lines) + "\n", start_line, name


def extract_samples(root: Path) -> list[Extracted]:
    """Copy the sample files selected by the sample manifest."""
    manifest = root / "build-config/docsite/samples.tsv"
    rows = read_manifest(manifest, SAMPLE_COLUMNS)
    seen: set[str] = set()
    extracted: list[Extracted] = []
    for line_number, row in rows:
        identifier = row["id"]
        if not SAMPLE_ID_RE.fullmatch(identifier) or identifier in seen:
            raise ValueError(f"{manifest}:{line_number}: invalid or duplicate sample id {identifier!r}")
        seen.add(identifier)
        if row["lang"] not in SAMPLE_EXTENSIONS:
            raise ValueError(f"{manifest}:{line_number}: unsupported language {row['lang']!r}")
        source = root / row["source"]
        evidence = root / row["evidence"]
        if not source.is_file():
            raise ValueError(f"{manifest}:{line_number}: source does not exist: {row['source']}")
        if not evidence.is_file():
            raise ValueError(f"{manifest}:{line_number}: evidence does not exist: {row['evidence']}")
        evidence_text = read_utf8(evidence)
        proof_names = {source.name, source.parent.name}
        for corpus_root in SAMPLE_CORPUS_ROOTS:
            try:
                corpus_path = source.relative_to(root / corpus_root)
            except ValueError:
                continue
            proof_names.update(parent.name for parent in corpus_path.parents if parent.name)
        if not any(name and name in evidence_text for name in proof_names):
            raise ValueError(f"{manifest}:{line_number}: evidence does not name the source file or directory")
        provenance = source.relative_to(root).as_posix()
        if row["region"].startswith(CASE_REGION_PREFIX):
            content, start_line, name = corpus_case_sample(
                source, row["region"], row["lang"], f"{manifest}:{line_number}"
            )
            provenance = f"{provenance}#{name}"
        elif source.name.endswith(".corpus"):
            raise ValueError(
                f"{manifest}:{line_number}: a .corpus source needs region case:<name> or case:<name>:expected"
            )
        elif row["region"] == "-":
            content = read_utf8(source)
            if not content.endswith("\n"):
                content += "\n"
            start_line = 1
        else:
            sample_lines, start_line = marked_sample(source, row["region"])
            content = normalize(sample_lines, drop_documentation=False)
        if not content:
            raise ValueError(f"{manifest}:{line_number}: sample is empty after normalization")
        extension = SAMPLE_EXTENSIONS[row["lang"]]
        extracted.append(
            Extracted(
                f"samples/{identifier}{extension}",
                "sample",
                provenance,
                start_line,
                content,
            )
        )
    return extracted


def verify_commands(root: Path) -> list[Extracted]:
    """Validate hand-maintained commands and return their index entries."""
    manifest = root / "build-config/docsite/commands.tsv"
    rows = read_manifest(manifest, COMMAND_COLUMNS)
    directory = root / "docs/codeSnippets/commands"
    files = {path.stem: path for path in directory.glob("*.sh") if path.is_file()}
    row_ids = [row["id"] for _, row in rows]
    if len(row_ids) != len(set(row_ids)):
        raise ValueError(f"{manifest}: duplicate command id")
    missing = sorted(set(row_ids) - set(files))
    extra = sorted(set(files) - set(row_ids))
    if missing or extra:
        raise ValueError(f"{manifest}: command file mismatch; missing={missing}, extra={extra}")
    extracted: list[Extracted] = []
    for line_number, row in rows:
        if not SAMPLE_ID_RE.fullmatch(row["id"]):
            raise ValueError(f"{manifest}:{line_number}: invalid command id {row['id']!r}")
        if row["checked"] not in {"yes", "no"}:
            raise ValueError(f"{manifest}:{line_number}: checked must be yes or no")
        evidence = root / row["evidence"]
        if not evidence.is_file():
            raise ValueError(f"{manifest}:{line_number}: evidence does not exist: {row['evidence']}")
        content = read_utf8(files[row["id"]])
        if not content.endswith("\n") or "\r" in content:
            raise ValueError(f"{files[row['id']]}: command must use LF line endings and end with LF")
        lines = content.rstrip("\n").split("\n")
        if not 1 <= len(lines) <= 5:
            raise ValueError(f"{files[row['id']]}: command must contain one to five lines")
        if any(line.startswith(("$ ", "> ", "C:\\>")) for line in lines):
            raise ValueError(f"{files[row['id']]}: command must not include a shell prompt")
        extracted.append(
            Extracted(
                f"commands/{row['id']}.sh",
                "command",
                row["evidence"],
                1,
                content,
            )
        )
    return extracted


def index_content(entries: list[Extracted]) -> str:
    """Render the deterministic provenance index."""
    lines = ["\t".join(INDEX_COLUMNS)]
    for entry in sorted(entries, key=lambda item: item.path):
        lines.append(
            "\t".join(
                (
                    entry.path,
                    entry.kind,
                    entry.source,
                    str(entry.start_line),
                    str(entry.line_count),
                    str(entry.max_width),
                )
            )
        )
    return "\n".join(lines) + "\n"


def expected_files(root: Path) -> tuple[dict[str, str], list[Extracted]]:
    """Build all generated snippet contents and index entries in memory."""
    regions = extract_regions(root)
    samples = extract_samples(root)
    commands = verify_commands(root)
    generated = {entry.path: entry.content for entry in regions + samples}
    generated["INDEX.tsv"] = index_content(regions + samples + commands)
    return generated, regions + samples + commands


def generated_paths(base: Path) -> set[str]:
    """Return every committed generated path without hand-maintained commands."""
    paths: set[str] = set()
    for directory in ("regions", "samples"):
        target = base / directory
        if target.is_dir():
            paths.update(path.relative_to(base).as_posix() for path in target.rglob("*") if path.is_file())
    if (base / "INDEX.tsv").is_file():
        paths.add("INDEX.tsv")
    return paths


def write_files(root: Path, generated: dict[str, str]) -> None:
    """Replace generated region, sample, and index files exactly."""
    base = root / "docs/codeSnippets"
    for directory in (base / "regions", base / "samples"):
        directory.mkdir(parents=True, exist_ok=True)
        for path in directory.iterdir():
            if path.is_file():
                path.unlink()
    for relative, content in generated.items():
        target = base / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8", newline="\n")


def check_files(root: Path, generated: dict[str, str]) -> int:
    """Compare generated content with committed files and list every difference."""
    base = root / "docs/codeSnippets"
    expected = set(generated)
    actual = generated_paths(base)
    differences: list[str] = []
    differences.extend(f"missing {path}" for path in sorted(expected - actual))
    differences.extend(f"extra {path}" for path in sorted(actual - expected))
    for relative in sorted(expected & actual):
        try:
            committed = (base / relative).read_bytes()
        except OSError as error:
            differences.append(f"cannot read {relative}: {error}")
            continue
        expected_bytes = generated[relative].encode("utf-8")
        if committed != expected_bytes:
            differences.append(f"changed {relative}")
    for difference in differences:
        print(f"extract-snippets: {difference}", file=sys.stderr)
    return 1 if differences else 0


def print_report(entries: list[Extracted]) -> None:
    """Print region size bands and every region over a page limit."""
    regions = [entry for entry in entries if entry.kind == "region"]
    counts = (
        sum(entry.line_count <= 10 for entry in regions),
        sum(11 <= entry.line_count <= 30 for entry in regions),
        sum(31 <= entry.line_count <= 60 for entry in regions),
        sum(entry.line_count > 60 for entry in regions),
    )
    print(f"regions: {len(regions)}")
    print(f"lines <=10: {counts[0]}")
    print(f"lines 11-30: {counts[1]}")
    print(f"lines 31-60: {counts[2]}")
    print(f"lines >60: {counts[3]}")
    print(f"width >100: {sum(entry.max_width > 100 for entry in regions)}")
    for entry in sorted(regions, key=lambda item: (-item.line_count, item.path)):
        if entry.line_count > 60 or entry.max_width > 100:
            print(f"{entry.path}\t{entry.line_count} lines\t{entry.max_width} columns\t{entry.source}:{entry.start_line}")


def corpus_case_self_test() -> None:
    """Exercise case regions: verbatim input and expectation, provenance, drift, and every rejected row."""
    corpus_text = (
        "===\nspaced\n:ok\n===\n#xini 1\nkey = 1   \n\n\n\tindented = 2\n---\nkey = int 1\n\n\n"
        "===\nduplicate\n===\nx = 1\n---\nx = int 1\n"
        "===\nduplicate\n===\nx = 2\n"
        "===\nblank\n===\n   \n---\nnothing\n"
        "===|raw\nraw\n===|raw\nnext = a\u0085b\n---\n---|raw\n===\nwhole\n"
    )
    group_evidence = "The runner walks the group \"core\".\n"
    with tempfile.TemporaryDirectory(prefix="docsite-snippets-cases-") as temporary:
        root = Path(temporary)
        config = root / "build-config/docsite"
        (root / "docs/codeSnippets/commands").mkdir(parents=True)
        config.mkdir(parents=True)
        (config / "commands.tsv").write_text("id\tevidence\tchecked\n", encoding="utf-8")
        (root / "evidence.txt").write_text(group_evidence, encoding="utf-8")
        relative = f"{SAMPLE_CORPUS_ROOTS[1]}/core/lexical/blanks.values.corpus"
        corpus = root / relative
        corpus.parent.mkdir(parents=True)
        corpus.write_text(corpus_text, encoding="utf-8", newline="\n")
        plain = root / "plain.ini"
        plain.write_text("a = 1\n", encoding="utf-8")
        (root / "plain-evidence.txt").write_text("plain.ini\n", encoding="utf-8")

        def manifest(*rows: str) -> None:
            (config / "samples.tsv").write_text(
                "id\tsource\tregion\tlang\tevidence\n" + "".join(row + "\n" for row in rows), encoding="utf-8"
            )

        good = (
            f"spaced\t{relative}\tcase:spaced\txini\tevidence.txt",
            f"spaced-expected\t{relative}\tcase:spaced:expected\tplain text\tevidence.txt",
            f"raw\t{relative}\tcase:raw\tini\tevidence.txt",
            f"raw-expected\t{relative}\tcase:raw:expected\tplain text\tevidence.txt",
        )
        manifest(*good)
        generated, entries = expected_files(root)
        if generated["samples/spaced.xini"] != "#xini 1\nkey = 1   \n\n\n\tindented = 2\n":
            raise AssertionError("case input was not copied byte for byte")
        if generated["samples/spaced-expected.txt"] != "key = int 1\n":
            raise AssertionError("case expectation was not copied without its trailing blank lines")
        if generated["samples/raw.ini"] != "next = a\u0085b\n---\n":
            raise AssertionError("suffixed case input was split or cut at an unsuffixed separator")
        if generated["samples/raw-expected.txt"] != "===\nwhole\n":
            raise AssertionError("suffixed case expectation ended at an unsuffixed header")
        provenance = {entry.path: (entry.source, entry.start_line) for entry in entries}
        if provenance["samples/spaced.xini"] != (f"{relative}#spaced", 5):
            raise AssertionError(f"case input provenance is wrong: {provenance['samples/spaced.xini']}")
        if provenance["samples/spaced-expected.txt"] != (f"{relative}#spaced", 11):
            raise AssertionError("case expectation provenance is wrong")
        if f"samples/spaced.xini\tsample\t{relative}#spaced\t5\t" not in generated["INDEX.tsv"]:
            raise AssertionError("the index does not name the case")
        write_files(root, generated)
        if check_files(root, generated) != 0:
            raise AssertionError("fresh case samples did not pass check")
        corpus.write_text(corpus_text.replace("key = int 1", "key = int 2"), encoding="utf-8", newline="\n")
        changed, _ = expected_files(root)
        drift = io.StringIO()
        with redirect_stderr(drift):
            status = check_files(root, changed)
        if status != 1 or "changed samples/spaced-expected.txt" not in drift.getvalue():
            raise AssertionError("a changed corpus case did not report drift")
        corpus.write_text(corpus_text, encoding="utf-8", newline="\n")
        rejected = {
            "missing name": (f"x\t{relative}\tcase:absent\txini\tevidence.txt", "0 times"),
            "duplicated name": (f"x\t{relative}\tcase:duplicate\txini\tevidence.txt", "2 times"),
            "no name": (f"x\t{relative}\tcase:\txini\tevidence.txt", "names no case"),
            "non-corpus source": ("x\tplain.ini\tcase:spaced\tini\tplain-evidence.txt", "needs a .corpus source"),
            "empty input": (f"x\t{relative}\tcase:blank\txini\tevidence.txt", "empty input"),
            "duplicated expectation": (
                f"x\t{relative}\tcase:duplicate:expected\tplain text\tevidence.txt", "2 times"
            ),
            "input language": (f"x\t{relative}\tcase:spaced\tplain text\tevidence.txt", "must have language"),
            "expectation language": (f"x\t{relative}\tcase:spaced:expected\txini\tevidence.txt", "must have language"),
            "whole corpus": (f"x\t{relative}\t-\txini\tevidence.txt", "needs region case:"),
        }
        for label, (row, message) in rejected.items():
            manifest(good[0], row)
            try:
                expected_files(root)
            except ValueError as error:
                if f"samples.tsv:3: " not in str(error) or message not in str(error):
                    raise AssertionError(f"{label}: error lacks the manifest line or reason: {error}") from error
            else:
                raise AssertionError(f"{label}: row was accepted")
        without = corpus_text.replace("===|raw\n", "===\nno-expectation\n===\nx = 3\n===|raw\n", 1)
        corpus.write_text(without, encoding="utf-8", newline="\n")
        manifest(f"x\t{relative}\tcase:no-expectation:expected\tplain text\tevidence.txt")
        try:
            expected_files(root)
        except ValueError as error:
            if "empty expectation" not in str(error):
                raise AssertionError(f"a case without expectation gave the wrong error: {error}") from error
        else:
            raise AssertionError("a case without expectation was shown")


def self_test() -> int:
    """Exercise extraction, normalization, samples, command matching, and drift reporting."""
    with tempfile.TemporaryDirectory(prefix="docsite-snippets-selftest-") as temporary:
        root = Path(temporary)
        main = root / EXAMPLES_SOURCES / "main/java/example"
        test = root / EXAMPLES_SOURCES / "test/java/example"
        config = root / "build-config/docsite"
        commands = root / "docs/codeSnippets/commands"
        for directory in (main, test, config, commands):
            directory.mkdir(parents=True, exist_ok=True)
        (main / "Main.java").write_text(
            """class Main {
    // @start region=\"sampleOne\"
        /** Documentation. */
        * also dropped
        int value = 1;


        // kept
    // @end region=\"sampleOne\"
}
""",
            encoding="utf-8",
        )
        (test / "Test.java").write_text(
            """class Test {
    // @start region=\"testRegion\"
    int expected = 1;
    // @end
}
""",
            encoding="utf-8",
        )
        sample = root / "sample.xml"
        sample.write_text(
            """<root>
<!-- @start region=\"piece\" -->
  <value>one</value>
<!-- @end -->
</root>
""",
            encoding="utf-8",
        )
        whole_sample = root / "whole.txt"
        whole_sample.write_text("    error: one\n\n\n      --> main.c:1:1   \n", encoding="utf-8")
        conformance_input = root / SAMPLE_CORPUS_ROOTS[1] / "core/lexical/comment-line/input.xini"
        conformance_input.parent.mkdir(parents=True)
        conformance_input.write_text("#xini 1\n; note\nport = 8080\n", encoding="utf-8")
        evidence = root / "evidence.txt"
        evidence.write_text("The sample.xml and whole.txt files are read here.\n", encoding="utf-8")
        group_evidence = root / "group-evidence.txt"
        group_evidence.write_text("The runner walks the group \"core\".\n", encoding="utf-8")
        (config / "samples.tsv").write_text(
            "id\tsource\tregion\tlang\tevidence\n"
            "example\tsample.xml\tpiece\txml\tevidence.txt\n"
            "whole\twhole.txt\t-\tplain text\tevidence.txt\n"
            f"conformance\t{SAMPLE_CORPUS_ROOTS[1]}/core/lexical/comment-line/input.xini\t-\txini\tgroup-evidence.txt\n",
            encoding="utf-8",
        )
        (commands / "compile.sh").write_text("mvn -B compile\n", encoding="utf-8")
        (config / "commands.tsv").write_text(
            "id\tevidence\tchecked\ncompile\tevidence.txt\tyes\n",
            encoding="utf-8",
        )
        generated, entries = expected_files(root)
        if generated["regions/sampleOne.java"] != "int value = 1;\n\n// kept\n":
            raise AssertionError("documentation stripping or indentation normalization failed")
        if generated["regions/testRegion.java"] != "int expected = 1;\n":
            raise AssertionError("test-source regions were not extracted")
        if generated["samples/example.xml"] != "<value>one</value>\n":
            raise AssertionError("sample XML region was not normalized")
        if generated["samples/whole.txt"] != "    error: one\n\n\n      --> main.c:1:1   \n":
            raise AssertionError("whole-file sample was normalized instead of copied")
        if generated["samples/conformance.xini"] != "#xini 1\n; note\nport = 8080\n":
            raise AssertionError("conformance input sample was not copied")
        unproven = root / "build-config/docsite/unproven.tsv"
        unproven.write_text(
            "id\tsource\tregion\tlang\tevidence\n"
            f"conformance\t{SAMPLE_CORPUS_ROOTS[1]}/core/lexical/comment-line/input.xini\t-\txini\tevidence.txt\n",
            encoding="utf-8",
        )
        original_samples = (config / "samples.tsv").read_text(encoding="utf-8")
        (config / "samples.tsv").write_text(unproven.read_text(encoding="utf-8"), encoding="utf-8")
        try:
            expected_files(root)
        except ValueError:
            pass
        else:
            raise AssertionError("a conformance sample whose evidence names no part of its path was accepted")
        (config / "samples.tsv").write_text(original_samples, encoding="utf-8")
        unproven.unlink()
        write_files(root, generated)
        if check_files(root, generated) != 0:
            raise AssertionError("fresh generated files did not pass check")
        (root / "docs/codeSnippets/regions/sampleOne.java").write_bytes(b"int value = 1;\r\n\r\n// kept\r\n")
        if check_files(root, generated) != 1:
            raise AssertionError("CRLF generated content passed the byte-for-byte drift check")
        (root / "docs/codeSnippets/regions/sampleOne.java").write_text("changed\n", encoding="utf-8")
        (root / "docs/codeSnippets/regions/testRegion.java").unlink()
        (root / "docs/codeSnippets/regions/extra.java").write_text("extra\n", encoding="utf-8")
        nested = root / "docs/codeSnippets/regions/nested/typed.java"
        nested.parent.mkdir()
        nested.write_text("typed\n", encoding="utf-8")
        expected_error = io.StringIO()
        with redirect_stderr(expected_error):
            changed_status = check_files(root, generated)
        output = expected_error.getvalue()
        if changed_status != 1 or not all(value in output for value in (
            "changed regions/sampleOne.java", "missing regions/testRegion.java", "extra regions/extra.java",
            "extra regions/nested/typed.java",
        )):
            raise AssertionError("generated-file drift did not report changed, missing, and extra files")
        if not any(entry.path == "commands/compile.sh" for entry in entries):
            raise AssertionError("command was omitted from the index")
    invalid_cases = {
        "nested": "// @start region=a\n// @start region=b\n// @end\n// @end\n",
        "unclosed": "// @start region=a\nint x;\n",
        "empty": "// @start region=a\n/** docs */\n// @end\n",
        "duplicate": "// @start region=a\nint x;\n// @end\n// @start region=a\nint y;\n// @end\n",
        "casefolded": "// @start region=a\nint x;\n// @end\n// @start region=A\nint y;\n// @end\n",
        "tab": "// @start region=a\n\tint x;\n// @end\n",
    }
    for name, source_text in invalid_cases.items():
        with tempfile.TemporaryDirectory(prefix=f"docsite-snippets-{name}-") as temporary:
            root = Path(temporary)
            source = root / EXAMPLES_SOURCES / "main/java/Test.java"
            source.parent.mkdir(parents=True)
            source.write_text(source_text, encoding="utf-8")
            try:
                extract_regions(root)
            except ValueError:
                pass
            else:
                raise AssertionError(f"{name} region fixture was accepted")
    corpus_case_self_test()
    print("extract-snippets: self-test passed")
    return 0


def parse_args(arguments: list[str]) -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--check", action="store_true")
    modes.add_argument("--report", action="store_true")
    modes.add_argument("--self-test", action="store_true")
    parser.add_argument("--root", type=Path)
    return parser.parse_args(arguments)


def main(arguments: list[str]) -> int:
    """Run extraction, checking, reporting, or the self-test."""
    options = parse_args(arguments)
    if options.self_test:
        return self_test()
    root = (options.root or repository_root()).resolve()
    try:
        generated, entries = expected_files(root)
    except ValueError as error:
        print(f"extract-snippets: {error}", file=sys.stderr)
        return 2
    if options.check:
        return check_files(root, generated)
    if options.report:
        print_report(entries)
        return 0
    write_files(root, generated)
    print(f"extract-snippets: wrote {sum(entry.kind == 'region' for entry in entries)} regions and "
          f"{sum(entry.kind == 'sample' for entry in entries)} samples")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
