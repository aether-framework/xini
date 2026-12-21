# XIP-0018: Wider numerics and arithmetic on bigint, decimal and temporal values

| Field | Value |
|---|---|
| XIP | 0018 |
| Title | Wider numerics and arithmetic on bigint, decimal and temporal values |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Scripts can read `bigint`, `decimal` and the temporal types today but cannot compute with them; this proposal gives
them arithmetic with exact rules, charged by size, and adds the script types `i128` and `u128`. Decimal division
always names its scale, date arithmetic follows `java.time`, and nothing depends on a clock or a time zone. Each part
is its own preview feature.

## Motivation

A file that prices something in `decimal` has to leave `decimal` to compute. There is no operator and no
conversion to `double` (`XINI2321`), so the only path is through text. This file loads today:

```xini
#xini 1
#scripts allow
[shop]
price: decimal = 1.10
qty: int = 3
start: date = 2026-01-31
total = ${ (self.price.to_string().parse<double>().unwrap() * self.qty.to<double>()).to_string() }
```

`total` is `3.3000000000000003` (probed): the value was declared `decimal` precisely to avoid this. The direct forms
fail:

| Expression | 0.1.0 |
|---|---|
| `self.big + self.big` with `big: bigint` | `XINI2307` "operator `+` is not defined for `bigint`" |
| `self.price * 2` | `XINI2307` "operator `*` is not defined for `decimal`" |
| `self.start + 1` | `XINI2302` "`date` and `int` do not mix in `+`" |
| `let v: i128 = 1;` | `XINI2202` "unknown type `i128`" |

A renewal date one month after `start`, a fee in cents summed over a list, a 96-bit identifier: each needs a
workaround or a host function.

## Design

### Overview

| Feature | Adds |
|---|---|
| `scripts.big_arithmetic` | operators and methods on `bigint` and `decimal`, conversions to and from them |
| `scripts.temporal_arithmetic` | `+` and `-` between temporal values, `duration` and `period`, and calendar methods |
| `scripts.wide_integers` | the script types `i128` and `u128` with the integer rules of 0.1.0 |

All three are pure, deterministic and charged. None reads a clock, a time zone or a locale.

### `bigint`

| Expression | Type | Rule |
|---|---|---|
| `a + b`, `a - b`, `a * b`, `-a` | `bigint` | exact |
| `a / b`, `a % b` | `bigint` | truncate toward zero, as Java `BigInteger.divide`; divisor zero traps `XINI3002` |
| `a.pow(e: u32)`, `a.abs()`, `a.signum()` | `bigint`, `bigint`, `int` | |
| `x.to<bigint>()` for every integer type | `bigint` | exact |
| `a.try_to<T>()` for every integer type `T` | `T?` | `None` when it does not fit |

A result with more than 4,096 decimal digits traps `XINI8180`. That is the cap that already applies to `bigint`
values a host hands over. Operands of different types do not mix: `big + 1` with an `int` literal adapts the literal
to `bigint`, but `big + self.n` with `n: int` is `XINI2302`, as for every pair of number types today.

### `decimal`

A `decimal` is an unscaled `bigint` and a scale, as Java's `BigDecimal`. Equality and ordering ignore the scale, as
they do in 0.1.0.

| Expression | Type | Rule |
|---|---|---|
| `a + b`, `a - b` | `decimal` | exact; scale is the larger of the two |
| `a * b` | `decimal` | exact; scale is the sum |
| `a / b` | - | `XINI8181`: "decimal division needs a scale: write `a.div(b, 2)`" |
| `a.div(b, scale: int)` | `decimal` | rounds half to even to `scale` places; divisor zero traps `XINI3002` |
| `a.round(scale: int)`, `a.scale()`, `a.abs()`, `-a` | `decimal`, `int`, `decimal`, `decimal` | half to even |
| `x.to<decimal>()` for every integer type and `bigint` | `decimal` | exact, scale 0 |
| `a.to<double>()` | `double` | nearest `double`; the one lossy conversion, and it is named |

An adaptable decimal literal adapts to `decimal` exactly from its text: `self.price * 1.5` is exact. The unscaled
value is capped at 4,096 digits and the scale at 0 ..= 4,096; a result outside traps `XINI8180`.

