# XIP-0019: Collections: sets, ranges as values and lazy iterators

| Field | Value |
|---|---|
| XIP | 0019 |
| Title | Collections: sets, ranges as values and lazy iterators |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Scripts gain three built-in collection forms: `Set<T>`, an insertion-ordered set; ranges `a..b` and `a..=b` as
values outside a `for` head; and `Iter<T>`, a lazy pipeline whose elements are computed only when a terminal method
asks for them. All three are values with the semantics of 0.1.0 lists and maps: immutable, copied, pure and
charged per element. They are built-in types of the prelude, not user traits, so they do not wait for XIP-0006.

## Motivation

The script library has `List<T>` and `Map<K, V>` with eager methods: each of `map`, `filter` and `take` builds a new
collection. Three common tasks are awkward. This file loads today:

```xini
#xini 1
#scripts allow
[cluster]
hosts: List<string> = ["a", "b", "a", "c", "b"]
used: List<int> = [8000, 8001, 8003]
unique: List<string> = ${ {
    let mut seen: List<string> = [];
    for h in self.hosts { if !seen.contains(h) { seen.push(h); } }
    seen
} }
free: int = ${ {
    let mut found = -1;
    for p in 8000..9000 { if !self.used.contains(p) { found = p; break; } }
    found
} }
```

`unique` is `["a", "b", "c"]` and `free` is `8002` (probed). The problems:

- **No set.** De-duplication uses `contains` on a list, which is linear, so the loop is quadratic in steps. `Set`
  does not exist: `let s: Set<int> = [1];` is `XINI2305`, `let s: Set = 1;` is `XINI2202` "unknown type `Set`".
- **A range exists only in a `for` head.** `(1..5).len()` is `XINI2100` "expected `)`, found `..`", and `let r =
  1..5;` is `XINI2100`. A range cannot be passed, stored in a local, or asked `contains`.
- **No early exit in a pipeline.** `xs.filter(p).first()` runs `p` on every element, and charges for it, before
  `first` looks at one. The loop above with `break` is the only way to stop early.

## Design

### Overview

| Feature | Adds |
|---|---|
| `scripts.sets` | the type `Set<T>` and its methods |
| `scripts.ranges` | range expressions anywhere, the type `Range<T>` and its methods |
| `scripts.iterators` | the type `Iter<T>`, `iter()` on every collection and range, adapters and terminals |

Every new member is declared in the prelude of XIP-0001, with the stage and feature columns of XIP-0003. `Set`, `Range`
and `Iter` have the lowest rank there, like every name of the prelude: a file that declares its own `struct Set` keeps
it, also after it enables the feature, and reaches the built-in type as `xini.prelude::Set`. Range expressions always
have the built-in type.

### `Set<T>`

`T` is a type that may be a map key (the same rule as `Map<K, V>`). A set keeps the order of first insertion, as
`Map` does, so iteration and `to_string` are deterministic. Equality ignores order.

| Member | Result | Notes |
|---|---|---|
| `xs.to_set()` on a `List<T>`, `Set::new()` | `Set<T>` | duplicates dropped, first occurrence kept |
| `len`, `is_empty`, `contains(x)` | `int`, `bool`, `bool` | `contains` charges like a map lookup |
| `insert(x)`, `remove(x)` | `bool` | on a `let mut` place, as `Map.insert` and `Map.remove` |
| `union(o)`, `intersection(o)`, `difference(o)`, `is_subset(o)` | `Set<T>` or `bool` | order of the left side, then the right |
| `to_list()`, `iter()` | `List<T>`, `Iter<T>` | |

A `for` loop iterates a set. A set is not a key type and not host-passable; `to_list()` converts for storage. In
Java terms it is an unmodifiable `LinkedHashSet`.

### Ranges

```
range_expr = [ expr ] ( ".." | "..=" ) [ expr ] ;   (* lowest precedence above assignment, as in a for head *)
```

Both bounds are of one integer type or of `char`; an open bound is allowed only where a slice takes it
(`xs.slice_range(2..)`). The type is `Range<T>`.

| Member | Result |
|---|---|
| `len`, `is_empty`, `contains(x)`, `start`, `end`, `is_inclusive` | `int`, `bool`, `bool`, `T`, `T?`, `bool` |
| `rev()`, `step_by(n)`, `iter()`, `to_list()` | `Iter<T>`, `Iter<T>`, `Iter<T>`, `List<T>` |
| `xs.slice_range(r)`, `s.substring_range(r)` | `List<T>`, `string` |

