# Changelog

All notable changes to XINI are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and XINI adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). While the version starts with `0.`, a minor release may
change what is marked experimental, and it may change the behaviour of stable API, of the file format and of the command
line where the old behaviour was a defect or a risk. Each such change is listed under "Breaking changes" with the step
you have to take. The signatures of stable API do not change in a minor release.

## [Unreleased]

## [0.2.0] - 2026-12-30

### 💥 Breaking changes

The signatures of stable API are unchanged: code that uses only stable API of 0.1.1 compiles and links against 0.2.0.
The changes in this section alter what a program, a file or a script written for 0.1.x does. Each line names the
step to take; the sections behind it and the page
[Upgrade from 0.1 to 0.2](https://docs.splatgames.de/user/aether/xini/upgrade-from-0-1-to-0-2.html) give the details.

XINI 0.2.0 builds on Aether Nodes `0.2.0`, where 0.1.1 used `0.1.0`. The dependency `xini` brings it along; a
build that names the framework version itself, as the Maven check of XINI files does, raises it to that version.

📝 **Language**

- A value that is exactly the bare text `<redacted>` no longer loads (`XINI1033`). Write `"<redacted>"` to keep the
  text, or put the real value there.
- A relative `#include` is looked up only where the including file lives; no other member of the loader answers it
  (`XINI1403`). Put the file beside the including one, or load the root from the member that holds its includes.
- Text loaded through `XiniSource.text`, `bytes` or `stream` resolves relative includes only when the loader has
  exactly one place for them (`XINI1423`). Load the root with `XiniSource.file`, `resource` or `memory`, or supply
  one host resolver.
- A line between the brackets of a list, map or unit declaration that starts with a conditional directive, such as
  `#if` or `#endif`, is an error (`XINI1717`). Write a blank behind the `#` to keep it as a comment, or move the
  condition out of the brackets.
- A `#feature` line in a conditional group that is not active is an error (`XINI0211`, `XINI0210`), and so are
  `#elifdef` and `#elifndef` in an inactive branch of a `#xini 1` file (`XINI0221`). Remove the line, or declare
  `#xini 1.1` for the two directives.
- A size written in `KB` warns (`XINI1034`). Write `kB` for 1000 bytes or `KiB` for 1024, or pass
  `--allow decimal-kilobyte`.
- `kB` is a unit of `size`, so a quantity type of your own with a unit named `kB` no longer loads (`XINI1124`).
  Rename the unit.
- A `secret` key beside a section of the same path that is not secret warns (`XINI1306`). Write `secret [db]`, or
  pass `-A secret-key-section`.
- An include path with a bidirectional control or an invisible character is refused (`XINI1401`). Remove the
  character from the path and from the file name.
- Some mistakes have another code: `#pragma` and `#once` are `XINI0242` where they were `XINI0221`, and the most
  frequent messages are reworded. A program that compares codes or message texts takes the new ones.

📜 **Scripts**

- A `match` over `Value` that names every variant without a catch-all arm warns (`XINI2409`). Add `_ => ...`.
- Function types are checked: passing a function of the wrong type is an error although it never runs, and an
  `extern fn` with a function type in its signature is refused (`XINI2615`). Correct the type, or pass plain values
  across the host boundary.
- The words `async`, `await`, `try`, `catch`, `throw` and `yield`, and in a `#xini 1.1` file `priv`, `crate` and
  `static`, are `XINI2106` where they were `XINI2105`. An attribute `#[...]` in a script is `XINI0052` where it was
  `XINI2004`. A program that compares these codes takes the new ones.

☕ **The Java API**

- Binding a record fails on a key or sub-section that no component binds (`XINI5053`). Add the component, or bind
  with `BindOptions.defaults().ignoreUnknownKeys()` or `warnUnknownKeys()`.
- A cancelled load, reload or save throws `XiniCancelledException` (`XINI5014`), a `XiniException`, where it threw the
  framework's `CancelledException`. Catch it before `XiniException`.
- `XiniValue.toString()` is the value as it stands in a file, such as `50` where it was `Int[int 50]`. Read a value
  through `text()` or its accessors.
- The JSON export writes a quantity or a size as `{"value": 254, "unit": "mm"}` where it wrote a number of base units
  or bytes. Read the two members, or convert with `value` and `unit`.
- The XINI export writes a redacted secret as `secret password: string = <redacted>` where it wrote `"***"`, and such
  a file does not load until the real value stands there. JSON exports still write `***`.
- A quantity or a size shows the unit it was written with: `1000g` stays `1000g` where 0.1.x showed `1kg`, and a
  changed value is saved in its old units, `2.5kg` where 0.1.x wrote `2500g`. Compare quantities by value, not by text.
- A size without a written unit prints `kB` where 0.1.x printed `KB`. A file saved that way needs a reader of 0.2.0.
- A function handle whose function changed its types fails with `XINI5013` where it failed with `XINI5005`; `tryEdit`
  returns the failure of a call through the transaction's handle; a host function that calls back into the
  configuration it is evaluating gets `IllegalStateException` where it got `XINI5011`. Compare the new code and read
  the result of `tryEdit`.
- A `char` passed to `set`, `define` or `XiniSymbols.builder()` is one-character text once the code is compiled
  again, where it was the number of the character. Pass `(int) c` for the number.
- Eleven enums that 0.1 documented as frozen are open, and `XiniValue` can gain subtypes in a minor release. Give
  every `switch` over them a `default` branch.
- `saveTo` into another directory refuses a file whose relative `#include` would not resolve there (`XINI4044`).
  Save beside the loaded file.
- The source lines of a diagnostic show a secret as the fixed `***`, and a report on a secret ends where it starts.
  A program that read the length of the secret from the span or the line has nothing to read any more.
- The Java classes of `xini-lsp` are internal. A program that used them depends on `xini`; an editor starts the
  server with `java -jar xini-lsp-<version>-all.jar`.

💻 **Command line and formatter**

- `xini format` and `xini migrate` end with status 5 where they ended with 1 for a file that has errors and does not
  load, and every command ends with 3 for a missing input where `check` and `export` ended with 2. A script that
  tests for one status tests for the new one.
- `xini migrate` with the input as its target is the refusal `XINI7154` with status 1, where it was `XINI7109`.
- The layout of the formatter can change in any 0.x release. Pin the XINI version that runs `format --check` in CI.

🖊️ **Editors**

- The IntelliJ plugin has the id `de.splatgames.aether.xini`. Uninstall the plugin with the former id
  `de.splatgames.aether.xini.intellij` before you install the one from the Marketplace.

### ✨ Added

📝 **Language**

- A file can ask for an unfinished language feature in its header with `#feature preview <name> for <release line>`
  or `#feature experimental <name> for <release line>`, such as `#feature preview units.nautical for 0.2`. The line
  names the release line it was written for, so a file meets no silent change when XINI moves on: another line is
  `XINI0224`, an unknown name `XINI0223` with a close name as help, and a line that does not have the four words names
  what is missing (`XINI0220`). A feature line stands in the header, outside conditional groups, once per name, and at
  most 32 times. This release ships no unfinished feature yet, so every request names an unknown feature for now.
  `#preview` stays reserved and its help shows the `#feature` line; in a file with `#xini 1.1`, a comment line
  `#experimental ...` warns that `#feature` was meant (`XINI0230`).
- A module can have several files. Its `module.xini` names the module with `#module` and lists its other files
  with `#include`; each of them says the same `#module` line. The files of a module see each other's names without
  `pub`, and every file of it offers its `pub` items to other files as `m::name`: functions, constants, types, enums,
  quantity types and their units, at keys, in scripts, when saving and in exports. An `impl` block may stand in any
  file of the module of its type, also behind a `use` of that type. A name declared in two files of one module is an
  error with both places (`XINI1133` for quantity types, `XINI2203` in scripts). A file that says `#module m` but is
  not listed by the module gets nothing of it.
- Files with `#xini 1.1` can document themselves: `///` lines describe the key, section, unit, unit member, script
  function or `#define` below them, and `//!` lines in the header describe the file. They change no value. Files with
  `#xini 1` or `#xini 1.0` and plain INI files are read as before; the error `XINI0029` at such a line now also says
  that documentation comments need `#xini 1.1`.
- A `///` line that documents nothing is the error `XINI0100`, a `//!` line below the header, behind a `///` line or
  inside an `#if` is `XINI0101`, and a `///` line above two unit members on one line is `XINI0102`.
- `xini check` checks documentation comments, and a host does so with `XiniLoader.Builder.checkDocumentation(true)`;
  an ordinary load does not. It warns about an unknown tag such as `@returns` (`XINI0123`), a tag given twice or in the
  wrong place (`XINI0124`), an example that does not begin with `#xini` (`XINI0125`), a link such as `[server.prot]`
  that names no key, section or module (`XINI0120`) or names more than one (`XINI0121`), and documentation beyond its
  limits (`XINI0126`). Documentation that repeats the value of a `secret` key is the error `XINI0127`. Links to script
  items are not resolved yet.
- The documentation check loads the examples in doc comments, as files beside the documented one that run nothing, at
  most 1,024 per check and no further one once they have read 16 MiB. An example that does not load is `XINI0125` with
  its errors listed as help lines, secret values masked, and so is one marked `fails=XINInnnn` that loads or fails with
  another code.
- A `pub` member whose doc links to a member of the same file that is not `pub` gets `XINI0122`, and a `///` line of
  script code that documents nothing, or a `//!` line in script code, gets `XINI0103`.
- `-W`, `-A`, `-D` and `-F` of `xini check` now set the levels of the documentation lints: `xini check -W missing-docs`
  reports a module without a file doc and every `pub` script member without a doc comment (`XINI0128`). A host sets
  the levels with the new `XiniLoader.Builder.lint(name, level)` and `XiniLintLevel`. `FORBID`, like `-F`, is an
  error that no later level lowers. Later releases may add levels and feature stages: a `switch` over
  `XiniLintLevel`, `XiniFeatureStage` or `FeatureStage.Stage` keeps a `default` branch. `FeatureStage`, its `Stage`
  and `XiniFeatureStage` are experimental, like the rest of the package `lifecycle` of `xini-syntax`.
- The language server and the IntelliJ plugin show the findings of the documentation check while you type, as the
  editor shows broken Javadoc in Java, and offer the quick fix "Change to `server.port`" on a link with a typo.
- The formatter indents documentation lines like the line they describe. When an edit through the Java API removes a key, its
  `///` lines go with it, whatever the comment policy says. The formatter leaves a unit list with a misplaced `///` line
  as it is.
- A key written with `secret` beside a section of the same path that is not secret, such as `secret db = 1` and `[db]`,
  gets the new warning `XINI1306`, also across files and in files of every version: the keys of the section stay
  readable in every export. Write `secret [db]` to mask them too. A build with `--werror` can fail because of it;
  `-A secret-key-section` switches it off.
- The standard library has two modules written in XINI: `xini:units` with the quantity types `Length`, `Mass`,
  `DataRate`, `ByteRate` and `Ratio`, and `xini:checks` with the functions `unprivileged`, `distinct_ports`,
  `ordered` and `non_empty` for `check` entries. Their numbers are `int`, so a key of another integer type is passed
  as `self.port.to<int>()`. Every type, unit and function is documented. A file at `#xini 1.1`
  includes them with `#include 'xini:units'` and `#include 'xini:checks'`. They come from the XINI jar and never
  from a file or the class path, and the audit lists them with their identity and no path. The scripts of
  `xini:checks` run under the same rules as those of any file: its own `#scripts allow`, capped by the host. A file
  at `#xini 1` gets `XINI1417` with the hint that the library needs `#xini 1.1`. An unknown module is `XINI1418`
  with "did you mean", an unknown prefix such as `acme:` is `XINI1419`, a malformed request such as `XINI:units` or
  a part such as `xini:units/length` is `XINI1420`, also under `#include?`. Including `xini:prelude` or another
  module that every file sees is the warning `XINI1422` (`-A prelude-include`). A module whose text no longer
  matches the hash compiled beside it fails with `XINI1421`: the XINI jar is damaged. The two modules count toward no
  load limit on files or bytes, and a host can lower the mode of one with `scriptsForModule("xini.checks", …)`.
- Files with `#xini 1.1` can write `#elifdef NAME` and `#elifndef NAME`. They mean exactly `#elif defined(NAME)` and
  `#elif !defined(NAME)`, and a name that is not a symbol name is the same error as after `#ifdef`. In a `#xini 1` file
  they stay reserved: `XINI0221`, whose help now also says "or declare `#xini 1.1`", also in a branch that is not
  active. Editors fold, grey out and
  navigate their branches like those of `#elif`, and completion offers them in `#xini 1.1` files.
- A size can be written with the SI unit `kB`, 1000 bytes, as in `500kB`, in a value, a script literal and in `n.kB`.
  `10kb` and `10Kb` suggest `10kB`.

📜 **Scripts**

- Later versions add variants to the script enum `Value`, such as one for dates. A `match` over a `Value` outside the
  standard library that names every variant of today but has no `_` or `Some(_)` arm gets the warning `XINI2409`
  (lint `missing-catch-all`), and so does a `let`, `for` or closure parameter pattern that takes every variant apart
  with `|`. The quick fix "Add a `_` arm that panics (todo())" is never certain and never the preferred
  one. `@allow("missing-catch-all")` on a function or other item silences the warning; a `match`
  written directly in `${ ... }` cannot carry it, so add the arm `_` there or move the `match` into a function with
  the attribute. `Other` is no permanent home for any type. The standard library marks such enums
  `#[non_exhaustive]`.
- `#xini 1.1` is accepted. In such a file every value has `to_string()` and `type_name()`. In a file with `#xini 1` or
  `#xini 1.0` the two methods stay unknown, and the error suggests raising the header. Raise
  the header when a script needs them.
- A file with `#xini 1.1` may use the names of built-in functions and of `Some`, `None`, `Ok` and `Err` for its own
  functions, constants and imports. The own name wins in the whole file, and `xini.prelude::clamp(x, 1, 8)` always means
  the built-in function. `use xini.prelude::clamp as limit;` gives it another name.
  - A name that a file both declares and imports is the error `XINI2203` at the `use`; rename the import with `as`.
  - An own `assert`, `fail`, `todo` or `unreachable` gets the new warning `XINI2814`. Silence it with
    `@allow("shadowed-check")` before the item or with `-A shadowed-check` on the command line.
  - In a file with `#xini 1` or `#xini 1.0` such a declaration is still `XINI2203`, now with the help to raise the
    header, and `xini.prelude::` is the new error `XINI0008`.
  - The same holds for types: a struct, an enum, an alias or an import may be named `List`, `Map`, `Result`, `Section`
    or `Value` in a script, and `xini.prelude::List<int>` always means the built-in type. The names of the primitive
    types, such as `int` and `string`, stay reserved.
  - The types of keys follow the same rule, also when the scripts of the file do not run. Beside an own `List`, the key
    `ports: List<int>` is the error `XINI1101`; write `ports: xini.prelude::List<int>`. A `unit` may have one of the
    five names too.
  - Messages, edits through the Java API and exports write `xini.prelude::List<int>` where the plain name means a type
    of the file. Such an export has the header `#xini 1.1`. When two types of one name come from two files, the message
    of `XINI2301` says which file declares which. At a key whose own type cannot stand there, `XINI1100` has the help to
    write `xini.prelude::List` or `xini.prelude::Map` for the built-in type.
  - A unit that the file declares wins over an imported one with the same name. Two units of the file with the same name
    are still ambiguous.
- An unknown name in a script comes with the name you probably meant, if that name works at that place: a local variable,
  a constant, a function, a field, a method, an enum variant or a constant of a type. For a misspelled local variable
  the extra warning about an unused variable is gone.
  - A key written without its section, such as `slots * 4`, gets the help to write `self.slots` or `root.slots`.
  - `null` and `nil` get the help that the empty value is `None`.
  - A missing import comes with the line to add, such as `use xini.time::parse_date;`, for functions, types and units of
    the library. An unknown module comes with the right one. When two modules fit, both are named.
  - In the library and on the command line, a script that is `secret` or reads a `secret` key gets none of these helps.
    The editor shows them.
- An error about a type says what to write instead, if XINI knows a way that works:
  - `.to<long>()`, `.to_string()` or `.parse<int>()` for a value of the wrong type, and the result type for a function
    that returns a value but declares none.
  - A comparison for a condition that is a number or a text, and `==` for an assignment inside a condition.
  - The help to remove the last `;` when it hides the value of a block.
- An error about a value, a type or an override says what to write instead as well:
  - A number without a unit at a `duration` or a `size` gets the help to write `5s` or `5MB`, and a misspelled unit
    such as `5minn` the question whether you meant `5min`. A wrong value at a `bool` gets the help to write `true` or
    `false`.
  - The message about the value of a key names the type as your file writes it, so `open: bool = ja` says "needs `bool`".
    Messages about scripts still say `boolean`.
  - `list<int>`, `[int]` and `map<string, int>` get the help to write `List<int>` or `Map<string, int>`.
  - `XINI1600` says in which file the key is `final` or needs `open`, and whether `override` is missing as well.
  - An unknown modifier, as in `port 80`, comes with the shape of a line. If the word is clearly a misspelled modifier, as
    in `overide port = 80`, the help asks whether you meant `override`. It asks only when the files of the load have no
    other syntax error and no other unknown word, and write neither `secret` nor a word close to it.
    An editor always asks and offers the change.
- A function or closure without its result is one error at its closing brace, `XINI2325` "missing return
  statement", no longer a mismatch of types on every line of the body. A wrong last expression is marked alone.
  The quick fix "Add 'return' statement" writes the line with a value of the declared type and selects the value, so
  that typing replaces it; where the last statement has the wanted type, "Return this value" is offered as well.
- A report about an expression or statement that goes over several lines marks one part of it, its operator,
  keyword or name, not all of its lines. This holds for the errors of a running script as well. In a file that writes
  `secret` such a mark begins where the expression begins.
- A report about a whole function or check of a section marks it up to its name, not its body, and `XINI2619` marks
  the capability, `clock`, not the whole path.
- The message for a wrong number of arguments writes "1 argument" and "2 arguments", for functions and for types.
- The warning `XINI2015` says how many scripts of the file will not run and points at the first one, or at its key when the
  value is secret; the editor always shows the script. Before, it pointed at the start of the entry.
- Interpolating a list, a struct or another value without a text form is still an error with `#xini 1.1`, and so are the
  forms of the standard library files: `#[...]` attributes, `where` clauses, generic declarations and declarations
  without a body.
- The symbol `xini.minor` is `1` in a file with `#xini 1.1`, so `#if xini.minor >= 1` changes its result when you
  raise the header.

☕ **The Java API**

- `XiniQuantity.amount()` and `XiniValue.Size.amount()` return a value as one exact amount in its written unit, the new
  record `XiniQuantity.Amount(BigDecimal value, String unit)`: `1.5kg` is 1.5 `kg`, `10MB` is 10 `MB`. It is the view
  the JSON export writes, and unlike `XiniQuantity.count()` it does not depend on the base unit of the type.
- `XiniCancelledException` (`XINI5014`): a load, reload or save that the token of `XiniHostOptions` cancels, or a
  save or staleness check interrupted while it waits for a file or writes one, throws this `XiniException`. The throwing and the `try` forms both throw it,
  nothing half-done is published, and the interrupt status stays set.
- Experimental API: `OriginKind.LIBRARY` marks a module of the standard library, which is never a write target, and
  `IncludeEdgeInfo.Failure.LIBRARY_DAMAGED` an include that failed the integrity check, with
  `UNKNOWN_LIBRARY_MODULE`, `MALFORMED_LIBRARY_REQUEST` and `UNKNOWN_PREFIX` for a refused prefixed include in an
  audit. All break an exhaustive `switch` over their enum; add a case for each.
- `bind(path, type, options)` binds a subsection with options.
- `get(path, new XiniTypeToken<List<List<Integer>>>() {})` and `find` read nested lists and maps, with an outer
  `Optional` for a key that may be absent. A mismatch names the element, such as `matrix[1][0]`, and a type that cannot
  be read, such as a wildcard, is refused when the token is made. Records bind nested `List` and `Map` components too.
- A `size` binds to a `long` or `Long` component, and to the elements of a `List<Long>` or `Map<String, Long>`, nested
  ones too, in bytes, as `getSize` reads it. A `long` inside the list or map of a `XiniTypeToken` reads a `size` in the
  same way; a single value, such as `getLong`, does not. A `duration` still needs a `Duration` component.
- `BindOptions.defaults().relaxedEnums()` binds `very-fast` and `Very_Fast` to `VERY_FAST`, as `lenient().getEnum`
  reads them. Without it, the error of such a binding now names this option instead of `lenient()`.
- `XiniSchema.scope("app")` checks only the keys below `app`, so `UnknownKeys.WARN` no longer reports the sections of
  a shared file that other parts of the application own.
- `Xini.loader().strictStrings()` makes `getString` and `findString` refuse a key declared with another type than
  `string`, such as `port: int`, with `XINI5001`. Undeclared text and `lenient().getString` are read as before. It is
  off unless you switch it on.
- Inside `edit`, `tx.function("pool.resize")` calls a `mut fn` as part of the edit: its writes are visible to the rest
  of the callback, the checks run once when the edit commits, and everything is published as one change of cause
  `EDIT`, or nothing on `rollback()`. A call that fails leaves the transaction as it was, and the callback can go on.
  A function of the host cannot change the transaction or call through it while such a call runs.
- A function handle tells with `isCurrent()` whether the function at its path still has the signature it was made
  for, and `renew()` gives a handle with the current one.
- `toMap(XiniExport.Computed)` and `toTree(XiniExport.Computed)` list a configuration without running its scripts:
  `OMIT` leaves computed keys out in every script mode, `SOURCE` shows each as its script, `${ ... }`, under script
  mode `text` or `allow`, and `EVALUATE` is `toMap()` and `toTree()`. A `secret` computed key stays `***` in all
  three.
- Source listings mask computed keys that read a secret. Under script mode `text` no script is analysed, so once a
  load declares anything `secret`, `SOURCE` shows every computed key of such a file as `***`. The flattened export
  with `Computed.SOURCE` writes `<redacted>` for them, as its `Secrets` option says.
- Not in this release: a flattened export does not carry functions, constants, structs or enums, so a key whose
  script names one is refused with `XINI4106`; the conformance cases for reloading such exports and for library
  presets in an export are not there yet either.
- A flattened export with `Computed.SOURCE` writes `#xini 1.1` when a script text comes from such a file. It refuses
  with `XINI4106` a script that reads `xini.minor` when the written header names another minor version, and a script
  whose `type_name()` names a type of a module, because the export writes no module name. It refuses a script that
  writes `List`, `Map`, `Result`, `Section` or `Value` without its path as a type when the written file declares a unit
  with that name; a word in a string or a comment, a key of that name and `xini.prelude::List` are fine.
- Experimental API: `XiniFile.versionMinor()` and `ExportDocument.versionMinor()` give the minor version. The new
  variants `ScriptReference.Minor` and `ScriptReference.BuiltInType` break an exhaustive `switch` over
  `ScriptReference`; add a case for each. `Minor` compares its `minor()` with the minor version of the file you write;
  `BuiltInType` names a built-in type that the script writes without its path, which the written file must not hide
  with a unit of the same name. `CheckType.isPrimitiveName` and `CheckType.name(Function, Predicate)` are experimental.
  
- The model tells a tool whether a file may set a key that another file has (`XiniModelQueries.OVERRIDE_OUTLOOK`),
  and `ActiveItems.excludesBranch` whether a branch and a place exclude each other.
- `XiniDocument.withText(String)` edits a document without a cancellation token, so an edit names no framework type.
- Members of `xini-syntax`, `xini-model` and `xini-script` that other XINI modules or the editor plugins use are now
  experimental API instead of internal: the library lexer and grammar entries, the library attribute, type parameter
  and `where` views, `FileEntries.chainPaths` and `writtenKeys`, `ModuleName.lookup`, the prefixed include failure,
  `XiniModelQueries.SCRIPTS_ASSUMED`, `XiniScriptQueries.CARET_TYPES` and `KEY_CHOICES`, `TypeChecker.mark` and
  `spansLines`, and the editor lookups of `ScriptScopes`.
- `XiniCancellation`, a cancellation token of XINI's own: `XiniHostOptions.cancelWhen(XiniCancellation)` sets it and
  `cancelledWhen()` reads it, so a host stops a load without naming a type of Aether Nodes. A lambda such as
  `stop::get` is a token. `XiniCancellation` and `XiniCancelledException` are stable. A token is asked often and
  possibly from several threads, so it answers fast and does not throw; an exception it throws all the same reaches
  the caller of the load, reload or save as the same object.
- `XiniDocument` is an experimental advanced API built on Aether Nodes, and its JavaDoc now says so: it gives the
  framework's syntax tree, source unit and diagnostics and takes the framework's cancellation token.
- New experimental API in the layer modules: `XiniLanguage.library()`, `ImplDeclView.constants()` and `receiver()`,
  `ParamListView.isMutSelf()`, `ScriptScopes.minor` and `implTarget`, `Lookup.item`, `CaretKey`, `KeyChoice`,
  `KeyPlace` and `CaretTypes`, and the library tree kinds `HASH`, `LIBRARY_ATTRIBUTE`, `TYPE_PARAM_LIST`,
  `TYPE_PARAM` and `WHERE_CLAUSE`.
- `SecretValues`, `SecretReports` and `ReservedModules`, experimental, take the place of the internal types
  `SecretPayloads`, `SecretSummaries` and `ScriptModuleNames`. Helper types that the modules of XINI share, among them
  the library documentation types, `MessageMasking`, `DocumentationCheck` and the name and diagnostic texts of
  `xini-script` and `xini-syntax`, are experimental instead of internal.

💻 **Command line and formatter**

- `xini export --computed evaluate|source|omit` chooses what happens to computed keys. The command line runs no script,
  so `source` reports `XINI4102` for each computed key, and with `--format json` it is refused with `XINI7111` before
  anything is written. `--computed omit` is `--omit-computed`.

🖊️ **Editors**

- A private item of another module looks like a private method in Java: it keeps its colour, the error is underlined,
  the hover shows its documentation, Ctrl+click goes to it, and the quick fix "Make 'name' pub" adds `pub` to its
  declaration. A name that a module lacks reads "cannot resolve function `name` in module `m`", with a similar name
  or the note that there is none, and the quick fix "Create function 'name' in module 'm'" adds it to the module.
- A module can be renamed from its `#module` line and from the module name in front of `::`; all files of the module
  and all paths to it change. Ctrl+click on the value of a key whose type is an enum goes to its variant. On a quantity
  such as `2g` it goes to the unit, over the digits too, where references, highlights and rename answer as well, and on a plain number or text it does nothing any more,
  where it used to offer the key twice.
- Completion suggests what may stand at the caret while you type: directives and the words after `#xini` and
  `#scripts`, the symbols of a condition with their origin, modifiers, `true` and `false` for a `bool`, and types,
  those of the file and its modules included. A header offers the sections, and a key line the keys that the included
  files have in this section and your file does not set yet, with `override` where the language asks for it. Behind a
  number stand the units of the key's type. The documentation of a type or key is shown beside the list.
  A key of a `bool` or of an enum lists its values as soon as you type `=` or the blank behind it.
  What you accept directly behind `=` or the `:` of a type stands with a blank in front of it.
- Beside `for`, `while`, `if`, `match`, `fn`, `struct`, `enum` and `impl`, completion offers the frame of the
  construct with the caret in its first gap, and a `match` with all its arms for a local whose type lists its cases.
  A frame is indented as your file is. An editor without snippets gets no frames, and behind `else` only `if` is
  offered.
- Completion works inside scripts. Behind a dot stand the fields, keys and methods of the value with their types, behind
  `::` the constants, variants, functions and units of a type or the public names of a module. At a free place your
  locals come first, then the names of the file, those of the language and the keywords, and what fits the expected
  type stands at the top of its group. A function writes its parentheses. A public name of an included file that you have
  not imported stands last and adds its `use` line. A number gets the units of the expected type.
  Every help of the editor answers in a script also while the file has no `#scripts allow` or sets `deny`: completion,
  signature help, hover, go to declaration, references, rename, highlights, colours, inlay hints, grey unused names and
  their removal. The editor runs no script, and the errors inside scripts are reported as before.
- While you write the arguments of a call in a script, the editor shows the signature of the function and marks the
  parameter you are at: for your own functions and methods, those of a section, `extern fn`, closures, enum variants and
  everything built in. The documentation of the function and of its parameters comes with it, and `max(1, ` already
  shows `int` instead of `T`.
- Completion in the path of an `#include` lists the folders and the `.xini` and `.ini` files of the workspace, files that
  are not saved yet included.
- Quick fixes at most mistakes: the missing `use`, `==` for `=`, a name that is nearly right, a conversion such as
  `.to<long>()`, the missing fields of a struct, the missing arms of a `match`, `override`, `let mut`, the result type of
  a function, a raw string for a Windows path, a forgotten `=`, `yes` for `true`, a cast with `as` whose conversion exists, a misspelt `#include`
  or `#define` in the header, a `#xini` line that is not the first one, a word without effect, and more. Where a change could break the file or one that includes
  it, there is no fix. A fix whose result is certain is preferred, and *Apply all safe fixes*, which IntelliJ IDEA does
  not offer, applies exactly these. A missing arm is added with `todo()`, which stops the script until you write it. Where a file has scripts and does not say whether they run, the editor offers to write `#scripts allow`; it
  never does so on its own, and the host still decides.
- *Remove …* at a grey name takes away the variable, function, method, constant or type that nothing uses, with its
  documentation and its attributes. Where the value of a variable can fail or do something, as a call, a calculation or
  a list element can, only the name goes and the value stays, and the title says so. The editor first checks the file
  without the name and offers the removal only when that changes no type and brings no new message, except that another
  name is unused then, in files of up to 4,000 lines. A parameter and a `pub` item are never removed, and *Apply all
  safe fixes* leaves all of these to you.
- A local variable whose value only goes back in the next statement, as in `let coins = kills * 25; return coins;`, gets
  a weak hint, and *Inline variable* turns that into `return kills * 25;`. There is no hint where a comment would be
  lost or where the written type of the variable decides the type of its value.
- *Inline variable* also stands at the name of any other local variable, behind `let`. It writes the value at every use,
  with brackets where it needs them, and is offered only when the script still gives the same. In IntelliJ IDEA it also
  stands under *Refactor | Inline* (`Ctrl+Alt+N`).
- A name that a script uses and nobody declares always gets fixes: create the local variable, parameter, constant, key
  or function, for a type the struct, enum, type alias or quantity type, and the missing variant, field or method of a
  type in the same file. The spelling decides the order, so `MAX_SPEED` begins with the constant. A similar name that
  exists stands above all of these, unless its type does not fit. The types come from the place, else the type is `int`. A variable that a loop or
  several branches write to is declared in front of them, and a comment stays with what it describes. A new variant
  also adds the arm that a `match` lacks then, a method that `string` does not have becomes a function that takes the
  value, and `Zed::new(1)` becomes `Zed { a: 1 }`.
- A literal that only its quotes or its decimal places keep from the declared type is changed to that type: `"5"` becomes
  `5`, `"true"` becomes `true`, and `5.0` becomes `5` for an `int`. A `required` key that no other file includes gets a
  value of its own instead.
- Statements that you select in a script can be put into an `if`, where that takes nothing from the lines behind them.
  In IntelliJ IDEA the entry stands in the list of *Alt+Enter* and under *Code | Surround With* (`Ctrl+Alt+T`), and the
  condition is selected so that you can type yours.
- An unknown type of a key gets the fix that fits its value: a similar type, a new enum for a word, a new quantity type
  for `5km`, and `int` for `1`, because a struct or an enum cannot hold a number.
- In a file of thousands of lines the first *Alt+Enter* shows more of its fixes at once: a check leaves out the plain
  keys that nothing else names. A type that is nearly the name of a public one in an included file gets that one first,
  and the title names the file.
- *Alt+Enter* knows more mistakes that people bring from other languages: `let` for `var`, `val` and `const` in a block,
  `Mode::Fast` for a lone `Fast`, a conversion for `n * 1.5`, `"n: \{n}\{m}"` for `"n: " + n + m`, `#` for one or all of
  several comment lines that begin with `//` outside scripts, and `long` for an `int` whose number is too large.
  *Surround with `if`* also takes whole statements directly in `${ }`.
- More fixes for *Alt+Enter*: add the missing argument or remove the one too many; give a declaration the type of its
  value; move a `unit` out of `script { }`; write `s` for `5sec`; remove a match arm that never runs or the second line
  of a key; use the key that a deprecation recommends; write `string` for `String`. The editor applies each in memory
  first, in files of up to 4,000 lines, and offers it only when the mistake is gone, no new one has come, and all other
  keys keep their modifiers and declared types. The first change is always checked, two more have half a second, and further
  ones a fifth of a second; the rest comes with the next request at the same place. New code
  contains `todo()` where you decide, for a value and for a body, and the first `todo()` is selected. A `unit` takes its
  comments along. Where another file
  of the workspace includes this one and names the key, function or constant, open or closed, a fix that would change
  what that file reads is not offered.
- *Rename* changes a function, constant, type, field, variant, method, parameter or local of a script, a quantity type or
  a unit in every file of the workspace that reads it, closed files included. The language server loads the changed files
  before it answers. If the new name would change what anything means, or a place cannot be judged, such as one in an
  inactive `#if` branch or behind an `#include` in one, nothing changes and the message names the place. Files are found
  by their `#include` lines, whatever they are called. Not searched are the folders `target`, `build`, `out` and
  `node_modules`, another Git checkout inside the workspace, and backups such as `base.xini.bak`: a file there that uses
  the name keeps the old one. A name written as text, such as the variant in `s == "Fast"`, is not changed either.
- *Rename* also changes a key, a section or a function of a section, in every file of the workspace that writes or reads
  it: overriding entries, headers, dotted keys and the paths in scripts. `self.has("port")` and a key in an INI file are
  named and stop the rename, also when the script holds the section in a variable or the INI file writes the path as
  `[server.http]`. Other texts that spell the name stay as they are, and the message names the first one. The new name
  may need quotes, as in `"max conn"`. Java code that reads the key by its name is not found; the editor reminds you to
  change the application too.
  In IntelliJ IDEA rename is *Shift+F6*.
  There, nothing is renamed when one of the files is read-only, in an excluded folder or not part of the project; a
  message names the file.
- *Rename* and *Find references* work on the symbol of a `#define`: they reach its `#define` and `#undef` lines, the
  conditions, values such as `${SLOW}` and the scripts of that file. A symbol does not cross an `#include`, so other
  files stay as they are. A symbol that only the application or XINI sets cannot be renamed, and neither can one that a
  script reads in an inactive `#if` branch, because the name may mean something else there.
- *Reformat Code* in IntelliJ IDEA lays out a XINI file; until now it always said the file was formatted already. It
  works for the whole file and for selected lines, in the dialog, for folders, before a commit and on save, where XINI
  is in the list of file types under *Tools | Actions on Save*, with the indentation of your code style and of
  `.editorconfig`. Undo takes one step and the caret stays at its text. Where a syntax error keeps lines as they are, a
  message names its line, and before a commit a notification names the file. A selection changes only the selected lines
  in every editor, and a line beside them where a line break or a comma moves between the two. Scripts are laid out
  whether `#scripts` allows them to run or not; where it does not, a script with an error stays as it is and the others
  are laid out. A `#xini` line with only blanks in front of it moves to the start of the file.
- Inlay hints in scripts: a number, text or `true` in a call shows the name of its parameter, `spawn(count: 3, loud: true)`,
  and a `let` shows its type where the value does not say it. Functions with one parameter and those of the language
  show no names. A third kind shows an amount in the base unit, `5minute = 6000 t`, and is off by default. The settings
  `xini.inlayHints.parameterNames` (`literals`, `all`, `off`), `xini.inlayHints.types` and `xini.inlayHints.units`
  switch each kind in VS Code and other clients that send settings. The hints do not depend on `#scripts`.
- The VS Code extension sends its `xini` settings to the server, at the start and after each change. The new setting
  `xini.symbols` defines symbols for the `#if` branches in the editor; a `#define` in the file wins.
- The IntelliJ plugin is on the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37502-xini), so the IDE
  installs and updates it.
