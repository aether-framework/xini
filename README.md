<div align="center">

<img src="docs/images/logo.svg" width="96" alt="XINI">

<h1>XINI</h1>

<p><strong>INI files, with types, units, includes and checks.<br>
A configuration language for Java 25 that still loads the INI files you already have.</strong></p>

<p>
  <a href="https://central.sonatype.com/artifact/de.splatgames.aether.xini/xini"><img src="https://img.shields.io/maven-central/v/de.splatgames.aether.xini/xini?label=Maven%20Central&color=457E82" alt="Maven Central"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue.svg" alt="License: Apache 2.0"></a>
  <a href="https://openjdk.org/projects/jdk/25/"><img src="https://img.shields.io/badge/Java-25%2B-orange" alt="Java 25+"></a>
  <a href="https://github.com/aether-framework/xini/actions/workflows/build.yml"><img src="https://github.com/aether-framework/xini/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://docs.splatgames.de/user/aether/xini"><img src="https://img.shields.io/badge/docs-docs.splatgames.de-457E82" alt="Documentation"></a>
</p>

<p>
  <a href="#-quick-start">Quick start</a> ·
  <a href="https://docs.splatgames.de/user/aether/xini">Documentation</a> ·
  <a href="https://docs.splatgames.de/java/aether/xini">JavaDoc</a> ·
  <a href="https://github.com/aether-framework/xini/releases">Releases</a> ·
  <a href="proposals/README.md">What comes next</a>
</p>

</div>

## Overview

INI files are easy to read and easy to edit, and they know nothing but text. Every program parses its own numbers,
durations and lists, and a typo in a port shows up when the server is already starting.

**XINI** ("Extended INI") keeps the file people like and adds what is missing: types, units, nested sections, includes,
conditions, checks and computed values. A written value that does not fit its type is reported with file, line and
column when the file is loaded, not when your program first uses it.

You decide per file. An `.ini` file without the line `#xini 1` stays plain INI: every value is text, nothing runs and
nothing is included.

## 📋 Table of Contents

