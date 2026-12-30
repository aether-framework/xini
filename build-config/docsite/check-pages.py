#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Check Writerside topics, generated inputs, prose, links, and code includes.

Usage:
  check-pages.py
  check-pages.py --page ID
  check-pages.py --measure ID
  check-pages.py --build
  check-pages.py --self-test

The command exits with 0 after a clean check, 1 for gate findings, and 2 for malformed inputs.
"""
from __future__ import annotations

import argparse
from collections import Counter
from functools import cache
import importlib.util
import json
from dataclasses import dataclass, field
from pathlib import Path, PurePosixPath
import re
import shutil
import statistics
import subprocess
import sys
import tempfile
from typing import Iterator
from urllib.parse import urlsplit
import xml.etree.ElementTree as ET
from xml.parsers import expat

WORD_RE = re.compile(r"[A-Za-z0-9]+(?:['’-][A-Za-z0-9]+)*")
ENTITY_RE = re.compile(r"&([A-Za-z][A-Za-z0-9._-]*);")
RAW_XML_BLOCK_RE = re.compile(r"<!\[CDATA\[.*?]]>|<!--.*?-->", re.DOTALL)
# The Writerside builder knows no "xini" language (CDE016): a XINI sample is shown in an "ini" block.
SHOWN_LANGUAGE = {"xini": "ini"}
CODE_RE = re.compile(r"\b[A-Z]{2,4}\d{4}\b")
# The site's own design choices: they live in docs/cfg/buildprofiles.xml, docs/v.list and docs/images/logo.svg, and the
# checks below hold only their form, so a changed colour, download page, banner or API host is a change of one file.
COLOR_RE = re.compile(r"#[0-9A-Fa-f]{6}")
BRANDED_PROFILE_FORMS = {
    "primary-color": COLOR_RE,
    "link-color": COLOR_RE,
    "link-color-dark": COLOR_RE,
    "web-root": re.compile(r"https://[A-Za-z0-9.-]+(?:/[A-Za-z0-9._-]+)*"),
    "download-page": re.compile(r"https://[A-Za-z0-9.-]+/\S*"),
    "download-title": re.compile(r"\S.*"),
    "custom-banner": re.compile(r"\S.*"),
    "versions-switcher": re.compile(r"https://[A-Za-z0-9.-]+/\S*\.json"),
}
PROJECT_MODULES = "xini*"
BOM_POM = "xini-bom/pom.xml"
ACRONYM_RE = re.compile(r"\b[A-Z]{2,6}s?\b")
VARIABLE_RE = re.compile(r"%[A-Za-z][A-Za-z0-9_-]*%")
TOPIC_PATH_RE = re.compile(r".+/[^/]+\.topic(?:#[^#]+)?$")
SUPPRESSION_RE = re.compile(r"^\s*gate:\s*allow\s+([a-z0-9-]+)\s+-\s+(.+?)\s*$")
SCHEME_RE = re.compile(r"^[A-Za-z][A-Za-z0-9+.-]*:|^//")
TOPIC_REFERENCE_ATTRIBUTES = {"href", "from"}
INLINE_PLACEHOLDERS = {"code", "path", "shortcut", "control", "ui-path", "math"}
PAYLOADS = {
    "hub": {"section-starting-page"},
    "quickstart": {"code-block"},
    "tutorial": {"code-block", "procedure"},
    "howto": {"code-block", "procedure"},
    "concept": {"table", "code-block"},
    "reference": {"table", "deflist"},
    "troubleshooting": {"chapter"},
    "example": {"code-block", "table"},
    "diagnostics": {"chapter"},
}
PAYLOAD_LIMITS = {
    "hub": 40, "quickstart": 100, "tutorial": 100, "howto": 150, "concept": 200,
    "reference": 60, "troubleshooting": 60, "example": 150, "diagnostics": 30,
}
BANNED_TITLES = {"Overview", "Introduction", "About", "Basics", "General", "Details", "Miscellaneous"}
# Writerside has no XINI highlighter and rejects lang="xini"; a .xini sample is shown with the INI highlighter.
SHOWN_LANGUAGE = {"xini": "ini"}
CODE_LANGUAGES = {
    "java", "xml", "kotlin", "groovy", "json", "properties", "ini", "c", "wasm", "shell", "console",
    "plain text", "plantuml",
}
BANNED_ELEMENTS = {"br", "format", "inline-frame", "video", "api-doc"}
BOXES = {"note", "tip", "warning"}
BLOCKS = {"list", "deflist", "table", "code-block", "compare", "tabs", "procedure", "img", "plantuml"}
FULL_RULE_IDS = {
    "tree-sections", "tree-depth", "tree-breadth", "tree-order", "tree-reachable", "kind-one", "title-banned", "title-form", "hub-prose", "hub-cards", "tutorial-next",
    "concept-payload", "size-upper", "size-lower", "size-entry", "payload-distance", "lead-size",
    "lead-announce", "summary-present", "closing-seealso", "closing-next", "sentence-length",
    "sentence-median", "paragraph-size", "paragraph-run", "chapter-prose", "code-density", "block-intro",
    "block-adjacent", "paragraph-single", "concept-paragraphs", "chapter-content", "bold-run",
    "word-address", "word-first-person", "word-future", "word-passive", "word-filler", "word-timeless",
    "word-latin", "word-contraction", "word-may", "word-self-reference", "word-reader-first",
    "word-synonym", "word-acronym", "word-marks", "word-locator", "word-british", "planning",
    "tooltip-first", "heading-case", "heading-size", "heading-form", "heading-depth",
    "heading-single-child", "heading-text-between", "heading-unique", "heading-clean", "heading-front",
    "list-size", "list-depth", "list-item", "list-parallel", "list-deflist", "procedure-required",
    "procedure-title", "step-verb", "step-count", "step-size", "table-header", "table-empty", "table-cell",
    "table-columns", "table-series", "box-count", "box-size", "box-position", "link-text", "link-once",
    "link-count", "link-place", "link-code", "link-api", "link-href-path", "seealso-category", "code-lang", "code-src", "code-lines",
    "code-width", "code-output", "code-noise", "code-placeholder", "code-names", "code-literals",
    "code-tabs", "diagram-language", "diagram-layout", "diagram-nodes", "diagram-label", "diagram-skin",
    "image-alt", "image-place", "markup-format", "markup-name", "markup-ids", "markup-banned",
    "markup-schema", "markup-entity", "label-experimental", "profile", "variables", "undefined-variable",
    "web-description",
}
WARNING_RULES = {
    "title-form", "tree-breadth", "size-lower", "sentence-median", "word-address", "word-passive",
    "word-reader-first", "word-synonym", "tooltip-first", "heading-form", "heading-front", "list-parallel",
    "step-verb", "step-count", "table-series", "code-output", "code-placeholder", "diagram-label",
}
GLOBAL_RULE_IDS = {
    "kind-one", "markup-format", "profile", "tree-breadth", "tree-depth", "tree-order", "tree-reachable",
    "tree-sections", "variables", "web-description",
}
# What a search engine shows below the title: shorter says too little, longer is cut off.
WEB_DESCRIPTION_LENGTH = (70, 160)
UNSUPPRESSIBLE_PREFIXES = ("markup", "code-src", "planning", "site-")


@dataclass
class Comment:
    """One XML comment at its source line."""

    text: str
    line: int


@dataclass
class Node:
    """One parsed XML element with ordered mixed content and source position."""

    tag: str
    attrs: dict[str, str]
    line: int
    parent: Node | None = None
    parts: list[str | Node | Comment] = field(default_factory=list)

    @property
    def children(self) -> list[Node]:
        """Return direct element children."""
        return [part for part in self.parts if isinstance(part, Node)]


@dataclass(frozen=True)
class Page:
    """One page-inventory row."""

    id: str
    section: str
    group: str
    order: int
    file: str
    kind: str
    title: str
    stage: str
    state: str
    commit: str
    min_words: int | None
    max_words: int | None
    label: str
    sources: str
    depends: str
    line: int


@dataclass(frozen=True)
class Finding:
    """One page-gate or warning result."""

    path: Path
    line: int
    rule: str
    message: str
    warning: bool = False


@dataclass
class Document:
    """A parsed topic and its inventory context."""

    path: Path
    root: Node
    comments: list[Comment]
    entities: list[tuple[int, str]]
    page: Page | None
    generated: bool


class MalformedInput(ValueError):
    """A malformed input that prevents reliable checking."""


class TopicParser:
    """Parse a topic with Expat while retaining source lines and comments."""

    def parse(self, path: Path) -> tuple[Node, list[Comment], list[tuple[int, str]]]:
        """Parse one strict UTF-8 topic without loading its external document type."""
        try:
            text = path.read_text(encoding="utf-8", errors="strict")
        except (OSError, UnicodeError) as error:
            raise MalformedInput(f"{path}: cannot read as UTF-8: {error}") from error
        entities: list[tuple[int, str]] = []

        def rewrite_markup(chunk: str, offset: int) -> str:
            def replace_entity(match: re.Match[str]) -> str:
                name = match.group(1)
                if name in {"amp", "lt", "gt", "apos", "quot"}:
                    return match.group(0)
                entities.append((text.count("\n", 0, offset + match.start()) + 1, name))
                return "&amp;" + name + ";"

            return ENTITY_RE.sub(replace_entity, chunk)

        pieces: list[str] = []
        position = 0
        for raw_block in RAW_XML_BLOCK_RE.finditer(text):
            pieces.append(rewrite_markup(text[position:raw_block.start()], position))
            pieces.append(raw_block.group(0))
            position = raw_block.end()
        pieces.append(rewrite_markup(text[position:], position))
        parse_text = "".join(pieces)
        parser = expat.ParserCreate()
        parser.SetParamEntityParsing(expat.XML_PARAM_ENTITY_PARSING_NEVER)
        stack: list[Node] = []
        roots: list[Node] = []
        comments: list[Comment] = []

        def start(name: str, attrs: dict[str, str]) -> None:
            parent = stack[-1] if stack else None
            node = Node(name, dict(attrs), parser.CurrentLineNumber, parent)
            if parent is None:
                roots.append(node)
            else:
                parent.parts.append(node)
            stack.append(node)

        def end(_name: str) -> None:
            stack.pop()

        def data(value: str) -> None:
            if stack and value:
                if stack[-1].parts and isinstance(stack[-1].parts[-1], str):
                    stack[-1].parts[-1] += value
                else:
                    stack[-1].parts.append(value)

        def comment(value: str) -> None:
            item = Comment(value, parser.CurrentLineNumber)
            comments.append(item)
            if stack:
                stack[-1].parts.append(item)

        parser.StartElementHandler = start
        parser.EndElementHandler = end
        parser.CharacterDataHandler = data
        parser.CommentHandler = comment
        parser.ExternalEntityRefHandler = lambda *unused: 1
        try:
            parser.Parse(parse_text, True)
        except expat.ExpatError as error:
            raise MalformedInput(f"{path}:{error.lineno}: malformed XML: {error}") from error
        if len(roots) != 1:
            raise MalformedInput(f"{path}: expected one root element")
        return roots[0], comments, entities



# The path below the documentation host where the JavaDoc of XINI is published.
API_PATH = "/java/aether/xini"
VERSIONS_FILE = "build-config/docsite/versions.json"

def repository_root() -> Path:
    """Return the repository root containing this script."""
    return Path(__file__).resolve().parents[2]


def read_list(path: Path) -> list[str]:
    """Read non-comment entries from a word-list file."""
    try:
        return [
            line.strip() for line in path.read_text(encoding="utf-8", errors="strict").splitlines()
            if line.strip() and not line.lstrip().startswith("#")
        ]
    except (OSError, UnicodeError) as error:
        raise MalformedInput(f"{path}: cannot read word list: {error}") from error


def read_stage_ids(root: Path) -> list[str]:
    """Read the implementation-stage identifiers, none when the tree holds no stage table."""
    try:
        lines = (root / "build-config/implementation/STAGES.tsv").read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        return []
    return [line.split("\t", 1)[0] for line in lines[1:] if line]


def read_mapping(path: Path, header: tuple[str, str] | None = None) -> list[tuple[str, str]]:
    """Read a strict two-column tab-separated word mapping."""
    lines = read_list(path)
    if header is not None:
        if not lines or tuple(lines.pop(0).split("\t")) != header:
            raise MalformedInput(f"{path}: unexpected header")
    values: list[tuple[str, str]] = []
    for line_number, line in enumerate(lines, start=2 if header else 1):
        cells = line.split("\t")
        if len(cells) != 2 or not all(cells):
            raise MalformedInput(f"{path}:{line_number}: expected two non-empty cells")
        values.append((cells[0], cells[1]))
    return values


def read_pages(root: Path) -> list[Page]:
    """Read strict page rows needed by the content gate."""
    path = root / "build-config/docsite/PAGES.tsv"
    try:
        lines = path.read_text(encoding="utf-8", errors="strict").splitlines()
    except (OSError, UnicodeError) as error:
        raise MalformedInput(f"{path}: cannot read inventory: {error}") from error
    expected = (
        "id", "section", "group", "order", "file", "kind", "title", "stage", "state", "commit",
        "min_words", "max_words", "label", "sources", "depends",
    )
    if not lines or tuple(lines[0].split("\t")) != expected:
        raise MalformedInput(f"{path}: unexpected header")
    pages: list[Page] = []
    for line_number, line in enumerate(lines[1:], start=2):
        if not line:
            continue
        cells = line.split("\t")
        if len(cells) != len(expected):
            raise MalformedInput(f"{path}:{line_number}: expected {len(expected)} cells")
        row = dict(zip(expected, cells, strict=True))
        try:
            pages.append(
                Page(
                    row["id"], row["section"], row["group"], int(row["order"]), row["file"], row["kind"],
                    row["title"], row["stage"], row["state"], row["commit"],
                    None if row["min_words"] == "-" else int(row["min_words"]),
                    None if row["max_words"] == "-" else int(row["max_words"]),
                    row["label"], row["sources"], row["depends"], line_number,
                )
            )
        except ValueError as error:
            raise MalformedInput(f"{path}:{line_number}: invalid integer: {error}") from error
    return pages


def walk(node: Node) -> Iterator[Node]:
    """Yield an element and every descendant in document order."""
    yield node
    for child in node.children:
        yield from walk(child)


def ancestors(node: Node) -> Iterator[Node]:
    """Yield element ancestors from the parent outward."""
    value = node.parent
    while value is not None:
        yield value
        value = value.parent


def verbatim_text(node: Node) -> str:
    """Return element text without changing whitespace."""
    pieces: list[str] = []
    for part in node.parts:
        if isinstance(part, str):
            pieces.append(part)
        elif isinstance(part, Node):
            pieces.append(verbatim_text(part))
    return "".join(pieces)


def raw_text(node: Node, *, placeholders: bool = False) -> str:
    """Return element text, optionally replacing inline code-like elements."""
    pieces: list[str] = []
    for part in node.parts:
        if isinstance(part, str):
            pieces.append(part)
        elif isinstance(part, Node):
            if placeholders and part.tag in INLINE_PLACEHOLDERS:
                pieces.append(" X ")
            else:
                pieces.append(raw_text(part, placeholders=placeholders))
    return re.sub(r"\s+", " ", "".join(pieces)).strip()


def words(text: str) -> list[str]:
    """Return prose words under the site definition."""
    return WORD_RE.findall(VARIABLE_RE.sub(" X ", text))


def sentences(text: str) -> list[str]:
    """Split prose sentences while preserving versions and initials."""
    value = re.sub(
        r"(?<=\d)\.(?=\d)", "\u2024",
        re.sub(r"\b([A-Z])\.(?=\s+[A-Z])", lambda match: match.group(1) + "\u2024", text.strip()),
    )
    pieces = re.split(r"(?<=[.!?])\s+(?=[A-Z0-9X])", value)
    return [piece.replace("\u2024", ".").strip() for piece in pieces if piece.strip()]


PROSE_BARE_CONTAINERS = {"li", "step", "def", "td", "th", "note", "tip", "warning", "chapter"}
PROSE_EXCLUDED_CONTAINERS = {"code-block", "seealso", "section-starting-page", "link-summary", "card-summary", "web-summary", "title"}
PROSE_BLOCK_CHILDREN = {"p", "list", "deflist", "table", "procedure", "code-block", "compare", "tabs", "chapter", "img"}


def prose_node_text(node: Node) -> str:
    """Return one prose unit without its nested structural blocks."""
    pieces: list[str] = []
    for part in node.parts:
        if isinstance(part, str):
            pieces.append(part)
        elif isinstance(part, Node) and part.tag in INLINE_PLACEHOLDERS:
            pieces.append(" X ")
        elif isinstance(part, Node) and part.tag not in PROSE_BLOCK_CHILDREN and part.tag not in PROSE_EXCLUDED_CONTAINERS:
            pieces.append(prose_node_text(part))
    return re.sub(r"\s+", " ", "".join(pieces)).strip()


def container_prose_text(node: Node) -> str:
    """Return direct prose for a mixed container, including its paragraph children."""
    pieces = [prose_node_text(node)]
    pieces.extend(raw_text(child, placeholders=True) for child in find_children(node, "p"))
    return re.sub(r"\s+", " ", " ".join(piece for piece in pieces if piece)).strip()


def has_bare_prose(node: Node) -> bool:
    """Return whether one prose container owns text outside paragraph children."""
    return bool(prose_node_text(node))


def prose_nodes(document: Document) -> list[Node]:
    """Return paragraphs and bare text-bearing blocks that count as prose."""
    result: list[Node] = []
    for node in walk(document.root):
        if any(parent.tag in PROSE_EXCLUDED_CONTAINERS for parent in ancestors(node)):
            continue
        if node.tag == "p" or (node.tag in PROSE_BARE_CONTAINERS and has_bare_prose(node)):
            result.append(node)
    return result


def prose_text(document: Document) -> str:
    """Return every prose unit in document order."""
    return " ".join(prose_node_text(node) for node in prose_nodes(document))


def direct_element_parts(node: Node) -> list[Node]:
    """Return direct child elements in order."""
    return [part for part in node.parts if isinstance(part, Node)]


def preceding_element(node: Node) -> Node | None:
    """Return the previous sibling element."""
    if node.parent is None:
        return None
    siblings = direct_element_parts(node.parent)
    position = next(index for index, sibling in enumerate(siblings) if sibling is node)
    return siblings[position - 1] if position > 0 else None


def find_children(node: Node, tag: str) -> list[Node]:
    """Return direct child elements with one tag."""
    return [child for child in node.children if child.tag == tag]


def suppression_for(node: Node, rule: str) -> tuple[bool, str | None]:
    """Return whether the direct preceding comment suppresses one rule."""
    if node.parent is None:
        return False, None
    parts = node.parent.parts
    index = next((position for position, part in enumerate(parts) if part is node), None)
    if index is None:
        return False, None
    for part in reversed(parts[:index]):
        if isinstance(part, str) and not part.strip():
            continue
        if isinstance(part, Comment):
            match = SUPPRESSION_RE.match(part.text)
            if match and match.group(1) == rule:
                return True, match.group(2)
        break
    return False, None


class Schema:
    """The element vocabulary and required attributes from the vendored topic schema."""

    NS = "{http://www.w3.org/2001/XMLSchema}"

    def __init__(self, path: Path) -> None:
        try:
            root = ET.parse(path).getroot()
        except (OSError, ET.ParseError) as error:
            raise MalformedInput(f"{path}: cannot parse schema: {error}") from error
        self.elements = {
            element.attrib["name"]
            for element in root.iter(self.NS + "element")
            if "name" in element.attrib
        }
        self.global_elements = {
            element.attrib["name"]: element
            for element in root.findall(self.NS + "element")
            if "name" in element.attrib
        }
        self.types = {
            element.attrib["name"]: element
            for element in root.findall(self.NS + "complexType")
            if "name" in element.attrib
        }
        self.groups = {
            element.attrib["name"]: element
            for element in root.findall(self.NS + "attributeGroup")
            if "name" in element.attrib
        }
        self.required = {name: self._required_for(declaration, set()) for name, declaration in self.global_elements.items()}

    def _required_for(self, declaration: ET.Element, seen: set[int]) -> set[str]:
        """Collect required attributes through named types and attribute groups."""
        if id(declaration) in seen:
            return set()
        seen = set(seen)
        seen.add(id(declaration))
        required = {
            attribute.attrib.get("name") or attribute.attrib.get("ref", "")
            for attribute in declaration.iter(self.NS + "attribute")
            if attribute.attrib.get("use") == "required"
        }
        required.discard("")
        type_name = declaration.attrib.get("type")
        if type_name in self.types:
            required.update(self._required_for(self.types[type_name], seen))
        for extension in declaration.iter(self.NS + "extension"):
            base = extension.attrib.get("base")
            if base in self.types:
                required.update(self._required_for(self.types[base], seen))
        for group in declaration.iter(self.NS + "attributeGroup"):
            reference = group.attrib.get("ref")
            if reference in self.groups:
                required.update(self._required_for(self.groups[reference], seen))
        return required


def finding(document: Document, node: Node, rule: str, message: str, warning: bool | None = None) -> Finding:
    """Construct one finding, applying a valid local suppression when permitted."""
    is_warning = rule in WARNING_RULES if warning is None else warning
    suppressed, reason = suppression_for(node, rule)
    if suppressed:
        if len(reason or "") < 15:
            return Finding(document.path, node.line, "suppression", f"suppression for {rule} needs a 15-character reason")
        if rule.startswith(UNSUPPRESSIBLE_PREFIXES):
            return Finding(document.path, node.line, "suppression", f"{rule} cannot be suppressed")
        return Finding(document.path, node.line, rule, f"suppressed: {message}; reason: {reason}", True)
    return Finding(document.path, node.line, rule, message, is_warning)


def load_generator_module(path: Path, name: str) -> object:
    """Load one hyphenated generator script as an isolated Python module."""
    specification = importlib.util.spec_from_file_location(name, path)
    if specification is None or specification.loader is None:
        raise ImportError(f"cannot load {path}")
    module = importlib.util.module_from_spec(specification)
    sys.modules[name] = module
    specification.loader.exec_module(module)
    return module


@cache
def registered_generated_topics(root: Path) -> dict[str, str]:
    """Return generated topic paths and their required generator markers."""
    if not (root / "docs/topics").is_dir():
        return {}
    try:
        diagnostics_generator = load_generator_module(
            root / "build-config/docsite/gen-diagnostics.py", "docsite_gen_diagnostics",
        )
        glossary_generator = load_generator_module(
            root / "build-config/docsite/gen-glossary.py", "docsite_gen_glossary",
        )
        diagnostics, _ = diagnostics_generator.expected_topics(root)
        glossary = {"reference/glossary.topic": glossary_generator.render(glossary_generator.read_terms(root))}
    except (ImportError, OSError, ValueError) as error:
        raise MalformedInput(f"cannot determine generated topics: {error}") from error
    outputs = {**diagnostics, **glossary}
    markers: dict[str, str] = {}
    for relative, content in outputs.items():
        match = re.search(r"<!--\s*(Generated by build-config/docsite/.+?\.py\. Do not edit\.)\s*-->", content)
        if match is None:
            raise MalformedInput(f"registered generator output {relative} has no generator marker")
        markers[relative] = match.group(1)
    return markers


def parse_documents(root: Path, pages: list[Page]) -> list[Document]:
    """Parse every topic and attach its inventory and registered-generator context."""
    parser = TopicParser()
    by_file = {page.file: page for page in pages}
    documents: list[Document] = []
    topics = root / "docs/topics"

    def registered() -> dict[str, str]:
        """Return the generator registry, computed only once a generated row asks for it."""
        return registered_generated_topics(root)

    for path in sorted(topics.rglob("*.topic")):
        relative = path.relative_to(topics).as_posix()
        root_node, comments, entities = parser.parse(path)
        page = by_file.get(relative)
        marker = comments[0].text.strip() if comments else ""
        generated = page is not None and page.state == "generated" and registered().get(relative) == marker
        documents.append(Document(path, root_node, comments, entities, page, generated))
    return documents


def replace_variables(value: str, variables: dict[str, str]) -> str:
    """Apply the local variables passed by one include element."""
    result = value
    for name, replacement in variables.items():
        result = result.replace("%" + name + "%", replacement)
    return result


def clone_expanded(
    node: Node,
    parent: Node | None,
    documents: dict[str, Document],
    variables: dict[str, str] | None = None,
    source_line: int | None = None,
    shared: bool = False,
) -> Node:
    """Clone one tree while replacing library includes with their snippet contents."""
    values = variables or {}
    attrs = {name: replace_variables(value, values) for name, value in node.attrs.items()}
    if shared:
        attrs["_shared-source"] = "true"
    clone = Node(node.tag, attrs, source_line or node.line, parent)
    for part in node.parts:
        if isinstance(part, str):
            clone.parts.append(replace_variables(part, values))
        elif isinstance(part, Comment):
            clone.parts.append(Comment(part.text, source_line or part.line))
        elif part.tag == "include":
            source = documents.get(PurePosixPath(part.attrs.get("from", "")).name)
            element_id = part.attrs.get("element-id")
            snippet = None if source is None else next(
                (candidate for candidate in walk(source.root) if candidate.attrs.get("id") == element_id), None
            )
            passed = {
                child.attrs.get("name", ""): child.attrs.get("value", "")
                for child in find_children(part, "var")
                if child.attrs.get("name")
            }
            if snippet is None:
                clone.parts.append(clone_expanded(part, clone, documents, values, source_line, shared))
                continue
            for content in snippet.parts:
                if isinstance(content, str):
                    if content.strip():
                        clone.parts.append(replace_variables(content, passed))
                elif isinstance(content, Comment):
                    clone.parts.append(Comment(content.text, part.line))
                else:
                    clone.parts.append(clone_expanded(content, clone, documents, passed, part.line, True))
        else:
            clone.parts.append(clone_expanded(part, clone, documents, values, source_line, shared))
    return clone


def expanded_document(document: Document, documents: list[Document]) -> Document:
    """Return a content-walk copy with library includes resolved before checking."""
    by_name = {candidate.path.name: candidate for candidate in documents}
    expanded = clone_expanded(document.root, None, by_name)
    return Document(document.path, expanded, document.comments, document.entities, document.page, document.generated)


def validate_schema(document: Document, schema: Schema) -> list[Finding]:
    """Check XML entities, element names, and required attributes."""
    found = [
        Finding(document.path, line, "markup-entity", f"named entity &{name}; is not allowed")
        for line, name in document.entities
    ]
    for node in walk(document.root):
        if node.tag not in schema.elements:
            found.append(finding(document, node, "markup-schema", f"unknown element <{node.tag}>", False))
            continue
        for attribute in sorted(schema.required.get(node.tag, set()) - set(node.attrs)):
            found.append(finding(document, node, "markup-schema", f"<{node.tag}> needs attribute {attribute}", False))
    return found


def experimental_api_targets(root: Path) -> tuple[set[str], set[str]]:
    """Return experimental package paths and top-level type paths from current sources."""
    packages: set[str] = set()
    types: set[str] = set()
    for source in sorted(root.glob(f"{PROJECT_MODULES}/src/main/java/**/*.java")):
        try:
            relative = source.relative_to(next(parent for parent in source.parents if parent.as_posix().endswith("src/main/java")))
            text = source.read_text(encoding="utf-8", errors="strict")
        except (OSError, UnicodeError, StopIteration) as error:
            raise MalformedInput(f"{source}: cannot inspect experimental API: {error}") from error
        if re.search(r"^@ApiStatus\.Experimental\b", text, flags=re.MULTILINE) is None:
            continue
        if source.name == "package-info.java":
            packages.add(relative.parent.as_posix())
        else:
            types.add(relative.with_suffix("").as_posix())
    return packages, types


def is_experimental_api_link(href: str, targets: tuple[set[str], set[str]]) -> bool:
    """Return whether an API-documentation href names an experimental package or top-level type."""
    prefix = "%api%/"
    if not href.startswith(prefix):
        return False
    target = href[len(prefix):].split("#", 1)[0]
    if not target.endswith(".html"):
        return False
    type_path = target.removesuffix(".html")
    package = PurePosixPath(type_path).parent.as_posix()
    packages, types = targets
    if package in packages:
        return True
    return any(type_path == value or type_path.startswith(value + ".") for value in types)


def has_experimental_label(node: Node, root: Node) -> bool:
    """Return whether the topic or the link's enclosing chapter carries the experimental label."""
    if any(child.tag == "primary-label" and child.attrs.get("ref") == "experimental" for child in find_children(root, "primary-label")):
        return True
    chapter = next((parent for parent in ancestors(node) if parent.tag == "chapter"), None)
    return chapter is not None and any(
        child.tag == "primary-label" and child.attrs.get("ref") == "experimental"
        for child in find_children(chapter, "primary-label")
    )


