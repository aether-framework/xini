# XIP-0026: Quantity types, second step

| Field | Value |
|---|---|
| XIP | 0026 |
| Title | Quantity types, second step |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Quantity types (`unit Ticks: long { t = 1, sec = 20t }`) gain six independent additions: a host check that a file's
units mean what the application expects, decimal amounts that are whole in the base unit (`1.5sec`), `checked_*`
arithmetic, range patterns, extra units for the built-in `duration` and `size`, and floating-point base types. Each
part can be scheduled on its own; the host check is the most useful and the smallest. Quantities with dimensions
(`Ticks / duration`) are sketched and left open.

## Motivation

A quantity type gives a number a unit that the type checker follows. This file loads today, and an application that
registered a record for `Ticks` reads `respawn` as 60 base units:

```xini
#xini 1
unit Ticks: long { t = 1, sec = 20t }
[wave]
respawn: Ticks = 3sec
```

Six gaps show up as soon as the type is used in earnest. Each line below was probed against 0.1.0:

- **The host cannot check the units.** `XiniLoader.Builder.quantity("Ticks", Ticks.class)` compares the name and
  the base type only; its contract says "Only the name is compared, not the units, so the count is in the base unit
  of the file". A file that writes `unit Ticks: long { t = 1, sec = 25t }` loads, and every `sec` in it is 25 base
  units where the game expects 20. Nothing notices. In Java terms: the application declares
  `record Ticks(long count)` and trusts that every file agrees on what a count is.
- **No fractional amounts.** `1.5.sec` in a script is `XINI2323` "a postfix unit needs an integer that `long`
  contains, found `double`", although 1.5 seconds are exactly 30 ticks. The author writes `30t` and loses the
  intent.
- **No `checked_*`.** `2t.checked_add(3t)` is `XINI2209` "no field or method `checked_add` on type `Ticks`". The
  integers have `checked_add`; a quantity has only the trapping, wrapping (`+%`) and saturating (`+|`) operators.
- **No range patterns.** `match d { 0t..=10t => ... }` is `XINI2405` "pattern of type `range` cannot match a value
  of type `Ticks`"; the author writes a guard `x if x <= 10t`.
- **No own units for `duration` and `size`.** `unit duration { tick = 50ms }` gives `XINI1122` "`duration` cannot
  name a quantity type: it is a built-in type", then `XINI1128` and `XINI1102`. A game that counts in ticks of 50 ms
  cannot write `timeout: duration = 40tick`.
- **Only integer base types.** `unit Ratio: double { r = 1 }` is `XINI1121` "the base type of a quantity type must
  be an integer type, found `double`". A unit with a factor that is not a whole number of the base, such as the
  ounce in the mass module of the standard library (XIP-0001), cannot be declared.

Dividing one quantity by another of a different type is `XINI2302` "`Ticks` and `duration` do not mix in `/`"
(probed); dividing two `Ticks` gives a plain `long` and loads. That is correct today and stays so.

## Design

### Overview

The six parts are independent. Each enters as its own preview feature of XIP-0003 and can be scheduled, changed or
dropped alone:

| Part | Feature | Where it is visible |
|---|---|---|
| A. Host unit check | none: Java API only | `XiniLoader.Builder`, `BindOptions` |
| B. Whole decimal amounts | `units.decimal_amounts` | data values and scripts |
| C. `checked_*` on quantities | `scripts.quantity_checked` | scripts |
| D. Range patterns over quantities | `scripts.quantity_ranges` | scripts |
| E. Units of `duration` and `size` | `units.builtin_extension` | file level |
| F. Floating-point base types | `units.float_base` | file level and scripts |

### A. Host unit check

The application states the factors it relies on. A load compares them with every declaration of the type name in the
load graph:

```java
// in XiniLoader.Builder
/**
 * Requires that every declaration of a quantity type declares the given units with the given factors.
 *
 * <p>Each entry maps a unit name to its factor in base units. A declaration that lacks a listed unit fails the load
 * with {@code XINI5070}; one that declares it with another factor fails with {@code XINI5071}. Units the map does
 * not list are allowed. A load in which no file declares the type is not affected. The check runs on load, on
 * reload and before a save, like the base-type check of {@link #quantity(String, Class)}.
 *
 * @param typeName name of the quantity type, as in {@code unit Ticks: long}
 * @param factors unit names mapped to their factors in base units, at least one entry, at most 256
 * @return this builder
 * @throws NullPointerException if an argument, a key or a value is {@code null}
 * @throws IllegalArgumentException if the name cannot name a quantity type, a key is not a unit name, a factor is
 *                                  not positive, or the name has expectations already
 */
@NotNull
@Contract("_, _ -> this")
Builder expectUnits(@NotNull String typeName, @NotNull Map<String, Long> factors);
```

```java
XiniConfig config = Xini.loader()
        .quantity("Ticks", Ticks.class)
        .expectUnits("Ticks", Map.of("t", 1L, "sec", 20L))
        .load(Path.of("wave.xini"));
```

