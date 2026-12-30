# XIP-0001: Standard library

| Field | Value |
|---|---|
| XIP | 0001 |
| Title | Standard library |
| Project | Bonsai |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-16 |
| Issues | none yet |

## Summary

XINI 0.2.0 gives every function, method and constant of the script language a real declaration: a signature with
documentation in the prelude module `xini:prelude`, source compiled into the jar and always loaded, whose
`#[intrinsic]` bodies are the reviewed Java implementations, so that go-to-definition, hover and completion reach a
declaration for `max`, `clamp` and `xs.find(...)`. On that core, language version 1.1 adds the data declarations
`enum` and restricted `type`, include prefixes, and a standard library of modules written in XINI that a file opts
into with `#include 'xini:<module>'`. Nothing adds authority: the set of intrinsics stays equal to the reviewed list,
and a file that declares `#xini 1`, and every `INI-1` file, keeps its meaning.

## Motivation

Every application that uses XINI declares the same few things again, and each copy drifts. Worse, the functions that
every script uses are not declared anywhere a reader can see. Four examples from XINI 0.1.0; the last three were
probed against the current build.

**A built-in has no declaration.** A script calls a free function and a method of a list:

```xini
#xini 1
#scripts allow

[server]
first_unprivileged = ${ [80, 8080, 8443].find(|p| p >= 1024) }
workers = ${ clamp(16, 1, 8) }
```

`clamp` and `find` exist only as rows of a Java table: the signature `prelude.clamp<T: ord>(x: T, lo: T, hi: T) -> T`
and `List.find(p: (T) -> bool) -> T?` in `BuiltinSignatures` of `xini-script`, and their bodies in the package
`runtime.builtin` of `xini-runtime`. No `.xini` text declares them. The language server records no site for a
built-in call (`ScriptSites` walks a `CallBuiltin` only for its arguments), so go-to-definition on `find` finds
nothing, hover shows nothing, and the semantic tokens, which come from those sites, leave `find` and `clamp`
uncoloured. The same holds for all 192 rows of the table, for the constructors `Some`, `None`, `Ok` and `Err`, for the
six capability functions such as `clock::now`, and for the members of quantity types (`count()`, `ZERO`, `MIN`,
`MAX`), which the checker types by special cases. A reader who wants to know what `find` does, whether `clamp` traps
and what it costs, has to read the Java source or a manual. A name with nothing behind it is implicit magic, and a
configuration language whose scripts the host must review cannot afford it.

**A port has no type.** The closest built-in type is `u16`. It rejects 70000 but accepts 0, which no server can bind:

```xini
#xini 1

[server]
port: u16 = 0
```

This file loads without a diagnostic, and `server.port` reads as `0`. `port: u16 = 70000` is `XINI1104`
("`70000` is out of range for `u16`"). The rule "a port is 1 to 65535" lives in Java code of each host, or in a
`check`, which runs only in a file with `#scripts allow` that the host grants.

**A log level has no type.** An enum is declared in a `script { }` block, and a data key cannot use it:

```xini
#xini 1
script {
    enum LogLevel { Trace, Debug, Info, Warn, Error }
}

[log]
level: LogLevel = Info
```

This file fails with `XINI1100` (unknown type `LogLevel`) and the warning `XINI2015` (the script form does not run;
the header has no `#scripts`). Without the annotation, `level = "verbose"` loads and reads as `verbose`; nothing in
the file says it is wrong.

**Units are written by hand.** A quantity type works well, but every project writes its own:

```xini
#xini 1
unit DataRate { bps = 1, kbps = 1000bps, Mbps = 1000kbps, Gbps = 1000Mbps }
unit Celsius { mdegC = 1, degC = 1000mdegC }

[net]
rate: DataRate = 250Mbps

[room]
min: Celsius = -5degC
```

This loads. Two projects that both declare `DataRate` have two different types: a type is its declaration, so a key
annotated with one cannot be annotated with the other in an overriding file (`XINI1108`). A shared file can be
included today, but each project must copy it into its own tree, and nothing marks one copy as the reference.

There is also no place for such a library today. `#include 'xini:units'` is the error `XINI1417` in 0.1.0: the prefix
is reserved for this proposal. `#module xini.units` is `XINI1501`: module names in the namespace `xini` are reserved.
`#xini 1.1` is `XINI0001` ("unsupported XINI version `1.1`; this library supports up to `1`").

Declared built-ins make every name of a script lead somewhere: to a signature, its documentation, its cost and the
version it arrived in, in a text that ships with XINI. A standard library on top of them gives every XINI user the
same `Port`, the same `LogLevel` and the same `DataRate`, checked the same way in every application. Hosts read fewer
rules from their own Java code, and a reader of a configuration sees the rule next to the value.

## Design

### Overview

The proposal has a core and parts that build on it.

**The core: no implicit magic.**

1. **Declared built-ins.** Every type, function, method, constructor and constant of the script language is declared in
   XINI source: a signature with documentation comments, and for a body the attribute `#[intrinsic]`, which binds the
   declaration to its reviewed Java implementation. Methods of built-in types are declared in `impl` blocks of those
   types.
2. **The prelude module.** The declarations stand in the prelude module `xini:prelude`, compiled into the jar and always
   loaded. It is one module made of many small files, sorted into folders by what they work on, as a Java package is
   made of many classes. Every file sees it without an include, at every language version, so a `#xini 1` file that
   calls `max` keeps working, and the call now resolves to a declaration that an editor opens. The three capability
   modules `xini:clock`, `xini:random` and `xini:env` declare the capability functions the same way.
3. **The reviewed list holds.** The set of intrinsics equals the reviewed list. Only the prelude and the capability
   modules may declare an intrinsic, which a build test checks; no other library module and no user file can.

**Version 1.1 and the library, on the core.**

4. **Two data declarations**, `enum` and restricted `type`. Like the `unit` declaration of version 1.0 they are data:
   they run nothing and mean the same in a `deny`, a `text` and an `allow` file. The library needs them to state
   `LogLevel`, `Port` and the other types in XINI. Any file at version 1.1 may use them.
5. **Prefixed include requests**: `xini:<module>` for the standard library, and prefixes that a host registers in
   Java.
6. **The standard library**: `xini:types` and `xini:checks`, the presets, and the unit modules, with the version of
   each member and the rule that gates each member by the version the file declares. Their functions are written in
   XINI and call the prelude. `xini:temperature` is a nice-to-have: it can be cut from 0.2.0 without touching
   anything else of this proposal. `xini:units` is an extra too, except for `Ratio`, on which `xini.types::Percent`
   is built.

The tooling follows: the language server answers definition, hover, completion and semantic tokens for every
built-in from its declaration and opens library modules, and `xini migrate --to 1.1` raises the header of a file and
proves that nothing else changes.

This document says **language version** for the number of `#xini <major>[.<minor>]`. **Language level** keeps its
meaning of INI against XINI (`XiniLevel`). Every rule below applies to files at XINI level.

### The prelude module

The prelude module is the standard prelude of XINI: a module of XINI source, compiled into the jar, that is always
loaded and that every file sees without an include. It plays the part of Rust's prelude and of `java.lang`. It holds
the declaration of every name that a script of 0.1.0 reaches without a declaration of its own.

- **Identity.** `xini:prelude`, module name `xini.prelude`, origin `OriginKind.LIBRARY`. It consists of parts, as Files
  of a library module specifies: one module for every file that uses it, many files for the person who reads it.
- **Always loaded.** The prelude is parsed and checked once per JVM, before the first load at XINI level, and the
  result is shared by every later load. Every file at XINI level sees it, at version 1.0 as at
  1.1, whatever its script mode and whatever the host configured. No method of the Java API turns it off, replaces it
  or adds to it.
- **No include.** A file never includes the prelude. An `#include 'xini:prelude'` changes nothing and is the warning
  `XINI1422` (lint `prelude-include`) with the help "the prelude is always visible; remove the include". At version
  1.0 the request keeps its 0.1.0 code `XINI1417`.
- **Not a file of the load.** The prelude contributes no key, no section, no symbol, no unit and no new data-level type;
  its type declarations describe types that the language has.
  It is not listed in `XiniAudit.files()`, is never a write target, and is not part of the include graph, the include
  budgets or the layers of a load. A load whose files run no script uses nothing from it.
- **Contents.** Items in `script { }` blocks only, each marked `#[intrinsic]` and without a body: the types, the free
  functions and constructors, an `impl` block per built-in receiver, and the associated constants. The one exception is
  the five aliases such as `pub type i32 = int;`, which are ordinary XINI. A build test fails on any other form in the
  prelude: a key, a section, a directive other than `#xini` and `#module`, a unit, a `fn` with a
  body, an `extern` item, a computed value, a `check`.
- **Script mode.** The prelude has no `#scripts` line, and no host ceiling reaches it; `scriptsForModule("xini.prelude",
  ...)` has no effect. Its items have no body, so there is nothing of its own to run. A call of an intrinsic is part
  of the calling script: it runs in the calling file's mode, under that file's grant and budget, exactly as a
  built-in call does in 0.1.0. Items of a `deny` or a `text` file do not exist (6.8 of the script chapter); the
  prelude is not such a file, and its items exist for every file whose scripts run.
- **Layout.** Eight folders, named after what their declarations work on. Each receiver has its own part, which declares
  the type first and its methods below it:

  | Folder | Parts | Declares |
  |---|---|---|
  | `core/` | `any`, `boolean`, `never`, `comparison`, `assertions`, `display` | `Any`, the root of every type; `boolean`; `never`; `min`, `max`, `clamp`; `assert`, `fail`, `todo`, `unreachable`, `debug`; `to_string` of the types with a text form |
  | `numeric/` | `integer`, `float`, `big`, `conversion` | the integer and float types with their methods and constants; `bigint`, `decimal`; `to`, `try_to`, `saturating_to`, `rounding_to` |
  | `text/` | `string`, `char`, `path`, `uri` | the four types, and the methods of `string` and `char` |
  | `collections/` | `list`, `map` | the methods of `List<T>` and `Map<K, V>` |
  | `outcome/` | `option`, `result` | `Some` and `None` with the methods of `T?`; `Ok` and `Err` with the methods of `Result<T, E>` |
  | `quantity/` | `quantity`, `duration`, `size` | the members of every quantity type; the methods, constants and units of `duration` and `size` |
  | `temporal/` | `date`, `time`, `datetime`, `offsetdatetime`, `period` | the methods of the date and time types |
  | `config/` | `section`, `value` | `Section` with its methods; `Value` |

  A new built-in joins the part of its receiver. A new receiver gets a part of its own.

**Math in the prelude.** Basic math belongs to the prelude: everything up to about the complexity of `clamp`. Of
today's built-ins that is `min`, `max` and `clamp`; on integers `abs`, `signum`, `pow`, `div_floor`, `rem_floor` and
the nine `checked_*` methods; on floats `abs`, `signum`, `floor`, `ceil`, `round`, `round_even`, `trunc`, `is_nan`,
`is_finite` and `is_infinite`; and the conversions `to`, `try_to`, `saturating_to`, `rounding_to` and `wrapping_to`.
Thirteen float methods of 0.1.0 are heavier: `sqrt`, `pow`, `exp`, `ln`, `log2`, `log10`, `sin`, `cos`, `tan`,
`asin`, `acos`, `atan` and `atan2`. They stay declared in the prelude too, by this rule:

- **Every built-in of 0.1.0 stays reachable without an include.** A `#xini 1` file calls `x.sqrt()` today and must
  keep loading. The script language has no re-exports (6.8 of the script chapter), so the only way to keep a name
  visible without an include is to declare it in the prelude. A function of 0.1.0 therefore stays in the prelude of
  major version 1 (see Versions of library members).
- **Heavier math that arrives later goes to `xini:math`.** A new function above the complexity of `clamp` -
  `hypot`, `cbrt`, statistics over a list, and the like - is a member of a library module `xini:math`, with its
  version, reached by `#include 'xini:math'` like every library module. Its body is XINI code that calls the prelude
  where it can; a primitive it needs is a new intrinsic of the prelude, by the reviewed-list rule below. 0.2.0 ships
  no `xini:math`; the name is reserved for it.

The capability functions are declared in three **capability modules** of the same kind: `xini:clock` (`now`,
`unix_millis`), `xini:random` (`next_long`, `next_int`, `next_double`) and `xini:env` (`get`). Each is always loaded
like the prelude, but its names are reachable only through the qualifier of its capability (`clock::now()`) in a
file that declares `extern clock;`, `extern random;` or `extern env(...)`, and only with the host's grant, exactly as
in 0.1.0. The qualifiers `clock`, `random` and `env` stay reserved; they now name these modules.

This document calls the prelude and the three capability modules the **intrinsic modules**.

### Files of a library module

A library module is one name for the file that uses it and a folder of small files for the person who reads it, as
`java.lang` is one package and many source files. Nobody has to find `sorted` in a text of several thousand lines,
and nobody has to know which file declares it.

- **Parts.** The files of a module are its **parts**. A part is named by its path in the module's folder without the
  extension: `collections/list` is a part of `xini:prelude`. Folder and file names match `[a-z][a-z0-9_]*`.
- **`module.xini`.** The root part stands directly in the module's folder. It holds what
  concerns the whole module: its file doc (XIP-0005), its inner stage attribute (XIP-0004), its `#scripts` request and
  its includes. In a small module the other parts stand beside it. In a large one they lie in folders named after
  their topics, at most two folders deep, so that no folder of the library is a long list of files.
- **Header of a part.** Each part begins with the module's `#xini` line and its `#module` line, so that a part read on
  its own says where it belongs, as a `package` line does. A part other than `module.xini` has no `#scripts` line
  and no include. It has a file doc of its own, and a stage attribute only when its stage differs from the module's.
- **One namespace.** The parts together form one module. A declaration sees every other declaration of the module
  without a qualifier, in whatever part it stands, and `pub` decides only what other modules see. A name is declared
  once in the module. The parts are read in the order `module.xini`, then by path, and no meaning depends on it.
- **A part is not addressable.** A file includes a module, never a part: `xini:types/network/port` is `XINI1420` with
  the help "include the module: `xini:types`". Moving a declaration to another part changes no file that uses it, so
  the layout is free to grow and is no part of the compatibility promise.
- **Identity of a part.** Diagnostics, the language server and the documentation name the part they mean by the
  opaque identity `xini:<module-id>/<part>`, for example `xini:prelude/collections/list`.
- **Small modules.** The three capability modules are folders like every other module, with one part each: the
  functions of `xini:clock` stand in `xini:clock/time`. Only an edition of a preset is a single file. It stands in a
  folder of its kind, and its identity is the module's.
- **Library only.** A user's module stays one file; two files with one `#module` name keep their 0.1.0 error.

The sources lie in the XINI repository below `xini-model/src/main/stdlib`, which is no resource folder:

```text
stdlib/
  prelude/
    module.xini
    core/          any.xini  boolean.xini  never.xini  comparison.xini  assertions.xini  display.xini
    numeric/       integer.xini  float.xini  big.xini  conversion.xini
    text/          string.xini  char.xini  path.xini  uri.xini
    collections/   list.xini  map.xini
    outcome/       option.xini  result.xini
    quantity/      quantity.xini  duration.xini  size.xini
    temporal/      date.xini  time.xini  datetime.xini  offsetdatetime.xini  period.xini
    config/        section.xini  value.xini
  clock/           module.xini  time.xini
  env/             module.xini  variables.xini
  random/          module.xini  numbers.xini
  types/
    module.xini
    logging/       log_level.xini
    network/       port.xini  host.xini  url.xini
    numeric/       percent.xini
    version/       semver.xini
  checks/          module.xini  rules.xini
  units/           module.xini  length.xini  mass.xini  rate.xini  ratio.xini
  temperature/
    module.xini
    scales/        celsius.xini  fahrenheit.xini  kelvin.xini
    conversion/    celsius.xini  fahrenheit.xini  kelvin.xini
  presets/
    http_server/   1.1.xini
    logging/       1.1.xini
```

Where this document shows the text of a module of several parts in one block, it shows the module's declarations
together; the folder tree above says which part holds each.

A build test checks every rule of this section.

### Intrinsic declarations

```
intrinsic-fn    = { attribute-line } "#[intrinsic]" eol { attribute-line } [ "pub" ] "fn" name
                  [ type-params ] param-list [ "->" type ] [ where-clause ] ";" ;
intrinsic-const = { attribute-line } "#[intrinsic]" eol "const" name ":" type ";" ;
intrinsic-enum  = { attribute-line } "#[intrinsic]" eol "pub" "enum" name [ type-params ] enum-body ;
intrinsic-type  = { attribute-line } "#[intrinsic]" eol "pub" "type" name [ type-params ] ";" ;
type-params     = "<" type-param { "," type-param } ">" ;
type-param      = name [ ":" bound ] ;
where-clause    = "where" name ":" bound ;
bound           = "any" | "numeric" | "integer" | "float" | "ord" | "data" | "equal" | "cast" | "parsable"
                | "string" | "u32" | "displayable" | "quantity" ;
```

`attribute-line`, `param-list`, `type`, `name` and `enum-body` are the productions of the language chapters and of
XIP-0004. The bounds are exactly the bounds of the reviewed table (`BuiltinSignature.Bound`),
and the two receiver groups `displayable` and `quantity`.

- **The attribute.** `#[intrinsic]` takes no argument. It says that the declaration has no body in XINI and that its
  body is the reviewed Java implementation whose id is the declaration's receiver and name (`List.find`,
  `prelude.max`, `integer: MAX`). The build test derives the id and compares it, so writing it out
  would only repeat it. It is data in the sense of XIP-0004: it runs nothing, changes no value and
  transforms nothing; it tells the checker where the body is. It joins the built-in attributes of XIP-0004 with the
  row: parameters none; targets a `fn`, `const`, `enum` or `type` item, a method or an associated constant of an `impl`
  block; who may write it, the intrinsic modules.
- **A body-less declaration.** The item ends with `;` where a body would stand. Without `#[intrinsic]` a `fn` without
  a body stays the syntax error it is in 0.1.0. An intrinsic with a body fails the build test of the intrinsic
  modules; no other file can write `#[intrinsic]`, so the case has no diagnostic.
- **Documentation.** Each declaration carries a doc comment in the structure of XIP-0005: a summary, what else a
  caller must know, the "Cost:" paragraph with its row of the reviewed list, an example, then `@param` for each
  parameter, `@return` when it returns a value and one `@trap` per trap of its own. The limits every script has
  (`XINI3011` to `XINI3013`, `XINI3015`) are stated once, in the file doc of `module.xini`. The language server shows
  the docs; the documentation site is generated from them.
- **Examples state their result.** Each key that an example computes ends with a comment that holds its value,
  `used = ${ max(self.workers, 2) } # 2`. A build test evaluates every example of the intrinsic modules and compares.
  The functions are pure, so this test needs no host; the examples of the capability modules are analysed only.
