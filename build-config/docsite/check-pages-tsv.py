#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Validate the documentation page inventory and reading paths.

Usage:
  check-pages-tsv.py [PAGES.tsv] [--root DIR] [--doing ID ...]
  check-pages-tsv.py --self-test

The command exits with 0 for a valid inventory, 1 for validation findings, and 2 for malformed input.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path, PurePosixPath
import re
import sys
import tempfile

if str(Path(__file__).resolve().parent) not in sys.path:
    sys.path.insert(0, str(Path(__file__).resolve().parent))
from corpus import corpus_cases  # noqa: E402  (the shared corpus parser lives beside this script)

COLUMNS = (
    "id", "section", "group", "order", "file", "kind", "title", "stage", "state", "commit",
    "min_words", "max_words", "label", "sources", "depends",
)
PATH_COLUMNS = ("path", "title", "order", "page")
SECTIONS = (
    "get-started", "language", "write-configuration", "java-api", "tooling", "reference",
)
SECTION_TITLES = {
    "get-started": "Get started",
    "language": "Language reference",
    "write-configuration": "User guide",
    "java-api": "Java API guide",
    "tooling": "Tooling",
    "reference": "Reference",
}
SECTION_PREFIXES = {
    "get-started": "GS",
    "language": "LG",
    "write-configuration": "WC",
    "java-api": "JA",
    "tooling": "TL",
    "reference": "RF",
}
KINDS = (
    "hub", "quickstart", "tutorial", "howto", "concept", "reference", "troubleshooting", "example",
    "diagnostics",
)
KIND_ORDER = {
    "concept": 0,
    "howto": 1,
    "quickstart": 1,
    "tutorial": 1,
    "example": 2,
    "reference": 3,
    "diagnostics": 3,
    "troubleshooting": 4,
    "hub": -1,
}
# The documentation stages of the implementation plan; each owns at least one page.
STAGES = {"DOC0", "DOC1", "DOC2", "DOC6"}
STATES = {"todo", "doing", "done", "generated"}
# A generated page belongs to the stage that writes its generator; the stage may mark a row generated only once one
# of its generators exists under build-config/docsite.
GENERATOR_OWNERS = {
    "DOC0": ("gen-diagnostics.py", "gen-glossary.py"),
}
LABELS = {"-", "experimental"}
BOUNDS = {
    "hub": (0, 150),
    "quickstart": (300, 600),
    "tutorial": (500, 1300),
    "howto": (200, 900),
    "concept": (400, 1400),
    "reference": (None, None),
    "troubleshooting": (None, None),
    "example": (400, 1000),
    "diagnostics": (None, None),
}
BANNED_TITLES = {"Overview", "Introduction", "About", "Basics", "General", "Details", "Miscellaneous"}
FILE_RE = re.compile(r"^(" + "|".join(map(re.escape, SECTIONS)) + r")/[a-z0-9-]+\.topic$")
ID_RE = re.compile(r"^(" + "|".join(SECTION_PREFIXES.values()) + r")-[A-Za-z0-9-]+$")
STAGE_ID_RE = re.compile(r"[A-Z][A-Z0-9]*-[A-Za-z0-9-]+")
SOURCE_PREFIXES = {"ex", "snip", "region", "test", "golden", "codes", "type", "file", "case"}
CONFORMANCE_ROOT = "xini-conformance/src/test/resources/conformance"
TITLE_WORD_RE = re.compile(r"[A-Za-z0-9]+(?:['’-][A-Za-z0-9]+)*")


@dataclass(frozen=True)
class Row:
    """One inventory row with its original line number."""

    values: dict[str, str]
    line: int

    def __getitem__(self, key: str) -> str:
        return self.values[key]


@dataclass(frozen=True)
class Finding:
    """One validation finding."""

    line: int
    rule: str
    message: str
    warning: bool = False


def repository_root() -> Path:
    """Return the repository root containing the validator."""
    return Path(__file__).resolve().parents[2]


