# XINI conformance data

The suite describes language behaviour as files and committed expectations. Every `ini-1` input is read at INI level
with the `ini-1` profile. Inputs and the reference-profile mapping and diagnostic listings below `ini-1/` are frozen.
Grammar-regression trees under `ini-1-trees/` and rendered diagnostics under `ini-1-human/` are ordinary expectations.
The `profile-windows` and `profile-configparser` groups select their named loader profiles, and `profile-matrix` reads
each input with all three; see [Loader profiles](#loader-profiles).

## Groups

The top-level groups, in runner order, are `ini-1`, `profile-windows`, `profile-configparser`, `profile-matrix`,
`level`, `migrate`, `core`, `header`, `include`, `safety`, `named`, `override`, `preprocess`, `script`, `prelude`,
`security`, `limits`, `diagnostics`, `save`, `export`, `tooling`, and `lifecycle`. A populated group always has a runner.

The `ini-1/ok` axes are `comments`, `delimiter`, `quoting`, `global-keys`, `duplicate-keys`, `empty-sections`,
`section-names`, `byte-order-mark`, `line-endings`, `end-of-file-character`, `empty-values`, `blank-characters`,
`verbatim-content`, and `example-file`. The `ini-1/err` axes are `section-header` and `empty-key`.

## Case forms

A golden directory contains `<stem>.ini` or `<stem>.xini` and one `<stem>.<kind>` file per registered snapshot kind.
A kind matches `[a-z][a-z0-9-]*` and is never `ini`, `xini`, `corpus`, `json`, or `md`.

Reference-profile golden inputs use three mirrored roots:

- `ini-1/ok/<axis>/<stem>.ini` has frozen `<stem>.model` and `<stem>.diagnostics` siblings;
- `ini-1/err/<axis>/<stem>.ini` has a frozen `<stem>.diagnostics` sibling and no frozen mapping;
- `ini-1-trees/<mark>/<axis>/<stem>.tree` contains the lossless syntax tree and diagnostic dump;
- `ini-1-human/<mark>/<axis>/<stem>.human` exists only when the model load reports a diagnostic.

The frozen `model` form has one newline-terminated declaration per line and four tab-separated fields: section name,
key name, zero-based occurrence index for that complete path, and value. The section field is empty for a root key. A
value is `=` followed by its string view; a key without `=` is `-`, so an empty value is `=`. Backslash is doubled.
Printable ASCII is otherwise written directly, except that a blank at a field edge is `\u{0020}`. Every other code
point is `\u{H}` with uppercase hexadecimal and at least four digits.

The frozen `diagnostics` form has one line per warning, error or internal error: lower-case severity, XINI code and
one-based source line separated by single spaces. A diagnostic without a source position uses `-`. Lines are ordered by
source line with `-` first, then code and severity. An empty listing is a zero-byte file. Human snapshots preserve
complete rendered messages, source lines and columns, but they are not part of the frozen reference-profile guarantee.

Exact-byte cases use directories below `ini-1/bytes/ok/byte-order-mark/<case>/` and
`ini-1/bytes/err/encoding/<case>/`. Each has `case.json`, exact `input.ini` bytes and frozen
`expected.diagnostics`; an ok case also has frozen `expected.model`. Rendered diagnostics, when present, use
`ini-1-human/bytes/<mark>/<axis>/<case>.human`. Byte cases have no tree snapshots.

Edit cases are directories `ini-1/edit/<case>/` with `case.json`, `input.ini` and `expected.saved`. The manifest has
`level: ini`, the snapshot `saved` and an `edits` array with exactly one `set`. The input is loaded, the one key is set,
the file is saved, and the written bytes must equal `expected.saved` byte for byte, with no newline or line-ending
normalisation. Every byte that differs from the input must lie inside the old value's text on the line of the key.

Inert inputs are `ini-1/inert/<stem>.ini`, `INI-1` files full of XINI forms (directives, `${ }`, script items,
modifiers, a `#xini` line that is not on line 1). Each has frozen `<stem>.model`, `<stem>.diagnostics` and
`<stem>.effects`. The `effects` form has one sorted line per effect a load had beyond reading its root:
`resolve <request> from <file>`, `load <resource>`, `node <kind> in <file>` for a syntax kind that is not in the
`INI-1` trees, `script <path> in <file>` for a computed value, and `query <name>` for a `xini.script.` or
`xini.runtime.` query. Every inert `effects` file is empty, as root and as an include of a root that allows scripts.
A `#xini 1` marker on line 1 makes even an `.ini` file a XINI file, so no inert input starts with one.

Every `.ini` and `.xini` file and every corpus input saves unchanged byte for byte when nothing was changed.

A line-oriented corpus is named `<stem>.<kind>.corpus`. Its cases and expectations use the Aether Nodes corpus format.

A directory-form case contains `case.json`, its root `input.ini` or `input.xini` unless overridden, and one
`expected.<kind>` per snapshot. Other files are case content. A directory-form case never lies below a golden root that
walks the same input extension.

## Loader profiles

An input `profile-<name>/<mark>/<axis>/<stem>.ini` is read at INI level with the profile `<name>` and has these
siblings:

- `<stem>.diagnostics` for every input, and `<stem>.model` for every input below `ok`, both in the forms above;
- `<stem>.tree`, the lossless syntax tree and diagnostic dump, which is an ordinary expectation.

The `model` lists every declaration under the reported spelling of its section and key, so a name that occurs twice has
two lines. Which occurrence scalar access returns follows from the profile and is checked as well.

An input `profile-matrix/<axis>/<stem>.ini` holds something the three profiles read differently. It has one
`<stem>.diagnostics-<suffix>` per profile and one `<stem>.model-<suffix>` per profile that reads it without an error.
The suffixes are `ini1`, `windows` and `configparser`. A profile that rejects the input has no mapping file. Two of
the three results have to differ, otherwise the input belongs into the group of one profile.

A test run never writes a `model` or `diagnostics` file. They are written from the rules of the profile, not from the
output of the library.

Exact-byte cases of a profile are directories `profile-<name>/bytes/<mark>/<axis>/<case>/` in the form of those of the
reference profile, with the member `profile` in `case.json`.

The `windows` inputs, mappings and diagnostic listings, those of the matrix included, are frozen by the digests in
`profile-windows/frozen.sha256`. They follow a measurement of the Windows profile functions. The README of that group
names the differences on purpose and the few cases that are still provisional, which `profile-windows/provisional.tsv`
lists.

The `configparser` mappings are compared with Python's own `configparser`, read with `interpolation=None`:

```
python3 build-config/conformance/gen-configparser-goldens.py --check
```

The script needs nothing beyond the Python standard library and is not part of the build. It prints the interpreter
version and ends with 0 when nothing is to be reported, 1 when a file and Python disagree, and 2 for a wrong argument or
a Python before 3.13. Without `--check` it writes every missing or different mapping, so read the change before keeping
it. Where XINI differs from Python on purpose, the input is
listed in `DIFFERENCES` of the script with the reason and with what Python reads; an entry that no longer describes a
difference is reported too. Diagnostics are XINI's own and are not compared.

## Manifest

`case.json` is one JSON object. It has these members:

- `level` is required and is `ini` or `xini`.
- `profile` is optional and is `ini-1`, `windows`, or `configparser`; it defaults to `ini-1`.
- `expect` is required and is `ok` or `error`.
- `root` is an optional plain file name. It defaults to `input.ini` or `input.xini` according to the level.
- `snapshots` is a required non-empty array of distinct snapshot kinds in execution order.
- `host` is an optional object that changes the load host for one graph-backed case, including `include`, `safety`,
  `named`, `preprocess`, and graph-backed header cases. Its `symbols` object maps valid symbol names to JSON strings,
  booleans, or signed 64-bit integers; `overridable` is a distinct array of valid names. `platform` must contain exactly
  string members `os.name` and `os.arch` plus a positive int-sized integer `java.version`. Its `ceiling` is `deny`,
  `text`, or `allow`; `markerRequired` is a boolean; `forcedLevel` is `ini` or `xini`; and `iniSectionSeparator` is one
  visible Unicode scalar value. The absent or empty object has no symbols or override grants, pins `Linux`, `amd64`, and
  Java 25, denies scripts, does not require a marker, does not force a level, and has no INI section separator.
- `edits` is an optional array of at most 64 edits applied in order before a save. An edit is `{"remove": "<path>"}`,
  or names its key by `set` (dotted path) or `segments` (array of names) and carries exactly one value: `string`,
  `int` (a signed 64-bit integer, written as a Java `Long`), `int32` (a signed 32-bit integer, written as a Java
  `Integer`), `bool`, or `quantity` with a `type` name the file declares
  and an integer `count` in the base unit.
- `export` is an optional object of export options for `export/` cases: `computed` (`evaluate`, `omit`, `source`),
  `indent` (`0`, `2`), `order` (`source`, `sorted`), `origins` (`false`, `true`), `secrets` (`redact`, `omit`,
  `reveal`) and `volatile` (`file`, `current`). An absent option keeps the default of the format; `indent` applies to
  JSON only and `origins` to flattened XINI only.
  Script cases may also grant `functions`, an array of `{"name", "params", "result"}` objects whose types use the
  canonical script spelling (`int`, `List<string>`, `Map<string, int>`, `()`, `Result<int, string>`); `clock` and
  `random`, booleans; `variables`, a distinct array of environment-variable names or an object of pinned values; and
  `writes`, `true`, `false` or an array of path prefixes. Absent members grant nothing. A function's `impl` is `echo`,
  `fail` (the default), `err`, `count` or `block`; the granted clock stands at 2026-01-01T00:00:00Z and the random
  numbers start at seed 42. Runs take `limits` (`steps`, `depth`, `allocation`, `length`, `deadlineMillis`), and every
  load takes the syntax limits `tokens`, `modeDepth`, `nesting`, `parserFuel`, `repeatedErrors`, `conditionalNesting`,
  `conditionNesting` and `pathDepth`, the load limits `includeDepth`, `files`, `fileBytes`, `totalBytes`, `keys`,
  `headerSymbols`, `includeRequests` and `loadSteps`, and the report limit `errors`. Further run members are `calls`
  (`{"function", "arguments"}` objects whose results follow the keys) and a memo `sequence` of `"read <path>"` and
  `{"replace": {file: text}}` steps.
- `editor` is an optional object for `tooling/` cases with the one member `symbols`: between 1 and 16 named symbol
  sets in run order, each an object mapping symbol names to the string an editor client sends as setting value. The
  empty set `{}` is "nothing configured".
- `format` is an optional object of formatter options for `tooling/format/` cases: `indentBranches`, `addMarker` and
  `quoteIncludePaths` (JSON booleans), `lineEnding` (`preserve`, `lf`, `crlf`, `cr`) and `iniLevel` (`keep`,
  `format`). An absent option keeps the formatter default.
- `access` is an optional non-empty array of at most 64 typed reads for `diagnostics/` cases, each `{"get": "<kind>",
  "path": "<dotted path>"}` with the typed getter `bool`, `double`, `duration`, `int`, `list`, `long`, `size`,
  `string` or `enum` (as `TimeUnit`), `lenient-int` for the lenient view, `function` to look up a function, `call` to
  call it without arguments, `snapshot-call` to call it on a snapshot, `changed-call` to take a handle, reload the
  configuration with the root replaced by the case's `changed.xini` and call the handle without arguments, or
  `script-text` for a computed key's source. A `host` with grants loads through a script policy whose granted host functions fail when called.
- `cli` is an optional non-empty array of at most 64 command-line arguments for `diagnostics/` cases.

Available snapshot kinds depend on the runner. Reference-profile byte cases use `model` and `diagnostics` for ok cases
and `diagnostics` for error cases. Syntax-only directory cases use `tree`.

Include cases under `include/` and bounded traversal cases under `safety/` use `graph` followed by `diagnostics`. A graph
snapshot lists post-order documents as `file <name> <ini|xini>[ root]`, then processing-order edges as
`edge <includer>:<line>:<column> <include|include?> <request> <entered|cached|skipped|failed>` with an optional failure
kind and `-> <target>`. Its diagnostics snapshot lists `severity code name:line:column`, sorted by name and
position; a diagnostic without a source position uses `-`. Graph cases may also append `level`, `modes`, `modules`,
`merged`, `values`, or
`rendered`. A `level` snapshot lists each graph document's detected level, selection reason, marker classification and
marker version when available. A `modes` snapshot lists the request, host grant and effective script mode of every XINI
document and marks explicit requests. A `modules` snapshot lists every file with its module name or as `unnamed`, then
`files <name> <file>...` for each module of several files with its `module.xini` first, then the conflicts with the file
that stands for the name before the reported one. Their `values` snapshot uses the core value-listing line format without diagnostic
lines.

Language-level cases under `level/` use directory-form `level` and `diagnostics` snapshots, optionally followed by
`merged` and `rendered`. The corpus `level/features.levels.corpus` holds one case per row of the feature matrix except
the byte-identical save, which the `ini-1` round trips cover. Its input is INI text without a marker; kind `levels`
lists `ini:` with the INI-level mapping and diagnostics, then `xini:` with the entries and diagnostics of the same text
below `#xini 1`. The two readings are never required to agree; the mark `:error` follows the XINI reading. Header cases under `header/` are split into `boundary`, `placement`, `recognition`, `catalogue`
and `scripts`. Header corpora use only `diagnostics`, `entries`, and `tree`; every corpus input begins with `#xini 1` and
an LF. Header directory cases use graph-backed snapshots.

The `script/` directory holds the static script groups. Every corpus below it, named `<stem>.<kind>.corpus`, uses
`tokens`, `tree`, `diagnostics` or `types` and is loaded as `input.xini` with ceiling `allow` and no grants; every
directory case below it (in a group's `files/`) asks for `diagnostics` and may add `tokens`, `tree`, `types`, `modes`,
`values`, `rendered` and `audit`. The execution kinds `results` (values and traps of the computed keys, then the host's
`calls`), `counts` (steps, depth, allocation units and output of each key) and `memo` (evaluations and memo hits along
the host's `sequence`) run the load once per execution tier, require every tier to agree, and fail on a load with
errors. The kind `facade` loads the case through the public loader with the host's ceiling and lists, per key,
whether it is computed, its script text as `line:column` and escaped source or the code its access throws, and what
`getString` gives: the value, `denied` with the code and the reason of the denial, or the code of a failure; a secret
key shows `***` in place of text and value. The kind `state` loads the case through the public loader with the
policy the host grants, `writes` included, runs the host's `calls` through `XiniSection.function`, and prints per call
`call f(args)` with `= <type> <text>`, `= none`, `= Err <type> <text>`, `! <code> [key chain]` or `refused <code>`,
then, indented, every entry whose value the call changed and `unsaved <paths>` when the unsaved changes changed; a
secret shows `***`. `tokens` lists kind, `line:column` and escaped text of every token; `types` lists
`path = type form` with `declared`, `secret` and, for a key with a script that runs, `runs`; no snapshot shows a value,
and a secret marker belongs in a `types` or `diagnostics` case only, since `tokens` and `tree` print the source.
There are two execution tiers. The first, `closure`, runs the scripts in the test process and is the one compared
with the file; the second, `isolated`, loads the same files through the public loader with an `xini-isolation`
worker as executor factory and must give the same text. Each distinct host gets a worker of its own, whose task
rebuilds the host's policy from the members `ceiling`, `functions`, `clock`, `random`, `variables` and `writes`.
`facade` and `state` run on both tiers as well. The `memo` counter lines count the evaluations on the cells of the
test process, which a worker's evaluations never touch; for the `isolated` tier `memo` is compared without them.
A host member the facade loader of the case does not take (`platform`, `symbols`, `overridable`,
`markerRequired`, `iniSectionSeparator`) fails the `isolated` tier. A case that cannot agree is listed by name in
`IsolatedTiers.EXCLUSIONS` with its reason, a corpus line as `file#name` in `IsolatedTiers.LINE_EXCLUSIONS`; both
run on the `closure` tier only, and both lists are checked to be exact. A worker evaluates every key of a load at its
first request, and a host that counts calls or grants random numbers gets a fresh worker for each load, because the
worker's task keeps that state from one load to the next.
An `audit` snapshot lists the rows of the script audit under the case's host: a header line, one `file` line per file
with its requested, written, granted and effective mode, and below it the capabilities, `extern` declarations,
symbols, symbol references, secret paths and script sites of that file, followed by the include, override and secret
rows of the load. It shows names, `line:column` positions and flags, never a value, a content hash or script text, so
a secret marker may sit in its sources; a symbol that a secret reaches, directly or through calls, is `masked=true`.
A case that states a rule the implementation does not yet follow carries `:skip` with the rule as its expectation and
is listed, with the deviation, in the runner of its group, which fails once the deviation is gone. A directory case
has no `:skip`: one whose expectation states a rule the runtime does not yet follow is left out of the directory run
and listed with its deviation as a known defect of the script groups, which fails once the case matches.
`script/lexing` covers the regions, entry keywords, interpolation, symbol references and lexical errors of script
text, and `script/quantity/lexing` the number and unit-literal tokens; their runner also proves that the tokens of a
file do not change when its unit declarations or symbol definitions are blanked out.
`script/parsing` covers entries, items, types, statements, expressions, patterns, special forms and reserved words
as trees and diagnostics. Its `precedence` corpus holds every pair of adjacent operator levels in both orders, written
from the operator table by a script and then committed as data; the runner derives the outermost operator from each
case name and compares it with the tree, independently of the committed snapshot, and checks the nesting direction of
every operator that repeats.
`script/literals` covers the literal rows, default types, adaptation, spelling, signs and the `char` rules as
`types` and `diagnostics`; its `boundaries` corpus holds the minimum and maximum of every integer type and the exact
integer range of `float` and `double`, each with its neighbours one step outside, in both spellings, generated with
the expectations computed from the width table by a script and then committed as data. `script/type-names`
covers the aliases in every type position and the names that are no types; its runner proves that no `types`
expectation and no diagnostic message of the group prints a width alias, and its `rendered` case shows the Java
spelling in the message. `script/inference` covers where an expected type flows, branch unification, closures and
unsolved variables. The `rendered` kind of a script directory case renders the model and script diagnostics.
`script/quantity/types` covers quantity types in scripts: the arithmetic table and what does not mix, unit literals
under an expected type with their range and spelling errors, constants, `count`, conversions, ordering, `match`,
map keys and name clashes, and in its directory cases `pub`/`use` of a quantity type across named files. A case named
`<id>-<n>` is one row of a table that a single id stands for.

`script/items` covers file scope and order independence, namespaces, symbols as constants, `const` cycles, `type`,
`impl`, attributes, and `pub`/`use` across named files in its directory cases. `script/access` covers the path rows of
every anchor, the typing of a read for each kind of key, `m::` reads against overrides, `local` and `deprecated`, and
reads across files of other modes and INI files. `script/secrets` pairs every way of reading a secret: the case
`<way>-undeclared` reports `XINI2506` or `XINI2607`, the case `<way>-declared` adds the word `secret` and is clean.
These snapshots are static: a load error that the runtime reports while evaluating a constant is not part of them.
Script sources mark a secret value with `HUSH`, which never appears in a snapshot. A skipped case states the rule
while the implementation deviates; the runner of the group lists it as a known defect.

`script/arithmetic` covers the integer operators of every integer type - `+ - *` with their wrapping `%` and
saturating `|` forms, `/`, `%`, `<<`, `>>` and unary `-` - at both overflow boundaries, with the zero divisor,
`MIN / -1` and the shift counts 0, width - 1, width and -1, the IEEE semantics of `float` and `double`, the rejection of
every pair of two number types and the operators a type does not define. `script/conversions` holds the source/target
matrix of `to`, `try_to`, `wrapping_to`, `saturating_to` and `rounding_to` with the boundary values of every number
type, the `u32`/`char` conversions, `parse<T>` against the literal grammar and the conversions that do not exist. Both
are generated with the expectations computed from the operator and conversion tables by a script and then committed as
data; their runner adds seeded random operands of every integer operator against exact arithmetic.

`script/data` covers lists, maps with their insertion order and key rules, tuples, `T?`, `Result`, structs with
shorthand and update, enums of the three variant shapes, structural equality, value semantics, the `Section` methods
and every variant of `Value`. `script/expressions` covers blocks, `let`, shadowing, `let mut`, `if`, `if let`, the
loops with `break` values, `continue`, closures that capture by copy, and interpolation of every displayable type
with the rejection of the others. `script/match` covers each pattern form, arm order and guards, the exhaustiveness
rows with and without a catch-all, unreachable arms, and in its directory case the witnesses that `XINI2401` names.

`script/any` covers `to_string()` and `type_name()`, which every value has in files of version 1.1: the structural text
of each kind of value, an own method that wins, the name of a type with its module, the receivers whose type is open,
what a call charges with the limits at and one below the cost, a `secret` result, and the help in a file of version 1.0,
also when files of both versions include each other.

The `prelude/` directory holds the same kinds of corpora as `script/`. `prelude/names` covers the names that a file
shares with the library in files of version 1.1: own functions, constants and imports that win over the library, the
path `xini.prelude::name`, the constructors in expressions and patterns, a name that is declared and imported, the
warning for a hidden check function, the same texts in a file of version 1.0, and files of both versions in one load.

`script/traps` covers each runtime trap with its code and key chain, `?` in its contexts, that no construct swallows a
trap, and the masking of a trap in a `secret` body. `script/evaluation` covers laziness, memo hits, which outcomes are
kept, and invalidation through static, dynamic and membership reads after a file is replaced. `script/budgets` covers
what each construct charges, that a charge comes before its work, and for each limit a pair of directory cases: the
limit at the measured cost gives the value, one below traps. A source in these groups that holds the marker `HUSH`
is secret, and no expectation may show it. A deadline, a cancellation from another thread and a host function that
ignores its stop are timing behaviour; their runner checks them in Java, never as data.

`script/modes` covers each script form under `deny`, `text` and `allow`: whether a computed value runs, what its script
text gives, that a check, a `script { }` block and a parse error of a script are ignored below `allow`, that one
`XINI2015` names the first script of a file whose mode is not `allow` while a symbol reference and a unit declaration
are no script, that `${ NAME * 2 }` is a script while `${NAME}` is not, that a symbol beside an item of the same name
is an error only under `allow`, that an override runs under the mode of the file that writes it, and that a dynamic
read of a computed key of a `text` file traps.

`script/host` covers `extern fn` declarations that match a host function, differ from it or have none, the value of
each type a host function passes back, a failing and an erring host function, that a `@volatile` host result is
evaluated again on every read, and the clock, random and environment capabilities granted and denied, with
`env::get` of an undeclared or a computed name. `script/overrides` covers which script form may override which,
that a check cannot be overridden while the checks of two files both run, and that a secret stays secret across an
override. In `results` the checks that run follow the keys as `check <path> pass` or `check <path> fail <code>`.

`script/writes` covers every static rule of a key write in a `mut fn` with its diagnostic, the write capability
granted, absent and restricted to path prefixes, volatile and persistent targets, the commit of all writes of a call,
the rollback on a trap, a limit, a returned `Err` and a failed check, nested `mut fn` calls, reads of the call's own
writes, and computed values invalidated after a commit but not after a rollback. Readers on other threads are checked
in Java.

`script/quantity/arithmetic` runs the operators of quantity values over a signed and an unsigned base of each width,
`duration` and `size`, at both bounds, and lists what does not mix; `script/quantity/postfix` covers postfix units,
their readings beside paths, fields, symbols and methods, the receiver types and the constructor form. Display and
`parse` of random counts and the constructor form against the postfix form are checked in Java.

The `preprocess/` directory divides cases into `p1-structure` through `p7-macros`. Its `p5-symbol-reference` group also
covers the symbol-reference behaviour shared with value and script classification.

Core cases under `core/` use five corpus kinds. `entries` lists resolved paths, declared types, effective modifiers,
values and section declarations; `values` lists each value's kind, adaptability, type, typed carrier and string view; `access` lists
strict and lenient outcomes for the fixed built-in type set, followed by every quantity type `Q` the file declares,
`List<Q>` and `Map<string, Q>`; `diagnostics` lists only sorted severity, code and one-based
line and code-point column; `ini` records the INI-1 mapping and diagnostics for reserved-syntax comparisons. Every XINI
corpus input starts with the line `#xini 1` or with a minor version such as `#xini 1.1`, while an `ini` input has no
marker on line one. A case is parsed with the forms of the version its marker names. Every corpus case explicitly carries
`:ok` or `:error`; ordinary error cases use `diagnostics` so unspecified recovery values do not become expectations.
Secret values are always masked and never appear in a snapshot. The `core/modifiers/files/` and
`core/quantity/modes-and-files/` groups are directory-only and use graph-backed loading because their cases combine
several files or set a script ceiling; all other core directory cases keep the core subject.
`core/docs/` holds the documentation comments of version 1.1: what `///` and `//!` lines are, what they document, where
they are errors, and that version 1.0 does not read them. Its subgroup `core/docs/includes/` is directory-only and uses
graph-backed loading, because its cases mix files of two versions.
`core/quantity/roundtrip/` is directory-only as well and uses the save runner described under [Save](#save): its cases
set quantities by count and pin the saved bytes, or save unedited quantity literals and pin that nothing changed.

`core/shared-literals` holds the kind `shared`, and only it. Each input line is one literal; the snapshot line
`literal | config | script` shows what the value layer makes of `v = literal` (kind, type, typed carrier and the
diagnostic codes, or `text` for a value that is no literal) and what the script layer makes of `${ literal }`
(the token kinds, the type and the static value, or `error` and the codes). Building the snapshot fails when the two
layers disagree: equal type, value and codes for a literal both accept, a script error for each one the value layer
reads as text or rejects. A literal the script layer spells as an expression, such as `-Infinity`, has no static
value and is not a case of the group.

Every corpus below `core/quantity/` is also read with `#scripts deny`, `#scripts text` and `#scripts allow` inserted
behind the marker, each under an equal host ceiling. The snapshot must stay the same except that located diagnostics
move down by one line. Directory cases named `<stem>-deny`, `<stem>-text` and `<stem>-allow` share `expected.values` and
`expected.diagnostics`.

Override cases use `diagnostics`, optionally preceded by `merged` and followed by `rendered`. The rendered form preserves
the complete labelled diagnostic and its help while the compact diagnostics form fixes code and location only.

An include case may append a `merged` snapshot. Each resolved entry is one newline-terminated line with five
tab-separated fields: path, winning value, winning `file:line:column` origin, effective modifier set, and provenance
count. Secret values are `***`, computed values are `${}`, absent values are `-`, and other values use the model
snapshot's `\u{H}` escaping rule.

## Diagnostics

`diagnostics/<enum>/<code>/` holds one case per XINI code: `<enum>` is the code enum in kebab case without its `Xini`
prefix, `<code>` the code in lower case, such as `xini-syntax-codes/xini0024`. The case raises its code through the
first trigger it names: `cli` runs the command line on a copy of the case files, `edits` saves the edited file,
`export` exports the loaded file, as flattened XINI when `computed` is `source` and as JSON otherwise, `access` runs
the reads in order, and otherwise the file is loaded. Kind
`rendered` holds the rendered diagnostics, or for a `cli` case `exit <status>` and the error output with the copy's
directory shown as `<case>`. Kind `facade` holds one line `<severity> <code> <file>:L:C-L:C` per diagnostic, then
`  help: <text>` per help. A case must raise its own code and no other error, unless the runner lists it as one whose
code cannot occur alone; no kind may show the secret marker `HUSH`.

Every declared code of the ranges `XINI0000` to `XINI1999` and `XINI4000` to `XINI7999` has a case or a row in
`exempt.tsv`, and never both. A row is `<code>`, a tab, `module` or `none`, a tab and its text: a `module` row names
the test that raises a code of the bind, schema, reload, commit, isolation or language-server range, or a code of
severity bug, as `<module>/src/test/java/<path>.java#<method>`, a `none` row gives the reason the code cannot be
raised. The runner lists a known defect by `<enum>/<code>/<kind>` as the
tooling runner does.

## Limits

`limits/<limit>/` holds the cases of one limit, named by the kebab-case accessor of `XiniLimits`, `SyntaxLimits`,
`LoadLimits` or `ScriptLimits` (`max-keys`, `deadline`); where `XiniLimits` mirrors another accessor, the plain name
is used. Each limit has `at-limit`, which loads without its code at the lowered limit of its `host.limits`, and `over`,
which runs the same input one below and shows the limit's code. `max-errors` cuts a report of three errors, so both
of its cases have errors. Syntax, load and report limits use the facade kinds `rendered` and `facade`; script limits
use `diagnostics`, `results`, `counts` and `memo`. Further cases pin the rest: an include diamond counts its shared
file once, a self-include and a cycle of five files give the cycle code and not the depth code, a script expression
deeper than `nesting` gives `XINI2118`, a second read after an aborted step or allocation budget or a deadline runs
the script again, because a request with a larger budget must not receive the abort, and a blocking host function
ends through the deadline. `max-parser-fuel` and `max-repeated-errors` guard against a
parser that stops making progress; no input reaches them, so their `over` case pins that a noisy input at the smallest
accepted value shows no `XINI0040`. `limits/defaults.tsv` lists `<limit>\t<default>` for every limit.

Cancellation from another thread, one million keys and syntax errors at the default sizes stay module tests:
`ScriptDeadlineLimitTest`, `MaxKeysLimitTest` and `MaxErrorsLimitTest`.

## Save

Cases below `save/<case>/` load every case file from memory through the facade, apply the manifest `edits`, preview
and then perform the save. A byte kind `saved` holds the root's bytes after the save, `saved-<stem>` those of the one
case file with that stem; both are compared byte for byte. Text kinds are `outcome` (`edit <i> ok` or
`edit <i> <code>` per edit, then `save changed`, `save unchanged` or `save <codes>`), `written` (one line
`<name>\t<write count>` per case file) and `preview` (error codes, then each file with its lower-case status and each
planned edit as `<line> <offset>+<length> <replacement>`). Every case also requires that a file not written keeps its
bytes, that every preprocessor and header directive line is unchanged, and that a secret marker written by an edit
never shows in the preview or in the result's text.

A save case that sets a key with `int` writes a `Long`, so the saved literal carries the `L` suffix (`y = 2L` in
`section-only-in-inactive-group`); the case `set-int32` sets the same kind of key with the ordinary `Integer` and
writes `y = 2`.

Cases below `core/modifiers/runtime/<case>/` run the same edits and save, then load the saved files again. Kind
`runtime` lists `set <path> ok` or `set <path> <code>` per edit, the save line, and per `access` path either
`reload <path>=<getString>` or, for a `secret` key, `view <path> toString=<...> text=<...> typed=<...>`: both untyped
views show `***` and only the typed getter returns the secret `HUSH`.

A rewritten list or map of quantities is checked by its reloaded values, not by its bytes: its literal format is not
yet kept.

## Export

Cases below `export/<case>/` export the loaded case with the manifest `export` options: kind `json` as JSON, kind
`flat` as flattened XINI. A refused export is one line `refused <code>` per diagnostic. Kind `tree` writes one line
`<key> = <value>` per top-level entry of `toTree` under the manifest's `computed` option, `evaluate` when it is absent;
kind `values` writes one line `<key> = <value>` per listed key with the display text of its value, or
`<key> refused <code>` when reading it fails. Every case also requires that, unless `computed` is `source`,
the JSON parses, and that the flattened text written with the case's own export options, secrets revealed and computed
keys omitted loads to the same paths, types, values and kept modifiers. A case holding the secret marker must show no window of it in either format
under `redact` and `omit`, and must show it under `reveal`. Unless `computed` is `omit` or `source`, the flattened text
with computed keys evaluated must also reload every computed key that is not secret as the value it evaluates to. An
export case may name a `host`, and only its `ceiling`, which the load grants to every file.

The directory-form files `expected.json`, `expected.flat`, `expected.tree` and `expected.values` are snapshot kinds
of export cases; the rule that a kind is
never `json` concerns golden directories only.

## Migrate

`xini migrate` runs through its command-line entry. The oracle migrates every `.ini` input of `ini-1/ok`,
`ini-1/inert`, `ini-1/edit`, `ini-1/bytes/ok`, `profile-windows/ok`, `profile-windows/bytes/ok` and
`profile-configparser/ok` under its profile, and each input of `profile-matrix` under every profile. An input that loads
at INI level exits with status 0 and writes a file that loads at XINI level to the same section paths and the same
string view of every entry, and that holds no directive line but the marker `#xini 1`, behind a first line `#!` at
most; so the migrated file includes nothing and runs nothing. An input with an INI-level error, among them every input
of `ini-1/err`, `ini-1/bytes/err`, `profile-windows/err` and `profile-configparser/err`, exits with status 1, prints
`XINI7151` last and writes nothing.

`migrate/text/<profile>/` is a golden directory per profile id: a whole `<stem>.ini` file and its migrated text
`<stem>.xini`, which the oracle's checks also hold to. `migrate/bytes/<case>/` is an INI-level case whose byte kind
`migrated` holds the exact bytes written: line terminators, a byte order mark (a UTF-16 input is written as UTF-8 with
a mark) and an end-of-file character, which a comment shows as `\u{1A}`. An INI comment that resembles XINI syntax,
`#[...]` and `#![...]` included, stays a comment. The runner lists a known defect by `<case>/<kind>` as the tooling
runner does. The single-construct rewrites and the command's options are tested in `xini-cli`.

## Tooling

`tooling/inactive/<case>/` opens the root in the editor host under each symbol set of the manifest's `editor` member;
kind `inactive` prints `[<set>]` and then one line `L:C-L:C` per inactive-branch hint `XINI7200`, one-based lines,
UTF-16 columns and an exclusive end. `tooling/outline/<case>/` has kind `folding`, one line `L-L <kind>` per folding
range from its first to its last line, sorted by start and then by end descending, and kind `outline`, one line
`<name> <SymbolKind> L:C-L:C` per symbol in tree order, two blanks per depth, followed by ` inactive` for a symbol
the editor marks inactive. Both take the first symbol set of the manifest, or none. `tooling/hover-sites/<case>/` has kind
`hover`, one line `L:C-L:C <text>` per range that answers with a hover, ` | ` for a line break of the text, and
`tooling/definition-sites/<case>/` has kind `definition`, one line `L:C-L:C -> <file> L:C-L:C` per run of neighbouring
caret positions with the same targets, both ends of the run inclusive. Both use the symbols as the outline does.
`tooling/completion/<case>/` has kind `completion`: the root holds the mark `<|>` where the caret stands, and the
expectation one line `<label>`, tab, `<kind>` per offered item in the order an editor lists them, with a further tab and
the detail where the item has one.
`tooling/quick-fix/<case>/` has kind `actions`: the root holds the mark `<|>`, and the expectation one line `<title>`,
tab, `<kind>` per action offered there, with a further tab and `preferred` for a preferred one, then the action that
applies every certain change of the file. Below each action stands `  L:C-L:C "<new text>"` per edit, a line break as
`\n`. An empty expectation means that nothing is offered.
`tooling/overrides/<case>/` runs the language server with the case directory as its workspace. Kind `overrides` prints
`[<file>]` for each file of the case, ` not complete` behind it when a bound cut the answer, then `<key> L:C-L:C` per key
that overrides another occurrence or is overridden, with one line `  overrides <file> L:C-L:C` or
`  overridden by <file> L:C-L:C` per occurrence, the nearest first. A file below `unsaved/` is the text the editor holds
for the file of the same name; every other file is open only while the server is asked about it.
`tooling/rename/<case>/` runs the language server in the same way with only the root open. The root holds the mark
`<|name>` at the caret, which gives the new name. Kind `rename` prints `[<file>]` per changed file and
`  L:C-L:C "<new text>"` per change, or `refused: ` and the message with the place in the way.
`tooling/inlay/<case>/` has kind `inlay`: one line `L:C <kind> "<label>"` per hint that the editor shows in the root
while its settings are unchanged, `parameter` or `type`. An empty expectation means that nothing is shown. No snapshot prints the text of a
range, and a text expectation may hold neither a `secret` value of the input nor a window of the secret marker. A
condition never reads a platform built-in (`os.`, `java.`, `file.`): the editor takes those from the machine.

`tooling/format/<case>/` formats the root with the manifest's `format` options. Kind `formatted` holds the exact
output bytes, kind `format` the status and then `code severity` per diagnostic. Every format case also requires that
the output formats to itself, that a refused or unchanged result returns the input bytes, and that the significant
tokens of input and output are equal apart from the formatter's own rewrites: include quoting, the marker version
`N.0`, modifier order, a trailing comma of a unit list and a marker added on request. A case named `reserved-*` keeps
every `#feature`, `#preview` and `#unsafe` line byte for byte. The `*.formatted.corpus` files map one input to its
formatted text under the default options and run the same checks.

`tooling/fixes/<case>/` holds the mistake in `input.xini`, with the files it includes beside it. Each diagnostic may
carry changes that repair it: kind `fixes` lists them by position as `code certain|likely title`, `expected/<file>` is a
file after the first change of every diagnostic, and kind `values` lists the keys of the repaired files with their
values, scripts included. `certain` is a change that a tool may apply without a question; a similar name never is. Every
change is also applied on its own and has to remove its mistake, add none and keep the value of every other key. The
runner repeats each case with CRLF line ends, with a byte order mark and inside an included file.

The runner lists a known defect by `<subgroup>/<case>/<kind>`: its expectation states the rule, and it passes only
while the implementation still deviates from it. Formatting every UTF-8 input of the whole corpus must keep the
values, types, secret flags and model-check diagnostics of the reloaded file; the inputs the formatter refuses are an
exact list in that property's runner.

## Secret redaction

Directory cases below `security/secrets/<case>/` use the fixed marker `QZJVWKQZJVWK`. No masked result, diagnostic,
exception, snapshot, untyped value or related facade view may contain any four-character window of that marker. Every
case proves that the marker reached the protected route through either a diagnostic on a marker-bearing source line or
a successful typed getter, which is an explicitly revealing operation. Whenever a new view of values is added, it
must join the secret-redaction inventory; both export formats under `redact` and `omit` are part of it.

## Script modes

Directory cases below `security/modes/<case>/` pin the lattice of requested and granted modes. The
`request-<request>-host-<ceiling>` cases cover every pair of a silent, `deny`, `text` or `allow` request with a
silent, `deny`, `text` or `allow` host; a silent side counts as `deny`, the effective mode is the stricter of the
two, and a denied computed value names its reason: the silent header, the header's request, or the host's grant when
the host lowered it. The `data-only-*` cases show that data, symbol references and quantities load alike in every
mode. The `path-*` cases include files of other modes: each file runs under its own effective mode, and an
including file neither raises nor lowers it. A property test checks the same rule on random include graphs through
the facade and the runtime.

## Sandbox escapes

Directory cases below `security/escape/<case>/` are script directory cases. Each one is refused: its diagnostics name
an error code. Two cases are refused by a warning only, since their file asks for a mode the host or the file's own
position does not grant; each of them carries a `modes` snapshot that shows the effective mode `deny` in every file, and
a list in the runner names them. The `literal-*` cases load without error, and their `values` snapshot shows that a lookup
spelling such as `${env:HOME}` in a plain value stays the same text. Most cases also carry an `audit` snapshot; the
runner proves that no audit of the corpus shows a bound host function, that a script site lists capabilities, host
functions, writes or effects only in a refused load and nothing where its mode is not `allow`, and that no audit, the
snapshot or the public audit of the facade, shows the secret marker. An include that the path rules refuse still has
its include row, with the outcome `failed` and the failure `invalid-request`. The corpus only grows.