def validate_markup(
    document: Document,
    root: Path,
    experimental_targets: tuple[set[str], set[str]] | None = None,
) -> list[Finding]:
    """Check file identity, stable identifiers, banned markup, labels, and planning references."""
    found: list[Finding] = []
    node = document.root
    name = document.path.stem
    if document.path.suffix != ".topic" or not re.fullmatch(r"[a-z0-9-]+", name):
        found.append(finding(document, node, "markup-name", "topic file name must contain lower-case letters, digits, and dashes", False))
    if node.tag != "topic" or node.attrs.get("id") != name:
        found.append(finding(document, node, "markup-name", f"topic id must equal file name {name!r}", False))
    identifiers: dict[str, Node] = {}
    for child in walk(node):
        identifier = child.attrs.get("id")
        if child.tag in {"chapter", "procedure", "def"} and not identifier:
            found.append(finding(document, child, "markup-ids", f"<{child.tag}> needs an id", False))
        if identifier:
            if identifier in identifiers:
                found.append(finding(document, child, "markup-ids", f"duplicate id {identifier!r}", False))
            identifiers[identifier] = child
        if child.tag in BANNED_ELEMENTS:
            found.append(finding(document, child, "markup-banned", f"<{child.tag}> is not allowed", False))
        if child.tag in {"img", "code-block", "a"}:
            source = child.attrs.get("src") or child.attrs.get("href") or ""
            if child.tag != "a" and SCHEME_RE.match(source):
                found.append(finding(document, child, "markup-banned", f"remote source {source!r} is not allowed", False))
        if "include-lines" in child.attrs or "include-symbol" in child.attrs:
            found.append(finding(document, child, "markup-banned", "include-lines and include-symbol are not allowed", False))
        if child.tag == "include":
            source_name = PurePosixPath(child.attrs.get("from", "")).name
            source_paths = list((root / "docs/topics").rglob(source_name)) if source_name else []
            element_id = child.attrs.get("element-id")
            if len(source_paths) != 1 or not element_id:
                found.append(finding(document, child, "markup-schema", "include source and element-id must resolve once", False))
            elif not re.search(r'\bid="' + re.escape(element_id) + r'"', source_paths[0].read_text(encoding="utf-8")):
                found.append(finding(document, child, "markup-schema", f"include element {element_id!r} does not exist", False))
    source_text = document.path.read_text(encoding="utf-8", errors="strict")
    authored_text = source_text.replace('xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"', "")
    # A configuration sample may hold an http: value as data; only text outside code may not name the scheme.
    authored_text = re.sub(r"<!\[CDATA\[.*?\]\]>", "", authored_text, flags=re.DOTALL)
    authored_text = re.sub(r"<code>[^<]*</code>", "", authored_text)
    if "http:" in authored_text:
        found.append(finding(document, node, "markup-banned", "http: is not allowed", False))
    marker = document.comments[0].text.strip() if document.comments else ""
    has_marker = marker.startswith("Generated by build-config/docsite/")
    try:
        relative_topic = document.path.relative_to(root / "docs/topics").as_posix()
    except ValueError:
        relative_topic = ""
    # The registry runs the generators; a topic that neither carries a marker nor is inventoried as generated
    # never needs it, so a tree without generated pages is checked without them.
    is_generated_row = document.page is not None and document.page.state == "generated"
    registered_marker = registered_generated_topics(root).get(relative_topic) if has_marker or is_generated_row else None
    if document.page is not None and (document.page.state == "generated") != has_marker:
        found.append(finding(document, node, "markup-schema", "generated state and generated marker must agree", False))
    if has_marker and marker != registered_marker:
        found.append(finding(document, node, "markup-schema", "generated marker is not produced for this topic", False))
    if document.page is not None and document.page.state == "generated" and marker != registered_marker:
        found.append(finding(document, node, "markup-schema", "generated topic does not match a registered generator", False))
    if document.page is not None and document.page.label == "experimental":
        if not any(child.tag == "primary-label" and child.attrs.get("ref") == "experimental" for child in walk(node)):
            found.append(finding(document, node, "label-experimental", "experimental page lacks its primary label", False))
    api_links = [
        child for child in walk(node)
        if child.tag == "a" and child.attrs.get("href", "").startswith("%api%/")
    ]
    if api_links:
        targets = experimental_targets if experimental_targets is not None else experimental_api_targets(root)
        for link in api_links:
            href = link.attrs.get("href", "")
            if is_experimental_api_link(href, targets) and not has_experimental_label(link, node):
                found.append(finding(document, link, "label-experimental", f"experimental API link lacks a label: {href}", False))
    planning_patterns = read_list(root / "build-config/docsite/words/planning.txt")
    for pattern in planning_patterns:
        match = re.search(pattern, source_text)
        if match:
            line = source_text.count("\n", 0, match.start()) + 1
            found.append(Finding(document.path, line, "planning", f"planning reference {match.group(0)!r}"))
    stage_ids = read_stage_ids(root)
    stage_prefixes = {identifier.split("-", 1)[0] for identifier in stage_ids}
    for stage_id in stage_ids:
        stage_match = re.search(r"(?<![A-Za-z0-9_-])" + re.escape(stage_id) + r"(?![A-Za-z0-9_-])", source_text)
        if stage_match:
            line = source_text.count("\n", 0, stage_match.start()) + 1
            found.append(Finding(document.path, line, "planning", f"planning stage id {stage_id!r}"))
    for prefix in stage_prefixes:
        suffix = r"-" if prefix == "FIX" else r"(?![A-Za-z0-9_-])"
        stage_match = re.search(r"(?<![A-Za-z0-9_-])" + re.escape(prefix) + suffix, source_text)
        if stage_match:
            line = source_text.count("\n", 0, stage_match.start()) + 1
            found.append(Finding(document.path, line, "planning", f"planning stage prefix {stage_match.group(0)!r}"))
    return found


