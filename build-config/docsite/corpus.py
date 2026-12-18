#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Read the cases of a line-oriented conformance corpus.

Usage:
  corpus.py --self-test

The documentation scripts import this module through their own directory; it is the one parser of the corpus
grammar on the documentation side. The grammar is the one the corpus runner reads: an opening header of three or
more ``=`` with an optional ``|suffix``, the name line, ``:`` attribute lines and the same header again; the input
runs to a separator of three or more ``-`` with the same suffix or to the next opening header, and the expectation
runs to the next opening header, which must carry a suffix when the case had one.

Lines end at a line feed and nowhere else, so a case about a carriage return, a next-line character or a line
separator keeps that character inside its line. A corpus with a carriage return is rejected, as the runner does.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import sys
import tempfile

OPENING_RE = re.compile(r"={3,}(?:\|(.*))?")


@dataclass(frozen=True)
class CorpusCase:
    """One case of a corpus: its name, attribute lines, input lines and expectation lines.

    ``input_start`` and ``expected_start`` are one-based line numbers of the first input line and of the first
    expectation line; ``expected_start`` is 0 when the case has no expectation separator. ``expected`` keeps the
    lines as written, trailing blank lines included; the runner ignores those, so a reader drops them.
    """

    name: str
    attributes: list[str]
    input: list[str]
    input_start: int
    expected: list[str]
    expected_start: int = 0


def is_expected_separator(line: str, suffix: str | None) -> bool:
    """Return whether a line is the expectation separator of a case opened with the given suffix."""
    hyphens, bar, rest = line.partition("|")
    if len(hyphens) < 3 or set(hyphens) != {"-"}:
        return False
    return not bar if suffix is None else bool(bar) and rest == suffix


def split_lines(text: str) -> list[str]:
    """Split text at line feeds only; a final line feed ends the last line and opens no empty one."""
    lines = text.split("\n")
    if lines and lines[-1] == "":
        lines.pop()
    return lines


def parse_corpus(text: str) -> list[CorpusCase]:
    """Return the cases of one corpus text, in file order.

    Raises ``ValueError`` when the text contains a carriage return.
    """
    if "\r" in text:
        raise ValueError(f"line {text[:text.index(chr(13))].count(chr(10)) + 1}: corpus files must use LF line endings")
    lines = split_lines(text)
    cases: list[CorpusCase] = []
    index = 0
    while index < len(lines):
        opening = OPENING_RE.fullmatch(lines[index])
        if opening is None:
            index += 1
            continue
        suffix = opening.group(1)
        header = lines[index]
        index += 1
        if index >= len(lines):
            break
        name = lines[index]
        index += 1
        attributes: list[str] = []
        while index < len(lines) and lines[index].startswith(":"):
            attributes.append(lines[index])
            index += 1
        if index >= len(lines) or lines[index] != header:
            continue
        index += 1
        input_start = index + 1
        while index < len(lines):
            if is_expected_separator(lines[index], suffix) or OPENING_RE.fullmatch(lines[index]):
                break
            index += 1
        case_input = lines[input_start - 1:index]
        expected: list[str] = []
        expected_start = 0
        if index < len(lines) and is_expected_separator(lines[index], suffix):
            index += 1
            expected_start = index + 1
            while index < len(lines):
                following = OPENING_RE.fullmatch(lines[index])
                if following is not None and (suffix is None or following.group(1) is not None):
                    break
                index += 1
            expected = lines[expected_start - 1:index]
        cases.append(CorpusCase(name, attributes, case_input, input_start, expected, expected_start))
    return cases


def corpus_cases(path: Path) -> list[CorpusCase]:
    """Return the cases of one corpus file, in file order.

    Raises ``ValueError`` when the file cannot be read as UTF-8 or contains a carriage return.
    """
    try:
        text = path.read_bytes().decode("utf-8", errors="strict")
    except (OSError, UnicodeError) as error:
        raise ValueError(f"{path}: cannot read as UTF-8: {error}") from error
    try:
        return parse_corpus(text)
    except ValueError as error:
        raise ValueError(f"{path}: {error}") from error


def self_test() -> int:
    """Exercise headers, suffixes, attributes, separators, line positions and line endings."""
    text = (
        "===\nplain\n:ok\n===\nx = 1\n\n   \n---\nx = int 1\n\n"
        "===\nno-expectation\n===\nx = 3\n"
        "===|raw\nraw\n===|raw\nx = 2\u0085y\n---\n---|raw\nwhole\n===\nstill expected\n"
        "===|raw\nnext\n===|raw\n\n"
        "===\nunclosed\n:error\nnot a header\n"
        "===\ntail\n===\nlast"
    )
    cases = parse_corpus(text)
    names = [case.name for case in cases]
    if names != ["plain", "no-expectation", "raw", "next", "tail"]:
        raise AssertionError(f"case names are wrong: {names}")
    plain, missing, raw, following, tail = cases
    if plain.attributes != [":ok"] or plain.input != ["x = 1", "", "   "] or plain.input_start != 5:
        raise AssertionError("input lines or their position were not kept verbatim")
    if plain.expected != ["x = int 1", ""] or plain.expected_start != 9:
        raise AssertionError("expectation lines or their position are wrong")
    if missing.expected != [] or missing.expected_start != 0 or missing.input != ["x = 3"]:
        raise AssertionError("a case without separator has an expectation")
    if raw.input != ["x = 2\u0085y", "---"] or raw.input_start != 18:
        raise AssertionError("a suffixed case ended at an unsuffixed separator or split at a next-line character")
    if raw.expected != ["whole", "===", "still expected"]:
        raise AssertionError("a suffixed expectation ended at an unsuffixed header")
    if following.input != [""] or following.expected != []:
        raise AssertionError("a blank input line was lost")
    if tail.input != ["last"] or tail.input_start != 35:
        raise AssertionError("the last case without a final line feed was read wrongly")
    try:
        parse_corpus("===\na\n===\nx\r\n")
    except ValueError as error:
        if "line 4" not in str(error):
            raise AssertionError(f"carriage return reported at the wrong line: {error}") from error
    else:
        raise AssertionError("a carriage return was accepted")
    with tempfile.TemporaryDirectory(prefix="docsite-corpus-selftest-") as temporary:
        broken = Path(temporary) / "broken.values.corpus"
        broken.write_bytes(b"===\na\n===\n\xff\n")
        try:
            corpus_cases(broken)
        except ValueError:
            pass
        else:
            raise AssertionError("a corpus that is not UTF-8 was accepted")
    print("corpus: self-test passed")
    return 0


def main(arguments: list[str]) -> int:
    """Run the self-test."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true", required=True)
    parser.parse_args(arguments)
    return self_test()


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