- *Go to definition* on a built-in function, method, constant or type opens the part of the XINI library that declares
  it. The declarations open as read-only documents, with colours, documentation on hover, folding and *Go to
  definition*.
- IntelliJ IDEA lists the modules of the XINI library under *External Libraries*, where you can browse their sources.
- IntelliJ IDEA shows the `///` comments in scripts and all documentation comments of the XINI library as formatted text,
  with its own icon beside the comment, *Toggle Rendered View* and the setting *Render documentation comments*. Tags
  such as `@param`, `@author` and `@since` become sections, and names in the library lead to their declarations.
- Names in documentation comments are references, as `{@link}` and `@see` are in Java: `[Weight]`, `[List::push]`,
  `[server.port]` or `@see Weight`, in your own files and in the XINI library. They are links in the documentation that
  an editor shows, *Go to declaration* and Ctrl+click follow them in the comment, *Find usages* lists them, and a
  rename changes them. A name that refers to nothing stays plain text. IntelliJ IDEA gives them their own colour,
  which falls back to the colour of `{@link}`.
- In files with `#xini 1.1`, hovering a documented key, section, unit, function or `#define` shows its `///` text with
  `@author` and `@since`, and hovering the name of a module, `xini.prelude` included, shows the `//!` text of
  its file. IntelliJ IDEA has the rendered view for both. Only web and mail addresses become links, and an image is
  shown as a link.