def validate_titles(document: Document, root: Path) -> list[Finding]:
    """Check page and structural heading forms."""
    found: list[Finding] = []
    proper = set(read_list(root / "build-config/docsite/words/proper-nouns.txt"))
    allowed_acronyms = {line.split("\t", 1)[0] for line in read_list(root / "build-config/docsite/words/acronyms.txt")}
    title_nodes: list[tuple[Node, str]] = [(document.root, document.root.attrs.get("title", ""))]
    title_nodes.extend((node, node.attrs.get("title", "")) for node in walk(document.root) if node.tag in {"chapter", "procedure"})
    seen: dict[str, Node] = {}
    if document.page is not None:
        page_title = document.root.attrs.get("title", "")
        page_words = words(page_title)
        wrong_form = (
            (document.page.kind == "diagnostics" and not page_title.endswith(" diagnostics"))
            or (document.page.kind == "troubleshooting" and not page_title.endswith(" problems and fixes"))
            or (document.page.kind == "example" and not page_title.startswith("The "))
            or (document.page.kind == "howto" and page_words and (
                page_words[0] in {"A", "An", "The", "How"} or page_words[0].endswith("ing")
            ))
        )
        if wrong_form:
            found.append(finding(document, document.root, "title-form", f"title form does not fit {document.page.kind}"))
    for node, title in title_nodes:
        title_words = words(title)
        if title in BANNED_TITLES:
            found.append(finding(document, node, "title-banned", f"banned title {title!r}", False))
        if len(title) > 60 or len(title_words) > 9:
            found.append(finding(document, node, "heading-size", "heading exceeds 60 characters or 9 words", False))
        if title.endswith((".", ":", "!")) or any(isinstance(part, Node) for part in node.parts if node.tag == "title"):
            found.append(finding(document, node, "heading-clean", f"unclean heading {title!r}", False))
        for position, word in enumerate(title_words):
            starts_lower = position == 0 and word[:1].islower()
            starts_upper = position > 0 and word[:1].isupper()
            if (starts_lower or starts_upper) and word not in proper and word.rstrip("s") not in allowed_acronyms:
                found.append(finding(document, node, "heading-case", f"heading is not sentence case at {word!r}", False))
                break
        key = title.casefold()
        if node.tag in {"chapter", "procedure"} and key:
            if key in seen:
                found.append(finding(document, node, "heading-unique", f"duplicate heading {title!r}", False))
            seen[key] = node
        if title.startswith(("How to ", "Using ", "Working with ", "About ", "Understanding ")):
            found.append(finding(document, node, "heading-front", f"heading starts weakly: {title!r}"))
        if node.tag in {"chapter", "procedure"} and title_words:
            first = title_words[0]
            kind = document.page.kind if document.page else ""
            verbs = set(read_list(root / "build-config/docsite/words/verbs.txt"))
            task_kind = kind in {"howto", "tutorial", "quickstart"} or node.tag == "procedure"
            if (task_kind and (first in {"A", "An", "The"} or first.endswith("ing"))) or (
                kind in {"concept", "reference"} and first in verbs
            ):
                found.append(finding(document, node, "heading-form", f"heading form does not fit {kind}"))
    chapters = [node for node in walk(document.root) if node.tag == "chapter"]
    for chapter in chapters:
        depth = sum(1 for parent in ancestors(chapter) if parent.tag == "chapter") + 1
        if depth > 2:
            found.append(finding(document, chapter, "heading-depth", "chapter nesting exceeds two levels", False))
        subchapters = find_children(chapter, "chapter")
        if len(subchapters) == 1:
            found.append(finding(document, chapter, "heading-single-child", "chapter has one sub-chapter", False))
        if subchapters:
            elements = direct_element_parts(chapter)
            if elements and elements[0].tag == "chapter":
                found.append(finding(document, chapter, "heading-text-between", "text must precede a sub-chapter", False))
    return found


def lead_nodes(document: Document) -> list[Node]:
    """Return direct lead paragraphs before the first payload-like block."""
    lead: list[Node] = []
    for node in document.root.children:
        if node.tag in {"link-summary", "card-summary", "web-summary", "primary-label", "secondary-label", "show-structure"}:
            continue
        if node.tag == "p":
            lead.append(node)
            continue
        break
    return lead


def validate_anatomy(document: Document) -> list[Finding]:
    """Check lead, summaries, closing links, page size, and payload placement."""
    if document.page is None or document.path.name == "lib.topic":
        return []
    page = document.page
    found: list[Finding] = []
    root = document.root
    if page.kind != "hub":
        lead = lead_nodes(document)
        lead_text = " ".join(raw_text(node, placeholders=True) for node in lead)
        sentence_count = len(sentences(lead_text))
        if not 1 <= sentence_count <= 3 or len(words(lead_text)) > 50:
            found.append(finding(document, lead[0] if lead else root, "lead-size", "lead must have 1 to 3 sentences and at most 50 words", False))
        self_phrases = [value.casefold() for value in read_list(repository_root() / "build-config/docsite/words/self-reference.txt")]
        if any(phrase in lead_text.casefold() for phrase in self_phrases):
            found.append(finding(document, lead[0] if lead else root, "lead-announce", "lead announces or points around the page", False))
    summaries = find_children(root, "link-summary")
    descriptions = [node for node in walk(root) if node.tag == "description"]
    if page.kind == "hub":
        if len(descriptions) != 1 or len(sentences(raw_text(descriptions[0]))) != 1:
            found.append(finding(document, root, "summary-present", "hub needs one one-sentence description", False))
    elif len(summaries) != 1 or len(sentences(raw_text(summaries[0]))) != 1:
        found.append(finding(document, root, "summary-present", "page needs one one-sentence link-summary", False))
    if not document.generated and page.kind != "hub":
        seealso = find_children(root, "seealso")
        links = [node for node in walk(seealso[0]) if node.tag == "a"] if len(seealso) == 1 else []
        if len(seealso) != 1 or not 2 <= len(links) <= 5:
            found.append(finding(document, root, "closing-seealso", "page needs one closing seealso with 2 to 5 links", False))
        else:
            seealso_targets = {link.attrs.get("href", "") + "#" + link.attrs.get("anchor", "") for link in links}
            body_targets = {
                link.attrs.get("href", "") + "#" + link.attrs.get("anchor", "")
                for link in walk(root)
                if link.tag == "a" and not any(parent.tag == "seealso" for parent in ancestors(link))
            }
            if seealso_targets & body_targets:
                found.append(finding(document, seealso[0], "closing-seealso", "see-also target is already linked in the body", False))
        next_categories = [node for node in walk(root) if node.tag == "category" and node.attrs.get("ref") == "next"]
        needs_next = page.id in {"GS-install", "GS-quickstart"} or page.kind == "tutorial"
        if needs_next:
            valid = len(next_categories) == 1 and len(find_children(next_categories[0], "a")) == 1
            if not valid or (seealso and find_children(seealso[0], "category")[0] is not next_categories[0]):
                rule = "tutorial-next" if page.kind == "tutorial" else "closing-next"
                message = "tutorial needs exactly one next link first" if page.kind == "tutorial" else "sequenced page needs one next link first"
                found.append(finding(document, root, rule, message, False))
        elif next_categories:
            found.append(finding(document, next_categories[0], "closing-next", "only sequenced pages use the next category", False))
    count = len(words(prose_text(document)))
    if page.max_words is not None and count > page.max_words:
        found.append(finding(document, root, "size-upper", f"page has {count} prose words; maximum is {page.max_words}", False))
    if page.min_words is not None and count < page.min_words:
        found.append(finding(document, root, "size-lower", f"page has {count} prose words; minimum is {page.min_words}"))
    if page.kind == "reference":
        entries = [node for node in walk(root) if node.tag == "def"]
        entries.extend(
            row for table in [node for node in walk(root) if node.tag == "table"]
            for row in find_children(table, "tr")[1:]
        )
        for entry in entries:
            entry_words = len(words(raw_text(entry, placeholders=True)))
            if entry_words > 40:
                found.append(finding(document, entry, "size-entry", f"reference entry has {entry_words} prose words", False))
    if page.kind == "troubleshooting":
        for chapter in find_children(root, "chapter"):
            chapter_words = sum(
                len(words(raw_text(node, placeholders=True)))
                for node in walk(chapter) if node.tag == "p"
            )
            if chapter_words > 150:
                found.append(finding(document, chapter, "size-entry", f"symptom has {chapter_words} prose words", False))
    payload_tags = PAYLOADS.get(page.kind, set())
    before = 0
    first: Node | None = None
    for node in walk(root):
        if node.tag in payload_tags:
            if page.kind == "concept" and node.tag == "code-block" and node.attrs.get("lang") not in {"plain text", "plantuml"}:
                continue
            first = node
            break
        if node.tag == "p" and not any(parent.tag in {"table", "seealso", "section-starting-page"} for parent in ancestors(node)):
            before += len(words(raw_text(node, placeholders=True)))
    if first is None and page.kind == "concept":
        found.append(finding(document, root, "concept-payload", "concept needs a diagram, table, or plain-text dump", False))
    if first is not None and before > PAYLOAD_LIMITS.get(page.kind, 10**9):
        found.append(finding(document, first, "payload-distance", f"payload starts after {before} prose words", False))
    if page.kind == "hub":
        if count > 150:
            found.append(finding(document, root, "hub-prose", f"hub has {count} prose words", False))
        card_links = [node for node in walk(root) if node.tag in {"a", "card"} and any(parent.tag in {"spotlight", "primary", "secondary", "cards"} for parent in ancestors(node))]
        if len(card_links) > 14:
            found.append(finding(document, root, "hub-cards", f"hub has {len(card_links)} cards", False))
        for links in [node for node in walk(root) if node.tag == "links"]:
            for group in find_children(links, "group"):
                count_links = len(find_children(group, "a"))
                if not 2 <= count_links <= 7:
                    found.append(finding(document, group, "hub-cards", f"link group has {count_links} links", False))
    return found


def validate_density(document: Document) -> list[Finding]:
    """Check sentence, paragraph, chapter, and block density."""
    if document.page is None:
        return []
    found: list[Finding] = []
    paragraphs = prose_nodes(document)
    all_sentences: list[str] = []
    for paragraph in paragraphs:
        text = prose_node_text(paragraph)
        paragraph_sentences = sentences(text)
        all_sentences.extend(paragraph_sentences)
        for sentence in paragraph_sentences:
            if len(words(sentence)) > 25:
                found.append(finding(document, paragraph, "sentence-length", f"sentence has {len(words(sentence))} words", False))
        if len(paragraph_sentences) > 4 or len(words(text)) > 80:
            found.append(finding(document, paragraph, "paragraph-size", "paragraph exceeds 4 sentences or 80 words", False))
    if all_sentences:
        median = statistics.median(len(words(sentence)) for sentence in all_sentences)
        if median > 15:
            found.append(finding(document, document.root, "sentence-median", f"median sentence length is {median:g} words"))
    for parent in walk(document.root):
        children = direct_element_parts(parent)
        paragraph_run = single_run = 0
        previous_kind = ""
        for child in children:
            if child.tag == "p":
                paragraph_run += 1
                single_run = single_run + 1 if len(sentences(raw_text(child, placeholders=True))) == 1 else 0
                if paragraph_run > 3:
                    found.append(finding(document, child, "paragraph-run", "more than three sibling paragraphs appear in a row", False))
                if single_run > 2:
                    found.append(finding(document, child, "paragraph-single", "more than two one-sentence paragraphs appear in a row", False))
            else:
                paragraph_run = single_run = 0
            if child.tag in {"list", "table"} | BOXES and child.tag == previous_kind:
                found.append(finding(document, child, "block-adjacent", f"adjacent {child.tag} blocks need prose between them", False))
            previous_kind = child.tag
            if child.tag in BLOCKS:
                previous = preceding_element(child)
                exempt_output = child.tag == "code-block" and child.attrs.get("lang") == "plain text" and previous is not None and previous.tag == "code-block"
                exempt_tab = parent.tag == "tab" and children and children[0] is child and parent.parent is not None and preceding_element(parent.parent) is not None and preceding_element(parent.parent).tag == "p"
                if not exempt_output and not exempt_tab and (previous is None or previous.tag != "p"):
                    found.append(finding(document, child, "block-intro", f"<{child.tag}> needs an introductory paragraph", False))
    for chapter in [node for node in walk(document.root) if node.tag == "chapter"]:
        own_paragraphs = find_children(chapter, "p")
        own_words = sum(len(words(raw_text(node, placeholders=True))) for node in own_paragraphs)
        if own_words > 300:
            found.append(finding(document, chapter, "chapter-prose", f"chapter has {own_words} direct prose words", False))
        own_sentences = sum(len(sentences(raw_text(node, placeholders=True))) for node in own_paragraphs)
        own_blocks = [child for child in direct_element_parts(chapter) if child.tag not in {"p", "chapter"}]
        if own_sentences < 2 or (len(own_blocks) == 1 and own_blocks[0].tag in {"list", "table"} and not own_paragraphs):
            found.append(finding(document, chapter, "chapter-content", "chapter needs at least two sentences of its own", False))
    if document.page.kind in {"quickstart", "tutorial", "howto", "example"}:
        prose_count = len(words(prose_text(document)))
        code_count = len([node for node in walk(document.root) if node.tag == "code-block"])
        if code_count == 0 or prose_count / code_count > 300:
            found.append(finding(document, document.root, "code-density", "page needs at least one code block per 300 prose words", False))
    if document.page.kind == "concept":
        direct_words = 0
        total = len(words(prose_text(document)))
        for paragraph in paragraphs:
            if paragraph.parent is document.root or (paragraph.parent is not None and paragraph.parent.tag == "chapter"):
                direct_words += len(words(raw_text(paragraph, placeholders=True)))
        if total and direct_words / total < 0.4:
            found.append(finding(document, document.root, "concept-paragraphs", "fewer than 40% of concept words are in direct paragraphs", False))
    bold_words = sum(len(words(raw_text(node))) for node in walk(document.root) if node.tag == "b")
    total_words = max(1, len(words(prose_text(document))))
    for bold in [node for node in walk(document.root) if node.tag == "b"]:
        text = raw_text(bold)
        parent_text = raw_text(bold.parent) if bold.parent else ""
        if len(words(text)) > 5 or text in sentences(parent_text) or text == parent_text:
            found.append(finding(document, bold, "bold-run", "bold run is too long or replaces structure", False))
    if bold_words / total_words > 0.1:
        found.append(finding(document, document.root, "bold-run", "more than 10% of prose is bold", False))
    return found


def phrase_matches(text: str, phrase: str) -> bool:
    """Return whether one literal phrase occurs on word boundaries, ignoring case."""
    return re.search(r"(?<![A-Za-z0-9_])" + re.escape(phrase) + r"(?![A-Za-z0-9_])", text, flags=re.IGNORECASE) is not None


def remove_allowed_phrases(text: str, allowed: list[str]) -> str:
    """Replace exact allow-listed phrases before wording rules inspect their component words."""
    result = text
    for phrase in sorted(allowed, key=len, reverse=True):
        result = re.sub(
            r"(?<![A-Za-z0-9_])" + re.escape(phrase) + r"(?![A-Za-z0-9_])",
            " ", result, flags=re.IGNORECASE,
        )
    return result


def first_phrase_context(node: Node, phrase: str, in_matching_tooltip: bool = False) -> tuple[bool, bool]:
    """Return whether a phrase first occurs below a node and whether that occurrence is in its tooltip."""
    inside = in_matching_tooltip or (node.tag == "tooltip" and node.attrs.get("term") == phrase)
    for part in node.parts:
        if isinstance(part, str) and phrase_matches(part, phrase):
            return True, inside
        if isinstance(part, Node):
            found, tooltip = first_phrase_context(part, phrase, inside)
            if found:
                return True, tooltip
    return False, False