- **Forms only the intrinsic modules have.** Type parameters with bounds, `where` clauses, `Self`, associated
  constants, `mut self` receivers, `impl` blocks of built-in types and generic enums are reserved in user files
  (`XINI2108`, `XINI2208` and the other codes of 0.1.0, unchanged). The intrinsic modules need them to state the
  signatures the reviewed table already has. They give a user file no new form.
- **Constructors.** `Some`, `None`, `Ok` and `Err` are the variants of two intrinsic enums:

```xini
script {
    /// An optional value, written `T?`. There is no type name `Option`; the declaration exists so that `Some`
    /// and `None` have a definition.
    #[intrinsic]
    pub enum Option<T> { Some(T), None }

    /// The outcome of an operation that can fail.
    #[intrinsic]
    pub enum Result<T, E> { Ok(T), Err(E) }
}
```

  They stay the only variants written unqualified. `Value`, the type of a value whose type is known only at run time, is
  the third intrinsic enum; its variants are written `Value::Int(n)`, as in 0.1.0. `T?` stays the one spelling of an
  optional type; `Option<T>` in a user file remains an unknown type, as in 0.1.0.

The part `core/comparison` with one of its three functions:

```xini
#xini 1.1
#module xini.prelude
//! Comparing values: [min()], [max()] and [clamp()].

script {
    /// Returns the larger of `a` and `b`, or `a` when they are equal.
    ///
    /// On floats a `NaN` argument gives `NaN`.
    ///
    /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// workers: int = 1
    /// used = ${ max(self.workers, 2) } # 2
    /// ```
    ///
    /// @param a the first value
    /// @param b the second value
    /// @return the larger value
    /// @see List::max
    #[intrinsic]
    pub fn max<T: ord>(a: T, b: T) -> T;
}
```

The part `collections/list` with two of its 31 methods:

```xini
#xini 1.1
#module xini.prelude
//! Methods of `List<T>`.

script {
    impl<T> List<T> {
        /// Returns the first element for which `p` is `true`, or `None` when there is none.
        ///
        /// Calls `p` for the elements in order and stops at the first match.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 8080, 9090]
        /// open = ${ self.ports.find(|p| p >= 1024).unwrap_or(0) } # 8080
        /// ```
        ///
        /// @param p the condition
        /// @return the first matching element, or `None`
        /// @see List::filter
        #[intrinsic]
        fn find(self, p: fn(T) -> bool) -> T?;

        /// Appends `x` to the list that a `mut` binding holds.
        ///
        /// Cost: steps 1; allocation min(16, 1 + size) per container on the path.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// more = ${ let mut xs = self.ports; xs.push(8080); xs } # [80, 443, 8080]
        /// ```
        ///
        /// @param x the element to append
        /// @see List::concat
        #[intrinsic]
        fn push(mut self, x: T);
    }
}
```

An associated constant, from the part `numeric/integer`; the doc is shortened here:

```xini
script {
    impl<T: integer> T {
        /// The largest value of the integer type.
        #[intrinsic]
        const MAX: Self;
    }
}
```

The examples above were evaluated with XINI 0.1.0 and give the values in their comments.

The cost lines are those of the reviewed list `builtins.txt`; a build test compares the cost line of every
declaration with its row there.

### Built-in types

A method needs a type to belong to, and a reader who asks what `List` is needs a place to land. Every built-in type
with a name is therefore declared too:

| Part | Declares |
|---|---|
| `core/any`, `core/boolean`, `core/never` | `Any`, `boolean`, `never` |
| `numeric/integer` | `i8`, `i16`, `int`, `long`, `u8`, `u16`, `u32`, `u64` |
| `numeric/float`, `numeric/big` | `float`, `double`; `bigint`, `decimal` |
| `text/` | `string`, `char`, `path`, `uri` |
| `collections/` | `List<T>`, `Map<K, V>` |
| `outcome/` | the enums `Option<T>` and `Result<T, E>` |
| `quantity/` | `duration`, `size` |
| `temporal/` | `date`, `time`, `datetime`, `offsetdatetime`, `period` |
| `config/` | `Section`, the enum `Value` |

- **The form** is `pub type int;`: a name, its type parameters and no right side. What the values are, their range and
  their literals stand in the doc comment.
- **Aliases are XINI.** `i32`, `i64`, `f32`, `f64` and `bool` are declared as `pub type i32 = int;` and so on, without
  `#[intrinsic]`. Definition on `i32` opens the alias, whose right side leads on to `int`.
- **Every mention resolves.** A type name leads to its declaration in script code and in the annotation of a key, so
  `port: u16` in a `deny` file has definition and hover as well.
- **Types without a name** - tuples, function types and `()` - are forms of the language and have no declaration. They
  have the members of `Any`.
- **Nothing changes in the type system.** A declaration describes a type that the checker knows, and a build test
  proves that the declared types equal the checker's list. Which of these names a file may use for its own types is
  said under Names of a file and names of the prelude.

### The root of every type

`Any` declares what every value has, whatever its type. It is the first declaration a reader of the prelude meets and
the last place where a method is looked up, as `Object` is in Java and `Any` in Kotlin.

```xini
script {
    /// What every value has, whatever its type.
    #[stable(version = "1.1")]
    #[intrinsic]
    pub type Any;

    #[stable(version = "1.1")]
    impl Any {
        /// Returns the value as text.
        #[intrinsic]
        fn to_string(self) -> string;

        /// Returns the name of the type of the value, as diagnostics write it.
        #[intrinsic]
        fn type_name(self) -> string;
    }
}
```

- **Every type has these members:** numbers, texts, lists, maps, `T?`, structs, enums, tuples, functions and `Section`.
  In 0.1.0 `xs.to_string()` on a list and `p.to_string()` on a struct are `XINI2209` (probed). Both are new in
  version 1.1.
- **The nearest member wins.** A method is looked up in the `impl` of a user type, then at the built-in type itself,
  then in its receiver group, and in `Any` last. A struct with its own `to_string` keeps it, at every version, and the
  new members collide with no method a user has written. Among the library's own members an older one is never
  replaced by a later one (see Names of a file and names of the prelude).
- **A root, not a supertype.** `Any` is no type of a variable, a parameter, a field or a key: there is no `List<Any>`,
  no conversion to `Any` and no cast back. XINI has no subtyping, so `[1, "a"]` stays the error `XINI2301` when the file
  loads, and does not become a surprise when it runs. A value whose type is known only at run time is a `Value`.
- **The name is free,** also at version 1.0: a file may declare its own `Any`, as it may in 0.1.0 (probed). Without
  one, `Any` as a type is `XINI2202` as before, with the help "`Any` only declares what all types share; use `Value`
  for a value whose type is not known".
- **`type_name()`** depends on the static type alone: `int`, `List<string>`, `int?`, `fn(int) -> boolean`, and
  `shop::Euro` for a type of a named file. A type of an unnamed file gives its bare name, so an own `struct List` gives
  `List` and the built-in list `List<string>`. The text never depends on the names the prelude has: otherwise a raised
  header could change a result. It is a text for people and no test for the identity of a type.

- **What it leaves out,** because a reader who knows `Object` looks for it. There is no `equals`: `==` compares by
  content, and functions, which have no equality, would have to break the promise. There is no `hashCode`: the map
  does that itself. There is no `clone`, because values never change, nothing for threads, because scripts have none,
  and no class object, because scripts have no reflection. The doc comment of `Any` says so.
- **Shown with every type.** Hover on a built-in or a user type, its completion list and its documentation page name
  `Any` as the root and list the members it gives, apart from those the type replaces (XIP-0005).

**The text of a value.** For a type with a text form - the types of the group `displayable` - it is the text of 0.1.0.
For every other type `to_string` writes the **structural text**:

| Value | Text |
|---|---|
| a list, a map, a tuple | `[80, 443]`, `["a": 1]`, `(1, "a")` |
| a struct | `Point { x: 1, y: 2 }`, fields in declared order |
| an enum variant, an optional, a result | `Mode::Fast`, `Danger::Deadly("lava")`, `Some(1)`, `None`, `Ok(1)`, `Err("no")` |
| `()` | `()` |
| a function | its type, `fn(int) -> boolean` |
| a section | its path, `[server.tls]`; no key is read |

- Inside a structural text a `string` and a `char` are written quoted and escaped, as literals; every other scalar is
  written as its own text.
- The text of a part is its structural text, also when its type has a `to_string` of its own. A built-in therefore
  never runs user code, and its cost is known from the value.
- The text is for people: messages, logs and `debug` (XIP-0031). It is not promised to be valid XINI.
- A string template still takes only types with a text form: `"\{xs}"` stays `XINI2316`, with the help "write
  `xs.to_string()`". A list in the middle of a host name is more often a mistake than a wish.
- **Secrets.** Nothing new reaches a secret. A script that reads a `secret` key is itself `secret`, so a text made
  from the value is masked in every view, as any other result of that script.
- **Cost rows.** `Any.to_string | steps: 1 + values walked; allocation: UTF-16 length of the result` and
  `Any.type_name | steps: 1; allocation: UTF-16 length of the result`. A walk also ends at the length limit
  (`XINI3013`).

### Methods of built-in types

A built-in type gets its methods from an `impl` block of the prelude, in the form that user types already use (the
inherent `impl` of the script chapter, 6.6). The head names the receiver:

| Receiver of the reviewed table | `impl` head | Rows |
|---|---|---|
| `List` | `impl<T> List<T>` | 31 |
| `Map` | `impl<K, V> Map<K, V>` | 12 |
| `Option` | `impl<T> T?` | 8 |
| `Result` | `impl<T, E> Result<T, E>` | 9 |
| `string`, `char`, `duration`, `size`, `date`, `time`, `datetime`, `offsetdatetime`, `period` | `impl string`, `impl char`, ... | 22, 9, 6, 4, 3, 4, 7, 8, 3 |
| `integer` (the eight bounded integer types) | `impl<T: integer> T` | 26 |
| `float` (`float`, `double`) | `impl<T: float> T` | 23 |
| `numeric` (integer and float types) | `impl<T: numeric> T` | 4 |
| `displayable` (every type with a text form) | `impl<T: displayable> T` | 1 |
| `Section` | `impl Section` | 4 |
| quantity types | `impl<Q: quantity> Q` | `count`, `ZERO`, `MIN`, `MAX` |
| every type | `impl Any` | `to_string`, `type_name`; new in version 1.1 |

- **A group of types is a bounded receiver.** `impl<T: integer> T` declares a method once for the eight integer
  types, as the reviewed table holds one row for them; `Self` is the receiver's type. This is the shape of a blanket
  implementation in Rust, without a trait: the receiver's static type selects the method, as in 0.1.0. `displayable`
  and `quantity` are receiver groups that are bounds only here.
- **`mut self`** marks the five methods that update the place they are called on (`List.push`, `List.insert`,
  `List.remove`, `Map.insert`, `Map.remove`); in the reviewed table they carry `mut`.
- **Per-unit functions stay with their unit.** `M::name(e)` of a quantity type and the postfix unit `.name` resolve to
  the unit `name` in the user's `unit` declaration, which is already a declaration the editor opens. The built-in
  units of `duration` and `size` resolve to their rows in the prelude's `impl duration` and `impl size`, documented
  there as postfix units.
- **The base type of a quantity.** `count()` returns the base type of its receiver, which the declaration names
  `Q::Base`: `impl<Q: quantity> Q { fn count(self) -> Q::Base; }`. Like `Self`, the form exists in the intrinsic
  modules only.
- **No dispatch is added.** A method call `x.name(args)` looks `name` up in the inherent `impl` of a user type, then
  among the prelude's methods for the static type of `x`, and last in `Any`. The static type decides, so the target of
  a call is known when the file loads. Among the built-in methods, apart from `Any`, whose members are there to be
  replaced, no receiver sees two of one name, which the reviewed table guarantees.
- **A new method takes nothing from a file.** A method of a user's own type wins over every built-in method of its
  name, and `p.run()` never calls a field `run` (in 0.1.0 it is `XINI2209`, probed), so a method that a later version
  adds gives a meaning only to calls that were errors. The same holds for a function that the file declares in a
  section: `self.keys()` calls it and not the method `keys` of `Section`, as in 0.1.0 (probed). After `Type::`, a unit
  or a variant of the file's type wins over an associated function that a later version adds: `Ticks::sec(3)` stays the
  unit. XIP-0006 keeps the same rule for traits.

### Resolution of built-in names

- **One table, generated from source.** When XINI is built, the intrinsic modules are parsed and the signature table
  of the checker is produced from them; each row keeps the identity and the span of its declaration. No hand-written
  signature table remains. The checker looks a name up in the order of 0.1.0 (locals, items, `use`, then the prelude),
  and every resolved built-in name now carries its declaration.
- **The same answer at 1.0 and 1.1.** A file at version 1.0 resolves `max`, `xs.find(p)` and `Some(x)` to the same
  declarations as a file at 1.1, because every prelude member that 0.1.0 has carries the version 1.0 (see Versions of
  library members). Only the two members of `Any` carry the version 1.1. The types, the traps, the costs and the results
  of every call are those of 0.1.0. A build test proves that the rows of version 1.0 in the table generated from the
  prelude equal the reviewed signatures of 0.1.0, row for row.
- **A file sees the prelude of its version.** A member that a later version adds is in scope only for files that
  declare that version or a later one.

### Names of a file and names of the prelude

**The principle: the prelude is an ordinary module that is included automatically.** Its names have the lowest rank. It
may grow without limit, and no addition to the library takes a name from a file. There is no list of library names that
a file must not use, neither an open nor a closed one. Unless a rule says otherwise, this section describes version
1.1 and later; version 1.0 has a paragraph of its own.

**The rank.** A bare name is looked up in this order, and the first hit is its meaning:

1. local variables, parameters and the bindings of a pattern;
2. the names of the file: its declarations (script items, the data declarations `unit`, `enum` and `type`, symbols of
   `#define`) and the names that an explicit `use` imports;
3. the prelude of the version that the file declares.

- `fn clamp`, `struct List` and `struct Queue` are therefore valid, with and without `pub`, whether the prelude has the
  name today or gets it later. They stay valid, with the same meaning, when the file raises its header.
- The rank holds per namespace, as every lookup of a name does. A `fn List` does not hide the type `List`.
- **Between two names of the library the older one wins.** A bare name can mean two members of the library: a unit of
  two types, a method of a library trait and of the built-in type, or a name behind a glob (XIP-0021). The one that was
  available first at this place is meant, so a later one never takes its place. A method of a trait is available when
  both the method and the library's impl for the type have arrived, and a name behind a glob when that module has it. A
  member of an unfinished feature counts as the newest. There are no ties (see Versions of library members).
- **One name declared and imported is an error.** A declaration and a `use` of one name in one namespace are
  `XINI2203` at the `use`, with a note at the declaration and the help "rename the import with `as`". Two `use` items
  that bring one name stay `XINI2203`.
- **An include changes no bare name.** Only a `use` in the file itself brings a name of another file in.
- **A method call does not look at this rank.** `xs.max()` is the method of the list, whatever `max` means in the file.

**The full path.** `xini.prelude::name` is always the member of the prelude, in every script and in every annotation:
`xini.prelude::clamp(x, 1, 8)`, `xini.prelude::List<int>`, `xini.prelude::Some(x)` in an expression and in a pattern,
`xini.prelude::u16::MAX`, and `use xini.prelude::clamp as limit;`.

- It needs no include, and it works in every script mode, because an annotation is data.
- Nothing can hide it. A dotted name before `::` is always a module path, so a local, a type or a section named `xini`
  does not matter. No file can be named `xini` or `xini.prelude` (`XINI1501`, as in 0.1.0). A file may be named
  `prelude`: `prelude::f()` is then its function and never one of the library.
- The path reaches the prelude of the version that the file declares. A member of a later version is `XINI0008`. A name
  the prelude does not have is `XINI2201`, or for a type `XINI2202` in a script and `XINI1100` at a key.
- `Option` and `Any` are no types that a file can write, also by the path (the same codes, with the help "write `T?`"
  for `Option`).

**The primitive types are fixed.** They belong to the language and not to the library, as `int` does in Java:

| Group | Names |
|---|---|
| truth, and the type without values | `boolean` (`bool`), `never` |
| integers | `i8`, `i16`, `int` (`i32`), `long` (`i64`), `u8`, `u16`, `u32`, `u64`, `bigint` |
| fractions | `float` (`f32`), `double` (`f64`), `decimal` |
| text | `string`, `char`, `path`, `uri` |
| quantities | `duration`, `size` |
| dates and times | `date`, `time`, `datetime`, `offsetdatetime`, `period` |

- These are the 25 types of version 1.0 that are written in lower case, and their five aliases. They are what single
  values and expressions have without any declaration, so they mean the same in every file and in every script mode. No
  file loses a name by the rule, because 0.1.0 already refuses all 30 (`XINI2203`, `XINI1122`).
- A declaration of a type with one of these names is an error: `XINI2203` for a script item, `XINI1122` for a data
  declaration, `XINI2203` for a type that a `use` brings in under the name. Values are another namespace: `fn int()`
  loads, as in 0.1.0.
- **The set is closed for ever.** A scalar type that a later version adds is an ordinary name of the prelude, with the
  lowest rank, however basic it is. A file that has its own `regex` keeps it, and `xini.prelude::regex` is the built-in.
- All other types - `List`, `Map`, `Result`, `Section`, `Value` - are ordinary names of the prelude.

**Postfix units.** Where a type is expected, its own unit is meant. With `unit Chart { cable = 1, nmi = 10 }` in the
file and an imported `Length { m = 1, nmi = 1852 }`, `fn far() -> Length = 5.nmi;` gives 9260, as in 0.1.0 (probed).
Without an expected type that has the unit, `5.nmi` and `5nmi` look at the types that the file declares, then at the
user types that it imports, and then at the types of the library, `duration` and `size` included. `XINI2212` is left for
two user types of one rank.

- **`duration` and `size` may gain units,** such as `week`. A new unit is read in scripts, and at a key that is declared
  `duration` or `size`: there `5week` is an error today.
- **Text without a declared type keeps the list of 1.0.** `x = 5s` is a `duration` and `x = 5week` is text, at every
  version. `XINI1124` keeps that list too: a file may declare a unit `week`, before and after the library has one. In
  scripts it then writes the built-in one as `168h`.
- **A new unit changes no text form and no `parse`.** `604800s.to_string()` stays `168h`, and
  `"5week".parse<duration>()` stays an `Err`, as in 0.1.0 (both probed). Text forms, saved files and `parse` use the
  units that arrived with the type. This holds for every type of the library.

**Language forms do not look at names.** They mean the built-in type or function, whatever the file declares:

| Form | Always means |
|---|---|
| `[1, 2]`, `["a": 1]` | `xini.prelude::List`, `xini.prelude::Map` |
| numbers, strings, `true`, `5s`, dates | the primitive type of the literal, also when a later version adds a type |
| `T?`, and `?` after an expression | the built-in optional and `xini.prelude::Result` |
| `for` | the built-in lists, maps and ranges |
| the result of a `check` | `boolean` or `xini.prelude::Result` |
| `"\{x}"` | the text form of the value, not a function named `to_string` |