`BindOptions` gains the same method for a binding that brings its own quantity record. The method takes only JDK
types, so the facade rule holds. The check compares exact integers; with part F, a factor of a floating-point type is
compared as the `double` the file declares.

### B. Whole decimal amounts

A unit literal may have a decimal amount when the amount times the factor is a whole number of base units. It is
exact decimal arithmetic, never a `double`:

```xini
#xini 1.1
#feature preview units.decimal_amounts for 0.3
unit Ticks: long { t = 1, sec = 20t }
[wave]
respawn: Ticks = 1.5sec     # 30 base units
grace: Ticks = 0.05sec      # 1 base unit
```

`1.3sec` (26 base units) is allowed; `0.01sec` (0.2 base units) is the new error `XINI1160` "`0.01sec` is not a
whole number of `t`" with the help "the smallest step of `sec` is `0.05sec`". In scripts the same rule holds for a
literal `1.5sec` and for the postfix form `1.5.sec` on a constant; on a run-time `double` the postfix form stays
`XINI2323`, because the check would move to run time. Saving keeps the spelling the file used.

### C. `checked_*` on quantities

The methods of the integer types, with the same names and the result `T?`:

| Method | Meaning |
|---|---|
| `checked_add(other: T) -> T?` | `None` where `+` would trap |
| `checked_sub(other: T) -> T?` | `None` where `-` would trap |
| `checked_mul(n: B) -> T?` | `B` is the base type |
| `checked_div(n: B) -> T?` | `None` for division by zero |

They are declared in the prelude of XIP-0001, next to the integer methods, so hover and go-to-definition work.

### D. Range patterns over quantities

`a..b` and `a..=b` patterns accept unit literals of the scrutinee's type; both ends must be constants of that type.
Exhaustiveness is checked as for integers, over the base count:

```xini
level: string = ${ match self.respawn { 0t..=20t => "fast", 21t..=1200t => "normal", _ => "slow" } }
```

### E. Units of `duration` and `size`

A file may add units to the two built-in quantity types. The form is the existing unit declaration without a base
type, and it only adds:

```xini
#xini 1.1
#feature preview units.builtin_extension for 0.3
unit duration { tick = 50ms }
unit size { block = 4KiB }
[game]
timeout: duration = 40tick      # 2 seconds
```

Rules: a factor is written in a built-in unit or an earlier added one; it must be a whole number of the base (`ns`,
`B`); a name equal to a built-in unit of version 1.0 is `XINI1125` "unit defined twice"; the units are file-local unless
the declaration is `pub`, as other declarations of named files are. Java reads the value as a `Duration` or a `long` of
bytes, as before. A file without the feature keeps today's `XINI1122`.

The library may add units to the two types as well (XIP-0001). A unit that arrives later is no clash: the file's own
unit of that name wins, so a file with `unit duration { week = 5d }` keeps its week after it raises its header. An own
unit, like a later built-in one, is read in scripts and at keys declared `duration` or `size`. `x = 40tick` without a
declared type stays text.

### F. Floating-point base types

`unit Ratio: double { r = 1, pct = 0.01r }` declares a quantity type over `f64`; `f32` is also allowed. Arithmetic
follows the float rules of the script language: no traps on overflow, no wrapping or saturating operators (`+%` on a
float quantity is `XINI1161`), `checked_*` absent. Equality, ordering and map keys follow the base type. A float base
type cannot be a map key (`XINI2315`, as for `double`). The Java side reads `XiniQuantity.toDouble()`, a new method;
`count()` throws `IllegalStateException` for a float quantity.

### Sketch: quantities with dimensions

A rate such as ticks per second would need a declared derived type, for example
`unit TickRate = Ticks / duration`. It brings units of units, simplification and display rules. It is not part of
this proposal; open question 4 keeps it out until a real use appears.

### Java API

`XiniLoader.Builder.expectUnits(String, Map<String, Long>)` and `BindOptions.expectUnits(String, Map<String, Long>)`
(part A), and `XiniQuantity.toDouble()` (part F). No signature names an Aether Nodes type. The builder is
`@ApiStatus.NonExtendable`, so adding methods breaks no implementer.

### Command line

None. The command line has no host records and cannot know what an application expects; `xini check` reports the
new data-level codes of parts B, E and F like any other.

### Language server

Hover on a unit literal shows its value in base units (`1.5sec = 30t`). Completion of units after a number (XIP of
the completion work) offers added units of part E. Highlighting needs no change.

### Diagnostics