`contains` and `len` take one step, whatever the size. `to_list()` charges per element before it builds the list.

### `Iter<T>`

An `Iter<T>` is a description of a pipeline, not a cursor: it is an immutable value, and a terminal method runs the
pipeline from the start each time. `let it = xs.iter(); it.first(); it.first()` gives the same element twice. This
keeps value semantics: nothing is consumed and nothing is shared.

| Kind | Members |
|---|---|
| sources | `iter()` on `List`, `Map` (pairs), `Set`, `Range`, `string` (`chars`) |
| adapters (lazy) | `map(f)`, `filter(p)`, `flat_map(f)`, `take(n)`, `skip(n)`, `take_while(p)`, `skip_while(p)`, `enumerate()`, `zip(other)`, `chain(other)`, `step_by(n)`, `rev()` on a range or list source |
| terminals | `to_list()`, `to_set()`, `to_map()` on pairs, `fold(init, f)`, `count()`, `sum()`, `min()`, `max()`, `first()`, `last()`, `find(p)`, `any(p)`, `all(p)`, `join(sep)` |

A terminal pulls elements one at a time through the adapters and stops as soon as its answer is known. `first`,
`find`, `any`, `all`, `take` and `take_while` stop early.

```xini
#xini 1.1
#feature preview scripts.sets for 0.4
#feature preview scripts.ranges for 0.4
#feature preview scripts.iterators for 0.4
#scripts allow
[cluster]
hosts: List<string> = ["a", "b", "a", "c", "b"]
used: List<int> = [8000, 8001, 8003]
unique: List<string> = ${ self.hosts.to_set().to_list() }
free: int = ${ {
    let taken = self.used.to_set();
    (8000..9000).iter().find(|p| !taken.contains(p)).unwrap_or(-1)
} }
```

In Java the last line is `IntStream.range(8000, 9000).filter(p -> !taken.contains(p)).findFirst().orElse(-1)`.
Unlike a Java `Stream`, an `Iter` may be used any number of times.

**Purity and traps.** Closures are pure, so laziness is unobservable except in two ways, both specified: the steps
charged, and traps. A closure is called only for elements that a terminal pulls; a trap in `map` for an element that
is never pulled does not happen. The order of calls is element by element through the whole pipeline, as in Java
streams, not stage by stage as with the eager list methods.

**Limits.** Each element pulled through each adapter charges one step, as each element of an eager method does
today. An `Iter` cannot be stored in a key, passed to the host, displayed or compared (`XINI8190`), so no pipeline
outlives its evaluation. The eager methods of `List` and `Map` stay as they are.

### Java API

None. No new key type; values that reach the host are lists and maps, as today.

### Command line

None beyond the new codes and the `--enable-preview` names.

### Language server

Hover shows `Set<T>`, `Range<T>` and `Iter<T>`; completion offers the members of the prelude for the feature the
file enables (XIP-0003). No new token type.

### Diagnostics

Numbers are provisional, in the block `XINI8190`-`XINI8199`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8190` | error | `{type}` cannot be {stored in a key, passed to the host, displayed, compared} | "collect it first: `.to_list()`" |
| `XINI8191` | error | `{type}` cannot be an element of a set | "set elements follow the rules of map keys" |
| `XINI8192` | error | the bounds of a range must have one integer type or `char`, found `{a}` and `{b}` | "convert one bound with `.to<T>()`" |
| `XINI8193` | lint `eager-then-first`, warn | `{method}` builds a whole list before `{terminal}` looks at one element | "insert `.iter()` before `{method}`" |

At stabilization they take the next free codes of the type block `XINI2300`-`XINI2399` and, for the lint, of the
lint block `XINI2800`-`XINI2899`.

## Versioning

Each feature enters at **preview** with the lowest language version 1.1, in the release line that builds it; the
example writes `for 0.4` for that line. In a file without the feature, `Set`, `Iter` and `Range` stay unknown type
names and a range outside a `for` head stays `XINI2100`; each is reported as `XINI0228` where recognition applies
(the type name where the file has no type of that name, and the `..` token that the parser already rejects). The `for`
loop over `a..b` keeps its 0.1.0 meaning in every file.

## Compatibility

Every new form is an error in 0.1.0 (see Motivation). Member names are added to the built-in types `List`, `Map`
and `string` (`iter`, `to_set`, `slice_range`, `substring_range`); a call of such a name is `XINI2209` "no field or
method" in 0.1.0, so no loading file changes. The eager methods, their results and their charges are unchanged.
In 0.1.0 a file may already declare its own `struct Set`, `struct Range` or `struct Iter` (`Set` and `Range` probed); it
keeps its meaning. `INI-1` is untouched: an INI-level file has no scripts.

## Security

- **Authority.** None; all members are pure.
- **Secrets.** Unchanged: a collection built from a secret value is a read of it, and the taint rule applies.
- **Limits.** Every element pulled is charged; `contains` on a set and on a range is bounded; materialising a range
  charges its length first. An `Iter` cannot escape its evaluation.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/collections/sets.results` | insertion order, equality ignoring order, set operations, `insert` on a `let mut` set |