def parse_table(path: Path, columns: tuple[str, ...]) -> list[Row]:
    """Parse a strict tab-separated table."""
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except (OSError, UnicodeError) as error:
        raise ValueError(f"cannot read {path}: {error}") from error
    if not lines or tuple(lines[0].split("\t")) != columns:
        raise ValueError(f"header must be: {' '.join(columns)}")
    rows: list[Row] = []
    for number, line in enumerate(lines[1:], start=2):
        if not line:
            continue
        cells = line.split("\t")
        if len(cells) != len(columns):
            raise ValueError(f"line {number}: {len(cells)} columns, expected {len(columns)}")
        if any(cell == "" for cell in cells):
            raise ValueError(f"line {number}: empty cell; use '-' for no value")
        rows.append(Row(dict(zip(columns, cells, strict=True)), number))
    return rows


def duplicate_findings(rows: list[Row], field: str, rule: str, *, fold: bool = False) -> list[Finding]:
    """Report duplicate values of one field after optional case folding."""
    values = [row[field].casefold() if fold else row[field] for row in rows]
    duplicate_values = {value for value, count in Counter(values).items() if count > 1}
    return [
        Finding(row.line, rule, f"duplicate {field} {row[field]!r}")
        for row, value in zip(rows, values, strict=True)
        if value in duplicate_values
    ]


def parse_integer(row: Row, field: str, findings: list[Finding]) -> int | None:
    """Parse one non-negative integer cell and append a finding on failure."""
    try:
        value = int(row[field])
    except ValueError:
        findings.append(Finding(row.line, "bounds", f"{field} must be an integer or '-'"))
        return None
    if value < 0:
        findings.append(Finding(row.line, "bounds", f"{field} must not be negative"))
        return None
    return value


def read_stage_ids(root: Path) -> set[str] | None:
    """Read implementation-stage identifiers used by page dependencies, or nothing when the tree has no stage table."""
    path = root / "build-config/implementation/STAGES.tsv"
    try:
        lines = path.read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        return None
    except OSError:
        return set()
    return {line.split("\t", 1)[0] for line in lines[1:] if line}


def known_stage(dependency: str, stage_ids: set[str] | None) -> bool:
    """Look a dependency up in the stage table; without one accept the form of a stage id that is no page id."""
    if stage_ids is not None:
        return dependency in stage_ids
    return STAGE_ID_RE.fullmatch(dependency) is not None and ID_RE.fullmatch(dependency) is None


def marker_region_ids(root: Path) -> set[str]:
    """Collect Java region identifiers from example main and test sources."""
    ids: set[str] = set()
    pattern = re.compile(r'^\s*// @start region="?([A-Za-z0-9_-]+)"?\s*$')
    base = root / "xini-examples/src"
    for source_set in ("main/java", "test/java"):
        directory = base / source_set
        if not directory.is_dir():
            continue
        for path in sorted(directory.rglob("*.java")):
            try:
                lines = path.read_text(encoding="utf-8").splitlines()
            except (OSError, UnicodeError):
                continue
            ids.update(match.group(1) for line in lines if (match := pattern.match(line)))
    return ids


def corpus_case_names(path: Path) -> list[str]:
    """
    Return the case names of one line-oriented conformance corpus, in file order.

    The grammar is the corpus runner's, read by the shared corpus module. A file that cannot be read has no names.
    """
    try:
        return [case.name for case in corpus_cases(path)]
    except ValueError:
        return []


def case_exists(root: Path, value: str) -> bool:
    """
    Return whether one ``case:`` source names a conformance case directory, a corpus or one case of a corpus.

    The path is relative to the conformance resource root; ``#name`` must name exactly one case of a corpus file.
    """
    path_text, _, name = value.partition("#")
    path = PurePosixPath(path_text)
    if not path_text or path.is_absolute() or ".." in path.parts:
        return False
    target = root / CONFORMANCE_ROOT / path
    if not name:
        return target.exists()
    if not target.is_file() or not target.name.endswith(".corpus"):
        return False
    return corpus_case_names(target).count(name) == 1