- Documentation comments have the colour of documentation. IntelliJ IDEA has the entry *Documentation comment* for them
  under *Color Scheme | XINI*.
- The documentation of a name begins with the module, section, type or script that holds it and its declaration in the
  colours of the language, without a word such as "function" in front of it. Below stand your documentation comment and
  then the facts with a label each: the parameters, the result, the value, the type when the
  file does not write it, the units and what the entry overrides. A long declaration has one parameter on each line.
  Other editors can ask the language server for the same parts as data with the request `xini/documentation`, which the
  capability `experimental.xiniDocumentation` announces.
- Hovering a built-in name shows its declaration, its documentation, its cost and the XINI version that added it. Types
  behind a key, such as `port: u16`, answer too, also in files without scripts.
- The documentation of the XINI library names its authors. Hovering a library module, such as `clock` in
  `extern clock;`, shows what the module is for, who wrote it and the XINI version that added it.
- Symbols answer wherever conditions and values read them, such as `FAST` in `#ifdef FAST` or `${FAST}`: hovering shows
  the value and where it comes from, *Go to definition* opens the `#define` that is in force there. For a
  symbol that the host sets, hovering shows its value and says so.
- More places explain themselves on hover: the words `#xini`, `#scripts` with the effective mode, `#define` and
  `override` with the definition it overrides, also before a function or a section, the other directive words, `@allow` with what it silences, the wildcard `_`, and built-in units with
  their factor, such as `1 h = 60 min`. *Go to definition* follows `override` to the overridden key, a built-in unit to
  its type in the library and the module name in a type such as `shop.base::Wait` to its `#module` line.