Numbers are provisional. While a part is preview its codes take the next free numbers of `XINI8000`-`XINI8999`
(XIP-0003); the numbers below are the ones they take at stabilization.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI1160` | error | `{literal}` is not a whole number of `{base}` | "the smallest step of `{unit}` is `{step}`" |
| `XINI1161` | error | `{operator}` is not defined for a quantity type over `{float}` | "use `+`, `-`, `*` or `/`" |
| `XINI5070` | error | `{file}` declares `{type}` without the unit `{unit}`, which the application expects | "declare `{unit} = {factor}{base}`" |
| `XINI5071` | error | unit `{unit}` of `{type}` is {actual} base units in `{file}`; the application expects {expected} | "the application relies on the factor; change the declaration or ask its author" |

`XINI5070` and `XINI5071` belong to `XiniBindCodes` of the facade, next to `XINI5056`.

## Versioning

Part A changes no file and needs no language version. Parts B to F are preview features of release line `0.3` or
later, each with the lowest language version 1.1, used with `#feature preview <name> for <line>` and the host's
grant of XIP-0003. A `#xini 1` file sees each form exactly as today: `XINI2323`, `XINI2209`, `XINI2405`, `XINI1122`,
`XINI1121` keep their meaning, and the help of each gains "this needs the feature `{name}`" (`XINI0228`). At
stabilization a part joins the language version of its release.

## Compatibility

No file that loads today changes meaning. Every form of parts B to F is an error in 0.1.0 (the codes in Motivation).
Part A is opt-in: a loader that does not call `expectUnits` behaves as today. The record registration and its
`XINI5056` are unchanged. `INI-1` is untouched: an INI-level file has no unit declarations and no typed values.

## Security

- **Authority.** None is added: unit declarations and the host check run no script and read no new file.
- **Secrets.** A `secret` quantity key stays masked in `XINI5070`/`XINI5071`; these codes name the unit and the
  factor, never a key's value.
- **Limits.** Decimal amounts are checked with exact arithmetic bounded by the existing digit limit of numeric
  literals; the expectation map has at most 256 entries per type and 1,024 types per loader, as `quantity`.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `core/quantity/host-units` (API runner) | matching factors load; a missing unit is `XINI5070`; a different factor is `XINI5071`; extra units load; no declaration loads |
| `core/quantity/decimal-amounts` | `1.5sec` is 30 base units; `0.01sec` is `XINI1160`; the saved file keeps `1.5sec` |
| `script/quantity/checked` | `checked_add` at `MAX` gives `None`; `checked_div` by zero gives `None` |
| `script/quantity/range-patterns` | ranges of unit literals match; a gap is a non-exhaustive match error; mixed types are `XINI2405` |
| `core/quantity/builtin-extension` | `40tick` reads as 2 s; a factor of 1.5 ns is an error; a duplicate of `ms` is `XINI1125`; `x = 40tick` is text; with a test built-in unit `week` at 1.2, an own `week` gives the same value at 1.1 and at 1.2 |
| `core/quantity/float-base` | `unit Ratio: double` loads; `+%` is `XINI1161`; a map key of it is `XINI2315` |
| `core/quantity/feature-off` | each form without its feature keeps its 0.1.0 code and gains the `XINI0228` help |

## Alternatives

- **Do nothing.** Applications keep trusting the file's factors, and authors keep writing `30t` for one and a half
  seconds. Rejected for part A; acceptable for the others until someone asks.
- **Host check by a unit declaration string** (`expectUnits("Ticks", "long { t = 1, sec = 20t }")`). It reuses the
  file grammar but makes the Java side parse XINI text and report syntax errors at run time. Rejected for a map.
- **Decimal amounts as `double`.** `0.1sec` would round. Rejected: quantities are exact by design.
- **Dimensions now.** F# shows that a full unit algebra is a large feature. Rejected for this step.

## Prior art

- **F# units of measure** checks units at compile time and erases them at run time; derived units like `m/s` are
  part of the type system. XINI takes the compile-time check, avoids the algebra. [F# units][fsharp]
- **JSR 385 (Indriya)** models quantities and units as Java objects with conversion at run time. XINI takes the idea
  that the application states which unit it expects. [JSR 385][jsr385]
- **Rust integer methods** `checked_add` and friends return `Option`. XINI already copies them for integers and
  extends the same names. [Rust i64][rust]

[fsharp]: https://learn.microsoft.com/en-us/dotnet/fsharp/language-reference/units-of-measure
[jsr385]: https://unitsofmeasurement.github.io/unit-api/
[rust]: https://doc.rust-lang.org/std/primitive.i64.html#method.checked_add

## Open questions

1. **Pull part A forward.** It touches no file and no language version. Default: schedule it on its own, in the
   first release that has room, ahead of the other parts.
2. **Ounces.** The mass module of XIP-0001 has a microgram base; an ounce is not whole in it. Default: absent. With
   part F, a library type over `double` could carry it; with part B, a finer base could. Decided in XIP-0001.
3. **Decimal postfix on run-time values.** Default: only constants; a run-time `x.sec` with `x: double` stays
   `XINI2323`, and `Ticks::sec(x)` is not added.
4. **Dimensions.** Default: not proposed until an application needs rates in a file.
5. **Scope of added units (part E).** Default: file-local, `pub` exports them through a named file. A global
   registration by the host is not proposed.
6. **Code numbers.** Default: as listed; a number taken when a part is built moves to the next free one of its block.