def validate_wording(document: Document, root: Path) -> list[Finding]:
    """Check plain-language vocabulary and glossary-tooltip use."""
    found: list[Finding] = []
    paragraphs = prose_nodes(document)
    lead = {id(node) for node in lead_nodes(document)}
    allow = [value.casefold() for value in read_list(root / "build-config/docsite/words/allow.txt")]
    lists = {
        "word-first-person": read_list(root / "build-config/docsite/words/first-person.txt"),
        "word-filler": read_list(root / "build-config/docsite/words/filler.txt"),
        "word-timeless": read_list(root / "build-config/docsite/words/timeless.txt"),
        "word-latin": read_list(root / "build-config/docsite/words/latin.txt"),
        "word-self-reference": read_list(root / "build-config/docsite/words/self-reference.txt"),
        "word-locator": read_list(root / "build-config/docsite/words/locators.txt"),
    }
    lists["word-address"] = ["the user", "the developer", "users", "developers", "the reader"]
    lists["word-future"] = ["will", "won't", "going to", "shall"]
    lists["word-may"] = ["may"]
    for paragraph in paragraphs:
        text = raw_text(paragraph, placeholders=True)
        checked_text = remove_allowed_phrases(text, allow)
        for rule, entries in lists.items():
            for entry in entries:
                if rule == "word-self-reference" and id(paragraph) in lead:
                    continue
                if rule == "word-first-person" and entry == "us":
                    matches = re.search(r"(?<![A-Za-z0-9_])(?:us|Us)(?![A-Za-z0-9_])", checked_text)
                else:
                    matches = phrase_matches(checked_text, entry)
                if matches:
                    found.append(finding(document, paragraph, rule, f"prose contains {entry!r}"))
        if re.search(r"\b\w+(?:n't|n’t|'re|’re|'ve|’ve|'ll|’ll|'d|’d)\b|\b(?:it's|it’s|that's|that’s|there's|there’s|let's|let’s)\b", checked_text, flags=re.IGNORECASE):
            found.append(finding(document, paragraph, "word-contraction", "prose contains a contraction", False))
        if "!" in text or re.search("[\U0001F300-\U0001FAFF\u2600-\u27BF]", text):
            found.append(finding(document, paragraph, "word-marks", "prose contains an exclamation mark or emoji", False))
        if any(
            re.match(r"^(?:The library|XINI|%product%)\s+(?:allows|lets|enables|provides the ability)\b", sentence)
            for sentence in sentences(checked_text)
        ):
            found.append(finding(document, paragraph, "word-reader-first", "sentence starts from the framework rather than the reader"))
    synonyms = read_mapping(root / "build-config/docsite/words/synonyms.tsv", ("discouraged", "preferred"))
    body = prose_text(document)
    checked_body = remove_allowed_phrases(body, allow)
    for old, preferred in synonyms:
        if phrase_matches(checked_body, old):
            found.append(finding(document, document.root, "word-synonym", f"prefer {preferred!r} to {old!r}"))
    for british, american in read_mapping(root / "build-config/docsite/words/british.txt"):
        if phrase_matches(checked_body, british):
            found.append(finding(document, document.root, "word-british", f"use {american!r} instead of {british!r}", False))
    acronym_rows = read_mapping(root / "build-config/docsite/words/acronyms.txt")
    allowed_acronyms = {value for value, _ in acronym_rows}
    for match in ACRONYM_RE.finditer(body):
        acronym = match.group(0).rstrip("s")
        expanded = re.search(
            r"\b(?:[A-Za-z][A-Za-z-]*\s+){1,8}\(" + re.escape(acronym) + r"\)", body[:match.end() + 1]
        ) is not None
        if acronym not in allowed_acronyms and not expanded:
            found.append(finding(document, document.root, "word-acronym", f"unknown or unexpanded acronym {match.group(0)!r}", False))
    passive = 0
    body_sentences: list[str] = []
    irregular = {"built", "done", "given", "known", "made", "read", "seen", "shown", "written", "run", "kept"}
    for paragraph in paragraphs:
        for sentence in sentences(prose_node_text(paragraph)):
            body_sentences.append(sentence)
            if re.search(r"\b(?:am|are|is|was|were|be|been|being)\s+(?:\w+(?:ed|en)|" + "|".join(irregular) + r")\b", sentence, re.IGNORECASE):
                passive += 1
    if body_sentences and passive / len(body_sentences) > 0.2:
        found.append(finding(document, document.root, "word-passive", f"{passive} of {len(body_sentences)} sentences look passive"))
    glossary_path = root / "docs/cfg/glossary.xml"
    try:
        glossary = ET.parse(glossary_path).getroot()
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"{glossary_path}: cannot parse glossary: {error}") from error
    for term in [element.attrib.get("name", "") for element in glossary.findall("term")]:
        if not term or not phrase_matches(body, term):
            continue
        tooltips = [node for node in walk(document.root) if node.tag == "tooltip" and node.attrs.get("term") == term]
        if len(tooltips) != 1:
            found.append(finding(document, document.root, "tooltip-first", f"term {term!r} needs exactly one tooltip"))
            continue
        first_found = False
        first_in_tooltip = False
        for paragraph in paragraphs:
            first_found, first_in_tooltip = first_phrase_context(paragraph, term)
            if first_found:
                break
        if first_found and not first_in_tooltip:
            found.append(finding(document, tooltips[0], "tooltip-first", f"first use of {term!r} is not the tooltip"))
    return found


def validate_lists_tables_boxes(document: Document) -> list[Finding]:
    """Check lists, procedures, tables, callouts, and their contents."""
    found: list[Finding] = []
    for node in walk(document.root):
        if node.tag == "list":
            items = find_children(node, "li")
            if not 2 <= len(items) <= 7:
                found.append(finding(document, node, "list-size", f"list has {len(items)} items", False))
            depth = sum(1 for parent in ancestors(node) if parent.tag == "list") + 1
            if depth > 2:
                found.append(finding(document, node, "list-depth", "list nesting exceeds two levels", False))
            punctuation = {raw_text(item).rstrip().endswith(".") for item in items}
            if len(punctuation) > 1:
                found.append(finding(document, node, "list-parallel", "list items mix period and fragment forms"))
            for item in items:
                if len(sentences(raw_text(item, placeholders=True))) > 2:
                    found.append(finding(document, item, "list-item", "list item exceeds two sentences", False))
                first_part = next((part for part in item.parts if not isinstance(part, str) or part.strip()), None)
                if isinstance(first_part, Node) and first_part.tag in {"b", "control"}:
                    found.append(finding(document, item, "list-deflist", "term-description items belong in a definition list", False))
        if node.tag == "procedure":
            if not node.attrs.get("title") or not node.attrs.get("id"):
                found.append(finding(document, node, "procedure-title", "procedure needs title and id", False))
            steps = find_children(node, "step")
            if len(steps) < 2:
                found.append(finding(document, node, "procedure-required", "procedure needs at least two steps", False))
            if len(steps) > 10:
                found.append(finding(document, node, "step-count", f"procedure has {len(steps)} steps", False))
            elif len(steps) > 7:
                found.append(finding(document, node, "step-count", f"procedure has {len(steps)} steps"))
            for step in steps:
                text = container_prose_text(step)
                first = words(sentences(text)[0])[0] if sentences(text) and words(sentences(text)[0]) else ""
                if first.casefold() in {"a", "an", "the", "he", "she", "it", "they", "you", "we"}:
                    found.append(finding(document, step, "step-verb", f"step starts with {first!r}"))
                samples = [child for child in direct_element_parts(step) if child.tag in {"code-block", "tabs", "compare", "include"}]
                if len(words(text)) > 60 or len(samples) > 1:
                    found.append(finding(document, step, "step-size", "step exceeds 60 words or one sample", False))
        if node.tag == "table":
            rows = find_children(node, "tr")
            if node.attrs.get("style") in {"none", "header-column"}:
                found.append(finding(document, node, "table-header", "table style removes the header row", False))
            widths = [len(find_children(row, "td")) for row in rows]
            if any(width > 5 for width in widths):
                found.append(finding(document, node, "table-columns", "table has more than five columns", False))
            if widths and max(widths) == 1:
                found.append(finding(document, node, "table-series", "one-column series belongs in a list"))
            identifiers = [raw_text(find_children(row, "td")[0]) for row in rows[1:] if find_children(row, "td")]
            if len(identifiers) != len(set(identifiers)):
                found.append(finding(document, node, "table-header", "table first-column values are not unique", False))
            for cell in [child for row in rows for child in find_children(row, "td")]:
                if not raw_text(cell) and not any(node.tag == "a" and node.attrs.get("href") for node in walk(cell)):
                    found.append(finding(document, cell, "table-empty", "table cell is empty", False))
                if (len(sentences(raw_text(cell, placeholders=True))) > 1 or len(find_children(cell, "p")) > 1
                        or any(child.tag in {"list", "code-block", "table"} for child in walk(cell) if child is not cell)
                        or "colspan" in cell.attrs or "rowspan" in cell.attrs):
                    found.append(finding(document, cell, "table-cell", "table cell must contain one phrase or sentence", False))
        if node.tag in BOXES:
            text = container_prose_text(node)
            if len(sentences(text)) > 2 or len(words(text)) > 50 or any(child.tag in {"list", "procedure", "code-block"} for child in walk(node)):
                found.append(finding(document, node, "box-size", "box exceeds two sentences or contains a block", False))
            previous = preceding_element(node)
            while previous is not None and previous.tag in {"link-summary", "web-summary", "show-structure", "primary-label", "secondary-label"}:
                previous = preceding_element(previous)
            if previous is None:
                found.append(finding(document, node, "box-position", "box cannot be the first block", False))
    boxes = [node for node in walk(document.root) if node.tag in BOXES]
    if len(boxes) > 3:
        found.append(finding(document, document.root, "box-count", f"page has {len(boxes)} boxes", False))
    for parent in walk(document.root):
        own = [child for child in direct_element_parts(parent) if child.tag in BOXES]
        if len(own) > 1:
            found.append(finding(document, own[1], "box-count", "parent has more than one sibling box", False))
    if document.page and document.page.kind == "howto" and not any(node.tag == "procedure" for node in walk(document.root)):
        found.append(finding(document, document.root, "procedure-required", "how-to page needs a procedure", False))
    for decimal in [node for node in walk(document.root) if node.tag == "list" and node.attrs.get("type") == "decimal"]:
        if document.page and document.page.kind in {"quickstart", "tutorial", "howto"} and not any(parent.tag == "procedure" for parent in ancestors(decimal)):
            found.append(finding(document, decimal, "procedure-required", "ordered task steps belong in a procedure", False))
    return found


def link_target_name(value: str) -> str:
    """Return the basename of one local topic target."""
    return PurePosixPath(value.split("#", 1)[0]).name


def is_path_topic_reference(attribute: str, value: str) -> bool:
    """Return whether an internal topic reference wrongly contains a path."""
    return (
        attribute in TOPIC_REFERENCE_ATTRIBUTES
        and not SCHEME_RE.match(value)
        and not value.startswith("%api%/")
        and TOPIC_PATH_RE.fullmatch(value) is not None
    )


def validate_topic_reference_paths(document: Document) -> list[Finding]:
    """Require local topic references to use their bare topic file names."""
    found: list[Finding] = []
    for node in walk(document.root):
        for attribute, value in node.attrs.items():
            if is_path_topic_reference(attribute, value):
                found.append(
                    finding(
                        document, node, "link-href-path",
                        f"topic reference must use a bare file name: {value!r}", False,
                    )
                )
    return found


def declared_category_ids(root: Path) -> set[str]:
    """Return category identifiers declared by the documentation module."""
    path = root / "docs/c.list"
    try:
        categories = ET.parse(path).getroot().findall("category")
        return {category.attrib["id"] for category in categories}
    except (OSError, ET.ParseError, KeyError) as error:
        raise MalformedInput(f"{path}: cannot parse categories: {error}") from error


def validate_seealso_categories(document: Document, root: Path) -> list[Finding]:
    """Require see-also categories to be declared by the documentation module."""
    categories = declared_category_ids(root)
    found: list[Finding] = []
    for node in walk(document.root):
        if node.tag != "category" or not any(parent.tag == "seealso" for parent in ancestors(node)):
            continue
        reference = node.attrs.get("ref", "")
        if reference not in categories:
            found.append(finding(document, node, "seealso-category", f"unknown see-also category {reference!r}", False))
    return found


def declared_variable_names(root: Path, documents: list[Document]) -> set[str]:
    """Return variables declared in the module-wide list and its topics."""
    path = root / "docs/v.list"
    try:
        variables = ET.parse(path).getroot().findall("var")
        names = {variable.attrib["name"] for variable in variables}
    except (OSError, ET.ParseError, KeyError) as error:
        raise MalformedInput(f"{path}: cannot parse variables: {error}") from error
    names.update(
        node.attrs["name"]
        for document in documents
        for node in walk(document.root)
        if node.tag == "var" and "name" in node.attrs
    )
    return names


def smart_ignore_variables(root: Path) -> bool:
    """Return whether the module automatically ignores variables in code blocks."""
    path = root / "docs/writerside.cfg"
    try:
        settings = ET.parse(path).getroot().find("settings")
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"{path}: cannot parse: {error}") from error
    return settings is not None and settings.findtext("smart-ignore-vars") == "true"


def validate_undefined_variables(document: Document, documents: list[Document], root: Path) -> list[Finding]:
    """Require every expanded variable outside ignored content to have a declaration."""
    names = declared_variable_names(root, documents)
    smart_ignore = smart_ignore_variables(root)
    found: list[Finding] = []

    def check(value: str, node: Node) -> None:
        for match in VARIABLE_RE.finditer(value):
            name = match.group()[1:-1]
            if name not in names:
                found.append(finding(document, node, "undefined-variable", f"undefined variable %{name}%", False))

    def visit(node: Node, inherited_ignore: bool = False) -> None:
        explicit = node.attrs.get("ignore-vars")
        ignored = inherited_ignore or explicit == "true" or (
            smart_ignore and node.tag == "code-block" and explicit is None
        )
        if not ignored:
            for value in node.attrs.values():
                check(value, node)
            for part in node.parts:
                if isinstance(part, str):
                    check(part, node)
        for child in node.children:
            visit(child, ignored)

    visit(document.root)
    return found


def text_with_link_markers(node: Node) -> str:
    """Return visible text with one private-use marker before each link."""
    pieces: list[str] = []
    for part in node.parts:
        if isinstance(part, str):
            pieces.append(part)
        elif isinstance(part, Node):
            if part.tag == "a":
                pieces.append("  ")
            pieces.append(text_with_link_markers(part))
    return re.sub(r"\s+", " ", "".join(pieces)).strip()


def first_code_link(node: Node, code: str, active_link: Node | None = None) -> tuple[bool, Node | None]:
    """Return whether a code first occurs below a node and the link that encloses that occurrence."""
    current_link = node if node.tag == "a" else active_link
    for part in node.parts:
        if isinstance(part, str) and code in part:
            return True, current_link
        if isinstance(part, Node):
            found, link = first_code_link(part, code, current_link)
            if found:
                return True, link
    return False, None


