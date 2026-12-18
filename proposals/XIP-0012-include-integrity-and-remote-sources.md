# XIP-0012: Include integrity and remote sources

| Field | Value |
|---|---|
| XIP | 0012 |
| Title | Include integrity and remote sources |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

An include line can pin the exact content it expects, `#include 'base.xini' sha256=...`, and a load fails when the
file differs; the host can pin files too and can require that every included file is pinned. Files still never name
a URL: remote configuration stays something the host fetches and hands to the loader, and pins make that safe to
combine with includes. The audience is operators who ship configuration from other teams or repositories.

## Motivation

A XINI file can include another, and the included file decides values, overrides and, under `allow`, scripts. Today
nothing in a file states which content it expects. XINI 0.1.0 has two pieces:

- **Hashes after the fact.** Every loaded file has a SHA-256 digest of its bytes, `XiniFile.contentHash()`, which the
  audit reports.
- **Verification by the host.** A host may wrap a resolver in its own decorator that checks content. XINI ships no
  such decorator, and the check is invisible in the file.

The word reserved for an in-file pin is taken: `sha256` after an include path is `XINI1402` (conformance case
`include/reserved-option` pins the family). This loads today and accepts whatever `shared/limits.xini` contains:

```xini
#xini 1
#include 'shared/limits.xini'

[server]
workers = 8
```

A changed shared file silently changes `server` limits of every service that includes it. For a file under review,
the reviewer cannot see from the include line which version was reviewed.

Remote configuration has no path at all: include requests have no scheme, so a file cannot name the network, and
"a host that wants remote configuration fetches it itself and registers the text with an in-memory or overlay
resolver". That rule is right, and this proposal keeps it; what is missing is a way to know that the fetched text is
the expected one.

## Design

### Overview

- **In-file pins.** `sha256=<64 lower-case hex digits>` after an include path. After the file is read, its digest is
  compared with the pin; a mismatch fails the load.
- **Host pins.** `XiniLoader.Builder.pin(identity, sha256)` pins a file by its identity, for files a host fetched or
  ships. `requirePins(true)` makes every included file that has no pin an error.
- **No network in files.** No URL scheme is added. A host that fetches remote text registers it with an in-memory
  source, as today, and pins it.

The feature is `include.pins`.

### Syntax

```
include-option = ... | "sha256=" hex64 ;
hex64          = 64 * ( digit | "a" | "b" | "c" | "d" | "e" | "f" ) ;
```

The option joins the options of XIP-0011 and follows its rules: after the path, any order, at most once. Upper-case
hex digits, another length or another algorithm name is `XINI8122`.

### Meaning

- **What is hashed.** The bytes of the file as the resolver delivers them, before decoding, byte-order mark included:
  the same digest that `XiniFile.contentHash()` reports. Line-ending changes and re-encoding therefore break a pin,
  on purpose.
- **When.** After a successful read and before the file is parsed. A mismatch is `XINI8120` at the option, naming the
  expected and the actual digest, and the file is not parsed: nothing of it reaches the configuration.
- **Optional includes.** `#include?` with a pin forgives an absent file, as today, and never a present file with
  another digest.
- **Globs.** A pin on a glob line (XIP-0011) is `XINI8121`: one digest cannot describe several files.
- **Diamonds.** A file reached through two lines with two different pins is `XINI8120` at the second; one file has one
  content.
- **Host pins.** A host pin applies to the file with that identity wherever it is included. When a line pins the same
  file, both must agree (`XINI8120`).
- **Required pins.** With `requirePins(true)`, every file of the load except the root that has neither a line pin nor
  a host pin is `XINI8123`. A file of the standard library (`xini:`) is part of XINI and needs no pin.
- **Lenient options** of the loader never forgive a pin.

```xini
#xini 1.1
#feature preview include.pins for 0.4
#include 'shared/limits.xini' sha256=3a7bd3e2360a3d29eea436fcfb7e44c735d117c42d1c1835420b6b9942dd4f1b

[server]
workers = 8
```

### Saving

A pin is part of the include line and is kept. When a save writes an included file, its pin no longer matches:
the store refuses to write a pinned file (`XINI8124`), because the next load would fail. The host writes such a file
by updating the pin first.

### Java API

```java
public interface XiniLoader {
    interface Builder {
        /**
         * Pins the content of one file of every load.
         *
         * @param identity the identity of the file: an absolute file path, or {@code classpath:/...} or {@code mem:/...}
         * @param sha256   64 lower-case hexadecimal digits
         * @return this builder
         * @throws NullPointerException     if an argument is {@code null}
         * @throws IllegalArgumentException if {@code sha256} is not 64 lower-case hexadecimal digits
         */
        @NotNull
        Builder pin(@NotNull String identity, @NotNull String sha256);

        /**
         * Requires a pin for every included file of every load.
         *
         * @param required whether an unpinned included file is an error
         * @return this builder
         */
        @NotNull
        Builder requirePins(boolean required);
    }
}
```

A later call of `pin` for the same identity replaces the earlier one. The facade exposes no Aether Nodes type.

### Command line

- `xini check --require-pins` turns on `requirePins` for the check.
- `xini pin FILE` prints, for each include line of `FILE`, the digest of the file it reaches; `xini pin --write FILE`
  writes or refreshes the `sha256=` options. It changes nothing else in the line.

### Language server

Hover over a pin shows whether it matches the file on disk. `XINI8120` offers the quick fix "update the pin", which
the author confirms like every edit.

### Diagnostics

