# 🔒 Security Policy

XINI is a configuration file format and language. A program that loads a XINI file reads text it did not write,
follows the includes that text names and, when both the file and the program agree, runs scripts contained in it. This
policy says what XINI is designed to guarantee in that position, what it does not, and how to report a problem.

The model below describes version `0.2.0`. The script host API and the isolation module are experimental in that
version: their API can change, the rules below still apply to them.

---

## 📅 Supported versions

| Version | Support status | End of support |
| --- | --- | --- |
| 0.2.x | ✅ Active support | - |
| 0.1.x | ❌ Ended | With the release of 0.2.0 |

Security fixes are released for the latest minor line. If you are on an older one, **upgrade before reporting**: the fix
is published for the current line only.

---

## 🚨 Reporting a vulnerability

Report privately. Do **not** open a public issue.

- **GitHub Security Advisories:** https://github.com/aether-framework/xini/security/advisories/new
- **Email:** `security@splatgames.de`

A useful report names:

- the XINI version or commit and the module involved;
- what you found and what an attacker could do with it;
- the smallest configuration file and code that show it;
- whether the vulnerability is already known to others.

Reports in English or German are welcome.

### ⏱️ Response times

| Severity | Acknowledgment | Fix timeline |
| --- | --- | --- |
| Critical (CVSS 9.0-10.0) | 24 hours | 72 hours |
| High (CVSS 7.0-8.9) | 48 hours | 14 days |
| Medium (CVSS 4.0-6.9) | 48 hours | 30 days |
| Low (CVSS 0.1-3.9) | 72 hours | Next release |

### 🤝 Disclosure process

1. You report privately.
2. We acknowledge within the window above.
3. We confirm the issue and agree a fix timeline with you.
4. The fix is released, and an advisory is published.
5. Public disclosure follows the release, crediting you if you want to be credited.

We follow coordinated disclosure and will not publish before a fix is available, unless the issue is already public.

---

## 🛡️ Security model

### ✅ What XINI is designed to guarantee

- **Malformed input does not crash the loader.** Problems in a file are reported as diagnostics. Nesting depth, include
  depth, expansion size and evaluation steps are bounded by explicit, documented limits.
- **A plain INI file does nothing.** A file of the reference profile runs nothing and includes nothing.
- **Scripts do not run by default.** A script runs only when the file requests it and the host application grants it;
  silence on either side means it does not run.
- **Scripts have no ambient authority.** A script reaches files, the network, processes or the host program only
  through capabilities the host grants explicitly.
- **Includes stay in bounds.** In the Java API they are read from the directory of the loaded file; `root()` of the
  loader builder replaces that directory, `allowRoot()` adds one, and further sources are used only when the host adds
  them. The command-line tool reads includes below the directory given with `--root`, by default the working directory.
  For a file outside that directory it uses the directory operand the file was found in, or the working directory for a
  file named directly.
- **An include is answered where the including file lives.** A relative include of a file on disk is read from the
  disk, that of a file in a memory set from that set, that of a class-path file through its own class loader. No other
  source of the loader stands in for a file that is missing (`XINI1403`), so a file of the same name elsewhere cannot
  take its place. Text without a place of its own, loaded as text, bytes or a stream, has its includes resolved only
  when exactly one source of the loader can answer them (`XINI1423`).
- **Standard library modules come from the XINI jar.** A file with `#xini 1.1` can include `xini:units` and
  `xini:checks`. Their text is read from the jar of XINI and from nowhere else: not from the disk, the application's
  class path or a host resolver. Each module is compared with the SHA-256 hash it was built with, and a module that
  differs is refused (`XINI1421`). The functions of `xini:checks` are scripts and run under the same rule as the
  scripts of the file: only when the file requests it and the host grants it.
- **Secret values are masked** in diagnostics of the library and the command-line tool and their source lines,
  exception messages, string representations, change events, audit records, the output of the command-line tool, and
  exports unless the program asks for the values. The places where a secret is readable are listed next.