def validate_links(document: Document, documents: list[Document], root: Path) -> list[Finding]:
    """Check local targets, anchors, density, code links, and API type links."""
    found: list[Finding] = []
    by_name = {other.path.name: other for other in documents}
    links = [node for node in walk(document.root) if node.tag == "a"]
    body_links = [node for node in links if not any(parent.tag in {"seealso", "section-starting-page"} for parent in ancestors(node))]
    targets: Counter[str] = Counter()
    for link in links:
        href = link.attrs.get("href", "")
        if is_path_topic_reference("href", href):
            continue
        text = raw_text(link)
        if text.casefold() in {"here", "this page", "more", "link", "click here"} or text.casefold().startswith("http"):
            found.append(finding(document, link, "link-text", f"link text {text!r} does not name its target", False))
        if any(parent.tag == "code-block" for parent in ancestors(link)) or (
            link.parent is not None and link.parent.tag in {"chapter", "procedure"}
        ):
            found.append(finding(document, link, "link-place", "link cannot appear in a heading or code block", False))
        if href.startswith("%api%/"):
            api_path = href[len("%api%/"):]
            if "#" in api_path or not api_path.endswith(".html") or "/internal/" in api_path:
                found.append(finding(document, link, "link-api", f"invalid API type target {href!r}", False))
            else:
                relative_type = api_path[:-5]
                package, _, class_part = relative_type.rpartition("/")
                outer, separator, inner = class_part.partition(".")
                source_relative = (package + "/" if package else "") + outer + ".java"
                candidates = list(root.glob(f"{PROJECT_MODULES}/src/main/java/{source_relative}"))
                managed_modules: set[str] = set()
                try:
                    bom = ET.parse(root / BOM_POM).getroot()
                    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
                    managed_modules = {
                        element.text or ""
                        for element in bom.findall(".//m:dependencyManagement/m:dependencies/m:dependency/m:artifactId", namespace)
                    }
                except (OSError, ET.ParseError):
                    pass
                valid = len(candidates) == 1
                if valid and separator:
                    source = candidates[0].read_text(encoding="utf-8", errors="strict")
                    valid = re.search(r"\b(?:class|interface|record|enum)\s+" + re.escape(inner) + r"\b", source) is not None
                if valid:
                    valid = candidates[0].relative_to(root).parts[0] in managed_modules
                if not valid:
                    found.append(finding(document, link, "link-api", f"API type does not resolve once: {href!r}", False))
            continue
        if not href or SCHEME_RE.match(href) or href.startswith("#"):
            continue
        target_name = link_target_name(href)
        target = by_name.get(target_name)
        if target is None:
            found.append(finding(document, link, "link-place", f"local target does not exist: {href!r}", False))
            continue
        anchor = link.attrs.get("anchor") or (href.split("#", 1)[1] if "#" in href else "")
        if anchor and not any(node.attrs.get("id") == anchor for node in walk(target.root)):
            found.append(finding(document, link, "link-place", f"anchor {anchor!r} does not exist in {target_name}", False))
        if any(body_link is link for body_link in body_links):
            targets[target_name + ("#" + anchor if anchor else "")] += 1
    if document.generated:
        return found
    # A reference page is a lookup table: a link in a table cell points the row at its API or diagnostic entry, so
    # table-cell links on reference pages count neither toward the body cap nor as repeated targets.
    if document.page is not None and document.page.kind == "reference":
        cell_links = {id(node) for cell in walk(document.root) if cell.tag == "td" for node in walk(cell) if node.tag == "a"}
        body_links = [link for link in body_links if id(link) not in cell_links]
        targets = Counter()
        for link in body_links:
            href = link.attrs.get("href", "")
            if not href or SCHEME_RE.match(href) or href.startswith("#") or href.startswith("%api%"):
                continue
            anchor = link.attrs.get("anchor") or (href.split("#", 1)[1] if "#" in href else "")
            targets[link_target_name(href) + ("#" + anchor if anchor else "")] += 1
    for target, count in targets.items():
        if count > 1:
            found.append(finding(document, document.root, "link-once", f"body target {target!r} appears {count} times", False))
    if len(body_links) > 15:
        found.append(finding(document, document.root, "link-count", f"body has {len(body_links)} links", False))
    for paragraph in prose_nodes(document):
        paragraph_links = [node for node in walk(paragraph) if node.tag == "a"]
        if len(paragraph_links) > 2:
            found.append(finding(document, paragraph, "link-count", "paragraph has more than two links", False))
        if any(sentence.count("") > 1 for sentence in sentences(text_with_link_markers(paragraph))):
            found.append(finding(document, paragraph, "link-count", "sentence has more than one link", False))
    code_pages: dict[str, tuple[str, str]] = {}
    pages_by_file = {other.path.name: other.page for other in documents if other.page is not None}
    for target in documents:
        if target.page and target.page.kind == "diagnostics":
            for node in walk(target.root):
                identifier = node.attrs.get("id", "")
                if re.fullmatch(r"[A-Z]{2,4}\d{4}", identifier):
                    code_pages[identifier] = (target.path.name, identifier)
    diagnostic_mentions = " ".join(prose_node_text(paragraph) for paragraph in prose_nodes(document))
    for code in dict.fromkeys(CODE_RE.findall(diagnostic_mentions)):
        expected = code_pages.get(code)
        if expected is None:
            continue
        first_found = False
        first_link: Node | None = None
        first_node: Node = document.root
        for paragraph in prose_nodes(document):
            first_found, first_link = first_code_link(paragraph, code)
            if first_found:
                first_node = paragraph
                break
        valid = first_link is not None and link_target_name(first_link.attrs.get("href", "")) == expected[0] and (
            first_link.attrs.get("anchor") == code or first_link.attrs.get("href", "").endswith("#" + code)
        )
        if first_found and not valid:
            found.append(finding(document, first_node, "link-code", f"first mention of {code} must link to its diagnostics anchor", False))
    return found


def read_manifest_ids(path: Path, column: str) -> set[str]:
    """Read one identifier column from a strict TSV manifest."""
    lines = path.read_text(encoding="utf-8", errors="strict").splitlines()
    if not lines:
        raise MalformedInput(f"{path}: empty manifest")
    header = lines[0].split("\t")
    if column not in header:
        raise MalformedInput(f"{path}: missing {column} column")
    position = header.index(column)
    return {line.split("\t")[position] for line in lines[1:] if line}


def read_sample_languages(path: Path) -> dict[str, str]:
    """Read the language each sample row declares, by sample id."""
    lines = path.read_text(encoding="utf-8", errors="strict").splitlines()
    header = lines[0].split("\t") if lines else []
    if "id" not in header or "lang" not in header:
        raise MalformedInput(f"{path}: missing id or lang column")
    identifier, language = header.index("id"), header.index("lang")
    languages: dict[str, str] = {}
    for line in lines[1:]:
        cells = line.split("\t")
        if line and len(cells) > max(identifier, language):
            languages[cells[identifier]] = cells[language]
    return languages


def read_index_paths(path: Path) -> set[str]:
    """Read the extractor's complete, flat code-source output list."""
    lines = path.read_text(encoding="utf-8", errors="strict").splitlines()
    if not lines or lines[0].split("\t")[0] != "path":
        raise MalformedInput(f"{path}: missing path column")
    paths: set[str] = set()
    for line_number, line in enumerate(lines[1:], start=2):
        if not line:
            continue
        relative = line.split("\t", 1)[0]
        parts = PurePosixPath(relative).parts
        if len(parts) != 2 or parts[0] not in {"regions", "commands", "samples"} or ".." in parts:
            raise MalformedInput(f"{path}:{line_number}: invalid generated path {relative!r}")
        if relative in paths:
            raise MalformedInput(f"{path}:{line_number}: duplicate generated path {relative!r}")
        paths.add(relative)
    return paths


def validate_code(document: Document, root: Path) -> list[Finding]:
    """Check code source provenance, language, dimensions, tabs, and diagrams."""
    found: list[Finding] = []
    commands = read_manifest_ids(root / "build-config/docsite/commands.tsv", "id")
    samples = read_manifest_ids(root / "build-config/docsite/samples.tsv", "id")
    sample_languages = read_sample_languages(root / "build-config/docsite/samples.tsv")
    indexed_paths = read_index_paths(root / "docs/codeSnippets/INDEX.tsv")
    placeholders = read_list(root / "build-config/docsite/words/placeholder-names.txt")
    code_blocks = [node for node in walk(document.root) if node.tag == "code-block"]
    for block in code_blocks:
        language = block.attrs.get("lang", "")
        if language not in CODE_LANGUAGES and language not in {"mermaid", "d2"}:
            found.append(finding(document, block, "code-lang", f"unsupported or missing code language {language!r}", False))
        source = block.attrs.get("src")
        library_typed = (document.path.name == "lib.topic" or block.attrs.get("_shared-source") == "true") and language in {"xml", "kotlin"}
        generated_typed = document.generated
        if source:
            parts = PurePosixPath(source).parts
            valid_shape = (
                len(parts) == 2 and parts[0] in {"regions", "commands", "samples"}
                and not PurePosixPath(source).is_absolute() and "." not in parts and ".." not in parts
            )
            if not valid_shape or source not in indexed_paths:
                found.append(finding(document, block, "code-src", f"code source is not an extracted file: {source}", False))
                continue
            path = root / "docs/codeSnippets" / source
            if not path.is_file():
                found.append(finding(document, block, "code-src", f"code source does not exist: {source}", False))
                continue
            if raw_text(block):
                found.append(finding(document, block, "code-src", "src block must not carry fallback text", False))
            if "include-lines" in block.attrs or "include-symbol" in block.attrs:
                found.append(finding(document, block, "code-src", "code source cannot select lines or symbols", False))
            if parts[0] == "commands" and Path(source).stem not in commands:
                found.append(finding(document, block, "code-src", f"command lacks a manifest row: {source}", False))
            if parts[0] == "samples" and Path(source).stem not in samples:
                found.append(finding(document, block, "code-src", f"sample lacks a manifest row: {source}", False))
            elif parts[0] == "samples" and SHOWN_LANGUAGE.get(
                sample_languages.get(Path(source).stem, language), sample_languages.get(Path(source).stem, language)
            ) != language:
                declared = sample_languages[Path(source).stem]
                found.append(finding(
                    document, block, "code-src", f"sample {source} is {declared!r} in samples.tsv, not {language!r}", False,
                ))
            text = path.read_text(encoding="utf-8", errors="strict")
        else:
            text = verbatim_text(block)
            typed_language = language in CODE_LANGUAGES and language != "plantuml"
            if typed_language and not library_typed and not generated_typed:
                found.append(finding(document, block, "code-src", "typed code and output need a source-backed file", False))
        lines = text.splitlines()
        previous = preceding_element(block)
        if language == "plain text" and previous is not None and previous.tag == "code-block":
            found.append(finding(document, block, "code-output", "output follows code without prose that says what it shows"))
        limit = 60 if document.page and document.page.kind in {"quickstart", "tutorial", "example"} else 30
        if len(lines) > limit and (
            block.attrs.get("collapsible") != "true" or not block.attrs.get("collapsed-title", "").strip()
        ):
            found.append(finding(document, block, "code-lines", f"code has {len(lines)} lines; limit is {limit}", False))
        if any(len(line) > 100 for line in lines):
            found.append(finding(document, block, "code-width", "code contains a line over 100 characters", False))
        code_like_source = source is None or PurePosixPath(source).parts[0] in {"regions", "commands"}
        if any(
            re.match(r"^(?:\$ |> |C:\\>)", line)
            or (code_like_source and re.match(r"^\s*\d+\s+[|:]", line))
            or line.strip() in {"...", "…"}
            or line.rstrip().endswith("// ...")
            for line in lines
        ):
            found.append(finding(document, block, "code-noise", "code contains a prompt, omission marker, or line numbers", False))
        for placeholder in placeholders:
            if re.search(r"\b" + re.escape(placeholder) + r"\b", text):
                found.append(finding(document, block, "code-names", f"code contains placeholder name {placeholder!r}", False))
        if source and PurePosixPath(source).parts[0] in {"commands", "samples"}:
            names = re.findall(r"\b[A-Z][A-Z0-9_]{3,}\b", text)
            next_node = None
            if block.parent is not None:
                siblings = direct_element_parts(block.parent)
                position = next(index for index, sibling in enumerate(siblings) if sibling is block)
                next_node = siblings[position + 1] if position + 1 < len(siblings) else None
            explanation = raw_text(next_node) if next_node is not None and next_node.tag == "p" else ""
            for name in names:
                if name not in explanation:
                    found.append(finding(document, block, "code-placeholder", f"placeholder {name} is not explained next"))
        if language in {"mermaid", "d2"}:
            found.append(finding(document, block, "diagram-language", f"{language} diagrams are not allowed", False))
        if language == "plantuml":
            lower = text.casefold()
            is_activity = bool(re.search(r"^\s*(?:start|:.*;)\s*$", text, flags=re.MULTILINE))
            diagram_lines = [
                line.strip() for line in text.splitlines()
                if line.strip() and not line.strip().startswith(("@start", "@end", "'", "!"))
            ]
            declares_sequence = any(re.match(r"^(?:participant|actor)\b", line) for line in diagram_lines)
            arrows_only = bool(diagram_lines) and all(
                re.fullmatch(r"[\w.]+\s*-+>\s*[\w.]+(?:\s*:\s*.+)?", line) is not None
                for line in diagram_lines
            )
            is_sequence = declares_sequence or arrows_only
            if not (is_activity or is_sequence) and "!pragma layout smetana" not in lower:
                found.append(finding(document, block, "diagram-layout", "non-activity, non-sequence diagram needs smetana", False))
            if re.search(r"\bbackgroundcolor\b", text, re.IGNORECASE):
                found.append(finding(document, block, "diagram-skin", "diagram cannot set a background color", False))
            declarations = re.findall(r"^\s*(?:rectangle|class|component|node|state|database|package|participant|actor|interface|object)\s+([^\s{]+)", text, re.MULTILINE)
            actions = re.findall(r"^\s*:.*;\s*$", text, re.MULTILINE)
            names = set(declarations)
            if not names:
                for left, right in re.findall(r"^\s*([\w.]+)\s*-+>\s*([\w.]+)", text, re.MULTILINE):
                    names.update((left, right))
            if len(names) + len(actions) > 12:
                found.append(finding(document, block, "diagram-nodes", "diagram has more than 12 nodes", False))
            labels = re.findall(r'"([^"]+)"|:\s*([^\n;]+)', text)
            if any(len(words(first or second)) > 4 for first, second in labels):
                found.append(finding(document, block, "diagram-label", "diagram label has more than four words"))
    for tabs in [node for node in walk(document.root) if node.tag == "tabs"]:
        if not tabs.attrs.get("group"):
            found.append(finding(document, tabs, "code-tabs", "tabs need a synchronization group", False))
        if tabs.attrs.get("group") == "build-tool":
            values = [(tab.attrs.get("title"), tab.attrs.get("group-key")) for tab in find_children(tabs, "tab")]
            if values != [("Maven", "maven"), ("Gradle", "gradle")]:
                found.append(finding(document, tabs, "code-tabs", "build-tool tabs must be Maven then Gradle", False))
    for image in [node for node in walk(document.root) if node.tag == "img"]:
        alternative = image.attrs.get("alt", "")
        if not 40 <= len(alternative) <= 150:
            found.append(finding(document, image, "image-alt", "image alt text must have 40 to 150 characters", False))
        if document.page and document.page.group != "Editors":
            found.append(finding(document, image, "image-place", "images are limited to the Editors group", False))
        if "diagram" in image.attrs.get("src", "").casefold():
            found.append(finding(document, image, "diagram-language", "diagrams must be PlantUML text", False))
    topic_text = document.path.read_text(encoding="utf-8", errors="strict")

    def text_outside_code(node: Node, inside_code: bool = False) -> str:
        pieces: list[str] = []
        for part in node.parts:
            if isinstance(part, str):
                if not inside_code:
                    pieces.append(part)
            elif isinstance(part, Node):
                pieces.append(text_outside_code(part, inside_code or part.tag == "code-block"))
        return "".join(pieces)

    literal_text = text_outside_code(document.root)
    try:
        variable_elements = ET.parse(root / "docs/v.list").getroot().findall("var")
        variable_values = {element.attrib.get("name", ""): element.attrib.get("value", "") for element in variable_elements}
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"cannot read documentation variables: {error}") from error
    if not document.generated:
        for name in ("version", "group"):
            literal = variable_values.get(name, "")
            if literal and literal in literal_text:
                found.append(finding(document, document.root, "code-literals", f"use %{name}% instead of {literal!r}", False))
        known_values = set(variable_values.values())
        for literal in sorted(set(re.findall(r"(?<![A-Za-z0-9])\d+\.\d+\.\d+(?![A-Za-z0-9])", literal_text))):
            if literal not in known_values:
                found.append(finding(document, document.root, "code-literals", f"version literal is not a variable value: {literal}", False))
    return found


def validate_tree_reachability(documents: list[Document], root: Path) -> list[Finding]:
    """Require every inventoried topic to be linked from another topic or be the start page."""
    targets: set[str] = set()
    for document in documents:
        for node in walk(document.root):
            if node.tag in {"a", "card"}:
                href = node.attrs.get("href", "")
                target = link_target_name(href)
                if href and not SCHEME_RE.match(href) and target != document.path.name:
                    targets.add(target)
    found: list[Finding] = []
    for document in documents:
        if document.path.name == "lib.topic":
            continue
        if document.page is None:
            found.append(finding(document, document.root, "tree-reachable", "topic has no inventory row", False))
            continue
        if document.path.name == "home.topic":
            continue
        if document.path.name not in targets:
            found.append(finding(document, document.root, "tree-reachable", "topic has no incoming page link", False))
    markdown = sorted((root / "docs/topics").rglob("*.md"))
    found.extend(Finding(path, 1, "markup-format", "Markdown topics are not allowed") for path in markdown)
    names = [document.path.name.casefold() for document in documents]
    for document in documents:
        if names.count(document.path.name.casefold()) > 1:
            found.append(finding(document, document.root, "markup-name", "topic file name is not globally unique", False))
    return found


def web_description_findings(documents: list[Document]) -> list[Finding]:
    """Require a search description of its own on every page: present, of a useful length, and used once."""
    found: list[Finding] = []
    shortest, longest = WEB_DESCRIPTION_LENGTH
    seen: dict[str, str] = {}
    for document in documents:
        if document.page is None or document.path.name == "lib.topic":
            continue
        root = document.root
        summaries = find_children(root, "web-summary")
        if len(summaries) != 1:
            found.append(finding(document, root, "web-description", "page needs one <web-summary>", False))
            continue
        summary = source = summaries[0]
        reference = summary.attrs.get("rel")
        if reference is not None:
            targets = [node for node in walk(root) if node.attrs.get("id") == reference]
            if len(targets) != 1:
                found.append(finding(document, summary, "web-description", f"no single element has the id {reference!r}", False))
                continue
            source = targets[0]
        text = " ".join(raw_text(source).split())
        if not shortest <= len(text) <= longest:
            found.append(finding(
                document, source, "web-description",
                f"description has {len(text)} characters, expected {shortest} to {longest}", False,
            ))
        # The builder escapes an ampersand twice in the description and leaves a variable as it is.
        if any(character in text for character in "&<>") or VARIABLE_RE.search(text):
            found.append(finding(document, source, "web-description", "description must be plain text", False))
        key = text.casefold()
        if key in seen:
            found.append(finding(document, source, "web-description", f"description is also that of {seen[key]}", False))
        seen.setdefault(key, document.path.name)
    return found