**The constructors.** `Some`, `None`, `Ok` and `Err` are ordinary names of the prelude.

- A `fn Some` or `use shop::wrap as Some;` hides the constructor in the whole file, in expressions and in patterns. A
  pattern `Some(x)` is then `XINI2208`, as in 0.1.0 (probed), and the help names `xini.prelude::Some(x)`.
- A variant of an own enum hides nothing. It is written `Slot::None`, so `enum Slot { Some(int), None }` loads beside
  the constructors, as in 0.1.0 (probed).
- **A bare word in a pattern** is a constant of the file, or `None` of the prelude, or else a new binding. No other
  name of the prelude is looked up there. Otherwise a constant `PI` that a later version adds would turn the binding in
  `match x { PI => PI }` into a comparison, without any message. In a pattern such a constant is written by its path.
- `None` never becomes a binding. When the file's own `None` is no constant, the bare pattern `None` is `XINI2208`. In
  0.1.0 `use m::opt as None;` turns the pattern into a binding that matches everything (probed).

**Constants.** The prelude of 1.1 has no free constant. The associated ones belong to their type: `u16::MAX` follows
`u16`, and `List::X` looks at the file's own `List` when there is one. A free constant that is added later has the
lowest rank, like a function.

**Qualifiers.** Before `::`, the types of the file and the names it imports come first, then the modules it sees, then
the types of the prelude. So `Queue::open()` of a module `Queue` keeps its meaning when the prelude gets a type `Queue`.
A primitive type comes before a module of its name, as in 0.1.0. `clock`, `random`, `env` and `host` stay reserved. A
capability that a later version adds reserves nothing: its qualifier exists in a file only through its `extern` line.

**The type of a key.** A name means the same in the whole file, so an annotation uses the same rank. Whether an
annotation is valid never depends on the names that the prelude has.

- **The names that count** are those of the data declarations and those that the `script { }` blocks declare or import.
  They count in every script mode, so the meaning does not change with the grant of the host.
- **A type that exists in every script mode** types a key in every mode: a quantity type, and a data `enum` or
  restricted `type`. It may be declared, imported by a script `use`, or written by its path. For this the loader reads
  the `use` items also when the scripts do not run. A block that it cannot parse then brings no names and no error, as
  in 0.1.0 (probed).
- **A script type** types a key only where the scripts run. After `script { enum Queue { A, B } }` the key
  `b: Queue = A` is valid and `C` is `XINI1112`, as in 0.1.0 (probed). A key of a struct type takes a computed value. An
  imported script type does the same, and so does its path, `shop::Queue`.
- In 0.1.0 an annotation sees no script `use` (`XINI1100`, probed). That it does is new at 1.1.
- **Where the type cannot serve,** the errors are those of 0.1.0, checked in this order: `XINI1101` for type arguments
  it does not take, `XINI1100` for a script type when the scripts do not run, `XINI1102` for a value that does not fit.
  Only when the prelude has the name too, the help adds "write `xini.prelude::List` for the built-in type".
- The path takes type arguments in an annotation (`xini.prelude::List<int>`). In 0.1.0 that is `XINI1101`.

**Check functions are not hidden silently.** `assert`, `fail`, `todo` and `unreachable` exist to stop a script, and a
reader who sees `assert(port > 0)` relies on it. A file may still use the names. Each declaration, `use` name,
parameter, local and pattern binding of a value with one of the four names is the warning `XINI2814` (lint
`shadowed-check`). Who means it writes `@allow("shadowed-check")` at the item, or `-A shadowed-check` on the command
line, as for every lint (XIP-0004). The lint has version 1.1 (XIP-0003), so a file at 1.0 gets only a hint in the
editor.

The list does not grow, and for every other name only the editor shows a hint. It stands at declarations, imports and
units, not at parameters, locals and pattern bindings, which a reader sees beside their use. It invites and does not
blame: "`Queue` is also in `xini.prelude` since XINI 1.2; `xini.prelude::Queue` is the one of the library".

**Diagnostics name types clearly.** When a file has a type of its own with a name of the prelude, a message about the
built-in type writes its path: "expected `xini.prelude::List<int>`, found `List`". This is text only.

**Export.** A flattened export puts the scripts of several files into one text. A kept script means the same there, or
the export fails:

- A script that uses a function, type or import of its own file cannot be written by `Computed.SOURCE` and is
  `XINI4106`, as in 0.1.0 (probed). So a key that calls the file's own `clamp` cannot be exported as source, while the
  same key with the built-in `clamp` can. `Computed.EVALUATE` writes the value in both cases. XIP-0032 proposes to keep
  the items that a script uses.
- When the written text declares a name of the prelude, as `unit List` or an item that XIP-0032 keeps, every annotation
  that means the built-in one is written with its path. The text of a script is copied and never rewritten. So a script
  that means the built-in one by its bare name is `XINI4106`, with the help to write `xini.prelude::List`.
- A script that names a member that the prelude of the written header does not have is `XINI4106`.

**Version 1.0.** A file at 1.0 keeps the surface of 0.1.0, because its header says that 0.1.0 can load it:

- A declaration with the name of a prelude member of version 1.0 stays `XINI2203` or `XINI1122`. The help is new: "raise
  the header to `#xini 1.1`, where a file may use this name". A member that came later is not in scope and takes no
  name.
- `xini.prelude::name` is `XINI0008`, with the help to raise the header. In 0.1.0 it is `XINI2513`.
- A name that is declared and imported keeps loading with the same result: the declaration wins. Only the editor shows a
  hint.
- An imported type named like a built-in one stays ignored where a type is written, and a key annotation keeps the
  built-in type. Every file that loads today loads with the same result.

**An example.** The module `shop` has a list of its own:

```xini
#xini 1.1
#module shop
#scripts allow
script {
    /// A shopping list with an upper limit.
    pub struct List { items: xini.prelude::List<string>, limit: int }

    /// Returns a list with one item.
    pub fn start(item: string) -> List = List { items: [item], limit: 10 };
}
```

Three other files use it, each in its own way:

```xini
#xini 1.1
#scripts allow
#include 'shop.xini'
script {
    // the include alone changes nothing: `List` is the built-in list, `shop::List` the one of the shop
    fn count(list: shop::List, more: List<string>) -> int = list.items.len() + more.len();
}
[order]
tags: List<string> = ["new"]
total = ${ count(shop::start("milk"), self.tags) }
```

```xini
#xini 1.1
#scripts allow
#include 'shop.xini'
script {
    use shop::List;    // from here on `List` is the one of the shop, in the whole file
    fn room(list: List, used: xini.prelude::List<int>) -> int = list.limit - used.len();
}
[order]
tags: xini.prelude::List<string> = ["new"]    # `List<string>` here is XINI1101
free = ${ room(shop::start("milk"), [1, 2]) }
```

```xini
#xini 1.1
#scripts allow
#include 'shop.xini'
script {
    use shop::List as ShopList;    // `List` stays the built-in list
    fn both(list: ShopList, more: List<string>) -> int = list.items.len() + more.len();
}
[order]
tags: List<string> = ["new"]
total = ${ both(shop::start("milk"), self.tags) }
```

`order.total` is `2` in the first and in the third file, and `order.free` is `8` in the second.

**Building it in two steps.** Both ship in the first release that accepts `#xini 1.1`, so that 1.1 means one thing from
its first day:

1. **Values.** Functions, constructors and constants of the prelude get the lowest rank, and `xini.prelude::` resolves
   in scripts. The clash of a declaration and a `use`, the lint `shadowed-check` and the rules for patterns are built.
   Types named like a built-in type stay errors. No command raises a version yet, so the comparison of `xini migrate`
   comes with `xini migrate --to`.
2. **Types.** The types and units of the library get their rank, in scripts, in data declarations and in annotations.
   Then follow the texts of messages, the flattened export and the hints of the editor. Completion and quick fixes
   come with the language server features of that name, which do not exist yet.

### The reviewed list of intrinsics

The rule "the built-in functions equal a reviewed list" is kept, and moves from the Java table to the declarations.
Today it is three lists:

- `builtin-signatures.txt` in the tests of `xini-script`: 192 rows, of which 8 free functions, 175 methods (5 of them
  mutating) and 9 associated constants, pinned by `BuiltinSignaturesTest`;
- `closed-world/builtins.txt` in `xini-architecture-tests`: the 183 callable rows with their cost, pinned against the
  runtime registration by `ClosedWorldTest` and against the signatures by `BuiltinCompletenessTest`;
- the six capability functions, pinned by `CapabilityFunctionTest`.

The constructors `Some`, `None`, `Ok`, `Err` are a fixed list of `BuiltinSignatures`, and the members of quantity
types are special cases of the checker. With this proposal, the build tests check:

1. **Only the intrinsic modules declare intrinsics.** Every library module is parsed; `#[intrinsic]` outside
   `xini:prelude`, `xini:clock`, `xini:random` and `xini:env` fails the build. A user file that enables
   `syntax.attributes` and writes `#[intrinsic]` gets `XINI8016` (reserved to the standard library) with the help "only
   the prelude of XINI declares intrinsics"; a user's `#module xini.prelude` is `XINI1501` as before.
2. **The intrinsics equal the reviewed list.** The ids of all `#[intrinsic]` declarations equal the rows of
   `builtin-signatures.txt`, the capability list, the four constructors, the four quantity members, the two members of
   `Any` and the list of built-in types, no more and no fewer. The constructors and the quantity members become reviewed
   rows of their own; their behaviour is that of 0.1.0.
3. **Each signature equals its row**, compared as types after parsing, not as text.
4. **Each declaration stands in the part of its receiver**, as the folder table of the prelude says, so a reviewer
   finds it without a search.
5. **Each intrinsic has its implementation and its cost row**, as `BuiltinCompletenessTest` and `ClosedWorldTest`
   check today, now keyed by the declarations.

The two `format` facets of restricted types are no intrinsics: they are checks of the type system, like the syntax
check of `uri`, and no script can call them. Another format needs a XIP.

Adding an intrinsic therefore takes a change of the reviewed list, of the prelude and of the Java table together, each
visible in review. A library module that needs a new primitive cannot declare it; it asks for a new prelude member
through a XIP.

### From intrinsic to XINI

`#[intrinsic]` is the right start and not the goal. Much of the prelude can only be done by the JVM, or is done better
there: the sine of a number, the length of a text, a sort with a known cost. Other members are intrinsic only because
XINI cannot write them yet. Every one of those that moves into XINI makes one more body readable, so the share of
intrinsics is meant to fall with each release that gives the language new means.

- **Each intrinsic names its reason** in the reviewed list, as one word:

  | Reason | Meaning | Stays? |
  |---|---|---|
  | `host` | only the JVM or the checker can do it: arithmetic with overflow, text and collection storage, conversions, the built-in types | yes |
  | `speed` | XINI could write it, but the Java body is measurably faster or its cost better bounded | while the measurement holds |
  | `language` | XINI lacks a form: generic functions, `mut self`, value types of its own | until the form exists |

- **The list only gets shorter.** A build test pins the number of rows with the reason `language`; a change may lower it
  and never raise it without a XIP. A proposal that adds such a form (XIP-0006, XIP-0007, XIP-0015, XIP-0020) names the
  rows it frees.
- **A new member starts in XINI.** Once the prelude may hold bodies, a new member is written in XINI unless it has one
  of the three reasons.
- **Nobody notices the move.** An intrinsic becomes a `fn` with a body under the same name, in the same part. Its
  signature, its results, its traps with their codes and its version stay, and it never charges more than its cost row
  said. A build test runs both bodies against each other before the Java one is removed.
- **0.2.0 moves nothing.** The prelude of 0.2.0 holds no body, which keeps the first release equal to 0.1.0 row for
  row. The XIP that moves the first member also says under which mode and budget a body of the prelude runs; the rule
  it has to keep is that such a call needs no more than the call of an intrinsic needs today.

### Language version 1.1

Version 1.1 is a minor version under the existing contract of the marker: a minor version only adds. Versioning names
the few lines about names that are stricter at 1.1. The marker grammar, `#xini <major>[.<minor>]`, is unchanged.

- **The marker.** `#xini 1.1` selects version 1.1. `#xini 1` and `#xini 1.0` select version 1.0, with the surface
  of XINI 0.1.0, in every later release. A file at XINI level without a marker is version 1.0, as before.
- **A forced level.** `XiniLoader.Builder.level(XiniLevel.XINI)` forces the level, not the version. A file forced to
  XINI level takes its version from its marker, and a file without a marker is version 1.0. No host argument raises
  the version of a file: a file uses version 1.1 only by declaring it.
- **What a 0.2.0 library supports.** Versions 1.0 and 1.1. `#xini 1.2` and `#xini 2` are `XINI0001`, which now
  names `1.1` as the highest supported version.
- **Built-in symbols.** `xini.version` stays the major version the file declares: `1` for `#xini 1` and for
  `#xini 1.1`. `xini.minor` is the minor version the file declares: `0` for `#xini 1` and `1` for `#xini 1.1`. In
  0.1.0, `xini.minor` was specified as "the minor version the implementation supports", which is `0` there. Both
  definitions give `0` to every file 0.1.0 can load, so no such file sees a change. The new definition makes the
  value a property of the file's text: a file never changes its answer because the library was upgraded. A file
  that changes its marker changes its `xini.minor`, and `xini migrate` refuses such a file (see Command line).

### Data enum declarations

```
enum-decl    = { ws } [ "pub" ws { ws } ] "enum" ws { ws } type-ident { ws } enum-body { ws } [ comment ] eol ;
enum-body    = "{" [ variant { "," variant } [ "," ] ] "}" ;    (* may span lines, like a map *)
variant      = identifier ;
type-ident   = identifier ;                                    (* restricted to a script identifier *)
```

- **Recognition.** At version 1.1, in key position, a line is an enum declaration when its first word is `enum`, or
  `pub` and then `enum`, followed by blanks, an identifier, optional blanks and `{`. This is the mechanism of the
  unit declaration (its patterns U1 and U2), with two more patterns: E1 `enum _ IDENT ? {` and
  E2 `pub _ enum _ IDENT ? {`. A matched line is committed: when the rest is malformed it is `XINI1140`, never an
  entry. Every other use of the word is a name: `enum = x`, `[enum]` and `enum.kind = 1` stay an entry, a section and
  an entry.
- **Placement and scope.** Like a unit declaration: before the first section header (`XINI1131`, whose message now
  names the kind of declaration), file scope, never a key, read in every script mode. It takes no modifier
  (`XINI1304`); `pub` is part of its head.
- **Inactive branches.** In an inactive branch of `#if`, every diagnostic of an enum declaration, placement
  included, is the warning `XINI1716` ("in an inactive branch: ..."). Version 1.0 reports the same line there as
  `XINI1716` as well, so raising a file to 1.1 never turns such a line into an error.
- **Names.** The type name follows the name rules of quantity types at version 1.1: not a primitive type or a reserved
  word of scripts (`XINI1122`), unique in the file's type namespace (`XINI1123`, or the duplicate-type
  error of scripts against a type of a `script { }` block). The variants are identifiers, case-exact, at least one,
  each once (`XINI1141`). Two variants that differ only by ASCII case are `XINI1141` too, by the rule that
  `XINI1125` applies to unit names: a reader cannot tell them apart.
- **Use.** A data key declared with the type takes a bare identifier that names a variant (`level: LogLevel = INFO`).
  Any other value is `XINI1112`, a quoted string included.
- **Reading.** The key reads as the variant name through `getString`. `getEnum(path, type)` maps the exact variant
  name to the Java constant of that exact name, as for every text today; `lenient().getEnum(path, type)` also folds
  ASCII case, with an exact name taking precedence. A variant `INFO` therefore reads into a Java constant `INFO`
  through both, and a variant `Info` reads into `INFO` through the lenient accessor only.
- **Visibility.** As for quantity types: private unless `pub`; a `pub` enum of a named file is `module::Name` in
  annotations (`XINI1100` unknown, `XINI1132` not `pub`). The qualified form of a type name, which version 1.0 has
  for quantity types only, covers data enums and restricted types at version 1.1. In scripts a data enum is an enum
  like one declared in a `script { }` block: `xini.types::LogLevel::INFO`, `match`, `==`.
- **Variants are fixed.** A shipped enum never gains, loses or renames a variant within a major version, because an
  exhaustive `match` over it would stop being exhaustive. A new variant needs a new type.

### Restricted type declarations

A restricted type is a base type plus a closed set of facets. A value of the type is a value of the base type that
satisfies every facet.

```
type-decl    = { ws } [ "pub" ws { ws } ] "type" ws { ws } type-ident { ws } ":" { ws } type-name { ws }
               facet-body { ws } [ comment ] eol ;
facet-body   = "{" [ facet { "," facet } [ "," ] ] "}" ;        (* may span lines, like a map *)
facet        = facet-name { ws } "=" { ws } value ;
facet-name   = "min" | "max" | "min_len" | "max_len" | "one_of" | "glob" | "schemes" | "format" ;
```

- **Recognition.** Patterns T1 `type _ IDENT ? :` and T2 `pub _ type _ IDENT ? :`, at version 1.1, by the mechanism
  of enum and unit declarations. A matched line is committed (`XINI1140`). `type = x` and `[type]` stay an entry and a
  section.
- **Placement, scope, names, visibility, inactive branches.** As for the enum declaration, with the same codes.
- **Base types.** An integer type (`bigint` included), `f32`, `f64`, `decimal`, `string`, `uri`, `path`, `duration`,
  `size`, or a quantity type (bare or `module::Name`). Not `bool`, `char`, a temporal type, a list, a map, an
  optional type, an enum or another restricted type. Any other base is `XINI1142`.
- **Facets.** The list is closed. A facet that does not apply to the base, a value of the wrong kind, a facet given
  twice, `min` above `max`, `min_len` above `max_len`, an empty `one_of`, a `one_of` of more than 256 elements and a
  `glob` pattern of more than 256 Unicode scalar values are `XINI1142`.

| Facet | Bases | Value | A value satisfies it when |
|---|---|---|---|
| `min`, `max` | integer, float, `decimal`, `duration`, `size`, quantity | a literal of the base | it is `>=` `min` and `<=` `max` in the order of the base |
| `min_len`, `max_len` | `string`, `path` | an unsigned integer literal | its length in Unicode scalar values is within the bounds |
| `one_of` | integer, `decimal`, `string` | a list of literals of the base | it equals one element (`==` of the base) |
| `glob` | `string` | a string | it has at most 4,096 Unicode scalar values and matches the pattern with the glob rules of the script method `matches_glob` (`*`, `?`, `[a-z]`) |
| `schemes` | `uri` | a list of strings | it is absolute and its scheme equals one element, without ASCII case |
| `format` | `string` | `host` or `semver` | it has the syntax below |