| `script/collections/set-errors.diagnostics` | a float or a struct with a float as element is `XINI8191`; a set as key type is `XINI8190` |
| `script/collections/ranges.results` | `len`, `contains`, inclusive and exclusive, `char` ranges, `rev`, `step_by` |
| `script/collections/own-names.results` | a file with its own `struct Set` gives the same result with and without the feature; `xini.prelude::Set` is the built-in |
| `script/collections/range-errors.diagnostics` | mixed bound types are `XINI8192` |
| `script/collections/iterators.results` | each adapter and terminal; reuse of one `Iter` gives the same result |
| `script/collections/laziness.results` | a `map` that would trap on the fifth element does not trap under `first()` |
| `script/budgets/iterators.counts` | `(0..1000000).iter().first()` charges a constant; the eager form charges per element |
| `script/collections/feature-off.diagnostics` | each form without its feature is `XINI0228`; `for i in 1..5` loads everywhere |

## Alternatives

- **Do nothing.** Loops with `break` cover early exit, and lists cover sets. Rejected: the quadratic de-duplication
  and the manual loops are the commonest script code in configuration files that compute lists.
- **Make the eager methods lazy.** Rejected: it would change when traps happen and what is charged in files that
  load today.
- **Iterators as cursors that are consumed.** Java streams and Rust iterators are single-use. Rejected: a consumed
  value would be the first mutable value that can be shared, against value semantics.
- **A user `Iterator` trait now.** Rejected for this proposal: it waits for XIP-0006 and would let user code run
  inside reviewed intrinsics. A later proposal can let user types produce an `Iter<T>`.
- **Generators with `yield`.** A function that yields elements one by one would need suspended state, which no
  other XINI value has. Rejected: adapters over sources cover the configuration cases. This proposal does not claim
  the reserved word `yield`; by the rule of XIP-0027 it becomes a guiding word.
- **Hash-ordered sets.** Rejected: iteration order would depend on hash codes, which breaks determinism.

## Prior art

- **Java streams.** "Streams are lazy; computation on the source data is only performed when the terminal operation
  is initiated", and they are consumable: "the elements of a stream are only visited once during the life of a
  stream" ([java.util.stream][java-stream]). XINI takes the laziness and avoids the single use.
- **Kotlin sequences.** "Sequences perform all the processing steps one-by-one for every single element", while
  iterables complete each step for the whole collection first ([Sequences][kotlin-sequences]). XINI keeps both
  styles, as Kotlin does.
- **Rust.** Ranges are values of `Range<T>` and `RangeInclusive<T>` ([std::ops::Range][rust-range]); iterator
  adapters are lazy ([std::iter][rust-iter]). XINI takes the syntax and the adapter names.
- **Python.** "A set object is an unordered collection of distinct hashable objects" ([Set types][python-set]).
  XINI keeps insertion order instead, as its maps do.

[java-stream]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/stream/package-summary.html
[kotlin-sequences]: https://kotlinlang.org/docs/sequences.html
[rust-range]: https://doc.rust-lang.org/std/ops/struct.Range.html
[rust-iter]: https://doc.rust-lang.org/std/iter/index.html
[python-set]: https://docs.python.org/3/library/stdtypes.html#set-types-set-frozenset

## Open questions

1. **A set literal.** `{1, 2}` collides with a block. Default: none; `[1, 2].to_set()` is the form.
2. **Sets as key types.** Default: no; a list of unique values stays the data form, and XIP-0001 types can add a
   `unique` facet later.
3. **Open range bounds** outside slicing (`5..`). Default: only as an argument of `slice_range` and
   `substring_range`, where the end is known.
4. **The lint `eager-then-first`.** Default: on at warn for `filter(...).first()`, `map(...).first()` and
   `filter(...).any()`.
5. **Order with XIP-0006.** Default: independent; a user `Iterator` trait is a later proposal on top of `Iter<T>`.
6. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