While `include.pins` is unfinished, its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8120`-`XINI8129`, and the numbers are assigned in
order when the feature is built. At stabilization `XINI8120`-`XINI8123` take the next free numbers of the include
block `XINI1400`-`XINI1449`, and `XINI8124` that of the save block `XINI4000`-`XINI4999`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8120` | error | `{file}` does not match its pin: expected `{expected}`, found `{actual}` | "if the change is intended, update the pin with `xini pin --write`" |
| `XINI8121` | error | a pin cannot stand on a glob include | "include and pin the files by name" |
| `XINI8122` | error | malformed pin: {detail} | "write `sha256=` and 64 lower-case hexadecimal digits" |
| `XINI8123` | error | `{file}` is included without a pin, and the host requires pins | "add `sha256=...` to the include line, or pin it on the loader" |
| `XINI8124` | error | `{file}` is pinned and cannot be saved | "update the pin, then save" |

## Versioning

- **Feature.** `include.pins` enters at preview in the release line that schedules it, with the lowest language
  version 1.1. A file uses `sha256=` with `#feature preview include.pins for <line>` and the host's grant. The Java
  methods and the command-line options are part of the feature and need the same grant.
- **What an older file sees.** 0.1.0 reports `sha256` as `XINI1402`. A release that ships the feature reports
  `XINI0228` in a file without the `#feature` line, recognised on the word after the path.
- **Stabilization.** The form joins the language version of its release, 1.2 or later.

## Compatibility

- `sha256=` is an error in every 0.1.0 file at XINI level; no file that loads today changes meaning.
- **`INI-1` is untouched.** At INI level an include line is a comment.
- **Hosts** that do not call `pin` or `requirePins` load exactly as before. The digest is the existing
  `contentHash()`, so a pin can be taken from today's audit.

## Security

- **Authority.** None is added. No URL, no scheme and no network resolver: files still reach only what the host's
  resolvers and roots allow.
- **Secrets.** A digest reveals nothing useful about a file's content, and `contentHash()` already reports it. A
  secret value in a pinned file stays masked.
- **Limits.** One SHA-256 pass over bytes that the loader reads anyway; the size budgets bound it.
- **Supply chain.** This is the purpose. A pinned include fails closed when a shared file changes, and
  `requirePins(true)` lets an operator demand that every included file is reviewed content. Pins do not protect the
  root file; the host protects the file it chooses to load.
- **Remote sources.** The proposal keeps remote fetching in host code, where timeouts, credentials, proxies and
  caching belong. A host that fetches over HTTPS and pins the result gets the same guarantee as Dhall's protected
  imports without XINI holding network authority.

## Conformance

- `include/pins/match`, `include/pins/mismatch` (`XINI8120`, the file is not parsed), `include/pins/bom-counts`.
- `include/pins/optional-absent`, `include/pins/optional-mismatch`.
- `include/pins/glob` (`XINI8121`), `include/pins/malformed` (`XINI8122`), `include/pins/diamond-disagree`.
- `include/pins/host-pin`, `include/pins/require-missing` (`XINI8123`), `include/pins/stdlib-exempt`.
- `save/pins/refused` (`XINI8124`).
- `include/pins/feature-off`: `XINI0228`; `include/reserved-option` stays for `#xini 1`.

## Alternatives

- **Do nothing.** Hashes stay in the audit and verification in host decorators. Nothing in a file states its
  expectation.
- **An `https:` include scheme or a built-in network resolver.** Rejected here: it contradicts the rule that a file
  cannot ask for the network, it brings timeouts, credentials, proxies and caching into the loader, and a fetch at
  load makes a load depend on another machine. Open question 2 keeps it on the list for a separate security review.
- **Pins of the decoded text.** Rejected: the audit digest is over bytes, and two digests of one file would confuse.
- **Several algorithms** (`sha384=`, `sha512=`). Rejected for now: SHA-256 is what the audit uses; another algorithm
  can be added as another option word.
- **Signatures instead of digests.** Rejected for now: key distribution is a host concern; a host can verify a
  signature in its resolver decorator today.

## Prior art

- **Dhall** protects an import with `sha256:` and refuses content with another hash ([standard][dhall]). XINI takes
  the in-line pin; it avoids remote imports in the file.
- **Subresource Integrity** lets HTML pin a fetched script with `integrity="sha384-..."` ([spec][sri]). XINI takes
  "fail closed on mismatch".
- **Go modules** record expected hashes in `go.sum` and refuse a module that differs ([reference][gosum]). XINI's host
  pins play the part of a lock file held by the host.
- **Gradle** can require verification metadata for every dependency ([docs][gradle]). XINI's `requirePins` takes the
  "everything pinned or fail" switch.

[dhall]: https://github.com/dhall-lang/dhall-lang/blob/master/standard/imports.md
[sri]: https://www.w3.org/TR/SRI/
[gosum]: https://go.dev/ref/mod#go-sum-files
[gradle]: https://docs.gradle.org/current/userguide/dependency_verification.html

## Open questions

1. **Refuse saves of pinned files, or update the pin?** Default: refuse (`XINI8124`). Updating the includer's pin
   would write a second file the host did not ask to write.
2. **A network resolver at all.** Default: no, and only after a separate security review and the owner's approval;
   it would be a host-side resolver that requires pins, never a scheme in files.
3. **Pins for the root file.** Default: none; the host chose the root. `XiniSource` could gain a pinned form later.
4. **`xini pin --write` scope.** Default: the given file only, never the files it includes.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves to
   the next free number of the block.