- [See It](#-see-it)
- [Why XINI](#-why-xini)
- [Quick Start](#-quick-start)
- [What It Can Do](#-what-it-can-do)
- [Scripts and Safety](#-scripts-and-safety)
- [Command Line and Maven](#-command-line-and-maven)
- [Editors](#-editors)
- [Modules](#-modules)
- [When to Use Something Else](#-when-to-use-something-else)
- [Project Status](#-project-status)
- [Building from Source](#-building-from-source)
- [Contributing](#-contributing)
- [Security](#-security)
- [License](#-license)

## 👀 See It

`config/server.xini`, the settings of a small game server:

```ini
#xini 1
#scripts allow

unit Ticks { t = 1, sec = 20t, minute = 60sec }

[server]
host: string = "0.0.0.0"
port: int = 8080
idle: duration = 5min

[server.admin]
port: int = ${ root.server.port + 1 } # computed from the other port
secret token = "not-in-any-log" # never shown in messages and exports

[gameplay]
respawn: Ticks = 3sec # 60 ticks
maps: List<string> = ["harbor", "lighthouse"]

[pool]
min: int = 2
max: int = 16
check bounds = self.min <= self.max
```

Somebody puts a port in quotes, and the load stops right there:

```text
error[XINI1102]: `8080` is a string, but `client.port` needs `int`
  ╭▸ config/client.xini:5:13
  │
5 │ port: int = "8080"
  │             ━━━━━━
  ╰╴
```

Every diagnostic has a number, and every number has an
[explanation](https://docs.splatgames.de/user/aether/xini/diagnostic-codes.html). In a file that mentions a
secret and does not load, the report names the place and leaves the text of the line out.

## ✨ Why XINI

- **🗂️ Your INI files keep working.** A plain INI file loads unchanged, gives the same text values, runs nothing and
  is written back byte for byte when no value changed.
- **🎯 Mistakes are found at the load.** A wrong type, a failed check or a misspelled key of your schema is reported
  with its place in the file.
- **📏 Numbers carry their unit.** `3sec`, `60t` and `5min` say what they mean. A file can declare units of its own.
- **✍️ Saving respects the author.** Change a value in Java and save: one line changes, and every comment and blank line
  stays where it was.
- **🔒 Nothing runs unasked.** A script runs only when the file requests it *and* your application grants it.
- **🪶 One dependency.** XINI brings only its own modules,
  [Aether Nodes](https://github.com/aether-framework/aether-nodes) and the JetBrains annotations. No `module-info.java`, no `--add-opens`.

## 🚀 Quick Start

### 1. Add the dependency

**Maven**

```xml
<dependency>
    <groupId>de.splatgames.aether.xini</groupId>
    <artifactId>xini</artifactId>
    <version>0.2.0</version>
</dependency>
```

<details>
<summary>Gradle (Groovy / Kotlin)</summary>

```groovy
// Groovy
implementation 'de.splatgames.aether.xini:xini:0.2.0'
```

```kotlin
// Kotlin
implementation("de.splatgames.aether.xini:xini:0.2.0")
```

</details>

### 2. Load a file

The file from above requests scripts, so the program has to grant them:

```java
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;

XiniConfig config = Xini.loader()
        .scripts(ScriptPolicy.allow().build())
        .load(configDir.resolve("server.xini"));

int adminPort = config.getInt("server.admin.port");   // 8081
```

A file without scripts needs less: `Xini.load(path)`.

### 3. Bind a section to a record

```java
public record Admin(int port, String token) { }

public record Server(String host, int port, Duration idle, Admin admin) { }

Server server = config.bind("server", Server.class);
server.idle();           // PT5M
server.admin().port();   // 8081
```

Every key needs its component: a key that the record does not know, such as a misspelled `prot`, stops the bind with
an error instead of being skipped.

### 4. Change it and save

```java
config.set("server.port", 9090);
config.save();

config.getInt("server.admin.port");   // 9091, computed again
```

The file differs in one line. The comments are still there:

```diff
-port: int = 8080
+port: int = 9090
```

> [!TIP]
> [Read your first configuration file](https://docs.splatgames.de/user/aether/xini/read-your-first-configuration.html)
> walks through a complete program, step by step.

## 🧰 What It Can Do

| | What you get | Guide |
|---|---|---|
| 🏷️ | Types for every key, lists and maps included | [Declare the type of a key](https://docs.splatgames.de/user/aether/xini/declare-the-type-of-a-key.html) |
| 📏 | Units, also of your own, such as game ticks | [Give a number its unit](https://docs.splatgames.de/user/aether/xini/give-a-number-its-unit.html) |
| 🧩 | One configuration in several files | [Split a configuration into files](https://docs.splatgames.de/user/aether/xini/split-a-configuration-into-files.html) |
| 🔀 | Other values for test and production | [Choose values by environment](https://docs.splatgames.de/user/aether/xini/choose-values-by-environment.html) |
| 🙈 | Secrets that no message and no export shows | [Mark a value as secret](https://docs.splatgames.de/user/aether/xini/mark-a-value-as-secret.html) |
| ☕ | Sections as Java records | [Bind a section to records](https://docs.splatgames.de/user/aether/xini/bind-a-configuration-to-records.html) |
| ✅ | A schema that finds missing keys and wrong values in one load | [Check a file against a schema](https://docs.splatgames.de/user/aether/xini/check-a-configuration-against-a-schema.html) |
| 💾 | Saving without losing comments or layout | [Change and save a file](https://docs.splatgames.de/user/aether/xini/change-and-save-a-configuration.html) |
| 🔄 | Reloading when the file changes on disk | [Reload a configuration](https://docs.splatgames.de/user/aether/xini/reload-a-configuration.html) |
| 🧮 | Values computed from other values | [Compute a value with a script](https://docs.splatgames.de/user/aether/xini/compute-a-value-with-a-script.html) |
| 📚 | Ready-made units and checks: `#include 'xini:units'` in a file with `#xini 1.1` | [Includes and named files](https://docs.splatgames.de/user/aether/xini/includes-and-named-files.html) |

Coming from INI? [Migrate from INI](https://docs.splatgames.de/user/aether/xini/migrate-from-ini.html) takes one file at
a time.

## 🔐 Scripts and Safety

A configuration file can come from somebody you do not trust, so loading one does nothing you did not ask for.

| The file says | Your application says | Result |
|---|---|---|
| nothing | nothing | Scripts do not run, and the load warns |
| `#scripts allow` | nothing | Scripts do not run, and the load warns |
| nothing | `ScriptPolicy.allow()` | Scripts do not run, and the load warns |
| `#scripts allow` | `ScriptPolicy.allow()` | Scripts run, within limits |

A running script reaches no file, no network and no process, only what your application hands to it. For files you do
not trust, the optional module `xini-isolation` runs the scripts in separate Java processes with their own memory and time
limits.

> [!IMPORTANT]
> Scripts inside your own process are limited, not sandboxed. [SECURITY.md](SECURITY.md) says exactly what XINI
> guarantees and what it does not.

## 🖥️ Command Line and Maven

The command-line tool is one jar, `xini-cli-0.2.0-all.jar`, from the
[releases page](https://github.com/aether-framework/xini/releases):

```bash
# every problem of every file
java -jar xini-cli-0.2.0-all.jar check config

# format the files in place
java -jar xini-cli-0.2.0-all.jar format config

# write legacy/client.xini from it
java -jar xini-cli-0.2.0-all.jar migrate legacy/client.ini

# write the values as JSON
java -jar xini-cli-0.2.0-all.jar export --format json --omit-computed -o build/json config

# what does this code mean?
java -jar xini-cli-0.2.0-all.jar explain XINI1102
```

The tool never runs a script, so an export leaves computed values out. `check` ends with exit status 1 when a file has
an error, so it fits into any build. Inside Maven, [the build can check your
configuration](https://docs.splatgames.de/user/aether/xini/use-xini-in-a-maven-build.html) and fail with the same
message.

## 🎨 Editors

| Editor | What you need | Guide |
|---|---|---|
| **IntelliJ IDEA** 2026.2 or later | [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37502-xini) or `xini-intellij-0.2.0.zip` | [Edit XINI in IntelliJ IDEA](https://docs.splatgames.de/user/aether/xini/edit-xini-in-intellij.html) |
| **VS Code** 1.91 or later | `xini-0.2.0.vsix` | [Edit XINI in VS Code](https://docs.splatgames.de/user/aether/xini/edit-xini-in-vs-code.html) |
| Any editor with a language client | `xini-lsp-0.2.0-all.jar` | [Connect an editor](https://docs.splatgames.de/user/aether/xini/connect-an-editor-to-the-language-server.html) |

The IntelliJ plugin installs from the Marketplace; all three files are on the
[releases page](https://github.com/aether-framework/xini/releases) too. You get errors while you type, completion, quick
fixes, rename, semantic colours, hover with documentation, go to definition across included files, find references,
highlighting of every use of a key, an outline, folding and formatting. The plugins need Java 25 to start the server.

## 📦 Modules

A program declares `xini` and nothing else. The other modules are there when you need them.

| Module | What it is |
|---|---|
| **`xini`** | The Java API: load, read, bind, check, change and save |
| `xini-isolation` | Optional: runs scripts in separate worker processes |
| `xini-format` | The formatter, as a library |
| `xini-cli` | The command-line tool |
| `xini-lsp` | The language server behind the editor plugins: a program you start, its Java classes are internal |
| `xini-bom` | Aligns the versions when you use more than one module |
| `xini-syntax`, `xini-model`, `xini-script`, `xini-runtime`, `xini-store` | The layers behind `xini`; it brings them along |

XINI is built on [Aether Nodes](https://github.com/aether-framework/aether-nodes), a framework for compilers and language
tooling in plain Java.

## 🤔 When to Use Something Else

| Your situation | Better choice |
|---|---|
| Programs in several languages read the file | TOML, YAML or JSON |
| The file holds deep trees of data rather than settings | YAML or JSON |
| Text values are enough, and you parse them yourself | Plain INI |
| People edit the settings by hand, and one Java application reads them | **XINI** |

## 🧭 Project Status

Version 0.2.0 is the current release. Coming from 0.1? The page
[Upgrade from 0.1 to 0.2](https://docs.splatgames.de/user/aether/xini/upgrade-from-0-1-to-0-2.html) lists what changes
for your program and your files, and [CHANGELOG.md](CHANGELOG.md) has every detail.

| | What it covers |
|---|---|
| ✅ **Stable** | The configuration API: loading, reading, binding, schemas, change events and saving |
| 🧪 **Experimental** | The script host and audit API, direct document access, the isolation module, the command-line tool, the formatter, the language server and the editor plugins. They can change in any release |
| 🔜 **Not in 0.2.0** | A flattened XINI export of keys whose scripts use functions, constants, structs or enums of the file |

The layer modules are experimental except for the types named on the page
[Stability levels](https://docs.splatgames.de/user/aether/xini/stability-levels.html).

What comes next is decided in the open: every larger idea is a **XIP**, a XINI Improvement Proposal, in
[`proposals/`](proposals/README.md). [CHANGELOG.md](CHANGELOG.md) lists what each release brought.

## 🔨 Building from Source

With JDK 25 and Maven 3.9.9 or newer:

```bash
mvn -B clean verify
```

That builds every module and runs all tests, the conformance suite and the JavaDoc build. The editor plugins have
builds of their own, described in [`editors/intellij`](editors/intellij/README.md) and
[`editors/vscode`](editors/vscode/README.md).

## 🤝 Contributing

Contributions are welcome: code, tests, documentation, a proposal, or a small file that turns a vague report into a
fixable one.

Start with **[CONTRIBUTING.md](CONTRIBUTING.md)**. Commits are signed off under the [DCO](DCO), AI-assisted work is
welcome under [AI_USAGE.md](AI_USAGE.md), and everyone taking part follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## 🔒 Security

Please report vulnerabilities **privately**, never in a public issue:
[GitHub Security Advisories](https://github.com/aether-framework/xini/security/advisories/new) or
`security@splatgames.de`. The [security policy](SECURITY.md) says what is in scope and how fast we answer.

## 📄 License

Released under the [Apache License 2.0](LICENSE); see [NOTICE](NOTICE).

Copyright 2026 [Splatgames.de Software](https://software.splatgames.de) and Contributors.