def source_exists(root: Path, prefix: str, value: str, regions: set[str]) -> bool:
    """Return whether one inventory source reference resolves in the current tree."""
    examples = root / "xini-examples"
    if prefix == "file":
        path = PurePosixPath(value)
        if path.is_absolute() or ".." in path.parts:
            return False
        may_be_future = path.parts[:1] == ("docs",) or path.parts[:2] == ("build-config", "docsite")
        return may_be_future or (root / path).exists()
    if prefix == "region":
        return value in regions
    if prefix == "golden":
        return (examples / "src/test/resources/examples" / value).exists()
    if prefix == "ex":
        candidates = list((examples / "src/main/java").rglob(value if value.endswith(".java") else value + ".java"))
        return len(candidates) == 1
    if prefix == "snip":
        candidates = list((examples / "src/main/java").rglob(value if value.endswith(".java") else value + ".java"))
        return len(candidates) == 1
    if prefix == "test":
        candidates = list((examples / "src/test/java").rglob(value if value.endswith(".java") else value + ".java"))
        return len(candidates) == 1
    if prefix == "codes":
        return len(list(root.glob(f"*/src/test/resources/aether-codes/*/{value}.codes"))) == 1
    if prefix == "type":
        suffix = PurePosixPath(*value.split(".")).as_posix() + ".java"
        candidates = list(root.glob(f"xini*/src/main/java/de/splatgames/aether/xini/{suffix}"))
        return len(candidates) == 1
    if prefix == "case":
        return case_exists(root, value)
    return False


def title_findings(row: Row, proper_nouns: set[str]) -> list[Finding]:
    """Check title length, sentence case, banned words, and kind-specific form."""
    title = row["title"]
    words = TITLE_WORD_RE.findall(title)
    found: list[Finding] = []
    if len(title) > 60 or len(words) > 9:
        found.append(Finding(row.line, "title", "title exceeds 60 characters or 9 words"))
    if title in BANNED_TITLES or title.endswith((".", ":", "!")):
        found.append(Finding(row.line, "title", f"banned title form {title!r}"))
    for word in words[1:]:
        if word[:1].isupper() and word not in proper_nouns and not (word.isupper() and len(word) <= 6):
            found.append(Finding(row.line, "title", f"title is not sentence case at {word!r}"))
            break
    kind = row["kind"]
    if kind == "diagnostics" and not title.endswith(" diagnostics"):
        found.append(Finding(row.line, "title", "diagnostics title must end with 'diagnostics'"))
    if kind == "troubleshooting" and not title.endswith(" problems and fixes"):
        found.append(Finding(row.line, "title", "troubleshooting title must end with 'problems and fixes'"))
    if kind == "example" and not title.startswith("The "):
        found.append(Finding(row.line, "title", "example title must start with 'The'"))
    if kind == "howto" and words and (words[0] in {"A", "An", "The", "How"} or words[0].endswith("ing")):
        found.append(Finding(row.line, "title", "how-to title must start with an imperative verb phrase"))
    return found


