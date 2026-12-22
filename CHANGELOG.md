# Changelog

All notable changes to XINI are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and XINI adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). While the version starts with `0.`, a minor release may
change what is marked experimental; each such change is listed here with the step you have to take.

## [Unreleased]

Nothing yet.

## [0.1.1] - 2026-12-22

### 🔒 Security

- When a configuration file with a mistake in it failed to load, an error message could show the value of a `secret`
  key in the library, on the command line and in the editors. Please upgrade from 0.1.0. If the error output of a
  failed load was logged or shared, check it for secret values and replace those you find.
- To close this, messages of a failed load are shorter more often than before: when any of its files contains the word
  `secret` or one spelled much like it, even in a comment, or has an unknown modifier, the load shows only the place and
  a fixed text for each code. This rule reduces what a failed load can show; it cannot promise that no message ever
  shows a secret value, so keep treating error output of configuration files with care.

## [0.1.0] - 2026-12-18

The first public release: a configuration language that reads the INI files you already have, and the Java library, the
command-line tool and the editor support that go with it.

### ✨ Added

🗂️ **INI files**

- Plain INI files load unchanged, yield the same text values, run nothing and include nothing. An unchanged file is
  written back byte for byte.
- Three loader profiles for the INI dialects in use: `ini-1`, `windows` and `configparser`.
- `#xini 1` switches the XINI features on, file by file.

📐 **The language**

- Types for keys: numbers, text, booleans, durations, sizes, paths, dates, lists, maps and optional values.
- Quantity types with units the file declares itself, such as `unit Ticks { t = 1, sec = 20t }`.
- Nested sections, and nine modifiers, among them `secret`, `final`, `override`, `required` and `read-only`.
- Includes, optional includes and named files, read only from the directories and sources the application allows.
- Conditions with `#if` and symbols, for values that differ between environments.
- Diagnostics with a number, the exact place in the file and an explanation for every code.

🧮 **Scripts**

- Values computed from other values, functions, and checks that keep related values consistent.
- Scripts run only when the file requests them and the application grants them, within limits for steps, time, depth
  and size.
- Functions, constants and capabilities such as a clock, which the application hands to a script explicitly.
- `xini-isolation` (experimental): scripts in separate worker processes with their own memory and time limits.

☕ **The Java API**

- One dependency to load, read, bind, check, change and save a configuration.
- Binding to records, codecs of your own, and schemas that report every mistake of a file in one load.
- Changes to a running configuration, checked before they take effect; saving that keeps comments and layout.
- Reloading from disk with change events. Unsaved changes are kept where they still pass the checks.
- Export as JSON or as one flat XINI file, with secrets masked unless the program asks for them.

🛠️ **Tools**

- `xini-cli` (experimental): `check`, `format`, `migrate`, `export` and `explain`.
- A check for configuration files inside a Maven build.
- `xini-lsp` (experimental) with plugins for IntelliJ IDEA and VS Code: errors while you type, semantic colours, hover,
  go to definition, find references, highlighting of every use of a key, outline, folding, document links and
  formatting.

### 📌 Known limits

- The editors offer no completion, rename or quick fixes yet.
- A missing closing brace, an unclosed section or a missing `#endif` removes most highlighting below it until it is
  closed. Some keywords keep their colour.
- A key whose script uses something declared with `extern` cannot be exported as source text; its value can.
- With isolated scripts, a change to a large configuration with many checks can take several seconds.

[Unreleased]: https://github.com/aether-framework/xini/compare/v0.1.1...HEAD
[0.1.1]: https://github.com/aether-framework/xini/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/aether-framework/xini/releases/tag/v0.1.0
