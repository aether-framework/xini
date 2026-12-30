#!/usr/bin/env python3
# Copyright (c) 2026 Splatgames.de Software and Contributors
# Licensed under the Apache License, Version 2.0. See LICENSE.
"""Write the API baseline listings anew from the released jars.

Run it after a release, once the root POM names that release in `aether.api.baseline.version`. It takes the released
jar of every listed module from the local Maven repository, or downloads it from Maven Central and verifies its
checksum, and renders the listings in `xini-architecture-tests/src/test/resources/api/baseline` with the renderer that
renders the listings of the build.

Usage:
  render-api-baseline.py [--jars DIR]

`--jars DIR` names a directory that holds all jars already, as `<module>-<version>.jar`; nothing is downloaded then.
The command exits with the status of Maven, or with 1 when a jar cannot be had.
"""
from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
CENTRAL = "https://repo1.maven.org/maven2/de/splatgames/aether/xini"
LOCAL = Path.home() / ".m2" / "repository" / "de" / "splatgames" / "aether" / "xini"
TESTS = "xini-architecture-tests"
NAMESPACE = {"m": "http://maven.apache.org/POM/4.0.0"}
DOWNLOAD_TIMEOUT_SECONDS = 60
MAVEN_TIMEOUT_SECONDS = 1_800


def property_of(pom: Path, name: str) -> str | None:
    """Return a property of a POM, or None."""
    element = ET.parse(pom).getroot().find(f"m:properties/m:{name}", NAMESPACE)
    return None if element is None else (element.text or "").strip()


def released_modules() -> list[str]:
    """Return the modules with an API listing, without those that have no release yet."""
    listings = sorted((ROOT / TESTS / "src/test/resources/api/surface").glob("*.txt"))
    return [listing.stem for listing in listings
            if property_of(ROOT / listing.stem / "pom.xml", "aether.api.firstRelease") is None]


def download(url: str) -> bytes:
    """Return the bytes behind a URL."""
    with urllib.request.urlopen(url, timeout=DOWNLOAD_TIMEOUT_SECONDS) as response:
        return response.read()


def fetch(module: str, version: str, target: Path) -> None:
    """Put the released jar of one module at the target."""
    name = f"{module}-{version}.jar"
    local = LOCAL / module / version / name
    if local.is_file():
        shutil.copyfile(local, target)
        return
    url = f"{CENTRAL}/{module}/{version}/{name}"
    content = download(url)
    expected = download(url + ".sha1").decode("ascii").split()[0]
    if hashlib.sha1(content).hexdigest() != expected:
        raise OSError(f"checksum of {url} does not match")
    target.write_bytes(content)


def render(jars: Path) -> int:
    """Run the renderer on a directory of released jars and return the status of Maven."""
    command = [shutil.which("mvn") or "mvn", "-B", "-pl", TESTS, "-am", "test",
               f"-Daether.api.baseline.jars={jars}", "-Dtest=PromotionRuleTest#writesBaselineListings",
               "-Dsurefire.failIfNoSpecifiedTests=false"]
    return subprocess.run(command, cwd=ROOT, timeout=MAVEN_TIMEOUT_SECONDS, check=False).returncode


def main() -> int:
    """Fetch the jars and render the listings."""
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--jars", type=Path, help="directory that holds the released jars already")
    arguments = parser.parse_args()
    version = property_of(ROOT / "pom.xml", "aether.api.baseline.version")
    if arguments.jars is not None:
        return render(arguments.jars.resolve())
    with tempfile.TemporaryDirectory(prefix="xini-api-baseline-") as directory:
        try:
            for module in released_modules():
                fetch(module, version, Path(directory) / f"{module}-{version}.jar")
        except OSError as error:
            print(f"render-api-baseline: {error}", file=sys.stderr)
            return 1
        return render(Path(directory))


if __name__ == "__main__":
    sys.exit(main())