def validate_pages(rows: list[Row], root: Path, allowed_doing: set[str]) -> list[Finding]:
    """Validate page rows against the inventory contract."""
    findings: list[Finding] = []
    if not rows:
        return [Finding(1, "rows", "inventory has no rows")]
    findings.extend(duplicate_findings(rows, "id", "uniqueness"))
    findings.extend(duplicate_findings(rows, "file", "uniqueness"))
    filenames = [PurePosixPath(row["file"]).name.casefold() for row in rows]
    duplicate_filenames = {name for name, count in Counter(filenames).items() if count > 1}
    findings.extend(
        Finding(row.line, "uniqueness", f"duplicate file name {PurePosixPath(row['file']).name!r}")
        for row, filename in zip(rows, filenames, strict=True) if filename in duplicate_filenames
    )
    findings.extend(duplicate_findings(rows, "title", "uniqueness"))

    proper_nouns = {
        "XINI", "INI", "Aether", "Nodes", "Java", "Maven", "Gradle", "JSON", "JSON-RPC", "TOML", "YAML",
        "JVM", "JUnit", "Language", "Server", "Protocol", "URIs", "VS", "Code", "IntelliJ", "API",
    }
    proper_file = root / "build-config/docsite/words/proper-nouns.txt"
    if proper_file.is_file():
        proper_nouns.update(
            line.strip() for line in proper_file.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.lstrip().startswith("#")
        )

    previous_section_index = -1
    orders: dict[str, list[int]] = defaultdict(list)
    section_rows: dict[str, list[Row]] = defaultdict(list)
    group_positions: dict[tuple[str, str], list[int]] = defaultdict(list)
    group_rows: dict[tuple[str, str], list[Row]] = defaultdict(list)
    regions = marker_region_ids(root)
    stage_ids = read_stage_ids(root)
    page_ids = {row["id"] for row in rows}
    states = {row["id"]: row["state"] for row in rows}

    for position, row in enumerate(rows):
        if not ID_RE.fullmatch(row["id"]):
            findings.append(Finding(row.line, "id", f"invalid page id {row['id']!r}"))
        if row["section"] not in SECTIONS:
            findings.append(Finding(row.line, "tree-sections", f"unknown section {row['section']!r}"))
        else:
            section_index = SECTIONS.index(row["section"])
            if section_index < previous_section_index:
                findings.append(Finding(row.line, "tree-sections", "sections are not in the required order"))
            previous_section_index = max(previous_section_index, section_index)
            section_rows[row["section"]].append(row)
        if row["kind"] not in KINDS:
            findings.append(Finding(row.line, "kind-one", f"unknown kind {row['kind']!r}"))
        if row["stage"] not in STAGES:
            findings.append(Finding(row.line, "vocabulary", f"unknown documentation stage {row['stage']!r}"))
        if row["state"] not in STATES:
            findings.append(Finding(row.line, "vocabulary", f"unknown state {row['state']!r}"))
        if row["label"] not in LABELS:
            findings.append(Finding(row.line, "vocabulary", f"unknown label {row['label']!r}"))
        if row["state"] == "generated":
            generators = GENERATOR_OWNERS.get(row["stage"], ())
            if not generators:
                findings.append(Finding(row.line, "state", f"generated page belongs to {row['stage']}, which owns no generator"))
            elif not any((root / "build-config/docsite" / name).is_file() for name in generators):
                findings.append(Finding(row.line, "state", f"generated page needs a generator of {row['stage']}: {', '.join(generators)}"))
        if row["state"] == "doing" and row["id"] not in allowed_doing:
            findings.append(Finding(row.line, "state", f"unexpected doing row {row['id']}"))
        if not FILE_RE.fullmatch(row["file"]) or not row["file"].startswith(row["section"] + "/"):
            findings.append(Finding(row.line, "tree-depth", f"invalid topic path {row['file']!r}"))
        order = parse_integer(row, "order", findings)
        if order is not None:
            if order in orders[row["section"]]:
                findings.append(Finding(row.line, "order", f"duplicate order {order} in section"))
            if orders[row["section"]] and order <= orders[row["section"]][-1]:
                findings.append(Finding(row.line, "order", "order must increase strictly inside a section"))
            orders[row["section"]].append(order)
        if row["group"] != "-":
            key = (row["section"], row["group"])
            group_positions[key].append(position)
            group_rows[key].append(row)
        if row["kind"] in KINDS:
            findings.extend(title_findings(row, proper_nouns))
        parsed_bounds = {
            field: parse_integer(row, field, findings) if row[field] != "-" else None
            for field in ("min_words", "max_words")
        }
        minimum, maximum = BOUNDS.get(row["kind"], (None, None))
        if minimum is not None and parsed_bounds["min_words"] is not None and parsed_bounds["min_words"] < minimum:
            findings.append(Finding(row.line, "bounds", f"min_words is below the {row['kind']} range"))
        if maximum is not None and parsed_bounds["max_words"] is not None and parsed_bounds["max_words"] > maximum:
            findings.append(Finding(row.line, "bounds", f"max_words is above the {row['kind']} range"))
        if (parsed_bounds["min_words"] is not None and parsed_bounds["max_words"] is not None
                and parsed_bounds["min_words"] > parsed_bounds["max_words"]):
            findings.append(Finding(row.line, "bounds", "min_words must not exceed max_words"))

        if row["sources"] != "-":
            for source in row["sources"].split(";"):
                if ":" not in source:
                    findings.append(Finding(row.line, "sources", f"malformed source {source!r}"))
                    continue
                prefix, value = source.split(":", 1)
                if prefix not in SOURCE_PREFIXES:
                    findings.append(Finding(row.line, "sources", f"unknown source prefix {prefix!r}"))
                elif not source_exists(root, prefix, value, regions):
                    findings.append(Finding(row.line, "sources", f"source does not resolve: {source}"))

        if row["depends"] != "-":
            for dependency in row["depends"].split(";"):
                if dependency not in page_ids and not known_stage(dependency, stage_ids):
                    findings.append(Finding(row.line, "depends", f"unknown dependency {dependency!r}"))
                if dependency == row["id"]:
                    findings.append(Finding(row.line, "depends", "page depends on itself"))
                if row["state"] in {"done", "generated"} and dependency in states:
                    if states[dependency] not in {"done", "generated"}:
                        findings.append(Finding(row.line, "depends", f"completed page depends on {dependency} in state {states[dependency]}"))

        topic = root / "docs/topics" / row["file"]
        exists = topic.is_file()
        if row["state"] in {"done", "generated"} and not exists:
            findings.append(Finding(row.line, "tree-reachable", f"{row['state']} page is missing {row['file']}"))
        if row["state"] == "todo" and exists:
            findings.append(Finding(row.line, "state", f"todo page already exists: {row['file']}"))

    topics_root = root / "docs/topics"
    actual_topics = {
        path.relative_to(topics_root).as_posix()
        for path in topics_root.rglob("*.topic")
        if path.name != "lib.topic"
    } if topics_root.is_dir() else set()
    inventoried_topics = {row["file"] for row in rows}
    for extra in sorted(actual_topics - inventoried_topics):
        findings.append(Finding(1, "tree-reachable", f"topic has no inventory row: {extra}"))

    for section in SECTIONS:
        hubs = [row for row in section_rows.get(section, []) if row["kind"] == "hub" and row["group"] == "-" and row["order"] == "0"]
        if len(hubs) != 1:
            line = section_rows.get(section, [rows[0]])[0].line
            findings.append(Finding(line, "tree-sections", f"section {section!r} must have exactly one order-zero hub"))

    for key, positions in group_positions.items():
        if positions != list(range(min(positions), max(positions) + 1)):
            findings.append(Finding(group_rows[key][0].line, "groups", f"group {key[1]!r} is not contiguous"))
        sequence = [KIND_ORDER.get(row["kind"], -1) for row in group_rows[key]]
        if sequence != sorted(sequence):
            findings.append(Finding(group_rows[key][0].line, "tree-order", f"page kinds go backwards in group {key[1]!r}"))
        if not 3 <= len(group_rows[key]) <= 9:
            findings.append(Finding(group_rows[key][0].line, "tree-breadth", f"group {key[1]!r} has {len(group_rows[key])} pages", True))

    for section, members in section_rows.items():
        entries = sum(1 for row in members if row["group"] == "-" and row["order"] != "0")
        entries += len({row["group"] for row in members if row["group"] != "-"})
        if not 3 <= entries <= 9:
            findings.append(Finding(members[0].line, "tree-breadth", f"section {section!r} has {entries} entries", True))
        if entries > 9:
            findings.append(Finding(members[0].line, "tree-sections", f"section {section!r} has more than nine top-level entries"))

    represented = {row["stage"] for row in rows}
    for stage in sorted(STAGES - represented):
        findings.append(Finding(1, "stages", f"stage {stage} owns no page"))

    graph = {
        row["id"]: [value for value in row["depends"].split(";") if value in page_ids]
        if row["depends"] != "-" else []
        for row in rows
    }
    visiting: set[str] = set()
    visited: set[str] = set()

    def visit(page: str) -> bool:
        if page in visiting:
            return True
        if page in visited:
            return False
        visiting.add(page)
        cyclic = any(visit(dependency) for dependency in graph[page])
        visiting.remove(page)
        visited.add(page)
        return cyclic

    for row in rows:
        if visit(row["id"]):
            findings.append(Finding(row.line, "depends", f"dependency cycle reaches {row['id']}"))
            break
    return findings