- **`format = host`.** ASCII only. One of: an IPv4 address of four decimal octets 0 to 255 without leading zeros; an
  IPv6 address in the text form of [RFC 4291, section 2.2](https://www.rfc-editor.org/rfc/rfc4291#section-2.2),
  without brackets and without a zone identifier; or a host name of labels separated by `.`, each label 1 to 63
  letters, digits and hyphens, not starting or ending with a hyphen, at most 253 characters in total, whose last
  label is not all digits. The label rule is that of
  [RFC 1123, section 2.1](https://www.rfc-editor.org/rfc/rfc1123#section-2.1), which also says that "a valid host
  name can never have the dotted-decimal form #.#.#.#, since at least the highest-level component label will be
  alphabetic"; [RFC 3696, section 2](https://www.rfc-editor.org/rfc/rfc3696#section-2) states that top-level domain
  names are not all-numeric. So `256.1.1.1` is neither an IPv4 address nor a host name. A name in another script is
  written in its ASCII form (`xn--...`).
- **`format = semver`.** The grammar of [Semantic Versioning 2.0.0](https://semver.org/spec/v2.0.0.html):
  `MAJOR.MINOR.PATCH` without leading zeros, an optional pre-release after `-` and optional build metadata after `+`.
- **Load.** A data key whose declared type is a restricted type takes a literal of the base type (the rules of the
  base apply first, with their codes). Then each facet is checked in the order written. The first failed facet is the
  error `XINI1143`, labelled at the value, with a note at the facet in the type declaration.
- **Secrets.** When the key is `secret`, `XINI1143` says only "the value of secret key `{path}` does not satisfy
  `{type}`". It names neither the facet nor the value, its length or its shape, and it has no note at the facet.
- **Cost.** Facets run in every script mode, at load, under fixed limits that no host and no file can change. A
  check charges `1 + n` steps, where `n` is the length of the value in Unicode scalar values (the digits of a
  number), and a `glob` check charges `(1 + n) * (1 + p)`, with `p` the length of the pattern, as the script method
  does. With the bounds of the facets above, one check charges at most `4,097 * 257` steps. All facet checks of one
  load share a fixed budget of 16,777,216 steps. A check that would exceed it is not made: the load fails with
  `XINI1144` at the key it stopped at.
- **Computed values.** A computed value of a restricted type is checked when it is evaluated, under the same
  facets. A failure there is the trap `XINI3029`, with the same masking for a `secret` key. Its steps are charged to
  the evaluation's budget, like every step of a script.
- **Element and option types.** A restricted type and a data enum can be the element type of `List<T>` and the value
  type of `Map<string, T>`, and can be made optional with `T?`, as a quantity type can. Each element is checked on
  its own; a failure is labelled at the element.
- **Modifiers.** A key of a restricted type or a data enum is a data key and takes every modifier of that column
  (`secret`, `local`, `required`, `read-only` and the others), with their rules unchanged.
- **Reading.** A restricted type reads as its base type: `getInt` on a `Port` key, `getString` on a `Host` key, the
  quantity accessor on a `Percent` key. The Java API has no new accessor.
- **Scripts.** In script code a restricted type is its base type: `self.port` of a `Port` key has the type `u16`,
  and a list `[self.port, self.admin_port]` is a `List<u16>`. A restricted type name is not a type of script code,
  and no conversion function is defined for it. The facets protect the data and the computed values of such keys;
  a script that needs the same rule writes it.

### Include requests with a prefix

```
include          = "#include" [ "?" ] blank+ path-string ;      (* unchanged *)
prefixed-request = prefix-shape ":" rest ;                      (* the text of path-string *)
prefix-shape     = letter ( letter | digit ) { letter | digit } ; (* ASCII, either case, at least two characters *)
prefix           = lower ( lower | digit ) { lower | digit } ;   (* what a host can register *)
library-request  = "xini:" module-id ;
module-id        = lower { lower | digit | "_" } ;
```

At version 1.1, an include request whose text starts with a `prefix-shape` followed by `:` is a prefixed request.
Prefixed requests are matched before path validation, and their rest is never read as a file-system path. Every other
request keeps the rules of 0.1.0. The cases:

| Request at version 1.1 | Outcome |
|---|---|
| `xini:units` | the library module `units` |
| `xini:unit` | `XINI1418` unknown library module, help "did you mean `xini:units`?" |
| `xini:types/network/port`, `xini:prelude/core/display` | `XINI1420`; a part is not addressable. The help is "include the module: `xini:types`", for a part of an always loaded module "`xini:prelude` is always loaded; remove the include" |
| `xini:prelude`, `xini:clock`, `xini:random`, `xini:env` | the warning `XINI1422`; the include does nothing, because the module is always loaded |
| `XINI:units`, `Xini:units`, `xini:units.xini`, `xini:/units`, `xini:units/x`, `xini:` | `XINI1420` malformed library request |
| `acme:db/base.xini`, with `acme` registered | the file `db/base.xini` below the root registered for `acme` |
| `acme:db/base.xini`, not registered | `XINI1419` unknown include prefix |
| `a1:x.xini` | as `acme:`: a registered prefix, else `XINI1419` |
| `Acme:x.xini` | `XINI1419`, with the help "include prefixes are lower case" |
| `https://example.org/x.xini` | `XINI1419`, with the help "include requests are not URLs" |
| `12:x.xini` | not a prefix (it starts with a digit): a path, `XINI1401` as in 0.1.0 |
| `c:/conf/base.xini`, `C:\conf\base.xini` | not a prefix (one letter): a drive, as in 0.1.0 |

- **A host prefix** names a file below a root that the host registered (Java API below). The rest is a relative path
  with the rules of relative include paths in 0.1.0: forward slashes, no `..` beyond the prefix root, no absolute
  path, no drive.
- **`#include?`** forgives a missing file under a registered prefix, as for a relative path. It forgives nothing
  else: `XINI1418`, `XINI1419` and `XINI1420` are errors under `#include?` as well. The library list is fixed and
  known when the file is written, and a missing prefix is the host's configuration, not a missing file.
- **Version 1.0.** A file at version 1.0 keeps the 0.1.0 meaning of every request. `xini:...` in any ASCII case stays
  `XINI1417`; its help gains the line "the standard library needs `#xini 1.1`". Every other prefixed text stays
  `XINI1401`, also under `#include?` (probed: `#include? 'acme:db.xini'` is `XINI1401` in 0.1.0).
- **Inactive branches.** An include directive in an inactive branch is neither resolved nor checked, at 1.0 as at
  1.1 (probed: `#if false` around `#include 'acme:db.xini'`, `#include 'xini:nope'` and `#include 'XINI:units'`
  loads clean in 0.1.0).
- **Identity.** A named library module has the identity `xini:<module-id>`; a preset edition has
  `xini:<module-id>@<version>` (see Versions of library members); a part of a module has `xini:<module-id>/<part>`
  (see Files of a library module). All are opaque. A host file has the hierarchical
  identity `<prefix>:/<rest>`, so that `ScriptCeiling.withBelow(ResourceId.parse("acme:/db/"), mode)` reaches it. A
  relative request inside a host file resolves against that identity and stays under its prefix.
- **Layers.** A prefixed request is a lower layer like any include. The rank rules of 0.1.0 apply unchanged: the
  including file ranks above what it includes, so a file overrides the presets it includes.

### Resolution of library modules

- **Compiled texts.** The text of every part is a string constant of an internal class of `xini-model`, together with
  its SHA-256 hash and the versions of its members. The class is generated from the `.xini` sources and committed; a
  build test fails when the two differ, so no build plugin is needed. A part has at most 65,535 bytes of UTF-8, the
  limit of one constant; a larger one is divided. The library performs no resource lookup: no class loader, no file
  system, no context class loader and no resolver of the host is asked for `xini:`. A request that is not in the
  table is `XINI1418` and reaches nothing.
- **Integrity.** Before the first parse in a JVM, the loader computes the SHA-256 hash of every part of the modules it
  needs and compares it with the compiled hash. A mismatch is the load error `XINI1421`, which names the module. The
  load fails; there is no fallback to another copy and no retry.
- **What the hash guarantees.** It guarantees that the text parsed is the text the XINI build produced, which keeps a
  defect of packaging (a truncated or altered constant pool, a shaded copy) from loading silently. It does not defend
  against code placed ahead of XINI on the class path: such code can replace any class of XINI, the resolver and the
  hash check included. The supply-chain guarantee is the XINI jar itself, verified as any dependency is.
- **No host control.** A host cannot register the prefix `xini` (the Java API refuses it), nor change, shadow or add
  library modules. No method enables, disables or replaces the library.
- **Budgets.** A library module is parsed per load like other files, but it counts toward no load limit of the host:
  neither the number of files nor the bytes of one file or of the load. Its text is fixed, compiled into XINI and
  small; the included modules of 0.2.0 total less than 16 KiB. The include directive that names it counts like any
  other toward the include depth and the number of include requests. The intrinsic modules are parsed once per JVM,
  are part of no load's include graph and count against no budget (see The prelude module).
- **Origin.** A library module has the origin `OriginKind.LIBRARY`. It is never a write target and is never saved. The
  audit lists an included library module once among `XiniAudit.files()`: `name()` is its identity, `path()` is `null`,
  `contentHash()` is the SHA-256 hash of the text that was parsed: a module of several parts is read as one text, its
  parts joined in reading order, the header lines of every part after the first left out and an empty line between
  two parts; `module()` is its module name or `null` for a preset. The intrinsic modules are not listed: they are
  part of XINI, like the type table, and listing them would change the audit of every 0.1.0 file.
- **Module texts include only the library.** A library module includes other modules with `xini:` requests only. A
  build test parses every module and fails on any other request; because the texts are compiled constants checked
  by their hash, no load can meet a library module that breaks the rule, and the condition has no diagnostic.
- **Names.** A named library module is a named file: `xini:units` is `#module xini.units`. The namespace `xini` stays
  reserved for user files (`XINI1501`, unchanged).

### The modules of version 1.1

| Module | Kind | Contents |
|---|---|---|
| `xini:prelude` | named, `xini.prelude`, always loaded, parts in eight folders | every built-in function, method, constructor and constant (see The prelude module) |
| `xini:clock`, `xini:random`, `xini:env` | named, always loaded, reached through their capability | the capability functions |
| `xini:types` | named, `xini.types` | `LogLevel`, `Port`, `Host`, `Url`, `Percent`, `Semver` |
| `xini:checks` | named, `xini.checks` | check functions for use in `check` entries |
| `xini:http_server` | preset | section `[server]` |
| `xini:logging` | preset | section `[log]` |
| `xini:units` | named, `xini.units` | quantity types `Length`, `Mass`, `DataRate`, `ByteRate`, `Ratio` |
| `xini:temperature` | named, `xini.temperature`, nice-to-have | quantity types `Celsius`, `Fahrenheit`, `Kelvin`; conversion functions |

The module names are flat because each is a topic of its own and a file writes them by hand; the files behind them are
in folders (see Files of a library module).

The intrinsic modules are the core and are specified above. The other modules build on them: their functions are
written in XINI and call the prelude like any user file. `xini:types`, `xini:checks` and the presets come first;
the unit modules follow as extras.

Every member of a module of this table has the version `1.1`, except the members of the intrinsic modules,
which have the version `1.0` (see Versions of library members).

**`xini:types`.**

```xini
#xini 1.1
#module xini.types
#include 'xini:units'
pub enum LogLevel { TRACE, DEBUG, INFO, WARN, ERROR }
pub type Port: u16 { min = 1 }
pub type Host: string { format = host }
pub type Url: uri { schemes = ["http", "https"] }
pub type Percent: xini.units::Ratio { min = 0pct, max = 100pct }
pub type Semver: string { format = semver }
```

`xini.types::Percent` is a share from 0 to 100 %. A value outside that range, such as a growth of 150 %, uses the
quantity type `xini.units::Ratio`. `Host` has no `min_len`: `format = host` already rejects the empty string.

**`xini:checks`.** Pure functions for a file's own `check` entries. Their numbers are `int`, the type of a key that
states no type. A script converts no integer type into another by itself, and a library function cannot be generic
(user-defined generics are XIP-0006), so a key of another integer type is converted where it is passed: a key of
`xini.types::Port`, which is a `u16` in scripts, is written `self.port.to<int>()`.

```xini
#xini 1.1
#module xini.checks
#scripts allow
script {
    pub fn unprivileged(port: int) -> bool { ... }
    pub fn distinct_ports(ports: List<int>) -> Result<(), string> { ... }
    pub fn ordered(low: int, high: int) -> Result<(), string> { ... }
    pub fn non_empty(values: List<string>) -> Result<(), string> { ... }
}
```

| Function | Result |
|---|---|
| `unprivileged(port)` | `port >= 1024 && port <= 65535` |
| `distinct_ports(ports)` | `Ok(())`, or `Err("port {p} occurs more than once")` for the first port `p` that occurs again, in list order |
| `ordered(low, high)` | `Ok(())`, or `Err("{low} is above {high}")` when `low > high` |
| `non_empty(values)` | `Ok(())`; `Err("the list is empty")` for an empty list; else `Err("element {i} is empty")` for the first empty element, counted from 0 |

The module includes nothing. Its four functions stand in one part, `xini:checks/rules`.

**`xini:http_server`**, edition 1.1:

```xini
#xini 1.1
#include 'xini:types'

[server]
host: xini.types::Host = "127.0.0.1"
port: xini.types::Port = 8080
timeout: duration = 30s
max_body: size = 10MiB
```

**`xini:logging`**, edition 1.1:

```xini
#xini 1.1
#include 'xini:types'

[log]
level: xini.types::LogLevel = INFO
```

A preset has no `#module` line, because two editions of one preset may sit in one load (see below) and a module name
is unique in a load. The default host is the loopback address, so a server that takes the preset unchanged is not
reachable from other machines.

A preset is overridden like every included file: the including file ranks above it and sets the key again. The key
keeps the declared type of the preset, so the override is checked against it:

```xini
#xini 1.1
#include 'xini:http_server'
#include 'xini:logging'

[server]
port = 9090

[log]
level = DEBUG
```

`server.port` reads as `9090`, `server.host` as `127.0.0.1`, `log.level` as `DEBUG`. `port = 0` here is `XINI1143`
(`0` does not satisfy `min = 1` of `xini.types::Port`). `level = VERBOSE` is `XINI1112`.

An override that annotates the key with another type is `XINI1108`, as in 0.1.0 (probed across two files for two
declarations of `DataRate`). For a key of a restricted type the help names the declared type: `port: u16 = 9090`
over the preset gets "`server.port` is declared `xini.types::Port` in `xini:http_server@1.1`; write `port = 9090`
or annotate it `xini.types::Port`".

A preset brings all of its keys. A host with a schema and `unknownKeys(UnknownKeys.ERROR)`, or one that rejects
unknown keys otherwise, must declare every key of the presets its files include; the keys of each edition are listed
in the documentation of the module. A file that needs only some of them sets those keys itself and does not include
the preset.

#### Extras: units and temperature

The following two modules build on the core like the others, but are not essential. `xini:units` is kept for
`Ratio`, on which `xini.types::Percent` is built; `xini:temperature` is a nice-to-have.

**`xini:units`.** All base types are `long`. Factors are exact whole numbers of the base unit. In the library each
type stands in a part of its own, one unit per line, and every type and unit carries a `///` comment; the parser of
library files reads these lines as it does in a file with `#xini 1.1`. The block below shows the declarations only.

```xini
#xini 1.1
#module xini.units
pub unit Length   { nm = 1, um = 1000nm, mm = 1000um, cm = 10mm, m = 1000mm, km = 1000m,
                    inch = 25400000nm, ft = 12inch, yd = 3ft, mi = 1760yd }
pub unit Mass     { ug = 1, mg = 1000ug, g = 1000mg, kg = 1000g, t = 1000kg, lb = 453592370ug }
pub unit DataRate { bps = 1, kbps = 1000bps, Mbps = 1000kbps, Gbps = 1000Mbps, Tbps = 1000Gbps }
pub unit ByteRate { Bps = 1, kBps = 1000Bps, MBps = 1000kBps, GBps = 1000MBps, TBps = 1000GBps }
pub unit Ratio    { bp = 1, pct = 100bp }
```

These declarations, in a `#xini 1` file with another module name, load in 0.1.0 without a diagnostic (probed; a
declaration may span lines). The unit names avoid every name that `XINI1124` forbids: the built-in duration and size
units, the literal suffixes and the exponent letter. The inch is `inch` and not `in` because `in` is a reserved word of
scripts: a unit `in` is legal, but it has no postfix form in scripts, and the lint `XINI2813` reports it at the
declaration (probed: `unit Span { in = 1, ft = 12in }` loads with that warning only). Mass has no `oz`: one ounce is
28,349,523.125 micrograms, not a whole number. Bits and bytes per second are two types, because `bps` and `Bps`
differ only by ASCII case, which `XINI1125` forbids within one type; in two types they are legal (probed).

**`xini:temperature`.** A value keeps its scale. Each scale is its own quantity type, so arithmetic across scales is
the type error that quantity types already have, and conversion happens only by an explicit call.

```xini
#xini 1.1
#module xini.temperature
#scripts allow
pub unit Celsius    { mdegC = 1, degC = 1000mdegC }
pub unit Fahrenheit { mdegF = 1, degF = 1000mdegF }
pub unit Kelvin: u64 { mK = 1, K = 1000mK }
script {
    pub fn celsius_to_kelvin(c: Celsius) -> Result<Kelvin, string> { ... }
    pub fn kelvin_to_celsius(k: Kelvin) -> Celsius { ... }
    pub fn celsius_to_fahrenheit(c: Celsius) -> Fahrenheit { ... }
    pub fn fahrenheit_to_celsius(f: Fahrenheit) -> Celsius { ... }
    pub fn fahrenheit_to_kelvin(f: Fahrenheit) -> Result<Kelvin, string> { ... }
    pub fn kelvin_to_fahrenheit(k: Kelvin) -> Fahrenheit { ... }
}
```

(The bodies are part of the module and are written in XINI on top of the prelude. `...` marks them in this text; the
rules below specify them completely.)

- Conversion works in milli-degrees: K = C + 273150, F = C * 9 / 5 + 32000, C = (F - 32000) * 5 / 9. A result that is
  not a whole milli-degree is rounded to the nearest, ties to even.
- A Celsius value below -273.15 degC or a Fahrenheit value below -459.67 degF converts to
  `Err("{value} is below absolute zero")`, where `{value}` is the argument as the script method `to_string` writes it.
  `Kelvin` is unsigned, so `-1K` under a `Kelvin` key is `XINI1104` (probed).
- An overflow of `long` in a conversion is the existing integer overflow trap `XINI3001`.
- The module includes nothing.

### Using the library

A file in any script mode can use the units, the types and the presets:

```xini
#xini 1.1
#include 'xini:types'
#include 'xini:units'

[server]
host: xini.types::Host = "api.example.org"
port: xini.types::Port = 8443
uplink: xini.units::DataRate = 250Mbps

[log]
level: xini.types::LogLevel = WARN
```

The check functions are script code. They run only from a file whose effective mode is `allow`, and only when the
host's ceiling also lets the library module run (see the next section):

```xini
#xini 1.1
#scripts allow
#include 'xini:types'
#include 'xini:checks'

[server]
port: xini.types::Port = 8080
admin_port: xini.types::Port = 8081
check admin_unprivileged = xini.checks::unprivileged(self.admin_port.to<int>())
check ports_differ = xini.checks::distinct_ports([self.port.to<int>(), self.admin_port.to<int>()])
```

`self.port` and `self.admin_port` have the type `u16` in script code, so each is converted and the list is a
`List<int>`.

### Script mode of library modules

A library module is a file. Its scripts follow the rules of every file, and the library has no grant of its own.

- A module that defines functions (`xini:temperature`, `xini:checks`) requests `#scripts allow` in its header, as any
  file must. Its effective mode is that request capped by the host's ceiling: the ceiling of `scripts(...)` for the
  load, lowered by `scriptsForModule("xini.checks", ...)` for the module's name. `scriptsBelow(Path, ...)` does not
  reach it, because it has no file-system path. A silent host grants `deny`. A warning about the script mode of a
  library module (`XINI0241`, `XINI2015`) is not reported: the user cannot act on it, and its place is a text the
  user does not have. A call into the module stays the error below.
- A library function runs only when a script calls it, and a script runs only in a file whose effective mode is
  `allow`. A call into a library module whose effective mode is below `allow` is the existing load error `XINI2204`,
  whose note says that scripts are not enabled in the module. So a library function runs only when the calling
  file requested `allow`, the host granted it, and the host also granted `allow` to the library module.
- A call is charged to the budget of the evaluation that made it, under the limits the host set, like every script.
- A library module contains no form that runs at load: no computed value, no `check`, no `const` item, no `mut fn`,
  no `extern` item. A build test parses every module and fails on any of these forms.
- The data parts of every module (units, enums, restricted types, keys) are read in every mode, like the unit
  declarations of 0.1.0. Facets are data and run in every mode, under the fixed limits above.
- The intrinsic modules follow The prelude module instead: they have no `#scripts` line, no host ceiling reaches them,
  and a call of an intrinsic runs as part of the calling script, under its file's mode, grant and budget. The
  library functions above reach the prelude the same way: a body in `xini:checks` that calls a method of a list
  calls it inside the library module's own script, which runs only under the grant described here.

### Versions of library members

- **The member table.** Compiled with the module texts is a table that gives each module and each member the
  language version it arrived in. XIP-0003 adds a stage and a feature name to each entry; a member of an unfinished
  feature has no version of its own and is gated by its feature. Every member of this proposal is stable. A member
  is a quantity type, a unit of a quantity type, a data enum, a restricted type, a `pub fn`, an edition of a
  preset, or an intrinsic: a function, a method, an associated constant or a constructor of an intrinsic module.
- **Naming.** A file sees a member only when the version it declares is at least the member's version. The version
  of the file that **names** the member decides. That covers an annotation `xini.units::Length`, a call
  `xini.checks::unprivileged(...)`, a `use`, and a unit literal that the file writes. A file that names a member of
  a higher version gets `XINI0008`, labelled at the name:

  ```
  error[XINI0008]: `xini.units::Speed` needs language version 1.2; this file declares 1.1
   = help: raise the header to `#xini 1.2`
  ```

  An include of a library module whose version is above the file's is `XINI0008` at the include, with the same
  help. A member of a user's file has the version its file declares (see Versioning, mixed versions): a file at
  version 1.0 that names any data enum or restricted type with `module::Name`, of the library or of a user's file,
  or any member of a user's file at 1.1, is `XINI0008` with the help "raise the header to `#xini 1.1`".
- **Units added to a type.** A unit that arrived with its type is usable wherever the type is, also in a file that
  overrides a key of the type without naming it. A unit added to an existing type in a later minor version (say `nmi`
  for `Length` at 1.2) is usable only in a file that declares at least that version: `5nmi` written in a 1.1 file is
  `XINI0008`, whatever file declared the key. So the version of a file still says where it loads.
- **Presets have editions.** A preset changes by a new edition: an edition is the full text of the preset for one
  version, with its own identity `xini:<id>@<version>`. A later edition may add keys and change default values. An
  include of a preset resolves to the newest edition whose version is at most the version of the including file. A
  file at 1.1 that includes `xini:http_server` gets the keys and values of edition 1.1 in every later release, also
  after edition 1.2 adds `keepalive`. Two editions of one preset in one load, included by files of different
  versions, are two files, ranked by the rules of 0.1.0 like any two included files.
- **Fixed within a major version.** An enum's variants, a restricted type's base and facets, a quantity type's base
  and the factors of its existing units, and a function's signature and behaviour never change within a major
  version. A stable member is not removed within a major version. A replacement gets a new name, and the old member
  stays valid. A member of an unfinished feature follows the lifecycle of XIP-0003 instead.
- **Retirement.** A name can be deprecated (XIP-0003) and can be absent from the prelude of a new major version. A file
  that declares an older major version keeps it, with its warning. In a file of the new major version the name is free.
  A use that finds nothing is `XINI2201` or `XINI2202`, for the full path too, with the help "`{name}` left the prelude
  in version {n}; use `{successor}`". A retired name never comes back with another meaning. When a younger member of the
  library has the same name at the same place, for example behind another glob, it does not step in: the use is the same
  error and names both, until the file imports the younger one by name or writes its path.
- **No ties.** A build test refuses two library members of one name that arrive in the same version, or in unfinished
  features, and can meet: units of any two types, methods of one type or trait and of another trait or `Any`, and names
  of two modules or of a module and the prelude. The modules of 1.1 pass: their units and names are all different, also
  from those of the prelude, `duration` and `size`.
- **Library modules among themselves.** A module may use only members whose version is at most its own `#xini`. A
  build test checks every module against the member table.
- **The intrinsic modules.** Every member of the prelude and of the capability modules, except `Any`, exists since 0.1.0
  and has the version `1.0`, so every file sees it. `Any` and its members have the version `1.1`: a call of
  `xs.to_string()` on a list in a 1.0 file is `XINI0008` with the help to raise the header. Their stage attributes
  (XIP-0004) state it: `#![stable(version = "1.0")]` in the `module.xini` of the prelude and of each capability module.
  A prelude member added later carries a later version, or enters as a member of an unfinished feature (XIP-0003); it
  follows the rules of every member: a file that uses it, as a function, a type, a method or a constant, at a lower
  version, and has no own name for it, gets `XINI0008` at the name, with the help to raise the header.
- **Raising a header never collides with a new member.** A name that the file declares or imports keeps its rank above
  the library, so it means the same before and after the raise, and `xini migrate` changes nothing for it. Methods and
  units are no exception. What can still differ is the subject of the next section.
- **0.2.0.** Every member and edition of the included modules is at version 1.1; every member of the intrinsic
  modules is at version 1.0, `Any` at 1.1. The rules have no visible effect until a later version adds
  a member. Their tests use a member table of test members.

### What a raised header can still change

A name is never the reason, but four other things can be. The first two are additions that no rule can hide:

- **A new directive.** A `#` line whose first word is no directive is a comment, so `#trace slow` loads today
  (probed). When a later version adds a directive `#trace`, the line gets a meaning in a file that declares this
  version. `xini migrate` reports every comment line that would become a directive as `XINI7162`, also when the values
  stay the same, with the help "write `# trace`". With a space after `#` a line is always a comment.
- **A new edition of a preset.** It exists to bring new keys and defaults, so a file that raises its header gets them.
  `xini migrate` lists each difference and refuses. A key that the file sets itself keeps its value.
- **A new lint.** It applies only to files that declare its version or a later one (XIP-0003), so it can warn in a
  raised file. The result is the same, but a build with `--werror` can fail until the line is changed or the lint is
  switched off.
  A lint that reports a secret that stands open is the exception: it applies to every version, because the value
  leaks in an unchanged file too.
- **A retired name.** It stops a raise only over a major version.

A user's module that grows is not an addition of XINI. It can clash with another one as before, and behind a glob it can
hide a name of the prelude (XIP-0021).

### Types across files

One load may mix files of different versions (see Versioning). Values cross files; names do not. This section says
what a file at a lower version can do with a value whose type its version does not have. The rule behind it: **an
older file never has to understand anything its version did not have. It gets a known image of the value, or a value
it can only pass on; everything else is a clear error, never silent misbehaviour.**

- **Code runs under the rules of its own file.** A computed value is evaluated under the version, the types and the
  members of the file that contains the script. Its result is data and reaches every other file as a value, whatever
  that file's version. A value carries no version. A type does: it is a member, of the library with the version of
  the member table, of a user's file with the version that file declares. The built-in types of version 1.0 carry no
  version, so a `u16`, a `string` or a `duration` is the same value in every file. A built-in type that a later
  version adds is a member of that version and follows the rules for a newer type below.
- **A quantity type of a newer file passes through.** A script of the older file may take a value of the type over
  (into a key, a `let` without annotation, a list or a map), pass it on, and compare it with `==`, `!=`, `<`, `<=`,
  `>` and `>=` against another value of the same type. Everything that needs the older file to understand the type
  is `XINI0008`, labelled at the text that needs it, with the help to raise the header: writing the type's name (an
  annotation, a `use`, `module::Name`), a unit literal of the type in script code (`5euro`), a call of a function of
  the type's file (a constructor or a conversion), arithmetic on the value and a method call on it.
- **A restricted type of a newer file appears as its base type.** In the older file, as in every file, a value of
  `xini.types::Port` is a `u16`, and the script does with it what `u16` allows. This image loses nothing: the facets
  were checked where the value was made, at load for a literal (`XINI1143`) and at evaluation for a computed value
  (`XINI3029`). A result that the older file writes to a key declared with the restricted type is checked against
  its facets again, as every value of that key is. Writing the name `Port` in the older file is `XINI0008`.
- **A data enum of a newer file is opaque.** A script of the older file may take a value of the enum over, pass it on
  and compare it with `==` and `!=` against another value of the same enum. A `match` on it, a variant written in
  script code (`xini.types::LogLevel::INFO`), an annotation with the type and a method call on the value are
  `XINI0008`.
- **Data needs no understanding.** A data value that the older file writes for a key declared with a newer type -
  `port = 9090`, `level = DEBUG`, `rate = 250Mbps` - is read by the declared type of the key, not by the older file,
  and stays valid (see Versioning). A unit literal or a variant that the older file's own text must resolve - in
  script code, or under a key that no file declares with the type - names the member and is `XINI0008`.
- **A file whose scripts do not run touches no other file's value.** A `deny` file, and a `text` file, which keeps
  script text but runs none, read no other key. Their keys and the keys of the files they include join the
  configuration, and the host reads all of them through its loader, which knows every version it supports:
  `getEnum` on a `LogLevel` key, `getInt` on a `Port` key and the quantity accessor on a `Length` key work whatever
  the version of the file that set the value. The version of a file limits what its text may say, never what the host
  reads.

A newer file with a quantity type, and an older file that uses it:

```xini
#xini 1.1
#module shop
#scripts allow
pub unit Euro { cent = 1, euro = 100cent }

[shop]
subtotal: Euro = 1999cent
total: Euro = ${ self.subtotal + 5euro }
```

```xini
#xini 1
#scripts allow
#include 'shop.xini'

[order]
price = ${ root.shop.total }
has_fees = ${ root.shop.total > root.shop.subtotal }
```

With a host that grants `allow`, `order.price` reads as `2499cent` of `shop::Euro` and `order.has_fees` as `true`.
In the second file, `${ root.shop.total + 1euro }` is `XINI0008` at `1euro` ("`shop::Euro` needs language version 1.1;
this file declares 1.0"), and so is `${ root.shop.total + root.shop.subtotal }` at `+`. Probed in 0.1.0 with both
files at `#xini 1`, where no gate applies: the pair loads with exactly these values, and the two refused expressions
evaluate to `2599cent` and `4498cent`. Version 1.1 refuses them only because the second file stays at 1.0.

### Java API

Every public change, with its signature.

**1. Two methods on `XiniLoader.Builder`** (`@ApiStatus.NonExtendable`, so adding them breaks no implementer):

```java
/**
 * Registers an include prefix whose files are class-path resources below the package of an anchor class.
 *
 * <p>A request {@code prefix:rest} of a file at language version 1.1 resolves to the resource {@code rest} below the
 * package of {@code anchor}, opened through {@code anchor}. Such a file has the identity {@code prefix:/rest}. A
 * prefixed request never reaches the other include members of the loader, and an unprefixed request never reaches
 * this registration.
 *
 * @param prefix lower-case ASCII letters and digits, starting with a letter, at least two characters
 * @param anchor class through which the resources are opened; requests resolve below its package
 * @return this builder
 * @throws NullPointerException if an argument is null
 * @throws IllegalArgumentException if the prefix is malformed, is {@code xini}, {@code file}, {@code mem} or
 *                                  {@code classpath}, or is registered already
 * @since 0.2.0
 */
@NotNull
@Contract("_, _ -> this")
Builder includePrefix(@NotNull final String prefix, @NotNull final Class<?> anchor);

/**
 * Registers an include prefix whose files come from an in-memory file set.
 *
 * <p>A request {@code prefix:rest} of a file at language version 1.1 resolves to the file {@code rest} of the set.
 * Such a file has the identity {@code prefix:/rest}.
 *
 * @param prefix lower-case ASCII letters and digits, starting with a letter, at least two characters
 * @param files the file set; requests resolve against its root
 * @return this builder
 * @throws NullPointerException if an argument is null
 * @throws IllegalArgumentException if the prefix is malformed, is {@code xini}, {@code file}, {@code mem} or
 *                                  {@code classpath}, or is registered already
 * @since 0.2.0
 */
@NotNull
@Contract("_, _ -> this")
Builder includePrefix(@NotNull final String prefix, @NotNull final XiniMemoryFiles files);
```

```java
final XiniLoader loader = Xini.loader()
        .includePrefix("acme", AcmeDefaults.class)
        .build();
// #xini 1.1
// #include 'acme:db/base.xini'
```

- **Against the existing members.** `resources(Class)`, `resources(ClassLoader, String)` and
  `files(XiniMemoryFiles)` add unprefixed members, which every relative request searches in their order.
  `includePrefix` adds a member that only its prefix reaches, and it is never searched for an unprefixed request. A
  host may register the same anchor both ways; the same resource then has two identities (`classpath:...` and
  `acme:/...`) and, when both are requested, loads as two files.
- **Script mode.** A prefix registration grants nothing. A prefix file's mode comes from its own `#scripts` and the
  host's ceiling, like any file: `scripts` and `scriptsForModule` apply as in 0.1.0, `scriptsBelow(Path, ...)` does
  not reach it, and at the model layer `ScriptCeiling.withBelow(ResourceId.parse("acme:/db/"), mode)` does.

**2. A constant of `OriginKind`** (`de.splatgames.aether.xini.model.source`, `@ApiStatus.Experimental`):

```java
/**
 * A module of the standard library, compiled into XINI.
 *
 * @since 0.2.0
 */
LIBRARY,
```

`hasRawBytes()` is `true` for it.

**3. The declaration of a built-in** (`de.splatgames.aether.xini.script.type`, the layer module `xini-script`). The
signature table of the checker is generated from the intrinsic modules, and each row tells where it is declared:

```java
/**
 * Where a built-in function, method, constant or constructor is declared.
 *
 * @param source the identity of the text that declares it, such as {@code xini:prelude/collections/list}
 * @param range  the range of the declaration in that text, from its first doc or attribute line to its {@code ;}
 * @since 0.2.0
 */
public record BuiltinDeclaration(@NotNull ResourceId source, @NotNull TextRange range) {
}

/**
 * Returns the declaration of this built-in in its intrinsic module.
 *
 * @return the declaration
 * @since 0.2.0
 */
@NotNull
public BuiltinDeclaration declaration();
```

`declaration()` is a new method of `BuiltinSignature`. `BuiltinSignatures.declarationOf(CheckType)` returns the
declaration of a built-in type, or `null` for a type without a name. `BuiltinSignatures.standard()` keeps its signature
and its rows; the rows of the constructors and of the quantity members join it. The facade `xini` exposes none of this:
a host sees no change.

**Unchanged.** Typed access: an enum key reads through `getString`, `getEnum` and `lenient().getEnum`, a restricted
key through the accessor of its base type, a quantity key of the library through the quantity accessor of 0.1.0. A
host binds a library quantity type by its name: `quantity("Length", Length.class)` and
`XiniKey.ofQuantity("trip", "Length")` match `xini.units::Length` keys, as both compare the declared name and take no
module qualifier. A schema declares a `Port` key with `XiniKey.ofInt`, a `LogLevel` key with `XiniKey.ofEnum`; the
facets are checked by the language before the schema runs. The audit has no new method (see Resolution).
`XiniLoader.Builder.level` keeps its signature and meaning: it forces the level, never the version.

### Command line

`xini migrate --to <version> [--check] <files>` raises the header of each file to `#xini <version>`.

- **Dispatch.** The flag decides. With `--to`, the command raises versions of XINI files. Without it, `xini migrate
  <file.ini> [--profile ...]` is the existing conversion of an INI file. `--to` together with `--profile` is a usage
  error. With `--to`, a file that is read at INI level is `XINI7163` and is not changed; a `.xini` file without a
  marker is version 1.0 and is raised.
- **Before.** The command loads each file at its current version, without running scripts. A file with errors is
  not changed (`XINI7160`). A target that the library does not support, or that is below the file's version, is
  `XINI7161`; the tool never lowers a version.
- **The rewrite.** It replaces the marker line, or inserts `#xini <version>` as the first line of a file without a
  marker (after a byte-order mark, and on line 2 after a `#!` line). It keeps every other byte of the file.
- **The proof.** Before it writes, the command loads the rewritten text at the target version and compares the two
  loads: every path with its value, declared type and modifiers, the effective script mode, the script texts, the
  declaration that each name, unit, method call and pattern of a script or an annotation resolves to, the lines that are
  directives, and the diagnostics of severity error. Two members of the prelude count as the same when their name is the
  same. When anything differs, or when the file names the symbol `xini.minor` (in a condition, a symbol reference or a
  script, whose result it cannot compare without running it), the file is not changed and the command reports `XINI7162`
  with the first differences. The counter-examples of the version contract are thus refused: a file whose
  `#if xini.minor == 0` selects a section is never rewritten.
- `--check` changes nothing and exits with status 1 when a file would change.
- Later versions may add rewrites that the member table describes, such as a renamed member. Each rewrite is listed
  in the output before it is applied, and the proof covers it.
- `xini explain` explains the new codes. `xini check` reports them.

### Language server

Built-in names first, because they are the reason for the core:

- **Definition.** Go to definition on a built-in type (`List`, `string`, `u16`, also in the annotation of a key), a
  built-in function (`max`), a method (`.find`), an associated constant
  (`u16::MAX`), a constructor (`Some`) or a capability function (`clock::now`) opens the part that declares it as a
  read-only document with its identity (`xini:prelude/collections/list`, `xini:clock/time`) at the declaration that the
  checker resolved the name to. The reader sees the neighbours of `.find` in one file of moderate length, not the whole
  prelude. A method resolves by the static type of its receiver, so `.len()` on a list and on a string open two
  different declarations.
- **Hover** shows the signature as declared, with the receiver's type arguments bound (`find(self, p: fn(int) ->
  bool) -> int?`), the `///` documentation, the cost line and the version the member arrived in.
- **Completion** after `.` offers the methods that the prelude declares for the receiver's static type, and in
  expression position the free functions and constructors, each with its signature and the first line of its
  documentation. Members of a later version than the file's are not offered.
- **Semantic tokens.** A built-in call becomes a site like a call of a user item: the name of a free function or a
  method gets the token type `function` or `method`, an associated constant `variable` with `readonly`, a
  constructor `enumMember`, each with the modifier `defaultLibrary`. Editors colour them like the user's own
  functions and methods.
- **Find references** on a declaration in an intrinsic module lists the uses in the open workspace.
- **Own names.** An own `clamp` or `List` is an item like any other: definition, hover, references and tokens lead to
  the file's declaration, without `defaultLibrary`. At a declaration, a `use` or a unit the editor shows the hint
  "`clamp` is also in `xini.prelude` since XINI 1.0; `xini.prelude::clamp` is the one of the library". It is no
  diagnostic of a load. For the four check functions it is the
  warning `XINI2814` from 1.1 on.
- **The path.** After `xini.prelude::` completion offers the members of the prelude at the file's version. Where an own
  name hides a member, completion offers the own one by its name and the member by its path. A help that names the path
  is also a quick fix, and `XINI2203` between a declaration and a `use` offers "rename the import".
- **Every version.** A file at version 1.0 gets the same answers, because its names resolve to the same declarations.

For the library modules:

- After `#include '` the server completes `xini:` and the module ids the file's version allows, each with its version
  and a one-line summary.
- Hover over a library name (`xini.types::Port`) shows its declaration, its facets and the version it arrived in.
- Go to definition on a member opens the part that declares it (`xini:types/network/port`), and on an include request
  the `module.xini` (`xini:types/module`) or the single file (`xini:http_server@1.1`), as a read-only document.
- `XINI0008`, and `XINI1417` at version 1.0, offer the quick fix "raise the header to `#xini 1.1`" (or the version
  the member needs). It applies the edit of `xini migrate`, including its proof; when the proof fails, the quick fix
  is not offered.
- Completion of type annotations offers `xini.*::Name` for the visible modules.

### Diagnostics

All new codes are errors, except the warnings `XINI1422` and `XINI2814`. They lie in the blocks that the code table
gives to their topic.

| Code | Block | Message | Help |
|---|---|---|---|
| `XINI0001` | version | unsupported XINI version `{v}`; this library supports up to `1.1` | (unchanged except the number) |
| `XINI0008` | version | `{member}` needs language version {n}; this file declares {m} | "raise the header to `#xini {n}`" |
| `XINI1131` | types | a {unit, enum or type} declaration must stand before the first section | "move it above `[...]`" (unchanged for `unit`) |
| `XINI1140` | types | malformed {enum or type} declaration: {detail} | the expected form, e.g. "`type Port: u16 { min = 1 }`" |
| `XINI1141` | types | invalid variant list of enum `{type}`: {detail} | none |
| `XINI1142` | types | invalid facet `{facet}` for base type `{base}`: {detail} | the facets that apply to the base |
| `XINI1143` | types | `{value}` does not satisfy `{facet}` of `{type}`; for a `secret` key: the value of secret key `{path}` does not satisfy `{type}` | the facet as declared; none for a `secret` key |
| `XINI1144` | types | facet checks of this load exceeded their fixed budget of 16777216 steps | "check fewer or shorter values against `glob` facets" |
| `XINI1417` | includes | the include prefix `xini:` is reserved for the XINI standard library | at version 1.0 in 0.2.0, also "the standard library needs `#xini 1.1`" |
| `XINI1418` | includes | unknown standard library module `xini:{id}` | "did you mean `xini:{close}`?" when one is close |
| `XINI1419` | includes | unknown include prefix `{prefix}:` | "an include names a relative path, or `xini:` and a module of the standard library", and once hosts can register prefixes a pointer to `includePrefix`; the case and URL helps of the request table |
| `XINI1420` | includes | malformed standard library request `{text}` | "write `xini:` and a module id in lower case, without an extension"; for a part: "include the module: `xini:{id}`", or "`xini:{id}` is always loaded; remove the include" |
| `XINI1421` | includes | standard library module `xini:{id}` failed its integrity check | "the XINI jar is damaged; replace it" |
| `XINI1422` | includes | `xini:{id}` is always loaded; the include does nothing (lint `prelude-include`, warning) | for the prelude: "the prelude is always visible; remove the include"; for a capability module: "remove the include; declare `extern {id}` instead" |
| `XINI2814` | script lints | `{name}` hides the check function `xini.prelude::{name}` (lint `shadowed-check`, warning) | "rename it, or call `xini.prelude::{name}` where the check is meant" |
| `XINI3029` | execution | computed value of `{path}` does not satisfy `{facet}` of `{type}` (masked for a `secret` key as `XINI1143`) | the facet as declared |
| `XINI7160` | command line | `{file}` has errors and was not migrated | "run `xini check {file}`" |
| `XINI7161` | command line | cannot migrate `{file}` from version {m} to version {n} | the supported versions |
| `XINI7162` | command line | migrating `{file}` to `#xini {n}` would change it: {detail} | "edit the lines named, then run the command again" |
| `XINI7163` | command line | `{file}` is read at INI level; `migrate --to` raises XINI files only | "convert it first with `xini migrate {file}`" |

`XINI8016` of XIP-0004 ("`{name}` is reserved to the standard library") also reports `#[intrinsic]` in a user file,
with the help "only the prelude of XINI declares intrinsics". The declared built-ins add no other code: every
diagnostic about a call, a method or a constant of the prelude is the code of 0.1.0, and now also has a note at the
declaration.

The rules for names reuse codes where the condition exists. `XINI2203` ("`{name}` is defined more than once") reports a
declaration beside a `use` at 1.1. `XINI2203` and `XINI1122` are no longer raised for `List`, `clamp` and the other
names of the prelude at 1.1, only for the primitive types. `XINI2208` reports a hidden constructor in a pattern.
`XINI2513` is no longer raised for `xini.prelude`.

`XINI0001` stays in `xini-syntax` (`XiniSyntaxCodes`). `XINI0008` is raised by the model, which resolves names; it
is declared by `XiniSyntaxCodes` of `xini-syntax`, the enum of the version block, which every layer can reach.
`XINI1131` and `XINI1140` are raised by the syntax layer (`XiniTypeSyntaxCodes`), the other type codes by the model
(`XiniTypeCodes`), the include codes by the model's loader (`XiniIncludeCodes`), the two script lints by the checker
(`XiniScriptCodes`), `XINI3029` by the runtime
(`XiniRuntimeCodes`) and the command-line codes by `XiniCliCodes`. `XINI1133` to `XINI1139` stay free for quantity
types. The existing codes keep their meaning; only the texts of `XINI0001`, `XINI1131` and `XINI1417` gain the parts
named above.

`XINI3027` and `XINI3028` are not free: 0.1.0 uses the first, and XIP-0002 intends the second.

## Versioning

- **The prelude is not gated.** The prelude module and the capability modules are always loaded at every version, and
  their members have the version 1.0, except the new `Any` (1.1), so a `#xini 1` file resolves every built-in name to
  its declaration and keeps its meaning. Declaring the built-ins changes no type, trap, cost or result. A prelude member
  added later is gated by its own version like every library member.
- **The prelude grows without taking names.** A new member has the lowest rank, so a file that raises its header keeps
  every name that it declares or imports (see Names of a file and names of the prelude). What that leaves open is a
  matter of reading and not of loading: the reader of a raised file may know the new member and not the file's own.
- **Own names for prelude names need 1.1.** A 1.0 file that declares `fn clamp` stays an error, also in later releases,
  because 0.1.0 cannot load it.
- **Version 1.1 gates the rest.** `enum` and `type` declarations, prefixed includes and every member of an included
  library module need `#xini 1.1`. In 0.1.0 the marker `#xini 1.1` is `XINI0001` (probed), so no 0.1.0 file uses
  any of it.
- **The contract of minor versions holds.** A minor version only adds: every line that is valid at 1.0 has the same
  meaning at 1.1. Version 1.1 gives a meaning only to lines that are errors at 1.0 when they are active, all probed in
  0.1.0:
  - `enum LogLevel { Trace, Info }` and `pub enum X { A }` are `XINI1300` (unknown modifier `enum` or `pub`) and
    `XINI0029`, before and after the first section;
  - `type Port: u16 { min = 1 }` and `pub type X: u16 { min = 1 }` are `XINI1300` and `XINI1101`;
    `type Port: u16 = 5` is `XINI1300`;
  - `fn clamp` and `struct List` are `XINI2203`, `unit List` is `XINI1122`, and `xini.prelude::clamp` is `XINI2513`;
  - `#include 'xini:units'` and `#include 'XINI:units'` are `XINI1417`; `acme:`, `ab:`, `a1:`, `Acme:` and `12:`
    requests are `XINI1401`, under `#include?` as well.

  In an inactive branch, version 1.0 reports the `enum` and `type` lines as the warning `XINI1716` and does not check
  include requests; version 1.1 does the same, so no inactive line becomes an error. The one value that the marker
  itself changes is `xini.minor`, which states the version the file declares; `xini migrate` refuses a file that
  names it.
- **Four lines about names are stricter at 1.1.** They load at 1.0 and concern only a file that has two meanings for one
  name already. Version 1.1 is the first minor version and no release has it yet, so this is the last time that they can
  be corrected without a new major version:
  - a name that is declared and imported: 1.0 takes the declaration, 1.1 reports `XINI2203`;
  - a `use` that brings a type in under the name of a primitive type: 1.0 ignores it where a type is written, 1.1
    reports `XINI2203`;
  - a `use` that brings a type in under the name of a prelude type, such as `use m::P as List;`: 1.0 ignores it where a
    type is written and uses it in a struct literal, 1.1 uses it everywhere, so `List<int>` is `XINI1101`;
  - the bare pattern `None` where `None` is imported: 1.0 binds it, 1.1 reports `XINI2208`.

  An annotation `List<int>` in a file that does not run its scripts and declares a `struct List` is also `XINI1101` at
  1.1. `xini migrate` refuses each of these files with `XINI7162` and names the line. No later minor version repeats
  this.
- **What an older file sees.** A file at 1.0 sees none of the new forms. Each use is an error whose help names the
  version to raise to. Nothing changes silently.
- **Members added later** carry their version in the member table, or enter as an unfinished feature with a feature
  name (XIP-0003); the version gate is checked before the feature gate. A member of 1.2 is invisible to a file at
  1.1: naming it, or writing a unit added at 1.2, is `XINI0008` with the help "raise the header to `#xini 1.2`". A
  preset changes by a new edition, and a file keeps the edition of its version. An enum never gains a variant within
  a major version.
- **Mixed versions in one load.** Versions are per file, as in 0.1.0, and one load may mix them in both directions:
  a `#xini 1` file may include a `#xini 1.1` file, and a `#xini 1.1` file may include a `#xini 1` file, at any
  depth. The rules:
  - **Each file is checked under its own version.** The marker of a file selects the rules for its text alone. An
    including file never lends its version to what it includes, and an included file never raises the version of
    its includer. A 1.1 line in a 1.1 file is valid whoever includes the file; the same line in a 1.0 file is the
    error it is at 1.0.
  - **Values cross files as data.** A key defined in one file and overridden in another holds a value, whatever the
    versions. A 1.0 file reads and overrides the keys of a 1.1 file, and the type of the key, declared where the key
    is declared, checks the value: a `Port` key from a 1.1 file rejects `port = 0` in a 1.0 override (`XINI1143`). A
    1.0 file may write the units and variants that arrived with their type, because a value names no member. A unit
    added to a type later than the type is gated by the version of the file that writes it, as specified above.
  - **Scripts meet newer types as an image or as an opaque value.** A computed value is evaluated under the rules of
    its own file and reaches an older file as data; built-in types carry no version. In a script of an older file a
    newer quantity type passes through (take over, pass on, compare), a newer restricted type is its base type, and
    a newer data enum is opaque (take over, pass on, `==`). Naming such a type, a unit literal or a variant in script
    code, a `match` on a newer enum, a constructor, a conversion, arithmetic or a method call on a passed-through
    value is `XINI0008`. A file that runs no scripts reads no other file's values, and the host reads every key
    through its loader. Design, Types across files, specifies each case. An older file never has to understand
    anything its version did not have: it gets a known image or a value it can only pass on, and everything else is
    a clear error, never silent misbehaviour.
  - **Naming a newer member is `XINI0008`.** A member of the library has the version of the member table; a member
    of a user's file (a quantity type, a unit, a data enum, a restricted type, a `pub fn`, the module itself) has
    the version its file declares. A file that names a member whose version is above its own, by an annotation, a
    call, a `use`, a qualified `module::Name` or an include of a library module, gets `XINI0008` at the name, with
    the help "raise the header to `#xini <n>`". An include of a user's file is not a name of a member: a 1.0 file
    may include a 1.1 file. A file at 1.1 names the members of a 1.0 file without restriction.
  - **An older loader stops at the newer marker.** A loader reads the marker of every file, included ones too,
    before anything else of that file. A marker above the highest version the loader supports is `XINI0001` at the
    marker of that file, with a note at the include line that reached it; the load fails and yields no
    configuration. Nothing is read with older rules, nothing is skipped, and `#include?` does not forgive it,
    because the file exists. Probed in 0.1.0, whose highest version is 1: a `#xini 1` file that includes a
    `#xini 1.1` file is `XINI0001` ("unsupported XINI version `1.1`; this library supports up to `1`") at the
    included file's marker, with the note "in file included from" the include line; the same under `#include?`;
    and `#xini 1.4` alone is `XINI0001` (case `level/version-1-4`). A 0.2.0 loader treats a `#xini 1.2` include the
    same way.
  - **Gates of other proposals stay per file.** A member marked `unsafe` needs the opt-in in the file that uses it
    (XIP-0002). A 1.0 file cannot opt in, and neither can a 1.1 file without the `#feature` line of the preview
    feature `syntax.unsafe`; that holds also for writing a marked key, so the general right of a 1.0 file to
    override keys of a 1.1 file stops at a key marked as a whole and at a listed unsafe value of a key. A form or
    member of an unfinished feature needs the `#feature` line in the file that writes it (XIP-0003, `XINI0228`),
    whatever the versions of the other files.
- **A new major version.** XIP-0001 adds none. A later major version may change meaning, by the existing contract.
- **Upgrade.** `xini migrate --to 1.1` raises the header and proves that the loaded result is unchanged.

## Compatibility

- **Built-in names.** Every name a 0.1.0 script reaches without a declaration - 8 free functions, 175 methods, 9
  constants, 4 constructors, 6 capability functions and 4 members of quantity types - resolves to a declaration of the
  always-loaded intrinsic modules, at every version. The checker's signature table is generated from those declarations,
  and a build test proves it equal to the reviewed table of 0.1.0, row for row and cost for cost. No name of version 1.0
  is added, removed or renamed, no type rule changes, and every diagnostic keeps its code; diagnostics about a built-in
  gain a note at its declaration, which changes text, never whether a file loads. The prelude is not listed in the
  audit, so audits of 0.1.0 files are unchanged.
- **Files.** No 0.1.0 file changes meaning. Every new form needs `#xini 1.1`, which 0.1.0 rejects. At version 1.0
  every request keeps its 0.1.0 outcome: `xini:` is `XINI1417`, other prefixes are `XINI1401`, and one-letter drive
  prefixes are unchanged. A file at XINI level without a marker, and a file forced to XINI level, stays version 1.0.
- **Mixed versions across releases.** A 0.2.0 load that mixes 1.0 and 1.1 files works as Versioning specifies. A
  0.1.0 load that reaches a 1.1 file, as root or as an include at any depth, fails with `XINI0001` at that file's
  marker (probed); it never loads the 1.1 file with 1.0 rules and never drops it. So raising the header of a shared
  include to 1.1 makes every 0.1.0 consumer of it fail loudly until that consumer upgrades XINI; the files that
  include it need no change for 0.2.0. A 1.0 file that 0.1.0 loads loads in 0.2.0 with the same result, whatever
  0.2.0 files are later placed beside it, as long as its own includes keep their text.
- **`xini.minor`.** Its definition moves from "the minor version the implementation supports" to "the minor version
  the file declares". Both give `0` for every file that 0.1.0 can load.
- **`INI-1`.** Untouched. An INI-level file has no marker and no version, so it has no version 1.1, no directive and
  no include. The new forms exist only at XINI level 1.1. The `INI-1` conformance corpus runs unchanged, and no
  expectation of it changes.
- **Outputs.** The help texts about names change as described under Names of a file and names of the prelude. Apart from
  them three texts change: `XINI0001` names `1.1` as the highest supported version, `XINI1131` names the kind
  of declaration (its text for `unit` is unchanged), and `XINI1417` gains a help line at version 1.0. None of them
  changes whether a file loads. `xini explain` lists the new codes.
- **Java API.** Two methods on a builder that callers cannot implement, and one constant of the experimental enum
  `OriginKind`. A caller with an exhaustive `switch` over `OriginKind` needs a branch for `LIBRARY`; the enum is
  marked experimental for this reason. No signature changes, and no accessor changes behaviour.
- **Command line.** `xini migrate` without `--to` keeps its meaning. `--to` is new.
- **Saving.** Library modules are never written. A key whose winning definition is a library preset is written by the
  write policy of 0.1.0 for keys whose definition is not writable. A file that includes `xini:...` is written back
  byte for byte when unchanged.
- **The `xini` namespace.** It is reserved since 0.1.0 for includes (`XINI1417`) and module names (`XINI1501`), so no
  user file can conflict with a library module.

## Security

- **Authority.** No new authority. Declaring the built-ins moves them from a Java table into XINI text; it adds no
  function and grants nothing. Included library modules contain no `extern` item, no `mut fn`, no computed value,
  no `check` and no `const`; a build test enforces this on every module.
- **Intrinsics equal a reviewed list.** The set of `#[intrinsic]` declarations equals the reviewed list - the 192 rows
  of `builtin-signatures.txt` with the costs of `builtins.txt`, the six capability functions, the four constructors, the
  four members of quantity types, the two members of `Any` and the built-in types - and each has its reviewed Java
  implementation and cost row (see The reviewed list of intrinsics). Only the four intrinsic modules may declare an
  intrinsic, which a build test checks for every module in the jar; a user file that writes `#[intrinsic]` gets
  `XINI8016`. A library module or a host therefore cannot add a primitive: a new intrinsic is a change of the reviewed
  list, the prelude text and the Java table together. The packages that parse, check and run scripts keep their import
  rules; the intrinsic modules are text and add no Java code.
- **Intrinsics run under the caller's grant.** An intrinsic has no mode of its own. It runs only as part of a script
  of a file whose effective mode is `allow`, under that file's budget, exactly as in 0.1.0. The capability functions
  stay behind their `extern` declaration and the host's grant.
  Enum and restricted type declarations are data. Facets are fixed checks in the type system, like the syntax checks
  of `uri` and `path` in 0.1.0, and are not callable from scripts.
- **Execution.** The rule that no script runs unless the file requests `allow` and the host grants it holds for the
  library without exception. Library modules request `allow` in their own header, and the host's ceiling applies to
  them as to every file. A library function runs only as the callee of a script in a file that requested `allow` and
  that the host granted, and only when the host's ceiling also leaves the library module at `allow`; otherwise the
  call is `XINI2204`. Data parts and facets work in every mode, because they are not scripts.
- **Supply chain.** The parts of library modules are string constants compiled into `xini-model`, checked against
  compiled SHA-256 hashes before the first parse; a mismatch fails the load (`XINI1421`) and nothing else is tried. No
  resource lookup, no class loader and no host resolver is involved, so no same-named resource on the class path is ever
  read. The hash protects against a damaged artifact; the XINI jar itself is the trust anchor, as for every class of
  XINI. A host cannot register `xini`.
- **Host prefixes.** A prefix reaches only the class-path package or memory set the host registered. A request cannot
  climb above its root. The prefix grants no script mode.
- **Secrets.** The library declares no `secret` key and reads none. A user's `check` that passes a `secret` key to a
  library function is a script that reads a secret, so the rules of 0.1.0 apply: it is declared `secret`, and its
  result and diagnostics are masked. A facet failure on a `secret` key (`XINI1143`, `XINI3029`) names only the path
  and the type: not the value, its length, the failed facet or any part of its shape.
- **Limits.** Library modules are fixed texts of XINI and count toward no load limit of the host. Facet checks have
  fixed bounds: a `glob` pattern has at most 256 Unicode scalar values, a value matched against it at most 4,096, a
  `one_of` at most 256 elements, and all facet checks of one load share a fixed budget of 16,777,216 steps (`XINI1144`).
  A load with the library exceeds the limits that bound a load without it by at most the fixed library texts and that
  facet budget.
- **Own names give no rights.** A file that hides `assert` or any other function runs its own code under its own grant,
  which it could do before under another name. The risk is a reader who trusts a familiar name, so the four check
  functions are never hidden without a warning. A secret stays a secret: the taint of a script follows what it reads and
  not the name of a function.
- **Risky members.** XIP-0002 specifies how an author marks a member `unsafe` and how a use opts in. The mark states
  risk, never maturity, and an opt-in grants no authority. XIP-0001 marks no member. Maturity has its own lifecycle
  (XIP-0003).

## Conformance

New groups under `xini-conformance`. Each case names its expectation.

| Group / case | Expectation |
|---|---|
| `prelude/resolve/free-functions` | at `#xini 1` and at `#xini 1.1`, `max`, `min`, `clamp`, `assert`, `fail`, `todo`, `unreachable` and `debug` resolve to their declarations in `xini:prelude` and give the 0.1.0 values and traps |
| `prelude/resolve/methods` | `[80, 8080].find(\|p\| p >= 1024)` is `Some(8080)`; `.len()` on a list and on a string resolve to two different declarations; every receiver group of the reviewed table has one case |
| `prelude/resolve/constants` | `u16::MAX`, `duration::ZERO` and `M::MAX` of a quantity type resolve to their declarations with the values of 0.1.0 |
| `prelude/resolve/constructors` | `Some`, `None`, `Ok`, `Err` resolve to the variants of the intrinsic enums; `Option<int>` as a type in a user file keeps its 0.1.0 error |
| `prelude/resolve/types` | `int`, `i32`, `List`, `Section`, `Value` in script code and `port: u16` in a `deny` file resolve to their declarations; `i32` to the alias |
| `prelude/any/to-string` | at 1.1, `to_string()` on a list, a map, a tuple, a struct, an enum value, `Some(1)`, `()`, a function and a section gives the structural text of the table; on `8080` and `"a"` the text of 0.1.0 |
| `prelude/any/own-wins` | a struct with its own `to_string` uses it at 1.0 and 1.1; a list of that struct writes the structural text |
| `prelude/any/type-name` | `type_name()` gives `int` for an `i32`, `List<string>`, `int?` and `shop::Euro` |
| `prelude/any/not-a-type` | `fn f(x: Any)` and `List<Any>` are `XINI2202` with the help naming `Value`; a user's `struct Any` loads; `[1, "a"]` is `XINI2301` |
| `prelude/any/v10` | at `#xini 1`, `xs.to_string()` on a list is `XINI0008`; `"\{xs}"` is `XINI2316` at 1.0 and 1.1 |
| `prelude/any/secret` | in a `secret` computed value the text of a list of secrets is masked in every view |
| `prelude/resolve/capabilities` | with `extern clock;` granted, `clock::now()` resolves to `xini:clock/time`; without the declaration it keeps its 0.1.0 error |
| `prelude/resolve/math` | at `#xini 1`, without an include, `sqrt` and `sin` on a `double` and `abs` on an `int` give the 0.1.0 values; each resolves to `xini:prelude` |
| `prelude/names/own-function` | at 1.1, `fn clamp`, `pub fn clamp`, `const max` and `use m::f as clamp` load, and the bare name is the file's; `[1, 5].max()` is still `5` |
| `prelude/names/own-type` | at 1.1, `struct List`, `pub struct Map`, `enum Result` and `type Value = int;` load, and the bare name is the file's in script code |
| `prelude/names/data-type` | at 1.1, `unit List { .. }`, `enum Map { .. }` and `type Value: int { .. }` load and type a key |
| `prelude/names/later-member` | with a test prelude member `Queue` at 1.2, a file with `struct Queue` gives the same result at 1.1 and at 1.2, and so does one with a `fn`, a `const`, a `unit` or an `enum` of the name of a later member; without the struct the name is `XINI0008` at 1.1 |
| `prelude/names/rank` | a local hides a declaration, a declaration hides the prelude; a `fn List` does not hide the type `List` |
| `prelude/names/declared-and-imported` | at 1.1, `fn f` with `use m::f;` is `XINI2203` at the `use`; with `as` it loads; two `use` of one name are `XINI2203` |
| `prelude/names/include-only` | a file that includes `shop` without a `use` has the built-in `List`; `shop::List` is the one of the module |
| `prelude/names/path` | `xini.prelude::clamp(5, 1, 3)`, `::List<int>`, `::Some(1)`, `::u16::MAX` and `use xini.prelude::clamp as limit;` mean the built-in, also beside own declarations of the names |
| `prelude/names/path-not-hidden` | a local `xini`, a `struct xini`, a section `[xini.prelude]` and an included `#module prelude` leave `xini.prelude::clamp` as it is |
| `prelude/names/path-errors` | `xini.prelude::nope` is `XINI2201`, `xini.prelude::Option<int>` is `XINI2202` with the help `T?` in a script and `XINI1100` at a key |
| `prelude/names/primitive` | each of the 30 names as `struct` and by `use` is `XINI2203`, as `unit` and `enum` it is `XINI1122`; `fn int()` loads |
| `prelude/names/later-primitive` | with a test primitive type `regex` at 1.2, a file with `enum regex` gives the same result at 1.1 and at 1.2 |
| `prelude/names/language-forms` | beside own `List`, `Map` and `Result`, the forms `[1]`, `["a": 1]`, `?`, `T?`, `for` and a `check` work on the built-in types |
| `prelude/names/constructors` | `fn Some` hides the constructor: `Some(1)` calls it and the pattern `Some(x)` is `XINI2208`; `xini.prelude::Some(x)` works in both; `enum Slot { Some(int), None }` loads |
| `prelude/names/pattern-word` | with a test constant `PI` at 1.2, `match 4 { PI => PI }` is `4` at 1.1 and at 1.2; the bare pattern `None` beside `use m::f as None;` is `XINI2208` at 1.1 |
| `prelude/names/qualifier` | with a test type `Queue` at 1.2 and an included module `Queue`, `Queue::open()` calls the module at 1.1 and at 1.2 |
| `prelude/names/annotation` | beside `struct List`, and after `use shop::List;`, the key `tags: List<string> = ["a"]` is `XINI1101` with the help `xini.prelude::List`, and `tags: xini.prelude::List<string> = ["a"]` loads; the same under `deny`, `text` and `allow` |
| `prelude/names/annotation-enum` | with `script { enum Queue { A, B } }` in an `allow` file, `b: Queue = A` loads and `C` is `XINI1112`; with a test type `Queue` at 1.2 the result is the same at 1.1 and at 1.2; at 1.1 `use shop::Queue;` and `shop::Queue` in the annotation do the same |
| `prelude/names/annotation-mode` | `script { use app.game::Ticks; }` and `respawn: Ticks = 30sec` load under `deny`, `text` and `allow`; an imported script enum types a key only under `allow` and is `XINI1100` at the key elsewhere; a block that does not parse leaves a `deny` file without `Ticks` valid |
| `prelude/names/check-functions` | at 1.1, `fn assert`, `use m::f as fail`, a parameter `todo` and a local `unreachable` are each `XINI2814`; `@allow("shadowed-check")` silences it; at 1.0 the `use`, the parameter and the local have no diagnostic; nor have an own `clamp` and `debug` |
| `prelude/names/type-name` | `type_name()` of an own `struct List` in an unnamed file is `List`, of `[1]` beside it `List<int>` |
| `prelude/names/messages` | a list passed for an own `List` is `XINI2301` with "found `xini.prelude::List<int>`" |
| `prelude/names/export-source` | `Computed.SOURCE` is `XINI4106` for a key that calls an own `clamp` and writes the same key with the built-in one; beside `unit List` a script with the bare built-in `List` is `XINI4106`, and one with `xini.prelude::List` is written |
| `prelude/names/v10` | at 1.0, `fn clamp` and `struct List` are `XINI2203` with the help `#xini 1.1`; `xini.prelude::clamp` is `XINI0008`; a name declared and imported gives the value of the declaration without a diagnostic |
| `prelude/names/example` | the four files of the example load with the values shown |
| `prelude/methods/own-wins` | with a test member `Any.describe` at 1.2, a struct with its own `describe` gives the same result at 1.1 and at 1.2 |
| `prelude/methods/section-function` | with a test method `Section.twice` at 1.2, `self.twice(3)` calls the section's own `fn twice` at 1.1 and at 1.2 |
| `prelude/methods/associated-function` | with a test function `from_value` on every enum at 1.2, `enum L { Low(int), from_value(int) }` and `L::from_value(3)` is the variant at 1.1 and at 1.2; the same for a unit of a quantity type |
| `prelude/units/expected-type` | beside `unit Chart { cable = 1, nmi = 10 }` and an imported `Length { m = 1, nmi = 1852 }`, `fn far() -> Length = 5.nmi;` and `5nmi` give 9260, at 1.0, 1.1 and with any test unit at 1.2 |
| `prelude/units/rank` | `unit Chart { cable = 1, nmi = 10 }` beside `use xini.units::Length;`: with a test unit `Length.nmi` at 1.2, `3.nmi.count()` is `30` at 1.1 and at 1.2, and `fn far() -> Length = 5.nmi;` is `XINI2301` at 1.1 and a `Length` at 1.2; the same for a `Chart` that is imported |
| `prelude/units/library-older-first` | two imported library types: a test unit that the second one gets at 1.2 leaves `3.x` with the first one |
| `prelude/units/built-in` | with a test unit `duration.week` at 1.2: `x = 5week` is text at 1.1 and at 1.2; `d: duration = 5week` is `XINI0008` at 1.1 and seven days at 1.2; an own `unit Cal { day = 1, week = 7day }` keeps `5week` in scripts |
| `prelude/units/text-forms` | with the same test unit, `604800s.to_string()` is `168h` and `"5week".parse<duration>()` is an `Err` at 1.1 and at 1.2 |
| `prelude/raise/directive` | with a test directive `#trace` at 1.2, the line `#trace slow` is a comment at 1.1; `xini migrate --to 1.2` is `XINI7162` at the line; `# trace slow` is raised |
| `prelude/raise/lint` | with a test lint at 1.2 that the file triggers, the result is the same at 1.1 and at 1.2; the warning comes only at 1.2 |
| `prelude/raise/retired` | with a test member `Foo` of one module retired at 2.0 and a younger `Foo` of another, both behind globs, `Foo` at 2.0 is an error that names both; imported by name it loads |
| `prelude/always-loaded/deny-file` | a `deny` file and an INI-level file load as in 0.1.0; the audit lists no intrinsic module |
| `prelude/always-loaded/include` | `#include 'xini:prelude'` at 1.1 is the warning `XINI1422` and changes nothing; at 1.0 it is `XINI1417` |
| `prelude/always-loaded/host-ceiling` | `scriptsForModule("xini.prelude", DENY)` with the load ceiling `allow`: `max(1, 2)` is `2` |
| `prelude/intrinsic/user-file` | `#[intrinsic]` in a user file is `XINI8016`; `#module xini.prelude` in a user file is `XINI1501` |
| `prelude/parts/not-addressable` | `#include 'xini:prelude/core/display'` and `#include 'xini:types/network/port'` are `XINI1420` with the help naming the module |
| `prelude/parts/one-namespace` | with a test module of two parts, a declaration of one part uses a private declaration of the other; another file sees only the `pub` ones |
| `prelude/version/member-gate` | with a test prelude member at 1.2, a call in a 1.1 file is `XINI0008`; a user `fn` of the same name in a 1.1 file loads |
| `stdlib/resolve/include-units` | `#xini 1.1` with `#include 'xini:units'` loads; `xini.units::Length` resolves |
| `stdlib/resolve/unknown-module` | `xini:unit` is `XINI1418` with the help `xini:units` |
| `stdlib/resolve/malformed-request` | `XINI:units`, `Xini:units`, `xini:units.xini`, `xini:/units`, `xini:units/x`, `xini:` are each `XINI1420` |
| `stdlib/resolve/optional-unknown` | `#include? 'xini:nope'` is `XINI1418`, not skipped |
| `stdlib/resolve/no-file-system` | a file named `xini:units` or `units` beside the root is never read for `xini:units` |
| `stdlib/resolve/audit` | the audit lists `xini:units` once, with `path()` `null` and its hash, origin `LIBRARY`, and none of its parts |
| `stdlib/version/v10-reserved` | `#xini 1` with `#include 'xini:units'` is `XINI1417` with the help `#xini 1.1` |
| `stdlib/version/v11-marker` | `#xini 1.1` alone loads (was `XINI0001`) |
| `stdlib/version/v12-marker` | `#xini 1.2` and `#xini 2` are `XINI0001` naming `1.1` |
| `stdlib/version/symbols` | `xini.version` is 1 under `#xini 1` and `#xini 1.1`; `xini.minor` is 0 and 1 |
| `stdlib/version/forced-level` | text without a marker, forced to XINI level, is version 1.0: `#include 'xini:units'` is `XINI1417` |
| `stdlib/version/mixed-versions` | a 1.0 file overrides a key typed `xini.types::Port` in a 1.1 include; naming the type in the 1.0 file is `XINI0008` |
| `stdlib/version/mixed-old-loader` | a `#xini 1.1` file including a `#xini 1.2` file, under `#include` and `#include?`, is `XINI0001` at the `1.2` marker with the note at the include line, and yields no configuration (the analogue of a 0.1.0 loader meeting a 1.1 include, probed in 0.1.0) |
| `stdlib/version/mixed-both-directions` | a 1.0 root includes a 1.1 file that declares `enum Mode` and includes a 1.0 file; each file loads under its own version; the 1.0 root overrides a `Mode` key with a variant and loads; its `port = 0` over a key the 1.1 file types `xini.types::Port` is `XINI1143`; an `enum` line in the 1.0 root is `XINI1300` while the same line in the 1.1 file loads |
| `stdlib/version/mixed-names-newer` | a 1.0 file names, each in its own case, members of an included 1.1 user file (a quantity type and a data enum in annotations, a `pub fn` in a call, the module in a `use`) and `xini.types::Port`: each is `XINI0008` at the name with the help "raise the header to `#xini 1.1`"; a 1.1 file naming the members of a 1.0 include loads |
| `stdlib/version/cross-pass-through` | host grants `allow`; a 1.1 user file declares `pub unit Euro` and computes `shop.total`; a 1.0 file with `price = ${ root.shop.total }` and `has_fees = ${ root.shop.total > root.shop.subtotal }` loads, `order.price` reads as `2499cent` of `shop::Euro`; in the 1.0 file, each in its own case, `${ let t: shop::Euro = root.shop.total; t }`, `${ root.shop.total + 1euro }`, `${ root.shop.total + root.shop.subtotal }` and a call of a `pub fn` of `shop` are `XINI0008` with the help "raise the header to `#xini 1.1`" |
| `stdlib/version/cross-restricted-base` | host grants `allow`; a 1.0 file includes a 1.1 file with `port: xini.types::Port = 8080`; `next = ${ root.server.port + 1 }` in the 1.0 file loads and reads as `8081` of type `u16`; `admin: xini.types::Port = 8081` in the 1.0 file is `XINI0008`; a 1.0 override `port = ${ 0 }` of the `Port` key traps `XINI3029` |
| `stdlib/version/cross-opaque-enum` | host grants `allow`; a 1.1 include declares `log.level` and `audit.level` as `xini.types::LogLevel`; in a 1.0 file `same = ${ root.log.level == root.audit.level }` and `copy = ${ root.log.level }` load, `copy` reads through `getEnum`; `${ match root.log.level { _ => 1 } }` and `${ root.log.level == xini.types::LogLevel::INFO }` are each `XINI0008` |
| `stdlib/version/cross-deny-reads` | host silent (`deny`); a 1.0 file includes a 1.1 file with a `LogLevel`, a `Port` and a `xini.units::Length` key and overrides `level = DEBUG`; the load has no diagnostic, and the host reads `DEBUG` through `getEnum`, the port through `getInt` and the length through the quantity accessor |
| `stdlib/version/inactive-branch` | at 1.1, `enum` and `type` lines in an inactive branch after a section are `XINI1716` warnings; inactive prefixed includes are not checked |
| `stdlib/version/member-gate` | with a test member table, a 1.2 member named in a 1.1 file is `XINI0008`; a unit added at 1.2 written in a 1.1 override is `XINI0008` |
| `stdlib/version/preset-editions` | with test editions 1.1 and 1.2 of a preset, a 1.1 includer sees the keys of 1.1 only; `xini migrate --to 1.2` of the includer is `XINI7162` and lists the keys that differ |
| `stdlib/units/length-mass-rate-ratio` | one key per unit reads as the expected count of base units |
| `stdlib/units/names` | each unit table passes `XINI1124` and `XINI1125`; `bps` and `Bps` live in two types |
| `stdlib/temperature/keeps-scale` | `-5degC` reads as -5000 `mdegC`; `5degC` under a `Kelvin` key is `XINI1129`; `-1K` is `XINI1104` |
| `stdlib/temperature/convert` | `celsius_to_kelvin(-5degC)` is `Ok(268150mK)`; `-300degC` is `Err` with the text "... is below absolute zero" |
| `stdlib/temperature/cross-scale-arithmetic` | `Celsius + Kelvin` in a script is the type error of quantity types |
| `stdlib/types/port` | `0` and `70000` fail (`XINI1143`, `XINI1104`); `1`, `65535` load |
| `stdlib/types/loglevel` | `INFO` loads and reads through `getEnum` into a constant `INFO`; `VERBOSE`, `Info` and `"INFO"` are `XINI1112` |
| `stdlib/types/host` | `api.example.org`, `127.0.0.1`, `::1`, `xn--bcher-kva.de` load; `""`, `-a.org`, `256.1.1.1`, `1.2.3`, `[::1]`, `bücher.de` fail |
| `stdlib/types/url` | `https://x.org` loads; `ftp://x.org` and `/relative` fail |
| `stdlib/types/semver` | `1.0.0-rc.1+b5` loads; `01.0.0`, `1.0` fail |
| `stdlib/types/percent` | `100pct` loads; `101pct` fails; `xini.units::Ratio` takes `150pct` |
| `stdlib/checks/deny-file` | a `deny` file names `xini.types::Port` and loads; its `check` with a library call does not run (`XINI2015`) |
| `stdlib/checks/allow-file` | host ceiling `allow`: `distinct_ports([8080, 8080])` fails the check with "port 8080 occurs more than once" (`XINI3022`) |
| `stdlib/checks/host-lowers-library` | host ceiling `allow` and `scriptsForModule("xini.checks", DENY)`: the call is `XINI2204` |
| `stdlib/presets/override` | the example of the preset section: `9090`, `127.0.0.1`, `DEBUG` |
| `stdlib/presets/override-typed` | `port = 0` over the preset is `XINI1143`; `port: u16 = 9090` is `XINI1108` with the help naming `xini.types::Port` |
| `header/prefix/request-table` | every row of the request table, under `#include` and `#include?` |
| `header/prefix/host-prefix` | with `acme` registered, `acme:db/base.xini` loads with identity `acme:/db/base.xini`; a relative include in it stays below `acme:/` |
| `header/prefix/v10-unchanged` | at version 1.0 every prefixed request keeps its 0.1.0 code |
| `core/declarations/enum` | recognition E1/E2, `XINI1140`, `XINI1131`, `XINI1141`; `enum = x` stays a key |
| `core/declarations/restricted` | recognition T1/T2, every facet and base pair, `XINI1142`, `XINI1143` in order of the facets |
| `core/declarations/element-types` | `List<Port>`, `Map<string, LogLevel>` and `Port?` check each element; a failure is labelled at the element |
| `core/declarations/facet-limits` | a 257-scalar `glob` pattern is `XINI1142`; a 4,097-scalar value fails `glob`; a load past the budget is `XINI1144` |
| `core/declarations/secret-facet` | a `secret` key failing `min_len` gets `XINI1143` without facet, value or length |
| `core/declarations/computed-facet` | an `allow` file whose computed `Port` key yields 0 traps `XINI3029` |
| `core/declarations/v10-unchanged` | the `enum` and `type` lines at version 1.0 keep `XINI1300` |

The build tests of the intrinsic modules are not conformance cases, because they check the jar, not a file: only the
intrinsic modules declare `#[intrinsic]`; the intrinsics equal the reviewed list; each signature equals its row;
each intrinsic has its implementation and its cost row; every item of the prelude is an intrinsic without a body;
the table generated from the prelude equals the 0.1.0 table; every rule of Files of a library module holds; the compiled
constants equal the sources; every example of the prelude gives the value in its comment.

No `INI-1` case changes. The `migrate` command is tested in `xini-cli`, among others with the two counter-examples of
the version contract: a file whose `#if xini.minor == 0` selects a section is refused with `XINI7162`, and a file
with `enum` and `type` lines in an inactive branch is raised and loads with the same warnings. Each line that is
stricter at 1.1 (see Versioning) is refused with `XINI7162`, and a file with an own `Queue` is raised over the test
version that adds `Queue` without a change.

## Alternatives

- **Do nothing.** Built-ins stay rows of a Java table that no editor can open. Each host keeps its own rules in
  Java, and each project its own unit and type files. The rules stay out of sight of the file's reader, and copies
  drift (see Motivation).
- **Keep the Java table and generate documentation from it.** The language server would show a text for `find`,
  but go-to-definition would still reach nothing, the signature would live in Java, and a reader of XINI could not
  see the declarations in XINI. Rejected: it keeps the implicit magic and only describes it.
- **`extern fn` for built-ins.** `extern fn` already declares a body-less function, but it means "the host supplies
  this", needs a host registration, is private to its file and is called as `host::name`. Using it for built-ins
  would mix authority the host grants with functions every script has. Rejected for `#[intrinsic]`, which says
  "XINI supplies this" and is reserved to the intrinsic modules.
- **A keyword `intrinsic fn`.** A new keyword would be a reserved word in every file for a form that only four
  modules of the jar may write. An attribute of XIP-0004 states the same and reserves nothing. Rejected.
- **An argument naming the Java id** (`#[intrinsic("List.find")]`). Explicit, but it repeats what the `impl` head and
  the name already say, more than 200 times, and can disagree with them. The build test derives the id and compares
  it with the reviewed list. Rejected.
- **One `impl` per concrete type instead of bounded receivers.** Declaring `abs` for each of the eight integer types
  would turn one reviewed row into eight declarations and make the list harder to review. Rejected for
  `impl<T: integer> T`.
- **Free functions in place of methods** (`list_find(xs, p)`). Rejected: it changes how 0.1.0 scripts are written.
  Methods keep their call syntax and gain a declaration.
- **A prelude that a file must include.** Rejected: every 0.1.0 script would break. The prelude is always loaded.
- **A new major version `#xini 2`.** Rejected: the change only adds, which is what a minor version is for. A major
  version may change the meaning of existing lines, so using one would tell every reader that it might.
- **Built-in types in Java** (`port`, `host`, `semver` as new names in the type table, like `uri`). Rejected: every type
  would be Java code in the core, and users could not build the same thing themselves. Restricted types let the
  library and every user declare such types in the same way. Only the two `format` checks need code in the type
  system.
- **Validation as script `check`s in the library.** Rejected: a check runs only in an `allow` file, so a `deny` file
  would get types that never check. Facets are data and check in every mode.
- **A library grant of its own** (library functions run whatever the host's ceiling says). Rejected: it would run
  script code under a mode the host never granted.
- **Host functions or intrinsics in library modules.** Rejected: host functions add authority, and an intrinsic outside
  the intrinsic modules would widen the reviewed list without review. A library module writes its functions in XINI
  on top of the prelude.
- **Module texts as resources of the jar, read by fixed names and checked by hash.** Rejected: on the class path,
  `Class.getResourceAsStream` delegates to the class loader, and the first jar that holds the name wins, so a
  same-named resource in another jar would be read and only the hash would stop it. Compiled constants involve no
  lookup at all.
- **Loading the library from the class path by name** (`ClassLoader.getResource("xini/units.xini")`). Rejected for the
  same reason, without even a fixed package.
- **Loading from the file system or a URL** (as Dhall's Prelude is imported by URL). Rejected: it needs a network or a
  path, a cache and hash pinning in every file. A library in the jar has one text per version and release.
- **Implicit availability of the whole library** (no include, like Pkl's `pkl:base`). Rejected for every module but
  the intrinsic modules: an explicit include keeps every library name of a file traceable to an include line of the
  file or of a file it includes, and a file without the include is unchanged. The prelude is the exception because
  0.1.0 scripts already use its names without an include; it adds no name a 0.1.0 script did not have.
- **One text for the prelude.** The first draft of this proposal. More than 200 declarations with their docs are
  several thousand lines in one file; go-to-definition on `find` would land in the middle of them, and every review of
  a new built-in would open the same file. Rejected for parts in folders.
- **One always-loaded module per folder** (`xini:prelude.collections`). Each would be a name that a file could try to
  include and that could change when the layout changes. Rejected: the division serves the reader, so it is not part of
  the language.
- **Parts side by side in one folder.** Twenty files in one list, and more with each release, hide what belongs
  together. Rejected for folders by topic.
- **Names of the prelude that no file may use**, as in 0.1.0. A reader would know `clamp` without looking. Rejected:
  every new member takes a name from all files that raise their header, so the library breaks files or stops growing.
- **Fixed types and check functions, and only the other functions free.** Rejected: types are what the library adds
  over the years, and `struct Queue` would fail in a raised file as soon as the prelude has a `Queue`. It also gives
  the reader two classes of library names to learn.
- **A closed list of fixed names as of 1.1, and new types only in modules that a file includes.** Nothing would break.
  Rejected: it freezes the prelude for ever. A type that every script needs in ten years could never join it, and
  nothing could undo that.
- **A marker at the declaration**, `#[shadows(prelude)]`. The reader sees the intent. Rejected: a file that raises its
  header would still fail until its author adds the marker, so the addition breaks it all the same.
- **The declaration wins over a `use` without a message**, as in 0.1.0, or the `use` wins. Rejected: languages decide
  it in both ways, so readers would guess. An error with `as` as the remedy leaves nothing to guess.
- **An own `List` in scripts and the built-in one in annotations.** Rejected: one name would have two meanings in one
  file.
- **Only the numbers, `boolean` and `string` as primitive types.** Rejected: no file gains much from an own `date` or
  `path`, and a value `2026-12-20` would have a type whose name can mean something else.
- **New primitive types as fixed names.** Rejected: each would take a name, as `regex` would.
- **`Any` as a supertype**, as `Object` in Java: `List<Any>`, conversion to it, casts back. Rejected: it brings
  subtyping into a language that has none, moves type errors from the load to the run, and makes every inference ask
  whether `Any` was meant. `Value` covers the dynamic case, and generic functions (XIP-0006) cover "for every type".
- **No root at all, one `to_string` per type.** Rejected: each new type would have to remember it, and a reader would
  find no place that says what all values share.
- **One module `xini:std`.** Rejected: small modules keep the visible set and the load budgets small, and let a version
  gate a whole module.
- **Frozen modules** (a shipped module never changes; new things come only as new modules). Rejected: every new unit
  or preset key would need a new module name. Per-member versions and preset editions keep one name and still let
  the declared version say where a file loads.
- **Restricted types as distinct types in scripts**, with implicit conversion to the base. Rejected: the script
  language has no implicit conversion today, and the rule would have to say how it reaches lists and maps. A
  restricted type is its base type in scripts, and the facets guard the keys.
- **Single-letter or unprefixed host prefixes.** Rejected: `c:` is a drive on Windows, so a prefix needs at least two
  characters.
- **One temperature type with conversion on access.** Rejected: the scales are affine, and an implicit conversion
  would round silently. Each value keeps its scale.

## Prior art

- **Pkl.** Standard library modules are Pkl code addressed as `pkl:<name>` (`import "pkl:math"`), and `pkl:base` is
  visible without an import ([language reference][language-reference]). Members carry `@Since { version = "..." }`, and
  a module declares `@ModuleInfo { minPklVersion = "..." }`, which "is enforced by the Pkl runtime"
  ([`base.pkl`][base-pkl]). XINI takes the scheme prefix, modules written in the language, per-member versions, and for
  the prelude alone the module visible without an import. It gates by the version the file declares, not by the version
  of the evaluator.
- **Rust prelude.** "The *prelude* is the list of things that Rust automatically imports into every Rust program"
  ([`std::prelude`](https://raw.githubusercontent.com/rust-lang/rust/master/library/std/src/prelude/mod.rs)). XINI
  takes a prelude that every file sees and that is ordinary source an editor opens, and its rank: "Names in the prelude
  can be shadowed by any other names" ([RFC 1560][rfc-1560]). Adding a trait still "can break existing code in a subtle
  way", so the 2021 edition got a prelude of its own ([Edition Guide][rust-2021-prelude]). XINI avoids editions of the
  prelude: a member enters by its version, and the methods of a file win over new ones.
- **Starlark.** Programs may redefine the predeclared names, also at the top level of a module. It "may be confusing to
  the reader", but it "permits names to be added to the predeclared block in later versions of the language" "without
  breaking existing programs" ([spec][starlark-spec]). XINI takes the rule and the reason, and warns for the check
  functions.
- **Go.** Predeclared identifiers live in the universe block, outside every package, so a package may declare the same
  name ([spec][go-spec]). Go 1.21 added the functions `min` and `max` ([release notes][go-1-21]). XINI takes the rank.
  It avoids that even `int` can be redefined.
- **Swift.** A type can hide the module of the same name, so that no qualified name reaches the module any more
  ([SE-0491][se-0491]). XINI lets nothing hide `xini.prelude`.
- **Java `java.lang`.** "Every compilation unit implicitly imports every public type name declared in the predefined
  package `java.lang`" ([JLS 7.3](https://docs.oracle.com/javase/specs/jls/se25/html/jls-7.html#jls-7.3)). XINI takes
  the one implicit module with real declarations, and one package of many source files; it avoids importing anything
  beyond it. An own class `List` or `Record` is allowed in Java. When `Record` joined `java.lang`, files that got their
  own `Record` by `import com.myapp.*` failed with "reference to Record is ambiguous" ([JEP 395][jep-395]). XINI gives
  every import a higher rank than the prelude, also a glob (XIP-0021).
- **Dhall.** The Prelude is imported by URL and protected by an appended SHA-256 hash, and an implementation "MUST fail
  and alert the user if hash verification fails" ([imports][imports]). XINI takes the hash check and the failure without
  fallback, and makes them internal. It avoids network imports and a hash in every file.
- **CUE.** An import path is "typically either the path of a builtin package" or the location of a package in a
  repository, and its interpretation is "implementation-dependent" ([spec][spec]). XINI reserves its namespace by an
  explicit prefix instead of by the shape of the path.
- **Java `javac --release`.** With `--release`, "only the supported documented API for that release may be used"
  ([javac](https://raw.githubusercontent.com/openjdk/jdk/master/src/jdk.compiler/share/man/javac.md)). XINI takes the
  model: the gate comes from data about each member and the declared target, not from documentation comments.
- **Swift `@available`.** `introduced` records the first version of a declaration. An `obsoleted` declaration "can no
  longer be used", and for `renamed` "the compiler displays the new name" in the error
  ([Attributes](https://raw.githubusercontent.com/swiftlang/swift-book/main/TSPL.docc/ReferenceManual/Attributes.md)).
  XINI takes `introduced` as the member version and the renamed hint as input for `xini migrate`. It allows `obsoleted`
  only at a new major version.
- **Rust editions and `unsafe`.** Editions are opt-in per crate, and crates of different editions "must seamlessly
  interoperate" ([Edition Guide][edition-guide]). `unsafe` opens a block that unlocks a fixed set of operations, and it
  "doesn't turn off the borrow checker or disable any of Rust's other safety checks" ([The Book][the-book]). XINI takes
  per-file opt-in with mixed versions in one load, the split between additive minor and meaning-changing major versions,
  and the `unsafe` model for XIP-0002.

[language-reference]: https://raw.githubusercontent.com/apple/pkl/main/docs/modules/language-reference/pages/index.adoc
[base-pkl]: https://raw.githubusercontent.com/apple/pkl/main/stdlib/base.pkl
[imports]: https://raw.githubusercontent.com/dhall-lang/dhall-lang/master/standard/imports.md
[spec]: https://raw.githubusercontent.com/cue-lang/cue/master/doc/ref/spec.md
[edition-guide]: https://raw.githubusercontent.com/rust-lang/edition-guide/master/src/editions/index.md
[rfc-1560]: https://raw.githubusercontent.com/rust-lang/rfcs/master/text/1560-name-resolution.md
[rust-2021-prelude]: https://raw.githubusercontent.com/rust-lang/edition-guide/master/src/rust-2021/prelude.md
[starlark-spec]: https://raw.githubusercontent.com/bazelbuild/starlark/master/spec.md
[go-spec]: https://raw.githubusercontent.com/golang/go/master/doc/go_spec.html
[go-1-21]: https://raw.githubusercontent.com/golang/website/master/_content/doc/go1.21.md
[se-0491]: https://raw.githubusercontent.com/swiftlang/swift-evolution/main/proposals/0491-module-selectors.md
[jep-395]: https://openjdk.org/jeps/395
[the-book]: https://raw.githubusercontent.com/rust-lang/book/main/src/ch20-01-unsafe-rust.md

## Open questions

None. The questions of the draft are settled, and the design above states the answers:

- **Library checks and `allow`.** Library types such as `Port` check in every mode, because their facets are data under
  fixed limits. Library functions are scripts: they need the `allow` of the calling file and the host's grant.
- **Basic math.** Every built-in of 0.1.0 stays in the prelude, the thirteen heavier float methods included; heavier
  functions that arrive later go to `xini:math`.
- **`#xini 1` files in the editor** get definition, hover, completion and semantic tokens from the prelude.
- **One prelude text or several:** one module, many parts, in folders.
- **A root for all types:** `Any` declares what every value has; it is no supertype. Every built-in type is declared.
- **Names.** The prelude has the lowest rank and takes no name from a file. Only the 30 names of the primitive types
  are fixed. This replaces the first rule of this proposal, by which no item could have a name of the prelude.
- **Intrinsics** are the start: each names its reason, and those that only wait for the language move into XINI.
- **`#[intrinsic]`** takes no argument, and `count()` returns `Q::Base`.
- **XIP-0004 and XIP-0005** land in 0.2.0 together with this proposal. The modules of the library are parsed with
  attributes on, whatever the state of the feature `syntax.attributes`.
- **The two `format` facets** are no intrinsics.
- **Short names for library types** in annotations come from a script `use`, in every script mode for a type that exists
  in every mode. XIP-0021 adds a `use` line that needs no script block.
- **Ounces** stay absent: an ounce is no whole number of micrograms.
- **Modules behind a host prefix** are not gated per member.
- **Presets in `xini export`** appear as values with the origin `library`, as from any included file. Flattened XINI
  output keeps the library's `#include` lines and declares the highest version among the files of the load.
- **`XiniSchema.toTemplate()`** writes `#xini 1.1`, the `#include` of the library module and the qualified annotation
  for a library type; it does not copy the declaration.