def javadoc_footer_findings(root: Path, pom_text: str, api: str) -> list[Finding]:
    """Require the JavaDoc footer to link the archived API of every older version in the version list, newest first.

    JavaDoc has no version switcher, so its footer is the only way from the current API to an older one. It is kept in
    the root POM and drifts from the version list of the site unless the two are compared.
    """
    versions_path = root / VERSIONS_FILE
    try:
        entries = json.loads(versions_path.read_text(encoding="utf-8"))
        older = [entry["version"] for entry in entries if not entry["isCurrent"]]
    except (OSError, ValueError, TypeError, KeyError) as error:
        return [Finding(versions_path, 1, "variables", f"cannot read the version list: {error}")]
    footer = re.search(r"<xini\.javadoc\.bottom>(.*?)</xini\.javadoc\.bottom>", pom_text, flags=re.DOTALL)
    if footer is None:
        return [Finding(root / "pom.xml", 1, "variables", "pom.xml has no xini.javadoc.bottom property")]
    links = re.findall(r'<a href="([^"]*)">([^<]*)</a>', footer.group(1))
    expected = [(f"{api}/archive/{version}/", version) for version in reversed(older)]
    if links != expected:
        return [Finding(
            root / "pom.xml", 1, "variables",
            f"the JavaDoc footer links {links}, expected the older versions of {VERSIONS_FILE}: {expected}",
        )]
    return []


def profile_and_variable_findings(root: Path, documents: list[Document]) -> list[Finding]:
    """Check fixed Writerside profile settings and build-coordinate variables."""
    found: list[Finding] = []
    writerside = root / "docs/writerside.cfg"
    try:
        config = ET.parse(writerside).getroot()
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"{writerside}: cannot parse: {error}") from error
    # The IDE opens the first help module it finds; a second writerside.cfg anywhere in the repository leaves the
    # Writerside tool window showing that one, with an empty table of contents.
    tracked = subprocess.run(
        ["git", "ls-files", "--", "*writerside.cfg"], cwd=root, capture_output=True, text=True, check=False,
    )
    if tracked.returncode == 0:
        others = [name for name in tracked.stdout.splitlines() if name != "docs/writerside.cfg"]
        if others:
            raise MalformedInput(f"only docs/writerside.cfg may exist; also tracked: {', '.join(others)}")
    expected_config = {
        "module": {"name": "docs"},
        "topics": {"dir": "topics"},
        "images": {"dir": "images", "web-path": "images/"},
        "snippets": {"src": "codeSnippets"},
        "vars": {"src": "v.list"},
        "categories": {"src": "c.list"},
        "instance": {"id": "xini", "src": "xini.tree", "web-path": "/", "keymaps-mode": "none"},
    }
    for tag, attrs in expected_config.items():
        element = config.find(tag)
        # The instance version follows the build: it has to equal the version variable, checked with the variables.
        fixed = {} if element is None else {name: value for name, value in element.attrib.items() if (tag, name) != ("instance", "version")}
        if element is None or fixed != attrs or (tag == "instance" and "version" not in element.attrib):
            found.append(Finding(writerside, 1, "profile", f"<{tag}> must have attributes {attrs}"))
    settings = config.find("settings")
    if settings is None or settings.findtext("smart-ignore-vars") != "true" or (
        settings.find("wrs-supernova") is None
        or settings.find("wrs-supernova").attrib != {"use-version": "2026.04.8711"}
    ):
        found.append(Finding(writerside, 1, "profile", "Writerside settings differ from the pinned builder configuration"))

    profile_path = root / "docs/cfg/buildprofiles.xml"
    try:
        profile = ET.parse(profile_path).getroot()
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"{profile_path}: cannot parse: {error}") from error
    variables_element = profile.find("variables")
    actual_profile = {} if variables_element is None else {child.tag: (child.text or "").strip() for child in variables_element}
    expected_profile = {
        "offline-docs": "true",
        "feedback-widget": "false",
        "noindex-content": "false",
        "generate-canonicals": "true",
        "enable-contribution": "false",
        "include-in-head": "head.html",
        "include-before-body": "before-body.html",
        "custom-css": "site.css",
        "search-scopes-provider": "xini-search",
        "header-logo": "logo.svg",
        "custom-favicons": "favicon.svg",
        "color-preset": "contrast",
        "showDownloadButton": "true",
    }
    fixed_profile = {key: value for key, value in actual_profile.items() if key not in BRANDED_PROFILE_FORMS}
    if fixed_profile != expected_profile:
        found.append(Finding(profile_path, 1, "profile", f"profile variables differ: {fixed_profile!r}"))
    for key, form in BRANDED_PROFILE_FORMS.items():
        if key not in actual_profile or not form.fullmatch(actual_profile[key]):
            found.append(Finding(profile_path, 1, "profile", f"profile variable {key} is missing or malformed"))
    # Every published version fetches the version list from this address, so it stays on the host of the site.
    switcher_host = urlsplit(actual_profile.get("versions-switcher", "")).netloc
    if switcher_host != urlsplit(actual_profile.get("web-root", "")).netloc:
        found.append(Finding(profile_path, 1, "profile", f"versions-switcher must be on the host of web-root, not {switcher_host!r}"))
    if profile.find("sitemap") is None:
        found.append(Finding(profile_path, 1, "profile", "profile needs a <sitemap>, or the builder writes none"))
    footer = profile.find("footer")
    if footer is None or footer.findtext("copyright") != "Splatgames.de Software and Contributors":
        found.append(Finding(profile_path, 1, "profile", "profile copyright differs"))
    forbidden = {
        "algolia-app-id", "algolia-api-key", "algolia-index-name", "search-endpoint", "feedback-url",
        "analytics-id", "analytics-code", "contribute-url", "og-image",
        "ignore-problems",
    }
    for element in profile.iter():
        if element.tag in forbidden:
            found.append(Finding(profile_path, 1, "profile", f"forbidden profile element <{element.tag}>"))

    variables_path = root / "docs/v.list"
    try:
        variable_elements = ET.parse(variables_path).getroot().findall("var")
        variables = {element.attrib["name"]: element.attrib["value"] for element in variable_elements}
    except (OSError, ET.ParseError, KeyError) as error:
        raise MalformedInput(f"{variables_path}: cannot parse variables: {error}") from error
    if len(variables) != len(variable_elements):
        found.append(Finding(variables_path, 1, "variables", "variable names must be unique"))

    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
    root_pom_path = root / "pom.xml"
    bom_path = root / BOM_POM
    try:
        root_pom = ET.parse(root_pom_path).getroot()
        bom = ET.parse(bom_path).getroot()
        root_text = root_pom_path.read_text(encoding="utf-8")
        project_version = (root_pom.findtext("m:version", namespaces=namespace) or "").removesuffix("-SNAPSHOT")
        group = root_pom.findtext("m:groupId", namespaces=namespace) or ""
        bom_artifact = bom.findtext("m:artifactId", namespaces=namespace) or ""
        managed = {
            dependency.findtext("m:artifactId", namespaces=namespace)
            for dependency in bom.findall(".//m:dependencyManagement/m:dependencies/m:dependency", namespace)
        }
    except (OSError, ET.ParseError) as error:
        raise MalformedInput(f"cannot parse Maven coordinates: {error}") from error
    java_match = re.search(r"<requireJavaVersion>\s*<version>\[([^,]+),", root_text)
    maven_match = re.search(r"<requireMavenVersion>\s*<version>\[([^,]+),", root_text)
    # The Aether Nodes Maven plugin that checks XINI files is released with the framework version XINI builds on.
    nodes_match = re.search(r"<aether-nodes\.version>([^<]+)</aether-nodes\.version>", root_text)
    expected = {
        "product": "XINI",
        "version": project_version,
        "group": group,
        "bom": bom_artifact,
        "facade": "xini",
        "java": java_match.group(1) if java_match else "",
        "maven": maven_match.group(1) if maven_match else "",
        "nodes-version": nodes_match.group(1).removesuffix("-SNAPSHOT") if nodes_match else "",
    }
    fixed_variables = {name: value for name, value in variables.items() if name != "api"}
    if fixed_variables != expected:
        found.append(Finding(variables_path, 1, "variables", f"variable values differ from current build facts: {fixed_variables!r}"))
    if not (root / variables.get("bom", "missing")).is_dir() or not (root / variables.get("facade", "missing")).is_dir():
        found.append(Finding(variables_path, 1, "variables", "BOM or facade variable does not name a repository directory"))
    if variables.get("facade") not in managed:
        found.append(Finding(variables_path, 1, "variables", "facade variable is not managed by the BOM"))
    # The JavaDoc of XINI is published at one fixed place; the site may link only to hosts listed in link-hosts.txt.
    api = urlsplit(variables.get("api", ""))
    hosts_path = root / "build-config/docsite/link-hosts.txt"
    link_hosts = {
        line.strip() for line in hosts_path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.lstrip().startswith("#")
    } if hosts_path.is_file() else set()
    if api.scheme != "https" or api.path != API_PATH or api.query or api.fragment:
        found.append(Finding(variables_path, 1, "variables", f"api variable must be https://HOST{API_PATH}"))
    elif api.hostname not in link_hosts:
        found.append(Finding(variables_path, 1, "variables", f"api host {api.hostname!r} is not listed in link-hosts.txt"))
    instance = config.find("instance")
    if instance is None or instance.attrib.get("version") != variables.get("version"):
        found.append(Finding(writerside, 1, "variables", "instance version must equal the version variable"))
    found.extend(javadoc_footer_findings(root, root_text, variables.get("api", "")))
    for document in documents:
        for include in [node for node in walk(document.root) if node.tag == "include" and node.attrs.get("element-id") == "add-module"]:
            artifact_values = [node.attrs.get("value") for node in find_children(include, "var") if node.attrs.get("name") == "artifact"]
            if len(artifact_values) != 1 or artifact_values[0] not in managed:
                found.append(finding(document, include, "variables", f"module artifact is not managed by the BOM: {artifact_values}", False))
    return found


def validate_suppressions(document: Document) -> list[Finding]:
    """Check the syntax and reasons of every suppression comment."""
    found: list[Finding] = []
    for comment in document.comments:
        if "gate:" not in comment.text:
            continue
        match = SUPPRESSION_RE.match(comment.text)
        if match is None:
            found.append(Finding(document.path, comment.line, "suppression", "malformed suppression comment"))
        elif len(match.group(2)) < 15:
            found.append(Finding(document.path, comment.line, "suppression", "suppression reason needs at least 15 characters"))
        elif match.group(1).startswith(UNSUPPRESSIBLE_PREFIXES):
            found.append(Finding(document.path, comment.line, "suppression", f"{match.group(1)} cannot be suppressed"))
        else:
            found.append(Finding(document.path, comment.line, match.group(1), f"suppression: {match.group(2)}", True))
    return found


def validate_reading_paths(document: Document, root: Path) -> list[Finding]:
    """Check complete reading-list entries on the Choose your path hub against the inventory."""
    if document.page is None or document.page.id != "GS-paths":
        return []
    pages = {page.id: page for page in read_pages(root)}
    rows = (root / "build-config/docsite/PATHS.tsv").read_bytes().decode("utf-8", errors="strict").splitlines()
    if not rows or rows[0].split("\t") != ["path", "title", "order", "page"]:
        raise MalformedInput("PATHS.tsv: unexpected header")
    expected: dict[str, list[str]] = {}
    for line_number, line in enumerate(rows[1:], start=2):
        if not line:
            continue
        cells = line.split("\t")
        if len(cells) != 4 or not all(cells):
            raise MalformedInput(f"PATHS.tsv:{line_number}: expected four non-empty columns")
        _path, title, order, identifier = cells
        if identifier not in pages:
            raise MalformedInput(f"PATHS.tsv:{line_number}: unknown page {identifier!r}")
        if pages[identifier].state in {"done", "generated"}:
            expected.setdefault(title, []).append((int(order), Path(pages[identifier].file).name))
    normalized = {path: [name for _, name in sorted(values)] for path, values in expected.items()}
    groups = [
        group
        for links in walk(document.root)
        if links.tag == "links"
        for group in find_children(links, "group")
    ]
    actual: dict[str, list[str]] = {}
    for group in groups:
        title = next((raw_text(child) for child in find_children(group, "title")), "")
        actual[title] = [link_target_name(link.attrs.get("href", "")) for link in find_children(group, "a")]
    found: list[Finding] = []
    for path, targets in normalized.items():
        if actual.get(path) != targets:
            node = next((group for group in groups if raw_text(find_children(group, "title")[0]) == path), document.root)
            found.append(finding(document, node, "hub-cards", f"reading list {path!r} does not match completed path pages", False))
    if set(actual) != set(normalized):
        found.append(finding(document, document.root, "hub-cards", "reading-list groups do not match completed paths", False))
    return found


def validate_document(
    document: Document,
    documents: list[Document],
    root: Path,
    schema: Schema,
    experimental_targets: tuple[set[str], set[str]] | None = None,
) -> list[Finding]:
    """Run the rule groups appropriate for one hand-written or generated topic."""
    found = validate_schema(document, schema)
    found.extend(validate_markup(document, root, experimental_targets))
    found.extend(validate_topic_reference_paths(document))
    found.extend(validate_seealso_categories(document, root))
    found.extend(validate_undefined_variables(document, documents, root))
    found.extend(validate_links(document, documents, root))
    found.extend(validate_suppressions(document))
    found.extend(validate_reading_paths(document, root))
    if document.generated:
        return found
    expanded = expanded_document(document, documents)
    found.extend(validate_titles(expanded, root))
    found.extend(validate_anatomy(expanded))
    found.extend(validate_density(expanded))
    found.extend(validate_wording(expanded, root))
    found.extend(validate_lists_tables_boxes(expanded))
    found.extend(validate_code(expanded, root))
    return found


def run_prerequisites(root: Path, allowed_doing: list[str]) -> tuple[int, list[str]]:
    """Run inventory and generator drift checks in their required order."""
    commands = [
        [sys.executable, "build-config/docsite/check-pages-tsv.py", *(argument for identifier in allowed_doing for argument in ("--doing", identifier))],
        [sys.executable, "build-config/docsite/gen-tree.py", "--check"],
        [sys.executable, "build-config/docsite/extract-snippets.py", "--check"],
        [sys.executable, "build-config/docsite/gen-diagnostics.py", "--check"],
        [sys.executable, "build-config/docsite/gen-glossary.py", "--check"],
    ]
    output: list[str] = []
    result = 0
    for command in commands:
        completed = subprocess.run(command, cwd=root, capture_output=True, text=True, timeout=120, check=False)
        if completed.stdout.strip():
            output.extend(completed.stdout.rstrip().splitlines())
        if completed.stderr.strip():
            output.extend(completed.stderr.rstrip().splitlines())
        if completed.returncode == 2:
            return 2, output
        if completed.returncode != 0:
            result = 1
    return result, output


def format_finding(root: Path, item: Finding) -> str:
    """Format one finding with a repository-relative path."""
    try:
        path = item.path.relative_to(root).as_posix()
    except ValueError:
        path = str(item.path)
    mark = "warn" if item.warning else "gate"
    return f"{path}:{item.line}: [{mark}] {item.rule}: {item.message}"


def measurements(document: Document) -> dict[str, str]:
    """Return stable page figures for --measure."""
    prose = prose_text(document)
    sentence_lengths = [len(words(value)) for node in prose_nodes(document) for value in sentences(prose_node_text(node))]
    return {
        "kind": document.page.kind if document.page else "library",
        "prose words": str(len(words(prose))),
        "minimum": "-" if document.page is None or document.page.min_words is None else str(document.page.min_words),
        "maximum": "-" if document.page is None or document.page.max_words is None else str(document.page.max_words),
        "paragraphs": str(len(prose_nodes(document))),
        "sentences": str(len(sentence_lengths)),
        "median sentence words": f"{statistics.median(sentence_lengths):g}" if sentence_lengths else "0",
        "code blocks": str(len([node for node in walk(document.root) if node.tag == "code-block"])),
        "body links": str(len([node for node in walk(document.root) if node.tag == "a" and not any(parent.tag in {"seealso", "section-starting-page"} for parent in ancestors(node))])),
    }