def validate_paths(rows: list[Row], pages: list[Row]) -> list[Finding]:
    """Validate ordered reading lists against page identifiers."""
    findings: list[Finding] = []
    page_ids = {row["id"] for row in pages}
    groups: dict[str, list[Row]] = defaultdict(list)
    for row in rows:
        groups[row["path"]].append(row)
        if row["page"] not in page_ids:
            findings.append(Finding(row.line, "paths", f"unknown page {row['page']!r}"))
    for path, members in groups.items():
        if not 2 <= len(members) <= 7:
            findings.append(Finding(members[0].line, "paths", f"path {path!r} has {len(members)} pages"))
        expected = [str(number) for number in range(1, len(members) + 1)]
        actual = [row["order"] for row in members]
        if actual != expected:
            findings.append(Finding(members[0].line, "paths", f"path {path!r} orders must be 1 through {len(members)}"))
    return findings


def format_finding(path: Path, finding: Finding) -> str:
    """Format one finding for command-line output."""
    mark = "warn" if finding.warning else "gate"
    return f"{path}:{finding.line}: [{mark}] inventory-{finding.rule}: {finding.message}"


def run_validation(pages_path: Path, root: Path, allowed_doing: set[str]) -> tuple[list[Finding], list[Finding]]:
    """Parse and validate the inventory and its adjacent reading-list table."""
    pages = parse_table(pages_path, COLUMNS)
    paths_path = pages_path.with_name("PATHS.tsv")
    paths = parse_table(paths_path, PATH_COLUMNS)
    page_findings = validate_pages(pages, root, allowed_doing)
    path_findings = validate_paths(paths, pages)
    return page_findings, path_findings


