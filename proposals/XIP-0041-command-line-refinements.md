# XIP-0041: Command-line refinements

| Field | Value |
|---|---|
| XIP | 0041 |
| Title | Command-line refinements |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The `xini` command line gets one rule for the glyphs of diagnostic boxes with a `--glyphs` option, a `--scripts=check`
option that type-checks scripts without running them, an `--ini` opt-in and a `--verbose` summary for `format`, and
`migrate -o -` writing to standard output. The command line still never grants `allow` or `text`. Three decisions of
0.1.0 about files that are not valid UTF-8 are revisited and resolved by one change of Aether Nodes.

## Motivation

### Two box styles for one command

The same `xini check app.xini` on this file prints different boxes depending on how it is called:

```xini
#xini 1
[server]
port: int = "x"
```

Run as a process, even with its standard error piped into another program, the jar prints Unicode boxes:

```
error[XINI1102]: `server.port` expects `int`, found string `x`
  ╭▸ app.xini:3:13
  │
3 │ port: int = "x"
  │             ━━━
  ╰╴
```

Called in process through `XiniMain.run`, whose JavaDoc says it "dispatches exactly as `main`", it prints ASCII:

```
error[XINI1102]: `server.port` expects `int`, found string `x`
 --> app.xini:3:13
  |
3 | port: int = "x"
  |             ^^^
```

The cause lies in the Aether Nodes driver (`DiagnosticOutput.humanRenderer`): it uses the terminal renderer, which
probes the charset of standard error for the Unicode glyphs, only when the invocation's standard error is the object
`System.err`; every other destination gets the plain ASCII renderer. A pipe keeps `System.err`, so it gets Unicode
whenever the charset is UTF-8; `XiniMain.run` passes an `Appendable`, so it gets ASCII. The user documentation shows
the ASCII form, which a reader at a terminal never sees. There is no option to choose.

### Scripts in `check`

`xini check` loads every file with scripts denied (`CheckCompiler.load`). A file that requests `allow` therefore gets
`XINI0241` "scripts of ... requested `allow` and run as `deny`" and `XINI2015`, and none of its script checks run. This
file passes `xini check` with two warnings, although its script is wrong:

```xini
#xini 1
#scripts allow
[pool]
size: int = ${ "four" * 2 }
```

A load that grants `allow` reports `XINI2302` "`string` and `int` do not mix in `*`". A build that checks its
configuration with `xini check` learns of the error only when the application starts.

### `format` and `migrate`

- `xini format` keeps INI-level files byte for byte and has no way to format them, although the formatter can
  (`IniLevel.FORMAT` exists in its API). It prints nothing on success, also not how many files it changed.
- `xini migrate -o - legacy.ini` writes a file named `-` in the working directory and exits with status 0. A user who
  wants to see the result first has to write a file and remove it.

### Files that are not valid UTF-8

The driver quotes the first bad byte of a malformed file in every output format. In a file that holds a secret that
byte can be a byte of the secret, so `xini-cli` checks the files of a run before the driver does (`InputGuard`),
prints a `XINI0010` report that names no byte, and withholds the file. Three consequences were accepted for 0.1.0 and
marked for revision:

1. The `XINI0010` report is printed in human form on standard error even when `--diagnostic-format` is `json` or
   `sarif`, so a machine reader misses it.
2. A valid file that the guard's exclusion glob would also exclude is handed to the driver as a file operand of its
   own, and that operand is not subject to `--include` and `--exclude`.
3. A run that withheld a file is driven without the shutdown hook that cancels the build when the process is asked to
   stop.

## Design

### Overview

Five changes. The glyph rule and the UTF-8 handling need changes of Aether Nodes, made there under its own rules;
the other three are changes of `xini-cli` alone.

### Glyphs of diagnostic boxes

A new option `--glyphs=auto|unicode|ascii` for `check` and `export`, default `auto`:

- `unicode` and `ascii` select the glyph set.
- `auto` selects Unicode when standard error is a terminal (`System.console()` reports a terminal) and its charset
  encodes every Unicode glyph of the renderer; ASCII otherwise: a pipe, a file, `--diagnostics-output`, and every
  in-process call through `XiniMain.run`.