- VS Code shows above a key how many entries it overrides and how many override it, such as `overridden by 2`, from all
  files of the workspace. A click opens the place or a list. Other editors can ask the language server with the request
  `xini/keyOverrides`, which the capability `experimental.xiniKeyOverrides` announces.
- Names that nothing uses are grey: variables, functions, methods, constants, types, imports and parameters. Names that
  begin with `_` and the `pub` items of a module keep their colour.
  `@allow("unused")` before an item keeps it and everything inside it from being grey or warned about in the editor.
  The parameters of `open` and `override` functions keep their colour.
  In a file with an error, a constant, function or type is grey when its name stands nowhere else in the file.
- IntelliJ IDEA marks problems as in Java. A name, type, key, unit or included file that is not found has the colour of
  an unknown symbol, a straight red underline in the usual colour schemes, and only real mistakes have the wavy line. A
  `final` that says nothing, a second `#include` of the same file and a `match` arm that never runs are grey, and a
  deprecated key is struck through where a script reads it or a file overrides it.
- The tooltip of a problem in IntelliJ IDEA reads like one of Java: a sentence with the names as code, the needed and the
  found type below each other, a help on a line of its own, other places as links and the code small and grey at the end.
- IntelliJ IDEA colours a built-in type such as `int` behind a colon or an arrow without the server, also in the
  examples of a documentation.