def self_test() -> int:
    """Exercise strict parsing and every inventory validator family with literal fixtures."""
    with tempfile.TemporaryDirectory(prefix="docsite-tsv-selftest-") as temporary:
        root = Path(temporary)
        (root / "build-config/implementation").mkdir(parents=True)
        (root / "build-config/docsite").mkdir(parents=True)
        (root / "docs/topics").mkdir(parents=True)
        (root / "build-config/implementation/STAGES.tsv").write_text(
            "stage\tmodule\tdocs\tproduces\tdepends\tstate\tcommit\tnotes\nIMPL-ready\tx\tx\tx\t-\tdone\t-\t-\n",
            encoding="utf-8",
        )
        prefixes = tuple(SECTION_PREFIXES[section] for section in SECTIONS)
        owners = sorted(STAGES)
        conformance = root / CONFORMANCE_ROOT
        (conformance / "core/lexical/comment-line").mkdir(parents=True)
        (conformance / "core/lexical/comment-line/case.json").write_text("{}\n", encoding="utf-8")
        (conformance / "core/values.values.corpus").write_text(
            "===\nplain-int\n:ok\n===\nx = 1\n---\nx = int 1\n"
            "===\ntwice\n===\nx = 3\n---\nx = int 3\n"
            "===\ntwice\n===\nx = 4\n"
            "===\nseparator-in-line\n===\nk = a\u2028===\u2028not-split\u2028===\n---\nk = a\n"
            "===|raw\nraw-text\n===|raw\nx = 2\n---|raw\n===\nnot-a-case\n===\nx = 5\n",
            encoding="utf-8",
        )
        baseline: list[Row] = []
        line = 2
        owner = 0
        for section_index, section in enumerate(SECTIONS):
            hub = dict.fromkeys(COLUMNS, "-")
            hub.update(
                id=f"{prefixes[section_index]}-hub",
                section=section,
                group="-",
                order="0",
                file=f"{section}/{section}-hub.topic",
                kind="hub",
                title=SECTION_TITLES[section],
                stage="DOC0",
                state="todo",
                commit="-",
                min_words="0",
                max_words="150",
                label="-",
                sources="-",
                depends="-",
            )
            baseline.append(Row(hub, line))
            line += 1
            for entry in range(1, 4):
                values = dict.fromkeys(COLUMNS, "-")
                values.update(
                    id=f"{prefixes[section_index]}-entry-{entry}",
                    section=section,
                    group="-",
                    order=str(entry * 10),
                    file=f"{section}/entry-{entry}-{section_index}.topic",
                    kind="reference",
                    title=f"Entry {entry} for {section.replace('-', ' ')}",
                    stage=owners[owner % len(owners)],
                    state="todo",
                    commit="-",
                    min_words="-",
                    max_words="-",
                    label="-",
                    sources="-",
                    depends="-",
                )
                owner += 1
                baseline.append(Row(values, line))
                line += 1

        baseline_findings = validate_pages(baseline, root, set())
        if baseline_findings:
            raise AssertionError(f"valid page fixture failed: {baseline_findings}")
        path_rows = [
            Row({"path": "Start", "title": "First", "order": "1", "page": baseline[1]["id"]}, 2),
            Row({"path": "Start", "title": "Second", "order": "2", "page": baseline[2]["id"]}, 3),
        ]
        if validate_paths(path_rows, baseline):
            raise AssertionError("valid path fixture failed")

        malformed = root / "build-config/docsite/malformed.tsv"
        malformed.write_text("wrong\theader\n", encoding="utf-8")
        try:
            parse_table(malformed, COLUMNS)
        except ValueError:
            pass
        else:
            raise AssertionError("malformed header was accepted")

        def changed(position: int, **updates: str) -> list[Row]:
            rows = [Row(dict(row.values), row.line) for row in baseline]
            rows[position].values.update(updates)
            return rows

        cases: list[tuple[str, list[Row]]] = []
        cases.append(("uniqueness", baseline + [Row(dict(baseline[0].values), line)]))
        cases.append(("kind-one", changed(1, kind="unknown")))
        cases.append(("vocabulary", changed(1, label="unknown")))
        cases.append(("tree-sections", [*baseline[4:], *baseline[:4]]))
        cases.append(("tree-depth", changed(1, file="wrong/UPPER.topic")))
        cases.append(("order", changed(2, order="10")))
        cases.append(("title", changed(1, title="Overview")))
        cases.append(("bounds", changed(0, max_words="151")))
        cases.append(("state", changed(1, state="doing")))
        cases.append(("tree-reachable", changed(1, state="done")))
        cases.append(("depends", changed(1, depends="missing-page")))
        cases.append(("depends", changed(1, depends="GS-instal")))
        cases.append(("depends", changed(1, depends="ZZ9-nothing")))
        cases.append(("sources", changed(1, sources="unknown:value")))
        cases.append(("bounds", changed(1, min_words="900", max_words="10")))
        cases.append(("uniqueness", changed(1, file="language/entry-1-1.topic")))
        cases.append(("vocabulary", changed(1, stage="DOC3")))
        no_doc6 = [Row(dict(row.values), row.line) for row in baseline]
        for row in no_doc6:
            if row["stage"] == "DOC6":
                row.values["stage"] = "DOC2"
        cases.append(("stages", no_doc6))
        seventh = dict(baseline[-1].values)
        seventh.update(id="RF-kits", section="kits", order="90", file="kits/kits.topic", title="Kits")
        cases.append(("tree-sections", baseline + [Row(seventh, line)]))
        cases.append(("tree-sections", [*baseline[:4], *baseline[8:12], *baseline[4:8], *baseline[12:]]))
        cases.append(("tree-depth", changed(9, file="language/entry-1-2-moved.topic")))
        cases.append(("id", changed(5, id="PS-entry-1")))
        cases.append(("sources", changed(1, sources="case:core/lexical/no-such-case")))
        cases.append(("sources", changed(1, sources="case:core/values.values.corpus#missing")))
        cases.append(("sources", changed(1, sources="case:core/values.values.corpus#twice")))
        cases.append(("sources", changed(1, sources="case:core/values.values.corpus#not-a-case")))
        cases.append(("sources", changed(1, sources="case:core/values.values.corpus#not-split")))
        cases.append(("sources", changed(1, sources="case:core/lexical/comment-line#plain-int")))
        cases.append(("sources", changed(1, sources="case:../conformance/core/lexical/comment-line")))
        grouped = [Row(dict(row.values), row.line) for row in baseline]
        for position in (1, 2, 3):
            grouped[position].values["group"] = "Group"
            grouped[position].values["kind"] = "reference"
        grouped[3].values["kind"] = "concept"
        cases.append(("tree-order", grouped))
        narrow_group = [Row(dict(row.values), row.line) for row in baseline]
        narrow_group[1].values["group"] = "Short group"
        narrow_group[2].values["group"] = "Short group"
        cases.append(("tree-breadth", narrow_group))
        noncontiguous = [Row(dict(row.values), row.line) for row in baseline]
        noncontiguous[1].values["group"] = "Split group"
        noncontiguous[3].values["group"] = "Split group"
        cases.append(("groups", noncontiguous))
        for expected_rule, rows in cases:
            actual = {finding.rule for finding in validate_pages(rows, root, set())}
            if expected_rule not in actual:
                raise AssertionError(f"{expected_rule} mutation was not detected: {actual}")

        resolving = changed(
            1,
            sources="case:core/lexical/comment-line;case:core/values.values.corpus;"
            "case:core/values.values.corpus#plain-int;case:core/values.values.corpus#raw-text;"
            "case:core/values.values.corpus#separator-in-line",
        )
        resolving_findings = validate_pages(resolving, root, set())
        if resolving_findings:
            raise AssertionError(f"resolving case sources failed: {resolving_findings}")

        generated_topic = root / "docs/topics" / baseline[1]["file"]
        generated_topic.parent.mkdir(parents=True, exist_ok=True)
        generated_topic.write_text("<topic/>\n", encoding="utf-8")
        reference_generator = root / "build-config/docsite/gen-diagnostics.py"
        owned = changed(1, stage="DOC0", state="generated")
        if "state" not in {finding.rule for finding in validate_pages(owned, root, set())}:
            raise AssertionError("generated page was accepted before its stage's generator exists")
        reference_generator.write_text("", encoding="utf-8")
        owned_findings = validate_pages(owned, root, set())
        if owned_findings:
            raise AssertionError(f"generated page of the generator's stage failed: {owned_findings}")
        foreign = changed(1, stage="DOC1", state="generated")
        if "state" not in {finding.rule for finding in validate_pages(foreign, root, set())}:
            raise AssertionError("generated page of a stage without a generator was accepted")
        reference_generator.unlink()
        generated_topic.unlink()

        invalid_paths = [Row(dict(row.values), row.line) for row in path_rows]
        invalid_paths[1].values["order"] = "3"
        if "paths" not in {finding.rule for finding in validate_paths(invalid_paths, baseline)}:
            raise AssertionError("invalid path order was not detected")
        # Without a stage table a stage id cannot be resolved; everything else a dependency names still is.
        def depends_messages(dependency: str) -> list[str]:
            rows = changed(1, depends=dependency)
            return [finding.message for finding in validate_pages(rows, root, set()) if finding.rule == "depends"]

        stage_table = root / "build-config/implementation/STAGES.tsv"
        stage_table.write_text("stage\n", encoding="utf-8")
        if depends_messages("IMPL-ready") != ["unknown dependency 'IMPL-ready'"]:
            raise AssertionError("an empty stage table accepted an unknown stage id")
        stage_table.unlink()
        for dependency, expected in (
            ("IMPL-ready;ZZ9-nothing;GS-entry-2", []),
            ("GS-instal", ["unknown dependency 'GS-instal'"]),
            ("missing-page", ["unknown dependency 'missing-page'"]),
            ("IMPL-ready;RF-gone", ["unknown dependency 'RF-gone'"]),
        ):
            actual = depends_messages(dependency)
            if actual != expected:
                raise AssertionError(f"dependency {dependency} without a stage table: expected {expected}, got {actual}")
    print("check-pages-tsv: self-test passed")
    return 0