With this rule `XiniMain.run` behaves as `main` with a redirected standard error, and its JavaDoc says so. The user
documentation shows the ASCII form, labelled as the output in a log or a pipe, and one Unicode sample labelled as the
output at a terminal.

The detection and the option belong to the Aether Nodes driver, because it owns the renderer and the standard
options; `--glyphs` becomes one of its standard options. XINI adds it to the option sets of `check` and `export` in
`XiniDriver`. Colour keeps its own option, `--color`, and its own rule.

### `--scripts` for `check`

`xini check --scripts=deny|check`, default `deny`:

- `deny` is the 0.1.0 behaviour.
- `check` runs the static script checks (parse, resolution, types, reads, capabilities declared) of every file that
  requests `#scripts allow`, as a host with the ceiling `allow` would, and runs no script. Computed keys stay
  unevaluated, so their values are not checked against their declared types beyond what the static checks prove.
  `XINI0241` is not reported for these files, because the run does not pretend to be a host.

`--scripts=allow` and `--scripts=text` are refused with `XINI7130`. The command line never grants execution: it is
not the host application, it does not know the host functions and capabilities, and a command that runs
configuration code on a developer's or a build machine is the ambient authority that XINI's script rule excludes.

`check` needs the model to analyse scripts without granting them. XIP-0037 defines that load option for the editor;
whichever proposal is built first adds it, and both use it. `export` keeps scripts denied and takes no `--scripts`
option; a computed key still fails its file with `XINI4100` unless `--omit-computed` (XIP-0032 revisits export).

### `format --ini` and `--verbose`

- `--ini` formats INI-level files as well, through the formatter's INI-level mode. Without it INI-level files are kept
  byte for byte, as today. With `--check`, `--ini` reports INI-level files that formatting would change.
- `--verbose` prints, to standard output, the path of every file that was changed (or would be, with `--check`) and a
  last line `formatted 2 of 7 files` (`would format` with `--check`). Without it `format` stays silent on success.

### `migrate -o -`

`-o -` writes the migrated text to standard output and nothing to disk. `--force` has no effect with it. Diagnostics
go to standard error as before; when the migration is refused, standard output stays empty. A file literally named
`-` is written with `-o ./-`. The help text of `migrate` says so.

### Files that are not valid UTF-8

Aether Nodes reports a malformed unit without quoting bytes when the language asks for it: a driver option, set by
XINI's drivers, under which the report names the unit, the line and the column of the first bad byte, and no byte
value, in every format, in SARIF fingerprints included. With it, `InputGuard` is removed and the three consequences
disappear: the report comes in the selected format, `--include` and `--exclude` apply to every file, and every run is
driven with the shutdown hook. Until that option exists, the 0.1.0 behaviour stays.

### Syntax

None.

### Meaning

None. No option changes what a file means; `--scripts=check` adds findings, never values.

### Java API

None. `XiniMain.run` keeps its signature; its JavaDoc describes the glyph rule.

### Command line

| Command | Option | Values | Default |
|---|---|---|---|
| `check`, `export` | `--glyphs` | `auto`, `unicode`, `ascii` | `auto` |
| `check` | `--scripts` | `deny`, `check` | `deny` |
| `format` | `--ini` | flag | off |
| `format` | `--verbose`, `-v` | flag | off |
| `migrate` | `-o -` | standard output | - |

The new options are stable from 0.2.0: none changes a file's meaning, so none needs a stage of XIP-0003. Exit
statuses are unchanged.

### Language server

None.

### Diagnostics

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI7130` | error | the command line does not grant scripts: `--scripts={value}` | "use `--scripts=check` to check scripts without running them; the host application grants execution" |

A wrong value of `--glyphs` or `--scripts` other than `allow` and `text` is the existing `XINI7111`. The number
`XINI7130` is provisional: other proposals claim numbers in `XINI7100`-`7199` at the same time (`XINI7120`,
`XINI7160`-`7163`, `XINI7170`-`7172` among them). A number that is taken when this is built moves to the next free
number of the block.

## Versioning

No `#xini` level is involved. The options read files of every level the release reads.

## Compatibility