def self_test() -> int:
    """Exercise the parser, schema, sentence, word, suppression, and rule-registration contracts."""
    root = repository_root()
    schema = Schema(root / "build-config/docsite/schema/topic.v2.xsd")
    current_experimental = experimental_api_targets(root)
    if "de/splatgames/aether/xini/format" not in current_experimental[0]:
        raise AssertionError("experimental package annotation was not discovered")
    if not is_experimental_api_link(
        "%api%/de/splatgames/aether/xini/format/XiniFormatter.html", current_experimental,
    ):
        raise AssertionError("experimental API link was not recognized")
    label_root = Node("topic", {"id": "fixture", "title": "Fixture"}, 1)
    chapter = Node("chapter", {"id": "chapter", "title": "Chapter"}, 2, label_root)
    link = Node("a", {"href": "%api%/de/splatgames/aether/xini/format/XiniFormatter.html"}, 3, chapter)
    label_root.parts.append(chapter)
    chapter.parts.append(link)
    if has_experimental_label(link, label_root):
        raise AssertionError("unlabelled experimental API link was accepted")
    chapter.parts.insert(0, Node("primary-label", {"ref": "experimental"}, 2, chapter))
    if not has_experimental_label(link, label_root):
        raise AssertionError("chapter experimental label was ignored")
    topic_path_root = Node("topic", {"id": "fixture", "title": "Fixture"}, 1)
    include = Node("include", {"from": "../lib.topic", "element-id": "shared"}, 2, topic_path_root)
    topic_path_root.parts.append(include)
    topic_path_document = Document(Path("fixture.topic"), topic_path_root, [], [], None, False)
    if {item.rule for item in validate_topic_reference_paths(topic_path_document)} != {"link-href-path"}:
        raise AssertionError("path-qualified include source was accepted")
    ignored_root = Node("topic", {"id": "fixture", "title": "Fixture"}, 1)
    ignored_code = Node("code-block", {"lang": "plain text"}, 2, ignored_root)
    ignored_code.parts.append("file:///ws/c%C3%A4.tiny")
    ignored_root.parts.append(ignored_code)
    ignored_document = Document(Path("fixture.topic"), ignored_root, [], [], None, False)
    if validate_undefined_variables(ignored_document, [ignored_document], root):
        raise AssertionError("smart ignored code block was checked for variables")
    jar = Path("/opt/builder/plugins/supernova/lib/supernova-2.1.2209-p8711.jar")
    if jar.is_file():
        import zipfile
        with zipfile.ZipFile(jar) as archive:
            installed = archive.read("schemas/topic.v2.xsd")
        vendored = (root / "build-config/docsite/schema/topic.v2.xsd").read_bytes()
        if installed != vendored:
            raise AssertionError("vendored topic schema differs from the installed builder schema")
    with tempfile.TemporaryDirectory(prefix="docsite-pages-selftest-") as temporary:
        path = Path(temporary) / "fixture.topic"
        path.write_text(
            '<?xml version="1.0"?><topic id="fixture" title="Fixture"><link-summary>One sentence.</link-summary>'
            '<p>Version 3.9.9 stays together. A second sentence follows.</p>'
            '<!-- gate: allow sentence-length - a sufficiently long test reason --><p>Short.</p></topic>',
            encoding="utf-8",
        )
        parsed, comments, entities = TopicParser().parse(path)
        if parsed.tag != "topic" or len(comments) != 1 or entities:
            raise AssertionError("topic parser lost structure")
        if sentences("Version 3.9.9 stays together. A second sentence follows.") != [
            "Version 3.9.9 stays together.", "A second sentence follows.",
        ]:
            raise AssertionError("sentence splitter broke a version number")
        if words("Use <code>x</code>.") != ["Use", "code", "x", "code"]:
            raise AssertionError("word tokenizer changed unexpectedly")
        document = Document(path, parsed, comments, entities, None, False)
        paragraph = [node for node in walk(parsed) if node.tag == "p"][-1]
        suppressed, reason = suppression_for(paragraph, "sentence-length")
        if not suppressed or reason != "a sufficiently long test reason":
            raise AssertionError("valid suppression was not attached to its block")
        unsuppressible_comment = Comment(" gate: allow markup-format - malformed markup must stay visible ", 1)
        unsuppressible = Document(path, parsed, [unsuppressible_comment], [], None, False)
        if not any(item.rule == "suppression" and "cannot be suppressed" in item.message
                   for item in validate_suppressions(unsuppressible)):
            raise AssertionError("markup suppression was accepted")
        placeholder_path = Path(temporary) / "placeholder.topic"
        placeholder_path.write_text(
            '<?xml version="1.0"?><topic id="placeholder" title="Placeholder"><p>Use '
            '<code>we will simply</code> for the literal value.</p></topic>',
            encoding="utf-8",
        )
        placeholder_root, placeholder_comments, placeholder_entities = TopicParser().parse(placeholder_path)
        placeholder_document = Document(
            placeholder_path, placeholder_root, placeholder_comments, placeholder_entities, None, False,
        )
        if {item.rule for item in validate_wording(placeholder_document, root)} & {
            "word-first-person", "word-future", "word-filler",
        }:
            raise AssertionError("wording rules inspected code placeholders")
        library_path = Path(temporary) / "lib.topic"
        library_path.write_text(
            '<?xml version="1.0"?><topic id="lib" title="Library"><snippet id="shared">'
            '<p>Expanded shared words.</p></snippet></topic>', encoding="utf-8",
        )
        include_path = Path(temporary) / "include.topic"
        include_path.write_text(
            '<?xml version="1.0"?><topic id="include" title="Include">'
            '<include from="lib.topic" element-id="shared"/></topic>', encoding="utf-8",
        )
        library_root, library_comments, library_entities = TopicParser().parse(library_path)
        include_root, include_comments, include_entities = TopicParser().parse(include_path)
        library_document = Document(library_path, library_root, library_comments, library_entities, None, False)
        include_document = Document(include_path, include_root, include_comments, include_entities, None, False)
        expanded = expanded_document(include_document, [library_document, include_document])
        if "Expanded shared words." not in raw_text(expanded.root):
            raise AssertionError("include was not expanded before the content walk")
        diagnostics_path = Path(temporary) / "parser-diagnostics.topic"
        diagnostics_path.write_text(
            '<?xml version="1.0"?><topic id="parser-diagnostics" title="Parser diagnostics">'
            '<chapter id="AN0200" title="AN0200: expected a token"><p>Explanation.</p></chapter></topic>',
            encoding="utf-8",
        )
        diagnostic_root, diagnostic_comments, diagnostic_entities = TopicParser().parse(diagnostics_path)
        diagnostic_page = Page(
            "SELF-diagnostics", "reference", "-", 0, "parser-diagnostics.topic", "diagnostics",
            "Parser diagnostics", "DOC0", "generated", "-", None, None, "-", "-", "-", 1,
        )
        diagnostic_document = Document(
            diagnostics_path, diagnostic_root, diagnostic_comments, diagnostic_entities, diagnostic_page, True,
        )
        code_path = Path(temporary) / "code-link.topic"
        code_path.write_text(
            '<?xml version="1.0"?><topic id="code-link" title="Code link">'
            '<p>AN0200 appears before its <a href="parser-diagnostics.topic" anchor="AN0200">AN0200 link</a>.</p>'
            '</topic>', encoding="utf-8",
        )
        code_root, code_comments, code_entities = TopicParser().parse(code_path)
        code_document = Document(code_path, code_root, code_comments, code_entities, None, False)
        if "link-code" not in {
            item.rule for item in validate_links(code_document, [code_document, diagnostic_document], root)
        }:
            raise AssertionError("an unlinked first diagnostic-code mention was accepted")
        unknown = Node("not-in-schema", {}, 1)
        synthetic = Document(path, unknown, [], [], None, False)
        if not any(item.rule == "markup-schema" for item in validate_schema(synthetic, schema)):
            raise AssertionError("unknown schema element was accepted")
        cdata_path = Path(temporary) / "cdata.topic"
        cdata_path.write_text(
            '<topic id="cdata" title="CDATA"><p><![CDATA[p = &x; done]]></p><!-- &x; --></topic>',
            encoding="utf-8",
        )
        cdata_root, cdata_comments, cdata_entities = TopicParser().parse(cdata_path)
        if cdata_entities:
            raise AssertionError("CDATA or comments were scanned for named entities")
        planning_path = Path(temporary) / "planning.topic"
        planning_path.write_text('<topic id="planning" title="Planning"><p>The first stage reads text.</p></topic>', encoding="utf-8")
        planning_root, planning_comments, planning_entities = TopicParser().parse(planning_path)
        planning_document = Document(planning_path, planning_root, planning_comments, planning_entities, None, False)
        if any(item.rule == "planning" for item in validate_markup(planning_document, root)):
            raise AssertionError("ordinary lower-case stage prose was treated as a planning reference")
        planning_path.write_text(
            '<topic id="planning" title="Planning"><p>DOC2 and ADR 089 stay private.</p></topic>', encoding="utf-8",
        )
        planning_root, planning_comments, planning_entities = TopicParser().parse(planning_path)
        planning_document = Document(planning_path, planning_root, planning_comments, planning_entities, None, False)
        if "planning" not in {item.rule for item in validate_markup(planning_document, root)}:
            raise AssertionError("short stage identifiers and spaced ADR references were accepted")
        acronym_path = Path(temporary) / "acronym.topic"
        acronym_path.write_text('<topic id="acronym" title="Acronym"><p>Read the abstract syntax tree (AST) first.</p></topic>', encoding="utf-8")
        acronym_root, acronym_comments, acronym_entities = TopicParser().parse(acronym_path)
        acronym_document = Document(acronym_path, acronym_root, acronym_comments, acronym_entities, None, False)
        if any(item.rule == "word-acronym" for item in validate_wording(acronym_document, root)):
            raise AssertionError("spelled-out acronym was rejected")
        wording_path = Path(temporary) / "wording.topic"
        wording_path.write_text('<topic id="wording" title="Wording"><p>The parser doesn’t read the US table.</p></topic>', encoding="utf-8")
        wording_root, wording_comments, wording_entities = TopicParser().parse(wording_path)
        wording_document = Document(wording_path, wording_root, wording_comments, wording_entities, None, False)
        wording_rules = {item.rule for item in validate_wording(wording_document, root)}
        if "word-contraction" not in wording_rules or "word-first-person" in wording_rules:
            raise AssertionError("curly contraction or US abbreviation handling is wrong")
        list_path = Path(temporary) / "list.topic"
        list_path.write_text('<topic id="list" title="List"><list><li>Click <control>Run</control> to start.</li><li>Close it.</li></list></topic>', encoding="utf-8")
        list_root, list_comments, list_entities = TopicParser().parse(list_path)
        list_document = Document(list_path, list_root, list_comments, list_entities, None, False)
        if "list-deflist" in {item.rule for item in validate_lists_tables_boxes(list_document)}:
            raise AssertionError("ordinary leading prose before a control was treated as a term-description pair")
        lead_root = Node("topic", {"id": "lead", "title": "Lead"}, 1)
        lead_root.parts.extend((Node("show-structure", {"for": "chapter", "depth": "1"}, 2, lead_root), Node("p", {}, 3, lead_root)))
        lead_root.children[1].parts.append("A visible lead.")
        if len(lead_nodes(Document(path, lead_root, [], [], None, False))) != 1:
            raise AssertionError("show-structure metadata prevented lead detection")
        if len(sentences("The build has two parts: The first part runs. Maven: Version 3 or later.")) != 2:
            raise AssertionError("colon inside a paragraph split a sentence")
        api_path = Path(temporary) / "api.topic"
        api_path.write_text(
            '<topic id="api" title="API"><p><a href="%api%/de/splatgames/aether/xini/Xini.NoSuchInner.html">bad</a>'
            '<a href="%api%/de/splatgames/aether/xini/examples/LoadExamples.html">unmanaged</a></p></topic>',
            encoding="utf-8",
        )
        api_root, api_comments, api_entities = TopicParser().parse(api_path)
        api_document = Document(api_path, api_root, api_comments, api_entities, None, False)
        if "link-api" not in {item.rule for item in validate_links(api_document, [api_document], root)}:
            raise AssertionError("invalid nested or unmanaged API target was accepted")
        literal_path = Path(temporary) / "literal.topic"
        literal_path.write_text(
            '<topic id="literal" title="Literal"><p><code>de.splatgames.aether.xini:xini:0.2.0</code></p></topic>',
            encoding="utf-8",
        )
        literal_root, literal_comments, literal_entities = TopicParser().parse(literal_path)
        literal_document = Document(literal_path, literal_root, literal_comments, literal_entities, None, False)
        if "code-literals" not in {item.rule for item in validate_code(literal_document, root)}:
            raise AssertionError("inline dependency coordinates were not checked")
        for name, body, banned in (
            ("scheme-code", '<p>Write <code>url = http://host</code>.</p><code-block lang="ini"><![CDATA[u = http://h]]></code-block>', False),
            ("scheme-text", '<p>Open http://host to see it.</p>', True),
            ("scheme-link", '<p><a href="http://host">host</a> and <code>x</code>.</p>', True),
        ):
            scheme_path = Path(temporary) / f"{name}.topic"
            scheme_path.write_text(f'<topic id="{name}" title="Scheme">{body}</topic>', encoding="utf-8")
            scheme_root, scheme_comments, scheme_entities = TopicParser().parse(scheme_path)
            scheme_document = Document(scheme_path, scheme_root, scheme_comments, scheme_entities, None, False)
            reported = any(item.message == "http: is not allowed" for item in validate_markup(scheme_document, root))
            if reported != banned:
                raise AssertionError(f"http: inside or outside code was judged wrongly in {name}")
        source_path = Path(temporary) / "source.topic"
        source_path.write_text(
            '<topic id="source" title="Source"><p>Read this block.</p>'
            '<code-block lang="java" src="regions/../../../build-config/docsite/check-pages.py"/></topic>',
            encoding="utf-8",
        )
        source_root, source_comments, source_entities = TopicParser().parse(source_path)
        source_document = Document(source_path, source_root, source_comments, source_entities, None, False)
        if "code-src" not in {item.rule for item in validate_code(source_document, root)}:
            raise AssertionError("code-source parent traversal was accepted")
        prose_path = Path(temporary) / "prose.topic"
        prose_path.write_text(
            '<topic id="prose" title="Prose"><list><li>We will simply use AN0200.</li><li>Read this text.</li></list>'
            '<note>We will simply use it.</note></topic>', encoding="utf-8",
        )
        prose_root, prose_comments, prose_entities = TopicParser().parse(prose_path)
        prose_document = Document(prose_path, prose_root, prose_comments, prose_entities, None, False)
        prose_rules = {item.rule for item in validate_wording(prose_document, root)}
        if not {"word-first-person", "word-future", "word-filler"}.issubset(prose_rules):
            raise AssertionError("bare list and box prose escaped wording checks")
        sample_root = Path(temporary) / "sample-root"
        (sample_root / "build-config/docsite/words").mkdir(parents=True)
        (sample_root / "docs/codeSnippets/samples").mkdir(parents=True)
        (sample_root / "build-config/docsite/words/placeholder-names.txt").write_text("foo\n", encoding="utf-8")
        (sample_root / "docs/v.list").write_text("<vars/>\n", encoding="utf-8")
        (sample_root / "build-config/docsite/commands.tsv").write_text("id\tevidence\tchecked\n", encoding="utf-8")
        (sample_root / "build-config/docsite/samples.tsv").write_text(
            "id\tsource\tregion\tlang\tevidence\n"
            "lg-case\tcore/x.values.corpus\tcase:case\txini\tevidence.txt\n"
            "lg-case-expected\tcore/x.values.corpus\tcase:case:expected\tplain text\tevidence.txt\n",
            encoding="utf-8",
        )
        (sample_root / "docs/codeSnippets/INDEX.tsv").write_text(
            "path\tkind\tsource\tstart_line\tlines\tmax_width\n"
            "samples/lg-case-expected.txt\tsample\tcore/x.values.corpus#case\t7\t1\t9\n"
            "samples/lg-case.xini\tsample\tcore/x.values.corpus#case\t5\t1\t5\n",
            encoding="utf-8",
        )
        (sample_root / "docs/codeSnippets/samples/lg-case.xini").write_text("x = 1\n", encoding="utf-8")
        (sample_root / "docs/codeSnippets/samples/lg-case-expected.txt").write_text("x = int 1\n", encoding="utf-8")
        for name, body, rejected in (
            ("sample-match", '<code-block lang="ini" src="samples/lg-case.xini"/><p>The case loads.</p>'
             '<code-block lang="plain text" src="samples/lg-case-expected.txt"/>', False),
            ("sample-as-xini", '<code-block lang="xini" src="samples/lg-case.xini"/>', True),
            ("sample-input-as-text", '<code-block lang="plain text" src="samples/lg-case.xini"/>', True),
            ("sample-expected-as-ini", '<code-block lang="ini" src="samples/lg-case-expected.txt"/>', True),
        ):
            sample_path = Path(temporary) / f"{name}.topic"
            sample_path.write_text(f'<topic id="{name}" title="Sample"><p>Read this.</p>{body}</topic>', encoding="utf-8")
            sample_topic, sample_comments, sample_entities = TopicParser().parse(sample_path)
            sample_document = Document(sample_path, sample_topic, sample_comments, sample_entities, None, False)
            sample_rules = {item.rule for item in validate_code(sample_document, sample_root)}
            if ("code-src" in sample_rules) != rejected:
                raise AssertionError(f"sample language provenance was judged wrongly in {name}: {sample_rules}")
        diagram_path = Path(temporary) / "diagram.topic"
        diagram_path.write_text(
            '<topic id="diagram" title="Diagram"><p>Read this diagram.</p><code-block lang="plantuml"><![CDATA['
            '@startuml\n!pragma layout smetana\nskinparam {\n  BackgroundColor transparent\n}\n'
            '<style>root { BackgroundColor black }</style>\nrectangle first\n@enduml]]></code-block></topic>',
            encoding="utf-8",
        )
        diagram_root, diagram_comments, diagram_entities = TopicParser().parse(diagram_path)
        diagram_document = Document(diagram_path, diagram_root, diagram_comments, diagram_entities, None, False)
        if "diagram-skin" not in {item.rule for item in validate_code(diagram_document, root)}:
            raise AssertionError("block and style diagram background settings were accepted")
    fixture_root = root / "build-config/docsite/selftest"
    parser = TopicParser()

    manifest = fixture_root / "rules.tsv"
    lines = manifest.read_text(encoding="utf-8").splitlines()
    if not lines or lines[0] != "rule\tfixture family":
        raise AssertionError("selftest/rules.tsv has an unexpected header")
    registered: set[str] = set()
    for line_number, line in enumerate(lines[1:], start=2):
        cells = line.split("\t")
        if len(cells) != 2 or not all(cells):
            raise AssertionError(f"selftest/rules.tsv:{line_number}: expected two cells")
        if cells[0] in registered:
            raise AssertionError(f"selftest/rules.tsv:{line_number}: duplicate rule {cells[0]}")
        registered.add(cells[0])
    if registered != FULL_RULE_IDS:
        raise AssertionError(f"fixture registration mismatch: missing={FULL_RULE_IDS - registered}, extra={registered - FULL_RULE_IDS}")
    fixture_pages = (fixture_root / "PAGES.tsv").read_text(encoding="utf-8").splitlines()
    if not fixture_pages or fixture_pages[0] != "rule\tkind":
        raise AssertionError("selftest/PAGES.tsv has an unexpected header")
    kinds_by_rule: dict[str, str] = {}
    for line_number, line in enumerate(fixture_pages[1:], start=2):
        cells = line.split("\t")
        if len(cells) != 2 or cells[0] in kinds_by_rule or cells[1] not in PAYLOADS:
            raise AssertionError(f"selftest/PAGES.tsv:{line_number}: invalid rule or kind")
        kinds_by_rule[cells[0]] = cells[1]
    if set(kinds_by_rule) != FULL_RULE_IDS:
        raise AssertionError("selftest/PAGES.tsv does not name every registered rule")
    for rule in sorted(FULL_RULE_IDS):
        kind = kinds_by_rule[rule]
        pass_path = fixture_root / rule / "pass.topic"
        parsed, comments, entities = parser.parse(pass_path)
        page = Page(
            "GS-install" if rule == "closing-next" else f"SELF-{rule}", "reference", "Editors" if rule == "image-alt" else "-", 1, "pass.topic", kind,
            parsed.attrs.get("title", ""), "DOC0", "done", "-", 8 if rule == "size-lower" else None,
            8 if rule == "size-upper" else None, "-", "-", "-", 1,
        )
        passed = Document(pass_path, parsed, comments, entities, page, False)
        pass_findings = validate_document(passed, [passed], root, schema)
        if pass_findings:
            raise AssertionError(f"{rule}: pass.topic produced findings: {pass_findings}")
        if rule == "web-description" and web_description_findings([passed]):
            raise AssertionError(f"{rule}: pass.topic produced findings: {web_description_findings([passed])}")
        if rule in GLOBAL_RULE_IDS:
            continue
        fail_path = fixture_root / rule / "fail.topic"
        failed_root, failed_comments, failed_entities = parser.parse(fail_path)
        failed_page = Page(
            "GS-install" if rule == "closing-next" else f"SELF-{rule}", "reference", "Editors" if rule == "image-alt" else "-", 1, "fail.topic", kind,
            failed_root.attrs.get("title", ""), "DOC0", "done", "-", 8 if rule == "size-lower" else None,
            8 if rule == "size-upper" else None, "-", "-", "-", 1,
        )
        failed = Document(fail_path, failed_root, failed_comments, failed_entities, failed_page, False)
        if rule in {"code-placeholder", "tooltip-first"}:
            # These rules read project data the real tree may not hold yet (a placeholder command, a glossary term),
            # so they run against the fixture root beside the placeholder case. It carries no writerside.cfg of its
            # own: a second one in the repository makes the IDE open that empty help module instead of docs/. The
            # real configuration is copied in for the run.
            with tempfile.TemporaryDirectory(prefix="docsite-placeholder-selftest-") as temporary:
                validation_root = Path(temporary)
                shutil.copytree(fixture_root / "code-placeholder/root", validation_root, dirs_exist_ok=True)
                shutil.copyfile(root / "docs/writerside.cfg", validation_root / "docs/writerside.cfg")
                findings = validate_document(failed, [failed], validation_root, schema)
        else:
            findings = validate_document(failed, [failed], root, schema)
        gate_rules = {item.rule for item in findings if not item.warning}
        if rule in WARNING_RULES:
            target_found = any(item.rule == rule and item.warning for item in findings)
            valid = target_found and not gate_rules
        else:
            valid = rule in gate_rules and not (gate_rules - {rule})
        if not valid:
            raise AssertionError(f"{rule}: fail.topic must report only {rule!r}, got {findings}")
    result = subprocess.run(
        [sys.executable, "build-config/docsite/check-pages-tsv.py", "--self-test"], cwd=root, check=False,
    )
    if result.returncode:
        raise AssertionError("page-inventory global-rule self-test failed")
    with tempfile.TemporaryDirectory(prefix="docsite-global-rule-selftest-") as temporary:
        miniature = Path(temporary)
        topic_root = miniature / "docs/topics"
        topic_root.mkdir(parents=True)
        orphan_path = topic_root / "orphan.topic"
        orphan_path.write_text((fixture_root / "block-adjacent/pass.topic").read_text(), encoding="utf-8")
        orphan_root, orphan_comments, orphan_entities = parser.parse(orphan_path)
        orphan_page = Page("SELF-orphan", "reference", "-", 1, "orphan.topic", "reference", "Sample", "DOC0", "done", "-", None, None, "-", "-", "-", 1)
        orphan = Document(orphan_path, orphan_root, orphan_comments, orphan_entities, orphan_page, False)
        unreachable = validate_tree_reachability([orphan], miniature)
        if {item.rule for item in unreachable} != {"tree-reachable"}:
            raise AssertionError(f"tree reachability fixture produced {unreachable}")
        described: list[Document] = []
        good = "Read one tested value of a sample file and see which type the reader gives to it."
        for name, markup in (
            ("good", f'<link-summary id="summary">{good}</link-summary><web-summary rel="summary"/>'),
            ("missing", f'<link-summary id="summary">{good}</link-summary>'),
            ("dangling", '<web-summary rel="summary"/>'),
            ("short", "<web-summary>Read one value.</web-summary>"),
            ("long", f"<web-summary>{good} {good}</web-summary>"),
            ("markup", f"<web-summary>{good} Sections &amp; keys.</web-summary>"),
            ("repeated", f"<web-summary>{good}</web-summary>"),
        ):
            described_path = topic_root / f"{name}.topic"
            described_path.write_text(f'<topic id="{name}" title="Sample">{markup}</topic>', encoding="utf-8")
            described_root, described_comments, described_entities = parser.parse(described_path)
            described_page = Page(f"SELF-{name}", "reference", "-", 1, f"{name}.topic", "reference", "Sample", "DOC0", "done", "-", None, None, "-", "-", "-", 1)
            described.append(Document(described_path, described_root, described_comments, described_entities, described_page, False))
            described_path.unlink()
        description_findings = web_description_findings(described)
        if [(item.path.stem, item.rule) for item in description_findings] != [
            (name, "web-description") for name in ("missing", "dangling", "short", "long", "markup", "repeated")
        ]:
            raise AssertionError(f"web-description fixture produced {description_findings}")
        (topic_root / "orphan.md").write_text("# not a topic\n", encoding="utf-8")
        format_findings = validate_tree_reachability([], miniature)
        if {item.rule for item in format_findings} != {"markup-format"}:
            raise AssertionError(f"markup-format fixture produced {format_findings}")
        for relative in (
            "docs/writerside.cfg", "docs/cfg/buildprofiles.xml", "docs/v.list", "pom.xml", BOM_POM,
            "build-config/docsite/link-hosts.txt", VERSIONS_FILE,
        ):
            destination = miniature / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes((root / relative).read_bytes())
        for module in root.glob(PROJECT_MODULES):
            if module.is_dir():
                (miniature / module.name).mkdir(exist_ok=True)
        profile_path = miniature / "docs/cfg/buildprofiles.xml"
        profile_path.write_text(
            profile_path.read_text(encoding="utf-8").replace("Splatgames.de Software and Contributors", "Wrong copyright"),
            encoding="utf-8",
        )
        profile_findings = profile_and_variable_findings(miniature, [])
        if {item.rule for item in profile_findings} != {"profile"}:
            raise AssertionError(f"profile fixture produced {profile_findings}")
        profile_path.write_bytes((root / "docs/cfg/buildprofiles.xml").read_bytes())
        if profile_and_variable_findings(miniature, []):
            raise AssertionError(f"the copied profile produced {profile_and_variable_findings(miniature, [])}")
        profile_text = profile_path.read_text(encoding="utf-8")
        switcher_start = profile_text.index("<versions-switcher>https://") + len("<versions-switcher>https://")
        switcher_end = profile_text.index("/", switcher_start)
        profile_path.write_text(
            profile_text[:switcher_start] + "versions.example.org" + profile_text[switcher_end:], encoding="utf-8",
        )
        foreign_findings = profile_and_variable_findings(miniature, [])
        if [(item.rule, "host of web-root" in item.message) for item in foreign_findings] != [("profile", True)]:
            raise AssertionError(f"a version list on a foreign host produced {foreign_findings}")
        profile_path.write_bytes((root / "docs/cfg/buildprofiles.xml").read_bytes())
        # The JavaDoc footer follows the version list: an older version it does not link is a finding.
        versions_path = miniature / VERSIONS_FILE
        tracked_versions = versions_path.read_text(encoding="utf-8")
        versions_path.write_text(json.dumps([
            {"version": "0.0.9", "url": "/user/aether/xini/archive/0.0.9/", "isCurrent": False}, *json.loads(tracked_versions),
        ]), encoding="utf-8")
        footer_findings = profile_and_variable_findings(miniature, [])
        if [(item.rule, "JavaDoc footer" in item.message) for item in footer_findings] != [("variables", True)]:
            raise AssertionError(f"a version missing from the JavaDoc footer produced {footer_findings}")
        versions_path.write_text(tracked_versions, encoding="utf-8")
        # The instance version is not pinned: it follows the version variable, which follows the POM.
        config_path = miniature / "docs/writerside.cfg"
        config_text = config_path.read_text(encoding="utf-8")
        config_path.write_text(re.sub(r'(<instance\b[^>]*\sversion=")[^"]+"', r'\g<1>9.9.9"', config_text), encoding="utf-8")
        version_findings = profile_and_variable_findings(miniature, [])
        if [(item.rule, item.message) for item in version_findings] != [("variables", "instance version must equal the version variable")]:
            raise AssertionError(f"an instance version other than the version variable produced {version_findings}")
        config_path.write_text(config_text, encoding="utf-8")
        variables_path = miniature / "docs/v.list"
        variables_root = ET.parse(variables_path).getroot()
        first_variable = variables_root.findall("var")[0]
        variables_root.append(ET.Element("var", dict(first_variable.attrib)))
        ET.ElementTree(variables_root).write(variables_path, encoding="utf-8", xml_declaration=True)
        variable_findings = profile_and_variable_findings(miniature, [])
        if {item.rule for item in variable_findings} != {"variables"}:
            raise AssertionError(f"variables fixture produced {variable_findings}")
    with tempfile.TemporaryDirectory(prefix="docsite-stage-table-selftest-") as temporary:
        # The public repository holds no stage table. Without one no word of a page is a stage id; with one it is.
        validation_root = Path(temporary)
        shutil.copytree(fixture_root / "code-placeholder/root", validation_root, dirs_exist_ok=True)
        shutil.copyfile(root / "docs/writerside.cfg", validation_root / "docs/writerside.cfg")
        stage_table = validation_root / "build-config/implementation/STAGES.tsv"
        topic_path = validation_root / "docs/topics/stage.topic"
        topic_path.parent.mkdir(parents=True, exist_ok=True)
        topic_path.write_text('<topic id="stage" title="Stage"><p>Built in QQ7-sample.</p></topic>', encoding="utf-8")
        topic_root, topic_comments, topic_entities = parser.parse(topic_path)
        topic = Document(topic_path, topic_root, topic_comments, topic_entities, None, False)
        stage_table.write_text("id\ttitle\nQQ7-sample\tSample\n", encoding="utf-8")
        with_table = [item for item in validate_document(topic, [topic], validation_root, schema) if item.rule == "planning"]
        if not any("QQ7-sample" in item.message for item in with_table):
            raise AssertionError(f"a stage id of the stage table was not found: {with_table}")
        stage_table.unlink()
        without_table = [item for item in validate_document(topic, [topic], validation_root, schema) if item.rule == "planning"]
        if without_table:
            raise AssertionError(f"a tree without a stage table has planning findings: {without_table}")
    with tempfile.TemporaryDirectory(prefix="docsite-build-wrapper-selftest-") as temporary:
        temporary_root = Path(temporary)
        marker = temporary_root / "terminated"
        stub = temporary_root / "stub-builder.py"
        stub.write_text(
            "#!/usr/bin/env python3\nimport pathlib\nimport signal\nimport sys\nimport time\n"
            f"marker = pathlib.Path({str(marker)!r})\n"
            "def stop(_signum, _frame):\n    marker.write_text('cleaned', encoding='utf-8')\n    raise SystemExit(1)\n"
            "signal.signal(signal.SIGTERM, stop)\nwhile True: time.sleep(1)\n",
            encoding="utf-8",
        )
        stub.chmod(0o755)
        result = run_site_build(
            root, 1.0,
            [sys.executable, str(root / "build-config/docsite/build-site.py"), "--builder", str(stub)],
        )
        if result != 1 or marker.read_text(encoding="utf-8") != "cleaned":
            raise AssertionError("build wrapper did not give a stub builder its SIGTERM cleanup path")
    print(f"check-pages: self-test passed {len(FULL_RULE_IDS)} registered rules")
    return 0