- Built-in names have their own colour in scripts, so they differ from functions the file declares itself.
- Fields, methods, variants, local variables and modules in scripts answer: hovering shows the type or the signature,
  *Go to definition* opens the declaration, and *Find usages* lists every use, also across files and in files that are
  not open. Uses in an `#if` branch that is not active count too, and so do uses in a value that a later line of the
  file replaces. When a file cannot be read or the workspace is too large to search all of it, you get what was found.
  Other editors can ask with the request `xini/uses`, whose answer says whether a use may be missing and why.
- A type of the file that has the name of a built-in type, such as `List`, has the colour, the hover text and the
  definition of the file's own type. At a declaration, an import or a unit with the name of something in the library, the
  hint `XINI7205` says so and shows the path of the one in the library. A name that the file rejected, such as an import
  of an item without `pub`, has no hint.
- Fields of structs and enum variants have a colour entry of their own, so a colour scheme can tell them from keys.
- *Go to Declaration* in IntelliJ IDEA works in both directions, as in Java: from a use to the declaration, and on the
  declared name itself to its uses, also in files that are not open. One use opens at once. Asked right after a file is
  opened, it waits for the language server. When uses may be missing, a message says why, and the *Find* window lists
  uses in inactive branches in a group of their own.
- Typing in IntelliJ IDEA works as in Java. Comment actions write `;` in data and `//` or `/* */` in scripts. Brackets and
  quotes close themselves, and a third quote opens a text block. Enter indents between brackets and continues comments,
  and a closing bracket moves below the line that it closes. Backspace takes a pair back, and lines pasted into a comment
  stay in the comment. In front of a `{` or a statement that slipped to a deeper line, Backspace first goes back to the
  indentation of the line above and then joins the two lines. Behind a line comment and in a text block it joins
  nothing and removes one character at a time.
- In IntelliJ IDEA lines within brackets take their place on Enter, on paste and with *Auto-Indent Lines*, also in a file
  with mistakes and without the language server. Enter splits a string in a script and closes a `/*` comment or a block
  that has text behind its `{`. *Complete Current Statement* (*Ctrl+Shift+Enter*) adds missing brackets, the block behind
  `fn`, `if` or `while`, and the `;` at the end.
- *Find references* tells the user in every editor why uses may be missing, for example when more files use the name than
  one search reads. The search itself still answers with what it found.
- Quick fixes follow a closed included file that changed on the disk without a notice to the server. They are checked
  against what the disk has now, also for a file outside of the workspace. A message that no longer holds has no fix.
  The request `xini/readAgain` reads such files again and sends the new messages.
- IntelliJ IDEA knows the structure of XINI files: the plugin reads them with XINI's own parser. Problems and navigation
  still come from the language server.
- *Extend Selection* in IntelliJ IDEA grows from a name over the expression, the statement and the block to the whole
  function, key or section, and then takes the comments above it. It works before the language server has started.
- *Move Statement Up* and *Move Statement Down* in IntelliJ IDEA move a whole key, section, function or statement with
  its comments and attributes. Nothing happens where the move would change what the file means, so a key never leaves
  its section; *Move Line Up* and *Move Line Down* still take a line over a header. A blank line moves past the whole
  declaration beside it, and several carets move as one block or not at all.
- The structure view, the breadcrumbs and the sticky lines in IntelliJ IDEA show the functions and types in scripts, and
  the condition of an `#if` branch in grey behind what stands in it. They are there before the language server has
  started, and files of the XINI library have them too.
- Functions, types and the blocks in functions fold in IntelliJ IDEA too, and a folded function or type keeps its first
  line.
- IntelliJ IDEA highlights the name at the caret wherever the file uses it.
- IntelliJ IDEA colours keys, sections, values, comments and keywords as soon as a file opens and while you type, also
  without the language server. The server adds the colours of names in scripts, types and units.
- IntelliJ IDEA shows an icon beside a key that overrides an entry of another place and beside a key that is overridden,
  from all files of the project. A click opens the other place, or a list when there are several. The icons can be
  switched off under *Settings | Editor | General | Gutter Icons*.
- *Go to Super* (`Ctrl+U`) in IntelliJ IDEA leads from a key to the entry it overrides.
- IntelliJ IDEA opens the completion list by itself while you type, and again after you choose a folder in the path of an
  `#include`. One *Undo* takes back all that a suggestion has written, its `use` line included.
- In IntelliJ IDEA, *Tab* in the completion list replaces the whole rest of a name, also behind a hyphen. A space or `=`
  accepts no suggestion, so a new key stays as you type it. *Enter* starts a new line when the word is already complete, as
  in `size: int`, and when the list opened by itself and you have typed nothing for it, as behind `flag: bool =` or
  an opening bracket. Choose a suggestion with the arrow keys to accept it with *Enter* there. Behind `.`, `::` and in a
  path *Enter* accepts the first suggestion.
- A typed `{`, `(` or `[` in IntelliJ IDEA gets its closing bracket in unfinished files too, also when values with
  `${ }` follow the script. *Enter* behind a `{` without a closing bracket adds it.
- Editors that use the language server also highlight the symbols of the preprocessor, where `#define` and `#undef`
  name them and where conditions test them.

### 🔄 Changed

📝 **Language**

- A `#feature` line naming a feature that has become stable or deprecated is the warning `XINI0227` instead of an
  error, for the running release line and for every older one, whatever its stage word. A configuration file written
  while the feature was unfinished keeps loading after the library is upgraded. The message says whether the feature
  is stable or deprecated and names the successor of a deprecated one. An older line stays the error `XINI0224` while
  the feature is still preview or experimental and once it is withdrawn or removed, and a newer line always does. The
  lint `stable-feature` sets the level of the warning on the command line (`-A`, `-W`, `-D`, `-F`) and in a query
  evaluator's diagnostic policy; `XiniLoader.Builder.lint` takes only the lints of the documentation check.
- An existing `#xini 1` file whose value is exactly the bare text `<redacted>` no longer loads: it is the error
  `XINI1033`, where 0.1.1 read it as text. Quote it, as in `user = "<redacted>"`, to keep it as text. A value that
  only contains the word, such as `<redacted> later`, is unchanged.
- A size written in `KB` still means 1000 bytes, but warns with `XINI1034` (lint `decimal-kilobyte`): "`KB` means 1000
  bytes here; write `KiB` for 1024 or `kB` for 1000", because many frameworks read `KB` as 1024. `MB`, `GB`, `TB`
  and `PB` are SI spellings and do not warn. The command line turns it off with `--allow decimal-kilobyte` and makes
  it an error with `--deny decimal-kilobyte`. The help that suggested `1KB` for `1kB` is gone, and completion marks
  `KB` as discouraged.
- `kB` is a unit of `size` now, so a quantity type that declares a unit named `kB` no longer loads; rename the unit.
- A line between the brackets of a list, map or unit declaration that starts with `#if`, `#ifdef`, `#ifndef`, `#elif`,
  `#elifdef`, `#elifndef`, `#else` or `#endif` was read as a comment, so a condition written there left nothing out.
  It is the error `XINI1717`, in a branch that is left out too; write a blank behind the `#` to keep it as a comment.
  Lines with other directive names stay comments. A list or map of a conditional group that lacks its closing bracket
  now ends before the next `#elif`, `#else` or `#endif`.
- `#elifdef` and `#elifndef` in a branch of a `#xini 1` file that is not active were the warning `XINI1716`, and the
  lines behind them were silently left out. They are the error `XINI0221` now.
- A `#feature` line in a conditional group that is not active was the warning `XINI1716` and is now an error,
  `XINI0211` in the header and `XINI0210` behind it, as a `#scripts` line is. Remove the line or move it into the
  header, outside the group.
- The messages you meet most often name your mistake in plain words, in the editors and on the command line:
  "`cuont` is not defined", "`8080` is a string, but `port` needs `int`", "variable `x` is never used", "`x` cannot be
  changed: it is declared without `mut`", "missing `:` or `=` before the key". No code changed. Code that compares
  message texts needs the new ones.
- A forgotten `}` or `]` no longer takes the rest of the file with it. The list, map, block or script ends before the
  line that can only be a new section, key or item, the missing bracket is reported there, and everything behind it keeps
  its meaning, its colours and its names. A file that loads is read exactly as before, and a file with an unclosed
  bracket in a conditional branch keeps its error. The formatter keeps the list, map or script without its bracket as
  it is and formats the rest. Where another layout would change what lines mean, it keeps those lines, or the whole
  file.
- An expression inside a text whose bracket or quote is missing, as in `"\{name"`, is an error in a conditional branch
  that is left out too, like every other unclosed bracket.
- `#pragma` and `#once` are reported as `XINI0242` "`#pragma` is not a XINI directive" instead of `XINI0221`, with the
  same help: every file is loaded once per load graph, so no guard is needed.

📜 **Scripts**

- A `match` over `Value` that lists all eleven variants without a catch-all arm, which 0.1.x accepted silently, now
  warns with `XINI2409`; add `_ => ...` or `Some(_) => ...` to keep it working when `Value` gains variants.
- A missing `;`, `)`, `]`, `}`, `{` or body is reported at the end of the line it is missing on, no longer at the next
  item or statement. A script with several forgotten semicolons gets one error for each and none for what follows, and a
  quick fix adds the `;`. It counts as certain only where nothing else can be meant.
- A forgotten `{` in a script costs only its block: the function, `struct` or `if` that lacks it keeps its name and its
  contents, and everything behind the block is read as before.
- A function whose parameter list lacks its `(` or `)` keeps its parameters, so its calls give no errors any more. It
  has one error, which names the bracket. In a header over several lines the quick fix writes the `)` before `->`, `=`
  or `{`, so that the header does not end too early.
- A forgotten `]` or `)` before a `let` on the next line, or before the `=>` of a `match` arm, gives an error at its place
  and no others behind it. A block that lacks its `{` and begins with a minus sign has one error as well.