```xini
#xini 1.1
#feature preview scripts.big_arithmetic for 0.4
#scripts allow
[shop]
price: decimal = 1.10
qty: int = 3
total: decimal = ${ self.price * self.qty.to<decimal>() }
per_week: decimal = ${ self.total.div(7.to<decimal>(), 2) }
```

`total` is `3.30` and `per_week` is `0.47`. In Java: `price.multiply(BigDecimal.valueOf(qty))` and
`total.divide(BigDecimal.valueOf(7), 2, RoundingMode.HALF_EVEN)`.

### Temporal values

The rules are those of `java.time`, written as operators. `period` is a date-based amount (years, months, days),
`duration` an exact amount of time.

| Expression | Type | Rule, with the Java method it equals |
|---|---|---|
| `date + period`, `date - period` | `date` | `LocalDate.plus(Period)`: months first, then days; the day is clamped to the month's end (2026-01-31 plus one month is 2026-02-28) |
| `date - date` | `period` | `Period.between` |
| `datetime + duration`, `datetime - duration` | `datetime` | `LocalDateTime.plus(Duration)` |
| `datetime + period` | `datetime` | `LocalDateTime.plus(Period)` |
| `datetime - datetime` | `duration` | `Duration.between` |
| `offsetdatetime + duration`, `- duration`, `- offsetdatetime` | as above | the offset is kept; no time-zone rules |
| `time + duration`, `time - duration` | `time` | wraps around midnight, as `LocalTime.plus` |
| `period + period`, `-period`, `period * int` | `period` | component-wise, no normalisation |
| `d.plus_days(n)`, `d.plus_months(n)`, `d.plus_years(n)`, `d.day_of_week()`, `d.day_of_year()`, `d.days_until(e)` | as named | as the `java.time` methods of the same meaning |

A result outside the range of the type traps `XINI3001`. Adding an `int` to a date stays `XINI2302`; the help points
to `plus_days`.

### `i128` and `u128`

Two new script integer types with every rule of the eight integer types: adaptable literals, `to` and `try_to`
families, the `+%` and `+|` operators, `checked_*`, `T::MIN`, `T::MAX`, `T::BITS`. They are script-only types: they
are not key types and not host-passable, because no Java primitive holds them; `to<bigint>()` converts for storage.
`i128` is written as the type name, never as a literal suffix. Both names are ordinary names of the prelude with the
lowest rank (XIP-0001): a file that declares its own `struct i128` keeps it, and the built-in is `xini.prelude::i128`.

### Charges

Arbitrary precision costs more than one step. An operation on `bigint` or `decimal` charges `1 + d / 64` steps for
`+`, `-` and comparison, and `1 + (d1 * d2) / 4096` for `*`, `/`, `%`, `div` and `pow` per multiplication, where `d`
are digit counts. The charge is made before the work, so a 4,096-digit multiplication charges about 4,097 steps and
cannot run without them. Temporal operations charge one step. `i128` and `u128` charge as other integers.

### Java API

None. Key types, getters and host-passable types do not change.

### Command line

None beyond the new codes and the `--enable-preview` names.

### Language server

Hover shows the result type of the operators; the help of `XINI2302` for `date + int` names `plus_days`. No new
token type.

### Diagnostics

