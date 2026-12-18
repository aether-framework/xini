#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Compare the `configparser` expectations of the conformance corpus with Python's own `configparser`, or rewrite them.

Usage:
  gen-configparser-goldens.py           write the mappings Python reads, then report what no rewrite can settle
  gen-configparser-goldens.py --check   write nothing, report every difference

It is no part of the build. It needs CPython 3.13 or newer and the standard library, and runs from any directory.

What it covers, below `xini-conformance/src/test/resources/conformance`:
  profile-configparser/ok/**/*.ini      the mapping `<stem>.model`
  profile-configparser/err/**/*.ini     Python has to reject the file
  profile-matrix/**/*.ini               the mapping `<stem>.model-configparser`, or a rejection when
                                        `<stem>.diagnostics-configparser` lists an error

Only two facts are compared: whether a file is accepted, and the mapping read from it. Messages, exception classes and
line numbers change between Python versions and are never looked at. The `.diagnostics` files are written by hand.

Where XINI differs from Python on purpose, the file is listed in DIFFERENCES with the reason, with Python's own
mapping and with the one XINI reads. The committed mapping has to be that one; a listed file is never written. An
entry that no longer holds is a finding like an unlisted difference.

Exit code: 0 when nothing differs, 1 with one line per difference, 2 for a wrong command line or an older Python.
"""

import argparse
import configparser
import platform
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2] / "xini-conformance/src/test/resources/conformance"
PROFILE = "profile-configparser"
MATRIX = "profile-matrix"
OLDEST = (3, 13)

# The three ways a file can differ from Python.
MAPPING = "mapping"
ACCEPTS = "cpython-accepts"
REJECTS = "cpython-rejects"

# Path below ROOT -> kind, reason, the mapping Python reads and the mapping XINI reads. A mapping is None when that side
# rejects the file.
DIFFERENCES = {
    "profile-configparser/ok/default-section/default.ini": (
        MAPPING, "DEFAULT is an ordinary section in XINI; Python spreads its keys to every section",
        "DEFAULT\ta\t0\t=1\ns\ta\t0\t=1\ns\tb\t0\t=2\n",
        "DEFAULT\ta\t0\t=1\ns\tb\t0\t=2\n"),
    "profile-configparser/ok/end-of-file-character/after-value.ini": (
        MAPPING, "a final U+001A is not content in XINI; Python keeps it in the last value",
        "s\ta\t0\t=1\\u{001A}\n", "s\ta\t0\t=1\n"),
    "profile-configparser/ok/names/header-blanks.ini": (
        MAPPING, "XINI trims a section name; Python keeps the blanks inside the brackets",
        "\\u{0020}a\\u{0020}\tk\t0\t=1\n", "a\tk\t0\t=1\n"),
    "profile-configparser/ok/section-header/empty-name.ini": (
        REJECTS, "`[]` selects the root section in XINI; it is no section header for Python", None,
        "\ta\t0\t=1\ns\tb\t0\t=2\n"),
    "profile-configparser/err/duplicate-key/composed.ini": (
        ACCEPTS, "XINI compares names after NFC; Python normalises nothing and reads two keys",
        "s\t\\u{00E9}\t0\t=1\ns\t\\u{00E9}\t1\t=2\n", None),
    "profile-configparser/err/duplicate-section/default-twice.ini": (
        ACCEPTS, "a repeated DEFAULT section is a duplicate in XINI; Python merges it",
        "DEFAULT\ta\t0\t=1\nDEFAULT\tb\t0\t=2\n", None),
    "profile-configparser/err/duplicate-section/header-blanks.ini": (
        ACCEPTS, "XINI trims a section name; for Python the blanks make a second section",
        "a\tx\t0\t=1\n\\u{0020}a\\u{0020}\ty\t0\t=2\n", None),
    "profile-configparser/err/section-header/text-after.ini": (
        ACCEPTS, "text behind a section header is an error in XINI; Python drops it silently",
        "s\ta\t0\t=1\n", None),
    "profile-configparser/err/section-header/unclosed-with-equals.ini": (
        ACCEPTS, "a header without `]` is an error in XINI; Python reads a key that starts with `[`",
        "s\t[a\t0\t=1\n", None),
    "profile-matrix/default-section/default.ini": (
        MAPPING, "DEFAULT is an ordinary section in XINI; Python spreads its keys to every section",
        "DEFAULT\ta\t0\t=1\ns\ta\t0\t=1\ns\tb\t0\t=2\n",
        "DEFAULT\ta\t0\t=1\ns\tb\t0\t=2\n"),
    "profile-matrix/end-of-file-character/after-value.ini": (
        MAPPING, "a final U+001A is not content in XINI; Python keeps it in the last value",
        "s\ta\t0\t=1\\u{001A}\n", "s\ta\t0\t=1\n"),
}


def escape(text):
    """Return one field as printable ASCII, with blanks at its edges escaped."""
    result = []
    last = len(text) - 1
    for index, char in enumerate(text):
        code = ord(char)
        if char == "\\":
            result.append("\\\\")
        elif 0x21 <= code <= 0x7E or (code == 0x20 and 0 < index < last):
            result.append(char)
        else:
            result.append(f"\\u{{{code:04X}}}")
    return "".join(result)


def read(path):
    """Return the mapping Python reads from a file, or None when it rejects the file."""
    parser = configparser.ConfigParser(interpolation=None)
    try:
        # A file opened as text splits at a lone CR, which `read_string` does not.
        with open(path, encoding="utf-8-sig") as file:
            parser.read_file(file)
    except configparser.Error:
        return None
    rows = [(parser.default_section, key, value) for key, value in parser.defaults().items()]
    for section in parser.sections():
        rows += [(section, key, value) for key, value in parser.items(section)]
    seen = {}
    lines = []
    for section, key, value in rows:
        name = (unicodedata.normalize("NFC", section), unicodedata.normalize("NFC", key))
        occurrence = seen.get(name, 0)
        seen[name] = occurrence + 1
        lines.append(f"{escape(name[0])}\t{escape(name[1])}\t{occurrence}\t={escape(value)}\n")
    return "".join(lines)


def expectation(path):
    """Return the mapping file of an input, or None when XINI rejects the input."""
    parts = path.relative_to(ROOT).parts
    if parts[0] == PROFILE:
        return path.with_suffix(".model") if parts[1] == "ok" else None
    diagnostics = path.with_suffix(".diagnostics-configparser").read_text(encoding="utf-8")
    if any(line.startswith("error ") for line in diagnostics.splitlines()):
        return None
    return path.with_suffix(".model-configparser")


def compare(path, name, check):
    """Return the findings of one input; write its mapping when that settles the difference and `check` is off."""
    own = read(path)
    golden = expectation(path)
    committed = golden.read_bytes() if golden is not None and golden.is_file() else None
    if golden is None:
        kind = None if own is None else ACCEPTS
    elif own is None:
        kind = REJECTS
    else:
        kind = None if committed == own.encode("ascii") else MAPPING
    entry = DIFFERENCES.get(name)
    if entry is not None:
        if golden is not None and committed is None:
            return [f"{name}: {golden.name} is missing, and a listed file is not written"]
        if kind is None:
            return [f"{name}: listed as {entry[0]}, but there is no difference"]
        if kind != entry[0]:
            return [f"{name}: listed as {entry[0]}, but the difference is {kind}"]
        if own != entry[2]:
            return [f"{name}: Python reads {own!r}, the list says {entry[2]!r}"]
        listed = None if entry[3] is None else entry[3].encode("ascii")
        if committed != listed:
            return [f"{name}: {golden.name} holds {committed!r}, the list says {listed!r}"]
        return []
    if kind is None:
        return []
    if kind == ACCEPTS:
        return [f"{name}: XINI rejects the file, Python accepts it"]
    if kind == REJECTS:
        return [f"{name}: XINI accepts the file, Python rejects it"]
    if check:
        return [f"{name}: {golden.name} is missing" if committed is None
                else f"{name}: {golden.name} differs from what Python reads"]
    golden.write_bytes(own.encode("ascii"))
    print(f"wrote {golden.relative_to(ROOT).as_posix()}")
    return []


def main():
    """Run the comparison and return the exit code."""
    options = argparse.ArgumentParser(description="Compare or rewrite the configparser expectations.")
    options.add_argument("--check", action="store_true", help="write nothing, report every difference")
    check = options.parse_args().check
    print(f"{platform.python_implementation()} {platform.python_version()}")
    if sys.version_info < OLDEST:
        print("Python 3.13 or newer is needed", file=sys.stderr)
        return 2
    inputs = {path.relative_to(ROOT).as_posix(): path
              for group in (PROFILE, MATRIX) for path in sorted((ROOT / group).rglob("*.ini"))}
    findings = [f"{name}: listed, but there is no such input" for name in DIFFERENCES if name not in inputs]
    if not inputs:
        findings.append(f"no inputs below {ROOT}")
    for name, path in inputs.items():
        try:
            findings += compare(path, name, check)
        except (OSError, UnicodeError) as failure:
            findings.append(f"{name}: cannot be read: {failure}")
    for finding in sorted(findings):
        print(finding)
    print(f"{len(inputs)} inputs, {len(DIFFERENCES)} listed differences, {len(findings)} findings")
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