- The script words `async`, `await`, `try`, `catch`, `throw` and `yield` are no longer "reserved for a later version"
  (`XINI2105`): they are `XINI2106`, and the help says what to write instead, such as "errors are values: `?` passes
  an `Err` on, `match` handles it" for `try`. The words stay errors in every language version. Code that matches
  `XINI2105` for them sees `XINI2106`.
- A word that is not a name behind a dot, as in `self.type` or `self.class`, is answered with the quoted segment that
  reads a key of that name, `write self."type"`, for keywords and the words above as well, not only for reserved words.
- An attribute written `#[...]` or `#![...]` inside a script is reported as a reserved attribute (`XINI0052`) over the
  whole attribute, like outside a script, and no longer as a number sign (`XINI2004`). The item behind it is read
  normally, so no follow-up errors appear. A single `#` in a script is still `XINI2004`.
- In a `#xini 1.1` file the script words `priv`, `crate` and `static` are no longer "reserved for a later version"
  (`XINI2105`) but `XINI2106`, with a help that says what to write instead: items are private unless marked `pub`,
  a named file is the unit instead of a crate, and `const` declares a constant. In a `#xini 1` file they stay
  `XINI2105`.

☕ **The Java API**

- A key or sub-section that no record component binds, `XINI5053`, is an error by default, so `config.bind("s",
  Server.class)` fails on a typo such as `prot = 2` next to `port` instead of binding without a word. `tryBind`
  returns the same error with the rest of the result. Where extra keys are intended, bind with
  `BindOptions.defaults().ignoreUnknownKeys()`, or with the new `warnUnknownKeys()` to keep them as warnings in the
  result of `tryBind`. `BindOptions.defaults().isStrict()` is now `true`. A record codec from `XiniCodecs.recordOf`
  follows the unknown-key option of the bind it runs in, and `get` or `find` with a record class, which take no
  options, report unknown keys as errors too. `BindOptions.toString()` names the enum option.
- A relative `#include` is resolved only where the including file lives: a file on disk takes its includes from the
  disk, a file of a memory set from that set, a class-path file through its own class loader below its own prefix.
  0.1.x asked every other member of the loader in turn, so a deleted or misspelled local file was silently replaced
  by a class-path or memory file of the same name, and `#include?` no longer skipped it. A missing include is now
  `XINI1403` naming the path, and `#include?` skips it. Each file is read from the member that resolved it.
- Text loaded through `XiniSource.text`, `bytes` or `stream` has no place of its own. Its relative includes resolve
  only when the loader has exactly one place for them: one memory set, one class-path member or one host resolver;
  the disk never answers them. With several, each of its includes, `#include?` as well, is the new error `XINI1423`.
  A host whose files took defaults from several members loads the root from the member it belongs to, with
  `XiniSource.file`, `resource` or `memory`, or supplies one host resolver that implements the search it wants.
  `XiniResolvers.standalone` creates such a text member for a hand-built chain.
- Host resolvers answer the includes of the files that no memory set, class-path member or disk root of the loader
  has, whatever the scheme of their identities. Two members that supply a file of the same identity in one load are
  `XINI1423` rather than one silently standing in for the other. Absolute includes and `xini:` modules are unchanged.
- **Breaking for JSON consumers:** the JSON export, `XiniExport.json()` and `xini export --format json`, writes a
  value with a unit, a quantity or a size, as an object of its exact amount and its written unit, always `value`
  before `unit`, where it wrote a number of base units or bytes. `w: Length = 254mm` was `"w": 254000000` and is
  `"w": {"value": 254, "unit": "mm"}`; `s: size = 10MB` was `"s": 10000000` and is `"s": {"value": 10, "unit": "MB"}`;
  `1.5kg` is `{"value": 1.5, "unit": "kg"}`. JSON has no whole amounts in several units, so a value written in several units is one amount in the largest of
  them that gives a readable amount: `1minute30sec` is `{"value": 1.5, "unit": "minute"}`. Where no written unit gives
  one, as for `1m1inch`, the object names the canonical unit of the type.
  A value computed without a written unit counts in the unit its text shows, a size of 2000 bytes in `kB`. Quantities
  and sizes in lists and maps are such objects; durations and periods stay ISO-8601 strings. Integers above 2^53 stay
  exact JSON numbers; the documentation now says that readers which parse numbers as doubles round them.
- The text of a quantity or a size whose written units cannot spell a changed count with whole amounts is one amount
  with a fraction in its written unit where it was the largest unit that divides the count: `1.5ft` was `18inch` and
  is `1.5ft`, `1.50kg` was `1500g` and is `1.5kg`, `1.5KiB` was `1536B` and is `1.5KiB`. The flattened XINI
  export follows the text, and the amount of the JSON export names the same units, so the JSON export of a flattened
  file equals that of its source: a unit whose part is zero is left out of both, and zero is written in the smallest
  written unit. The built-in `duration` follows its own rule in both exports: the flattened export writes it in
  the largest unit that divides it, `1.5h` as `90min`, and the JSON export as an ISO-8601 string. Unchanged literals
  still save byte for byte.
- `xini export --format xini` and a flattened export with `XiniExport.Secrets.REDACT` write a secret key as
  `secret password: string = <redacted>`, where they wrote `secret password = "***"`. The key keeps its declared type
  when the flattened file can name it: a built-in type, a quantity type the file declares, and lists, maps and
  optionals of them; a key of a type that a script declares, such as a `struct` or an `enum`, is written without one.
  The placeholder `<redacted>` never loads: a XINI file that holds it as a bare value is refused with the new error
  `XINI1033` "value redacted by an export" at the placeholder, so an export used as a configuration no longer runs with
  `***` as the password. Put the real value in its place. The quoted string `"<redacted>"` and a value read at INI
  level stay text; JSON exports still show `***`. Saving a change, `xini migrate` and every other writer quote a real
  string `<redacted>`.
- A size that has no written unit is printed in `kB` where 0.1.x printed `KB`: `XiniValue.ofSize(1000)` shows `1kB`,
  a script's `to_string()` and output give `1kB` for `1000B + 0B`, and a store save or an export writes `1kB` for a
  size set from a plain count. A value written in the file keeps its own spelling. A 0.1.x reader reads such a `1kB`
  as text on a key without a type and reports `XINI1102` on a `size` key, so a file written this way needs 0.2.0.
- A cancelled load, reload or save throws `XiniCancelledException`, a `XiniException`, instead of the framework's
  `CancelledException`; the framework's exception is its cause. Code that caught `CancelledException` from a facade
  method catches `XiniCancelledException` now. A `catch (XiniException)` that reports a broken configuration now
  catches cancellations as well; check for `XiniCancelledException` or the code `XINI5014` first.
- A quantity or size is shown in the unit it was written or created with while that unit divides the count:
  `XiniQuantity.text()`, `toString()` and `unit()`, exports and canonical text show `1000g` for a value read or made
  as `1000g`, where 0.1.x showed `1kg`, and `of(type, 10, "inch")` shows `10inch`. A compound literal keeps its units
  when they spell the count. A value made from a plain count still uses the largest unit that holds it exactly.
  Equality is unchanged, so equal quantities can show different texts.
- Saving a changed quantity or size over an old literal keeps the old units with a short fraction where needed:
  `1.5kg` set to 2500 g is saved as `2.5kg` and `10MB` set to 2.5 MB as `2.5MB`, where 0.1.x wrote `2500g` and
  `2500KB`. The old units are used as whole amounts first, so `1minute30sec` set to 1820 ticks is saved as
  `1minute31sec`; otherwise as one amount in the largest old unit in which it is at least 1 and has at most three
  digits after the point, or as many as the old literal had. An amount below 1 is written only where the old literal
  had one, so `0.5kg` set to 250 g is saved as `0.25kg`. Otherwise the largest unit that divides the value is used
  as before, so `1kg` set to 1 g is saved as `1g`, not `0.001kg`. A value set with a unit of its own, such as `3lb`,
  keeps that unit, also over an old literal with digit groups: the groups of `1_000kg` are kept only in a literal in
  the old units. Setting a quantity equal to the old one in another unit changes nothing, since equality is by
  amount. The rule holds for each direct element of a list and each value of a map, of quantities and of sizes, in
  every layout the save keeps: an element is matched with the old element at its position, a map value with the old
  value of its key. A list or map on one line is written again with one space after each comma and none inside the
  brackets; an element in a nested list or map, a map value under a new key and a list the save cannot split are
  written in the largest unit that divides them. A size in a file without a header keeps its unit the same way. The
  built-in `duration` keeps its unit only when it divides the new value, so `90s` is never saved as `1.5min`. Text
  and JSON export follow the same rule for a value read from a file. An unchanged value still saves byte for byte.
- Every public enum of the API states in its documentation whether it is open or closed. An open enum may gain
  constants in a later minor version, so a `switch` over it keeps a `default` branch; a closed enum keeps its
  constants, and adding one is a major change. `XiniLevel` and `XiniDiagnostic.Severity` are closed, every other
  public enum is open, among them `XiniScriptDeniedException.Reason`, `XiniAudit.Outcome`, `XiniAudit.Kind`,
  `XiniSaveResult.Status`, `WriteOutcome.Status`, `WriteOutcome.Failure`, `IncludeEdgeInfo.Failure` and the code
  enums of each module. Compatibility note: 0.1 documented thirteen enums as frozen. Eleven of them are open now:
  `ScriptMode`, `XiniValueKind`, `UnknownKeys`, `XiniProfile`, `XiniWritability`, `XiniSaveOptions.CommentRemoval`,
  `XiniSaveOptions.Conflict`, `XiniExport.Computed`, `XiniExport.Order`, `XiniExport.Secrets` and
  `XiniExport.VolatileValues`; an exhaustive `switch` over one of them needs a `default` branch to survive a later
  minor version. `XiniLevel` and `XiniDiagnostic.Severity` stay closed. The default of `XiniExport.Secrets` stays
  `REDACT`, and a new constant never reveals more than `REDACT` unless its name says so.
- A minor release can add permitted subtypes to `XiniValue`, so a `switch` over a value needs a `default` branch.
- Stable API is now held to its word: every build of a pull request and of a release compares each published module
  with the last release, 0.1.1, and fails on a binary or source incompatible change of API that is not marked
  experimental or internal. Code that uses only stable API of 0.1.1 compiles and links against 0.2.0 unchanged. It does not
  behave the same in every case: the section "Breaking changes" lists where stable API, the file format and the
  command line act differently.