### 🙈 Where a secret value is readable

- The typed getters and binding, including the codecs and schema rules of the program that take part in them.
- The typed call of a `secret` function, `XiniFunction.call(Class, Object...)`.
- The text of the file: the file on disk, also when XINI saves, formats or migrates it, a temporary file that an
  interrupted save leaves beside it, and the document from `document()`.
- An export for which the program chose `XiniExport.Secrets.REVEAL`.
- The arguments a script passes to a host function the program granted.
- The script executor the program chose. The isolation module sends the files of the load, changed values and call
  arguments to its worker process through a pipe, and the results back.
- The experimental types of the layer modules whose JavaDoc says that they hold a revealed value, such as
  `ScriptOutcome`, `KeyWrite` and `PendingChange`.
- The answers and diagnostics of the language server, such as hover text, messages and formatting edits, because the
  editor shows the open file anyway. The log of the server holds no secret value.
- A verbose trace of the language server, which contains the text of open files.

What a program does with a value it has read is its own responsibility. A record bound to a secret key, for example,
shows the value in its generated `toString`.

### ⚠️ What XINI does not guarantee

- **In-process execution is not a sandbox.** Resource limits inside the JVM are cooperative: they bound steps, call
  depth, time and language-level allocation, but they cannot hard-bound heap memory or stop a host callback that never
  returns. Scripts from untrusted sources belong in a separate process; the optional isolation module is meant for that
  purpose. Operating-system confinement of such a process (file system, network) is the embedder's responsibility.
- **Capabilities a host grants are the host's decision.** XINI executes what a granted host function does.

---

## 📦 Supply chain

- The runtime modules have no third-party dependency other than Aether Nodes and the JetBrains annotations, which have
  CLASS retention.
- Banned libraries are rejected by the build (see [CONTRIBUTING.md](CONTRIBUTING.md)).
- The artefacts on Maven Central are GPG-signed. The VS Code extension and the IntelliJ plugin on the releases page are
  not. The IntelliJ plugin is also on the JetBrains Marketplace; the XINI release key does not sign it there
  either.

### 🔑 Signing key

The public key is in [`KEYS`](KEYS) at the root of this repository. It is the release key of the Aether family.

| | |
| --- | --- |
| Owner | `Splatgames.de Software CI Release Signing <release@splatgames.de>` |
| Fingerprint | `C6BE 25BF 2A46 39A6 7A49  1EBD 37B5 9B93 DC75 6EE8` |
| Type | RSA 4096, created 2026-01-11, no expiry |

```bash
gpg --keyserver keyserver.ubuntu.com --recv-keys 37B59B93DC756EE8
gpg --verify xini-0.2.0.jar.asc xini-0.2.0.jar
```

Check the fingerprint against a source that is not this repository, such as the keyserver: whoever could replace a file
here could replace `KEYS` as well. A jar on Maven Central that claims to be an official release and does not verify
**must not be trusted**.

---

## 🎯 In scope

- Input that makes a load fail in any way but the documented one: hang, exhaust the stack, ignore a documented limit, or
  throw anything other than `XiniLoadException`, which carries the diagnostics of the file.
- A script that runs without the file requesting it and the host granting it.
- A way for a script to reach the host without a granted capability.
- An include policy that allows access it documents as denied.
- A secret value that appears unmasked anywhere but in the places listed under
  [Where a secret value is readable](#-where-a-secret-value-is-readable).
- A worker process that escapes the limits the isolation module documents.

## 🚧 Out of scope

- Behaviour of a host function that the embedding program wrote.
- Hard memory bounds or preemption of host callbacks for in-process evaluation; the model above states they are not
  provided.
- Vulnerabilities in the Aether Nodes framework itself; report those to the same address, naming the framework.

---

Thank you for helping keep **XINI** and the people who rely on it safe. 💜
