# XIP-0039: Editor plugin publication

| Field | Value |
|---|---|
| XIP | 0039 |
| Title | Editor plugin publication |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The XINI extension for VS Code and the XINI plugin for IntelliJ IDEA are published to the Visual Studio Marketplace,
Open VSX and the JetBrains Marketplace, with fixed identities, signed packages, one version per XINI release and a
documented update channel. Publication is the owner's act, done outside the build; the repository prepares packages
that are ready to publish and checks their metadata. No version is planned, because publication does not depend on a
XINI release.

## Motivation

0.1.0 builds both plugins and documents local installation only. The VS Code package script runs
`vsce package --allow-missing-repository --skip-license --out out/xini-0.1.0.vsix`, and the README says the package
command never publishes or signs the extension; users install the file with "Extensions: Install from VSIX...". The
IntelliJ README states that "publication, signing and Marketplace integration are not configured"; users install the
ZIP from disk. Neither editor offers updates: a user who installed 0.1.0 keeps it until they look for a new file.

`package.json` already names the publisher `splatgames` and is `private`; `plugin.xml` already has the id
`de.splatgames.aether.xini.intellij`, the vendor "Splatgames.de Software" and `since-build="262"` with no upper bound.
The identities exist, so publication is a question of process, not of code.

## Design

### Overview

Each XINI release produces two packages that are ready to publish: `xini-<version>.vsix` and
`xini-intellij-<version>.zip`. The owner publishes them, from outside the development container, with credentials
that never enter the repository. The build prepares, checks and documents; it never uploads.

### Identities

| Editor | Store | Identity |
|---|---|---|
| VS Code | Visual Studio Marketplace, Open VSX | `splatgames.xini` (publisher `splatgames`, name `xini`) |
| IntelliJ IDEA | JetBrains Marketplace | `de.splatgames.aether.xini.intellij` |

The identities never change; a rename would orphan every installed copy.

### Versions and compatibility

- A plugin's version equals the XINI version whose language server it bundles. A fix of the plugin alone between
  releases gets the next patch version of XINI's line, such as `0.2.1`, with the same server.
- The VS Code extension keeps `engines.vscode` at the lowest version it is tested with (`^1.91.0` today). The IntelliJ
  plugin keeps `since-build` at the lowest build it is tested with (262 today) and no `until-build`, and the Plugin
  Verifier runs against the newest released build before each publication.
- Both bundle the server jar and need a Java 25 runtime on the user's machine, as today. Neither bundles a JDK.

### Package metadata

Before publication the packages need what local packages skip: the licence file, the repository URL, the icon, a
description written for the store, and a change log. The package script drops `--allow-missing-repository` and
`--skip-license` once the repository is public. The store pages link the user documentation at
`docs.splatgames.de/user/aether/xini`.

### Signing

- The IntelliJ plugin is signed with the `signPlugin` task of the IntelliJ Platform Gradle Plugin. The certificate
  chain and the private key are supplied by the owner's environment when the task runs; they are never files of the
  repository and never part of the build configuration.
- The VS Code extension is published with `vsce publish` and `ovsx publish` using the owner's tokens, given on the
  owner's command line or environment at publication time.

### Update channels

One stable channel per store. Preview builds, if wanted, use the JetBrains channel mechanism and the VS Code
pre-release flag; none is planned.

### Release checks

A release check in `editors/` asserts, without network access, that the versions in `package.json`,
`build.gradle.kts` and `plugin.xml` equal the XINI version, that the licence and repository fields are present, that
the bundled server jar is the one of the same build, and that no credential-shaped file lies in either editor
directory.

### Syntax

None.

### Meaning

None.

### Java API

None.

### Command line

None.

### Language server

None. The server is the bundled jar, unchanged.

### Diagnostics

None. The release check fails a build with a message; it adds no `XINI` code.

## Versioning

No `#xini` level is involved. Plugin versions follow XINI versions as described above.

## Compatibility

Nothing changes for files or APIs. Users who installed a local package can install the store version over it: the
identities are the same.

## Security

- **Authority.** Publication is the owner's act. No build task uploads; the container has no store credentials and
  never asks for them.
- **Secrets.** Store tokens and signing keys live only in the owner's environment at publication time. They are never
  written to a file of the repository, a log or a message; the release check fails when a credential-shaped file is
  present.
- **Limits.** None.
- **Supply chain.** Packages are signed (IntelliJ) and published by a verified publisher (VS Code). Their checksums are
  listed in the release notes. Dependencies stay pinned as today, and npm install scripts stay disabled.

## Conformance

None in `xini-conformance`; publication changes no language behaviour. The release check above and the existing
plugin tests are the specification.

## Alternatives

- **Visual Studio Marketplace only.** Rejected: VSCodium and other editors built on VS Code read Open VSX.
- **Automatic publication from continuous integration.** Rejected for now: nothing leaves the machine without the
  owner, and continuous integration is disabled.
- **Bundle a JDK.** Rejected: hundreds of megabytes per platform, and Java 25 is a requirement of XINI anyway.
- **Do nothing.** Users keep installing files by hand and never learn of a new version.

## Prior art

- **VS Code** ([publishing extensions][vscode-publish]): publisher identity, `vsce publish`, pre-release versions.
- **Open VSX** ([registry][open-vsx]): the vendor-neutral registry for VS Code-compatible editors, `ovsx publish`.
- **IntelliJ Platform** ([plugin signing][idea-sign], [publishing][idea-publish]): signing chain and Marketplace
  channels. XINI takes signing and one stable channel.

[vscode-publish]: https://code.visualstudio.com/api/working-with-extensions/publishing-extension
[open-vsx]: https://open-vsx.org/
[idea-sign]: https://plugins.jetbrains.com/docs/intellij/plugin-signing.html
[idea-publish]: https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html

## Open questions

1. **Open VSX.** Default: yes, alongside the Visual Studio Marketplace.
2. **Patch versions for plugin-only fixes.** Default: the next patch version of the XINI line, with the same server.
3. **Preview channel.** Default: none.
4. **When.** Default: with the first XINI release after the repository is public, at the owner's choice.