- The source lines of a diagnostic show every secret value as the fixed placeholder `***`, whatever its length or
  its characters, in every rendering of the library and the command line. A secret replaced character by character
  showed its length. A report on a secret names the line and column where its value begins, and its end is its start,
  also in JSON and SARIF. A secret over several lines is shown as one placeholder on its first line; the lines behind
  it keep the numbers of the file, so their numbers still show how many lines it spans, and nothing else does. The
  language server shows the file as it is.
- `XiniQuantity.count()` is documented as a count in the base unit of the type, which for a quantity type of the
  standard library can change in a minor release; `text()` and `toUnit` are the stable view.
- A call through a function handle whose function changed its parameter or result types fails with the new code
  `XINI5013`, which names both signatures, instead of `XINI5005` "is not a function". Code that catches
  `XiniTypeException` keeps working; code that compares the code needs `XINI5013`. A changed body or a renamed
  parameter keeps the handle working.
- A failure of a call through a transaction's handle, of a pure `fn` too, that leaves the callback is now returned by
  `tryEdit` as its result instead of being thrown.
- A function of the host that calls a function while its own thread evaluates the configuration gets
  `IllegalStateException` instead of the internal error `XINI5011`.
- A handle of the configuration that calls a `mut fn` inside `edit` is still refused with `IllegalStateException`; the
  message now names `tx.function(path)`. A `mut fn` called through the transaction's handle, refused before, now runs.
- `toString()` of a `XiniValue` is the value as it would stand in a file: `50`, `"a"`, `[1, 2]`, `{ a = 1 }`, `5s`,
  `64MiB`, cut after 256 characters, where it used to be a description such as `Int[int 50]`. A secret is still `***`,
  and a script shows its length and place, `${ <23 characters at a.xini:6:12> }`, never its
  source. Code that parsed the old form has to read the value through `text()` or its accessors instead.
- A map is written `{ a = 1 }`, with a space inside its braces as `xini format` writes it, wherever XINI produces the
  text itself: `text()` of a map value and of the lists and structs that hold one, unless the value keeps the spelling
  of its file, `toString()` and the values of script results.
- A loaded file needs less memory, most of all when it defines the same keys many times.

💻 **Command line and formatter**

- Every `xini` command now uses one exit status table: 0 success, 1 the command's findings, 2 usage or no file
  found, 3 a missing or unreadable file, 4 an internal error, 5 a file that has errors and does not load, 130
  cancelled. `xini format` and `xini format --check` end with 5 instead of 1 for a file that has a syntax error,
  cannot be decoded, is too large or is refused by the formatter, so 1 from `format --check` means only that a file
  would change. `xini migrate` ends with 5 instead of 1 when the file does not load at INI level (`XINI7151`); a
  refusal because the file already is XINI or the target exists stays 1. `xini migrate -o app.ini app.ini`, a target
  that is the input, is now the refusal `XINI7154` with status 1 instead of `XINI7109`, which keeps meaning a file
  that could not be written, with status 3. A file the formatter refuses (`XINI7005`) is now reported with its first
  load error before the refusal. When a host that runs `xini format` in its own process interrupts it after a missing file, it ends with 3
  instead of 130; *Ctrl+C* in a shell ends every command with 130. `check` and `export` change only for a missing input, which is
  status 3 where it was 2; `explain` keeps its statuses. The help of every
  command lists them. A script that treats any non-zero status of `format` or `migrate` as failure needs no
  change; one that tests for 1 accepts 5 as well.
- An operand a command does not take is a usage error with status 2 in every command: `xini format` ends with 2
  instead of 3 for a file outside the working directory and for a named pipe or another special file, and
  `xini migrate` ends with 2 instead of 3 for a named pipe, now reported as `XINI7107`. A missing file beside such an
  operand ends `check` and `export` with 3 instead of 2, as it ends `format`. `xini check -` and `xini export -`
  say that standard input is not read (`XINI7107`) instead of that the input `-` does not exist. A failure that no
  command expects ends `format`, `migrate` and the other commands with status 4 and one line that names the failure
  without its message, where `format` and `migrate` printed a stack trace and ended with 1.
- A missing input ends every command with status 3, where `check` and `export` ended with 2. A directory without a file
  to format ends `format` with status 2, as it already ended `check`.
- `xini format`, its `--help` and `XiniFormatter` say that the layout may change in any 0.x release; pin the XINI
  version that runs `format --check` in CI. The layout becomes stable with 1.0.
- A report with shortened messages, which you get for a failed load of a file that may contain a `secret`, ends with a
  note that says so and points to the editor. The output of `--diagnostic-format short` has no notes, so it has not
  this one either.
- More spellings of the word `secret` count for shortened messages, so a report can be shorter than before.

🖊️ **Editors**

- `xini-lsp` is documented as a server, not a Java library. The start command
  `java -jar xini-lsp-<version>-all.jar [--stdio|--socket=PORT]` and the standard Language Server Protocol are stable;
  the custom `xini/...` methods are experimental until 1.0. Its Java classes are internal: `XiniLanguageFeatures`, the
  builders and constants of `XiniServer` and the code enum `XiniLspCodes` are marked `@ApiStatus.Internal` and may
  change in any release, while the codes `XINI7200` to `XINI7299` stay stable. The main method of `XiniServer` stays
  the entry point, and the main method of `LibraryExport` becomes the second one. The 0.1.1 API
  of the module was experimental, so nothing that was promised is taken away; code that used it depends on `xini`
  instead.
- Quick fixes have short titles of one form with the name in them, such as "Remove unused function 'idle'" and
  "Declare with 'let mut'".
- Quick fixes add a missing `{`, `}`, `]`, `(` or `)` in a script, and the missing bracket of a list, a map or a computed
  value `${ }`, where its place is clear. The bracket of a block or list over several lines gets its own line, as deep as
  the line that opens it.
- The language server answers faster after an edit. It keeps what it knows about a file and its includes and computes
  only what the edit changed.
- IntelliJ IDEA checks the spelling in XINI files only in comments, no longer in keys, values and scripts.
- IntelliJ IDEA no longer underlines the path of an `#include` permanently and shows no tooltip for it. `Ctrl`+click and
  *Go to definition* still open the file.
- The language server shows every diagnostic in full, also in a file that may contain a `secret`. Its log holds no value
  of the file.
- The IntelliJ plugin has the id `de.splatgames.aether.xini`, the one it carries on the JetBrains Marketplace. An IDE
  sees a plugin with the former id `de.splatgames.aether.xini.intellij` as a different one: uninstall it before you
  install the new one.

📚 **Documentation**

- Search engines can find the user documentation. Every page has its own description, and shared links show the right
  title, text and address.

### ⚠️ Deprecated

- `XiniHostOptions.cancellation(Cancellation)` and `cancellation()`, for removal in 1.0: they name a type of Aether
  Nodes. Use `cancelWhen(XiniCancellation)` and `cancelledWhen()`. Until then `cancellation()` returns the same
  object on every call of the same options.
- The internal types of 0.1.1 `SecretPayloads`, `SecretSummaries` and `ScriptModuleNames`, and the internal nested
  types `FileEntries.DeferredComposite`, `FileEntries.WalkTermination` and `LiteralStyle.Builder`, for removal in 1.0.
  They were never meant for applications.
- Members marked internal in the public types, for removal in 1.0: `XiniResult.success` and `failure`,
  `XiniLoadResult.failed`, `XiniEditResult.failure`, `XiniSaveResult.failure` (both), `XiniReloadResult.failure`
  and `XiniReloadResult.Outcome`, `ReloadOptions.keepsPending` and `keepsVolatile`, `XiniMemoryFiles.stored`,
  `XiniLoadException.copy`, `XiniCallResult.success` and `failure`, the constructors of
  `XiniSaveResult.FileOutcome` and `XiniSaveResult.Edit`, `XiniRender.DEFAULT_MAX_DIAGNOSTICS`, `XiniException.humanBlocks` and the class `XiniInternalException`. They
  were never meant for applications; catch `XiniException` and read its code instead of the internal exception
  type, and use `XiniRender.plain().maxDiagnostics()` for the limit.
- `XiniLanguage.VERSION_MAJOR` and `VERSION_MINOR`: a caller's compiler copies their value into the caller. Use
  `XiniLanguage.versionMajor()` and `versionMinor()`. The two fields are no longer compile-time constants, so that a
  newly compiled caller reads them from the library: a `case` label or an annotation value that names one no longer
  compiles.
- Members marked internal in the layer modules, for removal in 1.0. They were never meant for applications; the
  values they build come from loading and checking a file.
  - `xini-model`: the constructors of `XiniResolvedSnapshot`, `FileEntries`, `KeyProvenance` and `ResolvedEntry`,
    `DeclaredType.declared`, `invalid`, `undeclared` and `isDissenting`, and `FileEntries.chainFind`,
    `deferredFind` and `stoppedByStepLimit`.
  - `xini-script`: `KeyDependencies.create`, `ScriptEffects.create` (both), `ScriptForms.create`,
    `TypeTable.create` (both), `ExternBindings.create`, `ExternDeclarations.create`, `ScriptScopes.create` and
    `ScriptScopes.MAX_SUGGESTION_CANDIDATES`, and `TypeChecker.checkFirstMethod`.
  - `xini-syntax`: `SectionView.NAMED_TYPE`.

### 🗑️ Removed

- The examples of embedding the language server in a Java program. `xini-lsp` is a server that an editor starts; its
  Java classes are internal. A program that needs what the server knows depends on `xini`.

### 🐛 Fixed

💾 **Save and export**

- A XINI export is formatted as `xini format` writes it: the modifiers stand in the formatter's order, and a map has a
  space inside its braces, `{ a = 1 }`. A save writes a new map value the same way.
- A save no longer changes a configuration that was loaded without one of its included files. Such a change could define
  a key a second time or write over a protected one; it is refused with `XINI4013` until the include loads.

📝 **Language**