Numbers are provisional, in the block `XINI8180`-`XINI8189`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8180` | trap | `{type}` result exceeds {limit} digits | "the limit bounds the cost of exact arithmetic; round or divide earlier" |
| `XINI8181` | error | `/` on `decimal` needs a scale | "write `a.div(b, scale)`; rounding is half to even" |
| `XINI8182` | error | `{type}` is a script-only type and cannot be {stored or passed} | "convert it with `.to<bigint>()`" |

At stabilization `XINI8180` takes the next free code of the trap block `XINI3000`-`XINI3099`, the others the next
free codes of the type block `XINI2300`-`XINI2399`.

## Versioning

Each feature enters at **preview** with the lowest language version 1.1 in the release line that builds it. The
examples write `for 0.4` for that line. In a file without the feature, every form stays the error it is in 0.1.0
(`XINI2307`, `XINI2302`, `XINI2202`), reported as `XINI0228` where recognition applies: the operator node with an
operand of type `bigint`, `decimal` or a temporal type, and the type name `i128` or `u128` where the file has no type of
that name.

## Compatibility

Every new form is an error in 0.1.0 (table under Motivation). Values, getters and export of `bigint`, `decimal` and
temporal keys are unchanged; the canonical text of each type stays as it is. `INI-1` is untouched: an INI-level
file has no declared types and no scripts.

## Security

- **Authority.** None. No clock, time zone database or locale is read; `offsetdatetime` keeps its offset and never
  consults zone rules.
- **Secrets.** Unchanged: arithmetic on a secret value is a read of it, and the taint rule applies.
- **Limits.** The digit caps and the size-based charges bound time and memory; the charge precedes the work.
- **Supply chain.** None; `java.math` and `java.time` are in the JDK.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/arithmetic/bigint.results` | each row of the `bigint` table, signs and zero included |
| `script/arithmetic/decimal.results` | scales of `+` and `*`, `div` with half-to-even ties, equality ignoring scale |
| `script/arithmetic/decimal-errors.diagnostics` | `/` on `decimal` is `XINI8181` |
| `script/arithmetic/temporal.results` | month-end clamping, `Period.between`, midnight wrap, leap years |
| `script/arithmetic/wide.results` | `i128::MAX`, `u128` overflow families, `try_to` |
| `script/arithmetic/wide-errors.diagnostics` | `i128` as a key type or `extern fn` parameter is `XINI8182` |
| `script/budgets/big.counts` | charges of 10-, 100- and 1,000-digit multiplications |
| `script/traps/digits.diagnostics` | a 4,097-digit result traps `XINI8180` |
| `script/arithmetic/feature-off.diagnostics` | each form without its feature is `XINI0228` |

## Alternatives

- **Do nothing.** Hosts register functions for money and dates. Rejected: the round trip through `double` is the
  error `decimal` exists to prevent, and every host would write the same functions.
- **`/` on decimal with an implicit scale** (the larger operand scale, or a fixed precision as `MathContext`).
  Rejected: `1/3` has no exact result, and a silent scale hides rounding; Java's `divide` without a scale throws for
  the same reason.
- **Unbounded precision.** Rejected: cost would be unbounded; the cap matches the existing host cap.
- **Time-zone arithmetic.** Rejected for now: zone rules change with the JDK's database, which breaks determinism
  across hosts.
- **`i128` as a key type.** Deferred: `bigint` already stores any integer, and Java has no 128-bit primitive for the
  getters.

## Prior art

- **Java.** `BigDecimal.divide(BigDecimal, int, RoundingMode)` requires the scale for inexact quotients and throws
  `ArithmeticException` otherwise ([BigDecimal][java-bigdecimal]); `LocalDate.plus(Period)` clamps the day to the
  month's end ([LocalDate][java-localdate]). XINI takes both rules unchanged.
- **Python.** `decimal` follows the General Decimal Arithmetic specification with a context precision
  ([decimal][python-decimal]). XINI avoids a context: every rounding is written at the call.
- **Rust.** `i128` and `u128` are primitive integer types with the same operator families as the others
  ([Reference, Numeric types][rust-numeric]). XINI takes the types for scripts only.
- **CEL.** The Common Expression Language defines timestamp and duration arithmetic with overflow errors and no
  zone database in the core ([Language definition][cel-langdef]). XINI takes the same restraint.

[java-bigdecimal]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/math/BigDecimal.html
[java-localdate]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/time/LocalDate.html
[python-decimal]: https://docs.python.org/3/library/decimal.html
[rust-numeric]: https://doc.rust-lang.org/reference/types/numeric.html
[cel-langdef]: https://github.com/google/cel-spec/blob/master/doc/langdef.md

## Open questions

1. **Order of the three features.** Default: `scripts.big_arithmetic` first, since money is the most common need;
   temporal next; `i128` last or never.
2. **Mixed operands** (`decimal * int`). Default: not allowed; one explicit conversion, as for every pair of number
   types. The alternative, widening `int` to `decimal` implicitly, would be the only implicit conversion in XINI.
3. **The digit cap.** Default: 4,096 digits, the host cap. A smaller cap for scripts would make charges smaller.
4. **`i128` and `u128` at all.** No request names them. Default: keep the feature in this proposal, build it last,
   and withdraw it if no use appears.
5. **Interaction with quantity types.** Arithmetic on quantities over `decimal` belongs to XIP-0026. Default: this
   proposal adds nothing there.
6. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