def run_site_build(root: Path, timeout: float = 1_350, command: list[str] | None = None) -> int:
    """Run the builder wrapper and request its cleanup path before returning on timeout."""
    invocation = command or [sys.executable, "build-config/docsite/build-site.py"]
    process = subprocess.Popen(invocation, cwd=root)
    try:
        return process.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        process.terminate()
        try:
            process.wait(timeout=30)
        except subprocess.TimeoutExpired:
            print("check-pages: documentation build ignored SIGTERM during cleanup", file=sys.stderr)
            return 1
        print(f"check-pages: documentation build did not finish in {timeout:g} s", file=sys.stderr)
        return 1


def parse_args(arguments: list[str]) -> argparse.Namespace:
    """Parse command-line options."""
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--page", metavar="ID")
    modes.add_argument("--measure", metavar="ID")
    modes.add_argument("--self-test", action="store_true")
    parser.add_argument("--build", action="store_true")
    parser.add_argument("--doing", action="append", default=[], metavar="ID")
    return parser.parse_args(arguments)


def main(arguments: list[str]) -> int:
    """Run static checks, measurements, a real build, or deterministic self-tests."""
    options = parse_args(arguments)
    if options.self_test:
        return self_test()
    root = repository_root()
    prerequisite_status, prerequisite_output = run_prerequisites(root, options.doing)
    for line in prerequisite_output:
        print(line)
    if prerequisite_status == 2:
        return 2
    try:
        pages = read_pages(root)
        documents = parse_documents(root, pages)
        schema = Schema(root / "build-config/docsite/schema/topic.v2.xsd")
    except MalformedInput as error:
        print(f"check-pages: {error}", file=sys.stderr)
        return 2
    by_id = {document.page.id: document for document in documents if document.page is not None}
    requested = options.page or options.measure
    if requested and requested not in by_id:
        print(f"check-pages: unknown or unwritten page id {requested!r}", file=sys.stderr)
        return 2
    if options.measure:
        print(f"Page {options.measure}")
        for label, value in measurements(expanded_document(by_id[options.measure], documents)).items():
            print(f"{label}: {value}")
        return 0
    selected = [by_id[options.page]] if options.page else documents
    try:
        findings: list[Finding] = []
        findings.extend(validate_tree_reachability(documents, root))
        findings.extend(profile_and_variable_findings(root, documents))
        findings.extend(web_description_findings(documents))
        experimental_targets = experimental_api_targets(root)
        for document in selected:
            findings.extend(validate_document(document, documents, root, schema, experimental_targets))
    except (MalformedInput, OSError, UnicodeError) as error:
        print(f"check-pages: {error}", file=sys.stderr)
        return 2
    unique = list(dict.fromkeys(findings))
    unique.sort(key=lambda item: (str(item.path), item.line, item.rule, item.message))
    for item in unique:
        print(format_finding(root, item))
    gate_count = sum(not item.warning for item in unique) + (1 if prerequisite_status else 0)
    warning_count = sum(item.warning for item in unique)
    print(f"check-pages: {gate_count} gate findings, {warning_count} warnings, {len(selected)} topics checked")
    if gate_count:
        return 1
    if options.build:
        return_code = run_site_build(root, BUILD_TIMEOUT)
        if return_code != 0:
            return 1 if return_code == 1 else 2
    return 0


BUILD_TIMEOUT = 1_350


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