def parse_args(arguments: list[str]) -> argparse.Namespace:
    """Parse command-line arguments."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pages", nargs="?", type=Path)
    parser.add_argument("--root", type=Path)
    parser.add_argument("--doing", action="append", default=[])
    parser.add_argument("--self-test", action="store_true")
    return parser.parse_args(arguments)


def main(arguments: list[str]) -> int:
    """Run inventory validation or its self-test."""
    options = parse_args(arguments)
    if options.self_test:
        return self_test()
    root = (options.root or repository_root()).resolve()
    pages_path = (options.pages or root / "build-config/docsite/PAGES.tsv").resolve()
    try:
        page_findings, path_findings = run_validation(pages_path, root, set(options.doing))
    except ValueError as error:
        print(f"check-pages-tsv: {error}", file=sys.stderr)
        return 2
    paths_path = pages_path.with_name("PATHS.tsv")
    for finding in page_findings:
        print(format_finding(pages_path, finding))
    for finding in path_findings:
        print(format_finding(paths_path, finding))
    gates = sum(not finding.warning for finding in page_findings + path_findings)
    warnings = sum(finding.warning for finding in page_findings + path_findings)
    print(f"check-pages-tsv: {gates} gate findings, {warnings} warnings, {len(parse_table(pages_path, COLUMNS))} pages")
    return 1 if gates else 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