- A `.ini` file, or a file with another name or none, whose first line starts with `#xini` but gives no version,
  such as `#xini rocks`, loads at INI level with the warning `XINI0004`, as an INI file must. It used to be read as
  XINI and to fail with `XINI0002`. In a `.xini` file, and wherever a digit follows as in `#xini 1.`, it is still an
  error. `xini migrate` turns such a line into the comment `# xini rocks`, and the editor still completes the version
  there.
- A file with many `#experimental` comments and a long first line no longer takes many seconds to parse.
- One parse shows at most 100,000 errors and 100,000 warnings; a file with more errors still fails.
- The messages for `#elifdef`, `#elifndef` and an unknown feature no longer name a command that does not exist or
  say that language version 1 has no such directive.
- A symbol in `#if` or `#elif` that is not a valid name, such as `#if DÉBUG`, is the error `XINI1700`, as it already was
  in `#ifdef`. Loading such a file ended in an internal error before.
- A list in an inactive branch that mixes a value with a unit and one without, such as `[1, 5s]`, no longer ends the
  load in an internal error when another key follows it in the branch.
- The documentation check no longer compares a secret of which fewer than two letters and digits are left, so
  `"!!!!a"` no longer reports every `a`.

📜 **Scripts**

- A long flat expression such as a sum or an `&&` of several hundred terms was refused with `XINI2118`. Operators of
  one kind in a row no longer count as nesting.
- A script that is nested too deeply is no longer also reported as having an unclear type.
- `x.to::<int>()` is one error that says to leave out `::`, instead of several, among them a variable wrongly reported
  as unused.
- A generic list, which scripts do not have yet, no longer adds an unknown type error for each use of its parameters.
- A message about a type that does not fit a built-in function names what the function wants in words, without marking
  the words as code. The help for `unsafe` no longer speaks about references.
- A misspelled field in a struct literal or a struct pattern is one error, `XINI2310` with the text "has no field", and no
  longer also reports the right field as missing. A field that is given twice says "repeats field", also when another
  field is missing.
- A function type without a result, such as `fn(int)`, no longer ends in the internal error `XINI3026` when a function
  returns it or a script stores it in a variable, a list, a field or an optional.
- Function types are now checked: a file that passed a function of the wrong type to a parameter such as `fn(int)`
  without ever running it gets an error now, and an `extern fn` with a function type in its signature is refused
  with `XINI2615`. A broken `->` in a function type reports `XINI2100` only.
- A word of another language in a script is one error now, where it brought up to four before. `var price = 4;` says
  only that `var` is not part of XINI script, and `price` is known below. The same holds for `val`, `null`, `new`,
  `void`, `class` and `interface` with a body, `short x = 4;` and the other words of `XINI2106`. New there are
  `function`, `def` and `func` for `fn`, `elif` for `else if`, and `switch` for `match`, and `int x = 4;` asks for
  `let`. The message no longer repeats its help. *Alt+Enter* writes the XINI word, and the title says `let mut` for a
  variable that changes later. `var (x, y) = (1, 2);` and `var mut n = 1;` are one error as well.
- A duration in a script with its units in the wrong order, a unit twice or a fraction before the last amount, such as
  `${ 30min1h }`, `${ 1h1h }` or `${ 1.5h1min }`, is the error `XINI2324` when the file loads, as it already was for a
  quantity. It loaded before and ended in the internal error `XINI3026` when the key was read. The message says how to
  write it, for quantities too. A size with two amounts, such as `${ 1MB1KB }`, is `XINI2324` instead of `XINI2211`,
  which claimed that `MB` was no unit.

☕ **The Java API**

- Two saves of one file at the same time in one program could both report `WRITTEN` while the changes of one were
  lost. Saves of one file now take turns, and the later one answers `CONFLICT`. Other programs are not held back.
- `saveTo` into another directory wrote a file whose relative `#include` did not resolve there, or resolved to another
  file. It refuses now with `XINI4044`; save beside the loaded file.
- Setting text that holds half of a surrogate pair threw a plain `IllegalArgumentException`. It is the write error
  `XINI4006` now.
- With scripts in a worker process, a failure for a `secret` key that the application made itself, such as a worker
  that does not start, was not marked secret.
- `config.set("key", 'x')` wrote the number `120`, and `define("MODE", 'p')` defined the number `112`. A `char` is
  the one-character text now, in both and in `XiniSymbols.builder()`; pass `(int) c` for the number. `defines(Map)`
  accepts `Character`, `Short` and `Byte`, as `define` does. Code compiled against 0.1.1 behaves as before until it
  is compiled again.
- A load, `xini check` and `xini migrate` no longer wait for ever on a named pipe, a device or a socket, whether it
  is the file itself, an included one or one found in a checked directory. A file that is not a regular file is refused
  unopened (`XINI1405` for a load). This also holds for a class-path directory, and a change probe of the store
  answers that such a file is unreadable.
- `maxIncludeDepth` no longer counts the modules of the standard library, at any depth.
- An include path with one of these characters is refused with `XINI1401`: the bidirectional controls U+061C, U+200E,
  U+200F, U+202A to U+202E and U+2066 to U+2069, and U+00AD, U+034F, U+115F, U+1160, U+180B to U+180D, U+200B, U+2028,
  U+2029, U+2060, U+3164 and U+FEFF. The joiners U+200C and U+200D stay allowed. Remove the character from the path and
  from the file name.
- A link that leads out of the allowed roots is reported under its own name, not under the name of its target.
- In the library and on the command line, the line and column of a report about a file that writes a `secret` can
  point at the start of the statement or value instead of the exact character. The editor still marks the exact place.
- Reading `0.1D`, `0.1F` or a key declared `float` or `double` as `decimal` gave the binary digits of the carrier,
  such as `0.1000000000000000055511151231257827021181583404541015625`. It gives the written number, `0.1`.
- `FileEntries.isConditional` no longer refuses a key that stands behind a list with an unresolved unit.
- `function(path)` on a key whose signature holds a type that cannot cross to Java, such as a function type or a tuple,
  throws a `XiniTypeException` with `XINI5006` instead of an `IllegalArgumentException`.
- Two files of a load may each declare a `struct` or `enum` of one name. Reading a value of the type that came second
  ended in the internal error `XINI3026` when their fields differed, and a host function that took or returned such a
  type failed with `XINI3018`. Each value now has the fields of its own type, whatever the order of the includes.
- `function(path).call(...)` accepts the name of an enum constant as text, also in a field of a record, when the enum
  is declared in another file than the function.
- A decimal with a large exponent, such as `a: decimal = 1e999999999`, is written with an exponent when it is exported
  as flattened XINI or saved. It was written with all its zeros, which ended in an exception that was no
  `XiniException` or used up the memory. Saving a decimal such as `1E+3` into a XINI file, which ended in the internal
  error `XINI4038`, works as well, and an exported decimal keeps its scale: `1e3` is written as `1E+3`, not as `1000`.
  A plain INI file still gets a whole decimal such as `1E+18` with all its digits, as long as it fits `u64`.

💻 **Command line and formatter**

- `xini format` no longer rewrites a file with a syntax error: it reports the error, leaves the file as it is and ends
  with status 5, as `format --check` does. An error in an inactive branch is a warning and does not count. A report about a file that cannot be decoded names the file.
- `xini migrate` no longer writes over its own input, also not with `--force` or through a link, and writes `c.xini`
  to `c.migrated.xini` instead of `c.xini.xini`.
- The formatter no longer gives up on a whole file because of one comment without a safe place: it keeps that declaration
  as it is, formats the rest and reports `XINI7008`. Two comments no longer become one, and a unit without its closing
  brace no longer gets a comma.
- A block comment over several lines in a script keeps the alignment of its lines; where a new layout would shift
  them against each other, the lines of the script stay as written.
- `check --help` and `export --help` name the command in their usage line.

🖊️ **Editors**

- A change on the disk to a file that has nothing to do with a request no longer ends Find Usages, Rename or the list
  of overrides with "content modified".
- The IntelliJ plugin says "XINI needs Java 25 or newer; set XINI_JAVA_HOME" when the Java it would start the server
  with is older, instead of a server that dies.
- In IntelliJ IDEA 2026.3 a project without XINI files no longer starts the language server and lists the XINI library
  under *External Libraries* because another open project opened a XINI file.
- A completion that imports a name no longer puts the import above the `#xini` line in a file whose lines end with a
  bare carriage return, and writes it with the line ends of the file.
- Versions of the standard library are read as `major.minor`, so a version such as `2.0` is shown and ordered after
  every `1.x`.
- Smaller repairs: snippets in files with bare carriage returns, two views of old revisions sharing one address in
  IntelliJ, a copy of the server altered in place being reused, and `xini/keyOverrides` answering an invalid address
  with nothing instead of an "invalid params" error.
- A script word after a dot, such as `self.on` or `self.type`, offers the quoted form as a quick fix, `self."on"`.
- On Windows a rename in the editor missed the keys in a file behind an `#include` inside an inactive `#if` block,
  and the message about a file that cannot be read named it by its address instead of its path, such as `C:\conf\a.xini`.
- The value of a key that names a variant, such as `High` in `level: Level = High`, was a plain value in the editors.
  *Go to definition* opens the variant now, and *Find usages*, the highlights and a rename include the value.
- The editors showed a mistake of an included file twice while the including file was open, once with a second
  "is included from here".
- *Allow no value with `?`* is no longer offered while a file that includes this one, open or closed, names the key.
- The errors of a file in IntelliJ IDEA are right again after the file was read again from the disk without a difference,
  for example after a `git checkout`. Before, they could be missing, or stay after the mistake was repaired in an
  included file. Quick fixes work again after it as well. Other editors that drop messages and refuse fixes in the same
  way can send the request `xini/publishAgain`.
- An editor that does not watch files no longer gets old places. When a closed file changed on the disk, *Find
  references*, rename, quick fixes and the requests `xini/uses`, `xini/renameFiles` and `xini/keyOverrides` end with the
  error `ContentModified`, and the next request reads the file again. Rename and the three requests also notice a file
  that had no place in the answer so far, such as one that has just gained its first use of the name.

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

[Unreleased]: https://github.com/aether-framework/xini/compare/v0.2.0...HEAD
[0.2.0]: https://github.com/aether-framework/xini/compare/v0.1.1...v0.2.0
[0.1.1]: https://github.com/aether-framework/xini/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/aether-framework/xini/releases/tag/v0.1.0