- **Output.** At a terminal nothing changes. When standard error is piped or redirected and its charset is UTF-8, the
  boxes change from Unicode to ASCII; a script that parses human diagnostics should use `--diagnostic-format json`,
  and `--glyphs=unicode` restores the 0.1.0 output.
- **`migrate -o -`** no longer creates a file named `-`.
- **`format`** output is unchanged without the new flags.
- **`check`** without `--scripts` is unchanged.

`INI-1` is untouched: `format` without `--ini` keeps INI-level files byte for byte, and `--ini` is the formatter's
existing INI-level mode, whose output loads to the same mapping.

## Security

- **Authority.** The command line grants no script execution, now stated as a rule with its own refusal.
  `--scripts=check` runs no code from the file.
- **Secrets.** Every new output masks `secret` values as `check` does; `migrate -o -` prints the migrated file, which
  holds what the input held and nothing more, as the file written today does. The UTF-8 change removes byte quoting
  at its source instead of filtering it.
- **Limits.** `--scripts=check` adds static checks under the existing limits of a load.
- **Supply chain.** None.

## Conformance

- `tooling/cli/glyphs`: `auto` in process gives ASCII; `unicode` and `ascii` force their sets.
- `tooling/cli/scripts-check`: the `pool.size` file reports `XINI2302` with `--scripts=check` and only warnings
  without; `--scripts=allow` is `XINI7130` with status 2.
- `tooling/format/ini-opt-in`: an INI-level file is kept without `--ini` and formatted with it; the formatted file
  loads to the same mapping.
- `tooling/format/verbose`: the list and the count line.
- `migrate/stdout`: `-o -` prints the expected text and writes no file.
- `tooling/cli/malformed-json`: a file that is not valid UTF-8 is reported in JSON without a byte value, once the
  framework option exists.

## Alternatives

- **`--ascii` and `--unicode` as two flags.** Rejected: one option with three values has one default and cannot
  contradict itself.
- **Unicode whenever the charset allows, pipes included.** This is today's process behaviour. Rejected: logs and CI
  output are pipes, and the in-process call could not match it without guessing.
- **`--scripts=allow` with a warning.** Rejected: the rule is that the host grants; a command-line grant would make
  every developer machine a host by default.
- **Summary line always.** Rejected: silence on success is what scripts and build tools expect.
- **Do nothing.** The documentation keeps showing what readers do not see, `check` keeps passing wrong scripts, and
  `-o -` keeps writing a file named `-`.

## Prior art

- **GCC** ([diagnostic formatting options][gcc-diag]): `-fdiagnostics-text-art-charset=` chooses ASCII or Unicode
  for diagnostic art, with automatic selection. XINI takes one option with an automatic default.
- **rustc** ([error format and colour options][rustc-opts]): human output with a `--color` rule separate from the
  format, JSON for machines. XINI keeps colour separate from glyphs.
- **Go** ([`gofmt`][gofmt]): silent by default, `-l` lists files whose formatting differs. XINI takes silence plus
  `--verbose`.
- **Java** ([`java.io.Console`][java-console]): `System.console()` and `Console.isTerminal()` tell whether the
  streams are a terminal.

[gcc-diag]: https://gcc.gnu.org/onlinedocs/gcc/Diagnostic-Message-Formatting-Options.html
[rustc-opts]: https://doc.rust-lang.org/rustc/command-line-arguments.html
[gofmt]: https://pkg.go.dev/cmd/gofmt
[java-console]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/io/Console.html

## Open questions

1. **Glyphs at a terminal with a UTF-8 charset that renders badly** (an old Windows console font). Default: Unicode;
   `--glyphs=ascii` or the environment's charset decides otherwise.
2. **`--scripts=check` for files that request `text` or nothing.** Default: not checked; XIP-0037's `always` is the
   editor's answer, and the command line follows the file's request.
3. **`--glyphs` for `explain`.** Default: not needed; `explain` prints no boxes.
4. **Dependency on Aether Nodes.** Glyph detection and unquoted malformed reports are framework changes. Default: if
   they are not in Aether Nodes 0.2.0, those two parts move with them; the other three are built in 0.2.0.
5. **Code number.** `XINI7130` is provisional.
