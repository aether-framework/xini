# XIP-0043: Value objects on the data level

| Field | Value |
|---|---|
| XIP | 0043 |
| Title | Value objects on the data level |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A file can declare a data `struct` at file level, `struct Vec2 { x: Px, y: Px }`, and write its values as literals
in keys, lists and maps, `spawn: Vec2 = Vec2 { x: 64px, y: 128px }`, in every script mode, with field defaults and
an explicit partial override `{ x: 70px, .. }`. Such values bind to Java records, read without allocation through
`XiniStructArray`, and are stored packed, so that thousands of small values cost little heap. The forms arrive as
the preview feature `data.structs` at language version 1.1, with benchmarks and numeric targets that are measured
before the representation changes.

## Motivation

Configurations of some applications are full of small structured values. The example in this proposal is a 2D
game engine (the author's Glazz2D, not yet public). A game built on it describes its player, its sprites, its tiles
and its input in configuration: positions and sizes in pixels, colours, rectangles cut from a sprite sheet, frame
timings in milliseconds or ticks, key bindings. Each value is two to four numbers, most have a unit, and there are
thousands of them: a sprite sheet of 2,500 frames has 10,000 numbers, a 64 by 64 tile map 8,192 cells. The engine
needs three things from its configuration:

- **Types.** A position is a `Vec2` of two pixel values, not two unrelated keys and not a string the engine parses.
  A missing `y` or a `y` in milliseconds is a load error with a position in the file.
- **Little heap and little garbage.** The engine loads its configuration at start and on hot reload, while a frame
  must finish in 16 ms. Every object the loader keeps or throws away is work for the garbage collector.
- **Large values that stay cheap.** A tile map or a sprite sheet is one list of thousands of value objects. Because
  values have no identity, the loader may store and share them in whatever layout is cheapest.

XINI 0.1.0 has none of this on the data level. The closest form is a subsection per value. This file loads:

```xini
#xini 1
unit Px: u16 { px = 1, tile = 16px }

[player]
frame = 120ms
frames_x: List<Px> = [0px, 16px, 32px, 48px]
frames_y: List<Px> = [0px, 0px, 0px, 0px]

[player.spawn]
x: Px = 4tile
y: Px = 128px

[player.tint]
r = 255
g = 180
b = 0
```

What goes wrong, each probed on 0.1.0:

- **There is no literal.** `spawn = Vec2 { x: 64px, y: 128px }` loads as the text `Vec2 { x: 64px, y: 128px }`.
  `spawn: Vec2 = ...` is `XINI1100` "unknown type `Vec2`". A line `struct Vec2 { x: int, y: int }` is `XINI1300`
  "unknown modifier `struct`". `{ x: 64, y: 128 }` is `XINI1010` "map is not closed; expected `=`". A map
  `{ x = 64, y = 128 }` loads, as an untyped `Map<string, int>` without required fields or units.
- **Script structs do not reach data keys.** A `struct` in a `script { }` block types a computed key only, because
  item blocks do not exist in `deny` and `text` files. `spawn = ${ Vec2 { x: 64, y: 128 } }` loads in `allow` and
  reads as `XiniValue.Struct`, but `bind` to a record with a component `Vec2 spawn` fails with `XINI5000` "key
  `player.spawn` does not exist": a record component of record type is always a section.
- **Lists of value objects do not exist.** List elements are literals. Frames become parallel lists that can drift
  apart in length.
- **Units do not bind to `int`.** Binding `record Vec2(int x, int y)` to `[player.spawn]` above is `XINI5001`
  "`player.spawn.x` is of type `Px`, the application reads it as `int`".
- **It is expensive.** Measured on 0.1.0 (single runs on Temurin 25.0.5.1, G1; allocation from
  `ThreadMXBean.getTotalThreadAllocatedBytes`, retained heap after `System.gc()`):

| 10,000 values as | Allocated during load, per value | Retained, per value | One read, allocated |
|---|---|---|---|
| 2,500 sections `[sprite.sN]` of four `int` keys `x y w h` | 19.3 KB | 1,098 B | `getInt`: about 500 B (path parsing) |
| the same keys declared `x: Px = 16px` | 26.3 KB | 1,577 B | `getQuantity`: about 150 B |
| one `List<int>` of 10,000 elements | 3.1 KB | 340 B | `getList`: 155 B per element |
| one `List<Px>` of 10,000 elements | 6.4 KB | 262 B | - |

A heap histogram explains the numbers. Every data key keeps about 20 objects: spans, a declaration and its chain,
a resolved entry, provenance, an origin, a path, query memo slots, map entries, the `XiniValue`, its `BigInteger` and
the spelling of the value; the value is about a tenth of the 1,098 bytes. Every list element keeps its own
`XiniValue.Int`, `BigInteger` and spelling string, and the load holds a second `XiniValue.Int` per element.

A Java developer knows the wish from records: `record Vec2(int x, int y)` is the right shape, and Project Valhalla
will one day let such values live flat in arrays. XINI can give configuration the same model now: its values
already have no identity, so the loader is free to store them flat.

## Design

### Overview

1. **A data `struct` declaration** at file level, beside `unit` and the `enum` and `type` declarations of XIP-0001.
   It is data: it runs nothing, and it means the same in a `deny`, a `text` and an `allow` file.
2. **A struct literal** in value position, as a list element, as a map value and as a field value:
   `Vec2 { x: 64px, y: 128px }`, and `{ x: 64px, y: 128px }` where the struct type is already known.
3. **Defaults and partial overrides.** A field may declare a default. A literal that ends with `..` takes the fields
   it does not name from the value that the next lower definition of the same key gives.
4. **Scripts** see a data struct as a struct type: field access, `==`, `match` with struct patterns, and `impl`
   blocks in the declaring file.
5. **Java** binds a struct value to a record, a list of them to a `List` of records, and reads lists of struct values
   without allocation through `XiniStructArray`.
6. **Representation.** Values of a data struct whose fields are all fixed-width are stored packed in primitive
   arrays, lists of them in one array, and equal values are shared. No API exposes the layout.
7. **Measured first.** The benchmarks of section Benchmarks are added before the representation changes, and the
   targets there decide whether the packed representation ships.

### Declaring a data struct

```
struct-decl   = { ws } [ "pub" ws { ws } ] "struct" ws { ws } type-ident { ws } field-body { ws } [ comment ] eol ;
field-body    = "{" [ field-decl { "," field-decl } [ "," ] ] "}" ;   (* may span lines, like a map *)
field-decl    = { doc-comment } identifier { ws } ":" { ws } type-name [ { ws } "=" { ws } element ] ;
```

`type-ident`, `type-name`, `element` and `doc-comment` are the productions of chapter 10, XIP-0001 and XIP-0005.

```xini
#xini 1.1
#feature preview data.structs for 0.3
#module glazz.geom
unit Px: u16 { px = 1, tile = 16px }
unit Ticks: u32 { t = 1, sec = 60t }

/// A point or a size in pixels.
pub struct Vec2 { x: Px, y: Px }

/// A colour; alpha defaults to opaque.
pub struct Color { r: u8, g: u8, b: u8, a: u8 = 255 }

/// A rectangle cut from a sprite sheet.
pub struct Rect { pos: Vec2, size: Vec2 = Vec2 { x: 1tile, y: 1tile } }

pub enum Key { Left, Right, Up, Down, Space }
pub struct Binding { key: Key, hold: Ticks = 0t }
```

- **Recognition.** At version 1.1, in a file that enables `data.structs`, a line in key position is a struct
  declaration when it matches S1 `struct _ IDENT ? {` or S2 `pub _ struct _ IDENT ? {`, by the mechanism of the
  unit, enum and type declarations. A matched line is committed: a malformed rest is `XINI1140`, never an entry.
  `struct = x`, `[struct]` and `struct.kind = 1` stay an entry, a section and an entry.
- **Placement, scope, names, visibility, inactive branches.** As for the enum declaration of XIP-0001: before the
  first section header (`XINI1131`), file scope, no modifier (`XINI1304`), `pub` for other files, `module::Name` in
  annotations (`XINI1100`, `XINI1132`), one type namespace per file shared with script items (`XINI1123`), and
  `XINI1716` for every diagnostic in an inactive branch.
- **Field types.** A field has one of these types: a built-in scalar type of chapter 10, 6.2 (integers, floats,
  `decimal`, `bool`, `char`, `string`, `duration`, `period`, `size`, the temporal types, `path`, `uri`); a quantity
  type; a data enum or restricted type of XIP-0001; another data struct; `List<T>` or `Map<string, T>` over these.
  An optional type `T?`, a script-defined type and a `type` alias are `XINI8430`: a struct with an optional field
  is not storable in a key, and a script type does not exist in every mode.
- **Acyclic.** A data struct that contains itself, directly, through another struct, or through a list or a map, is
  `XINI8431`, labelled at the field that closes the cycle. Every value of a data struct is therefore a finite tree,
  and the depth of a type is known when it is declared.
- **Field names** are identifiers, unique in the declaration (`XINI1141`, which names the field), at most 64 per
  struct (`XINI8430`). A struct without fields, `struct Marker {}`, is allowed; its one value is `Marker {}`.
- **Defaults.** `= element` gives a default: a literal of the field's type, checked when the declaration is read,
  including a struct literal of another data struct. A default never refers to another field or to a key.
- **Secret fields** do not exist. `secret x: string` in a field body is `XINI8438` with the help "mark the key
  `secret`; a struct value is secret as a whole" (see Security).

### Writing a struct value

```
struct-lit    = type-ref { ws } "{" { ws } [ field-inits ] { ws } "}" ;
anon-lit      = "{" { ws } [ field-inits ] { ws } "}" ;              (* only where a struct type is expected *)
field-inits   = ( field-init { "," field-init } [ "," ".." ] | ".." ) [ "," ] ;
field-init    = identifier { ws } ":" { ws } element ;
type-ref      = [ module-name "::" ] type-ident ;
element       = ... | struct-lit | anon-lit ;                         (* chapter 10, 5.9, extended *)
```

A struct literal may stand wherever a value or an element may stand: as the value of a key, as an element of a
list, as a value of a map, as a field value and as a field default. It may span lines like a list. `..` may stand
only as the last item of the outermost literal of a key's value (see Defaults and partial overrides).

The file `game.xini` of the game, which includes the module above:

```xini
#xini 1.1
#feature preview data.structs for 0.3
#include 'geom.xini'

[player]
spawn: glazz.geom::Vec2 = glazz.geom::Vec2 { x: 4tile, y: 128px }
tint: glazz.geom::Color = { r: 255, g: 180, b: 0 }
frame = 120ms
frames: List<glazz.geom::Rect> = [
    { pos: { x: 0px, y: 0px } },
    { pos: { x: 16px, y: 0px } },
    { pos: { x: 32px, y: 0px }, size: { x: 2tile, y: 1tile } },
]

[input]
jump: glazz.geom::Binding = { key: Space }
bindings: Map<string, glazz.geom::Binding> = { left = { key: Left }, right = { key: Right, hold: 2t } }
```

Inside a literal the field types are known, so `4tile` is read by the quantity type `Px` and `Space` by the enum
`Key` without naming them. Only the annotation and the named form name the struct.

- **Commitment.** At version 1.1 in a file that enables `data.structs`, a value whose bare run starts with a
  `type-ref` followed by optional blanks and `{` is committed as a struct literal. A value or element that starts
  with `{` is a map when its first entry has `=` and a struct literal when it has `:` or is `..`. An empty `{}` is a
  map, unless a struct type is expected, where it is the struct with every field taken from its default. A file
  that wants the text `Name { ... }` writes it quoted. In a file that does not enable the feature nothing changes:
  `Vec2 { x: 1 }` stays text, `{ x: 1 }` stays `XINI1010` (see Versioning).
- **The type of a literal.** `Vec2 { ... }` has the type `Vec2`; the name must resolve to a data struct (`XINI1100`; a
  script struct or another type is `XINI8439`). An anonymous literal takes the struct type expected at its position: the
  declared type of the key in any file of the load, the element type of a declared list, the value type of a declared
  map, the type of the field. Where no struct type is expected it is `XINI8437`, with the help "write the type:
  `Vec2 { ... }`, or write a map with `=`". A named literal under a declared key of another struct type is
  `XINI1112`, as every value of the wrong type is.
- **Undeclared keys.** `spawn = Vec2 { x: 1px, y: 2px }` without an annotation has the type of the literal, as a
  literal of any kind gives a key its inferred type. A list of struct literals without a declared element type
  takes the type of its elements if they are all named and name one type; otherwise `XINI1012`.
- **Fields.** The literal names fields in any order; the value holds them in declaration order. A field given twice
  is `XINI8434`; a name the struct does not declare is `XINI8433` with a spelling suggestion. A field neither given
  nor defaulted, and not taken by `..`, is `XINI8432`, which lists every missing field.
- **Field values** follow the rules of a value under a declared type of chapter 10, 6.3: an unsuffixed integer adapts
  to the field's integer type and is checked against its range; a unit literal is read by the field's quantity type
  (`64px`, `4tile`), as it is for a declared list element today; a data enum takes a bare variant name
  (`key: Space`); a restricted type checks its facets (`XINI1143`). Each error is labelled at the field value.
- **Bare text is not a field value**, as it is not a list element (`XINI1011`, with the fix to quote it).

### Defaults and partial overrides

A key of a struct type is a data key and takes part in includes and overrides like every data key: the includer
wins, `final` forbids an override, `override` is optional for a data-by-data override, protective modifiers are
united (chapter 10, 8.7). A literal without `..` replaces the whole value.

A literal whose last item is `..` is a **partial override**. It names some fields; every other field comes from the
value of the next lower definition of the same path, in the order of chapter 11, 4.3. Where that value has no such
field either, the declared default applies. Precedence for each field: the literal, then the lower definition, then
the default.

```xini
#xini 1.1
#feature preview data.structs for 0.3
#include 'game.xini'

[player]
spawn = { y: 96px, .. }
tint = { a: 128, .. }
```

With `game.xini` as above, `player.spawn` is `Vec2 { x: 4tile, y: 96px }` and `player.tint` is
`Color { r: 255, g: 180, b: 0, a: 128 }`.

- **The lower value must be data.** `..` over a lower definition that is a computed value is `XINI8436`: resolving
  `..` happens at load, in every script mode, and never runs a script. A computed override can use the script
  update form instead, `${ Vec2 { y: 96px, ..root.base.spawn } }`, under the override rules for scripts.
- **There must be a lower definition.** `..` on a path that no lower file defines is `XINI8435` at `..`, with the help
  "remove `..` and write every field". A lower definition in an inactive branch does not count.
- **Chains.** A lower definition may itself end with `..`; definitions are resolved from the lowest up. The chain is
  at most as long as the include depth, which `LoadLimits` already bounds.
- **Types.** The lower value must have the same struct type; a different type is `XINI1112` at the overriding literal,
  with a note at the lower one.
- **Only at the top.** `..` inside a nested literal, a list element or a map value is `XINI8437`, with the help
  "`..` may end only the value of a key". A nested struct is replaced or kept as a
  whole: `{ pos: { x: 8px, .. }, .. }` is rejected, `{ pos: Vec2 { x: 8px, y: 0px }, .. }` is accepted.
- **Within one file** a key is defined once (`XINI1201`), so `..` always reaches another file.
- **Lists.** A list of structs is a list: it is replaced as a whole, or extended with `+=` if XIP-0009 is accepted.

### Meaning in scripts

A data struct is a struct type of the script language, as a data enum is an enum (XIP-0001). In an `allow` file:

```xini
#xini 1.1
#feature preview data.structs for 0.3
#scripts allow
unit Px: u16 { px = 1, tile = 16px }
struct Vec2 { x: Px, y: Px }
struct Color { r: u8, g: u8, b: u8, a: u8 = 255 }

script {
    impl Vec2 {
        fn is_origin(self) -> bool { self.x == 0px && self.y == 0px }
    }
    fn describe(c: Color) -> string {
        match c {
            Color { a: 255, .. } => "opaque",
            Color { a: 0, .. } => "invisible",
            Color { a, .. } => "alpha \{a}",
        }
    }
}

[player]
spawn: Vec2 = { x: 4tile, y: 128px }
tint: Color = { r: 255, g: 180, b: 0 }

[hud]
at_origin = ${ root.player.spawn.is_origin() }
tint_kind = ${ describe(root.player.tint) }
same_tint = ${ root.player.tint == Color { r: 255, g: 180, b: 0, a: 255 } }
far: Vec2 = ${ Vec2 { x: root.player.spawn.x * 2, ..root.player.spawn } }
```

- **Field access, construction and update** use the script forms of chapter 12, 4.5: `v.x`, `Vec2 { x: 1px, y: 2px }`,
  `Vec2 { x: 3px, ..v }`. Fields with defaults may be left out in script literals too.
- **Equality.** `==` and `!=` compare the type and every field, in declaration order, with the equality of each field's
  type; two values are equal exactly when they print the same canonical literal. `==` is charged as for script
  structs (chapter 12, 10.1, rule 7). Data structs whose fields are all key types may be map keys in scripts.
- **`match`.** Struct patterns of chapter 12, 5.x apply unchanged: field patterns, `..`, bindings and guards.
- **`impl` blocks** follow chapter 12, 6.6: only in the file that declares the struct, in a `script { }` block. They
  exist only when that file runs scripts; the data meaning of the struct is the same in every mode.
- **Computed keys** may be declared with a data struct type (`far: Vec2 = ${ ... }`). The result is checked against
  the struct as any computed value is against its declared type.
- **No change for script structs.** A `struct` in a `script { }` block keeps every rule of 0.1.0, including its text
  form `Vec2(64, 128)` and the rule that it types computed keys only.

### Values across files of older versions

As for a data enum in XIP-0001: a file at version 1.0, or a file without the feature, may take a struct value of
another file over, pass it on and compare it with `==` and `!=`. A field access, a literal of the type, an annotation
with the type, a `match` on it and a method call are `XINI0228` (feature off) or `XINI0008` (version too low),
labelled at the text that needs them. A value that such a file writes for a key declared with a struct type is
`XINI0228` at the value: the file cannot write a struct literal.

### Representation

Every rule in this section is invisible: values have no identity, and no API observes layout, sharing or the time
a field value is built. The rules exist to meet the targets of section Benchmarks, and an implementation may change
them when a measurement says so.

- **Flat types.** A data struct is *flat* when every field is fixed-width: an integer type of at most 64 bits, `f32`,
  `f64`, `bool`, `char`, a quantity type over such a base, a data enum, a restricted type over a fixed-width base,
  or another flat struct. `Vec2`, `Color`, `Rect` and `Binding` above are flat; a struct with a `string` field is not.
- **One value.** A value of a flat struct is one object holding its fields in a `long[]` of one slot per leaf field
  (nested flat structs inline). Field values as `XiniValue` are built on demand and not kept.
- **A list of a flat struct** is one object holding one `long[]` of `n * leaves` slots, column by column, and the
  spelling of each element as two `int` offsets into the source text that the list value already keeps (chapter 10,
  5.9). Elements are built on demand. A `List<Rect>` of 2,500 frames holds two arrays instead of about 20,000
  objects.
- **Sharing.** Within one load, equal values of a data struct are one instance, and a field default is one instance
  for every value that takes it. This is safe because the values are immutable and have no identity.
- **Lists of scalars.** The same packed layout applies to lists of fixed-width scalars and quantities (`List<int>`,
  `List<Px>`), which measured 262-340 retained bytes per element in 0.1.0. It is part of this proposal because a tile
  map is often one of these.
- **Source text.** Equality of `XiniValue` includes source text (0.1.0). A packed element's spelling is its offset
  range, read when compared or rendered; the result is the same as with a stored string.

**What Java 25 allows and what waits for Valhalla.** XINI targets Java 25 for the whole 1.x line and uses no preview
feature. Java 25 has no value classes: JEP 401 is a preview that news reports place in JDK 28, likely still preview
in the next LTS.

| Goal | Java 25, this proposal | With value classes, later |
|---|---|---|
| A loaded list of 10,000 value objects is a few objects | yes: primitive arrays, offsets, sharing | unchanged |
| Reading fields allocates nothing | yes: `XiniStructArray` reads slots into primitives | unchanged |
| A struct key retains far less than a subsection of keys | yes: one key instead of `k` | unchanged |
| Binding `List<Vec2>` to records allocates nothing per element | no: each `Vec2` record is a heap object with identity | yes, if the host declares `value record Vec2`; XINI needs no change, because it never depends on the identity of a bound record |
| `XiniValue` carriers themselves are flat | no: `XiniValue.Int` stays an object when built | possible in a later major line that targets a JDK with value classes as a stable feature |
| `record Px(int value)` components of a record are free | no | yes, as value records |

### Java API

Model, module `xini-model`, package `de.splatgames.aether.xini.model.type`:

```java
/**
 * One field of a data struct: its name, its declared type and its default, if any.
 */
public record XiniStructField(@NotNull String name, @NotNull XiniType type, @Nullable XiniValue defaultValue) {
    // compact constructor: NullPointerException for a null name or type; IllegalArgumentException for a name that
    // is not an identifier, an optional type, or a default whose type is not the field's type
}

public final class XiniType {
    /**
     * Returns the fields of a data struct in declaration order, or an empty list for every other type,
     * script structs included.
     */
    @NotNull
    public @Unmodifiable List<XiniStructField> structFields();
}
```

Model, `XiniValue.Struct`, additions:

```java
/**
 * Returns the value of the named field, or null when the struct has no such field.
 * The field value is built on demand for a packed value; equal calls return equal values.
 */
@Nullable
public XiniValue field(@NotNull String name);

/**
 * Returns the source spelling of a data struct literal, or null for a value without one
 * (a computed struct, a value built in Java, or a value assembled by a partial override).
 */
@Nullable
@Override
public String sourceText();
```

`XiniValue.Struct.text()` of a data struct is its canonical literal `Vec2 { x: 64px, y: 128px }`: the type's name
as its file writes it, every field in declaration order, each field value's own `text()`. A script struct keeps
`Vec2(64, 128)`. The type of a data struct value has the kind `TYPED`, as script structs have in 0.1.0, and a
non-empty `structFields()`.

Facade, module `xini`, interface `XiniSection` (and so `XiniConfig`, `XiniSnapshot`, `XiniLiveSection`):

```java
/**
 * Binds the value at path to a record. When path names a key of a data struct type, the record binds from the
 * value, component by component, by field name; otherwise it binds from the section at path, as in 0.1.0.
 *
 * @throws XiniMissingKeyException if neither a key nor a section exists at path
 * @throws XiniBindException if a component has no field, a field has no component, or a value does not convert
 */
@NotNull
<T extends Record> T bind(@NotNull String path, @NotNull Class<T> type);   // existing signature, widened meaning

/**
 * Returns a read-only, allocation-free view of a list of data struct values.
 *
 * @throws XiniMissingKeyException if the key does not exist
 * @throws XiniTypeException if the key is not a List of a data struct
 * @throws XiniAccessException if the key is secret and the section is a masked view
 */
@NotNull
XiniStructArray getStructArray(@NotNull String path);
```

`getList(path, elementType)` accepts a record class as element type when the key is a `List` of a data struct; each
element binds as by `bind`. `getMap(path, valueType)` does the same for a `Map<string, S>`.

```java
package de.splatgames.aether.xini;

/**
 * A list of data struct values, read without allocating per element. Instances are immutable and thread-safe and
 * stay valid as long as the snapshot they were read from.
 */
public interface XiniStructArray {
    // The number of elements.
    int size();
    // The data struct type of the elements.
    @NotNull XiniType elementType();
    // The index of a leaf field by dotted name, such as "pos.x".
    // IllegalArgumentException if the struct has no such leaf field, or the field is not fixed-width.
    int field(@NotNull String dottedName);
    // The readers below throw IndexOutOfBoundsException for a bad index or field, and XiniTypeException when the
    // field's type does not convert to the result (getInt of a long field out of range, getInt of a bool field).
    int getInt(int index, int field);
    long getLong(int index, int field);
    double getDouble(int index, int field);
    boolean getBoolean(int index, int field);
    // The count of a quantity field in the base unit of its type.
    long getCount(int index, int field);
    // The variant name of a data enum field; a constant string shared by all elements.
    @NotNull String getVariant(int index, int field);
    // Builds one element as a value; allocates.
    @NotNull XiniValue.Struct get(int index);
    // Binds one element to a record as bind does; allocates the record. XiniBindException if it does not bind.
    @NotNull <T extends Record> T get(int index, @NotNull Class<T> type);
}
```

`field` resolves a name once; the hot loop then reads by index:

```java
final XiniStructArray frames = config.getStructArray("player.frames");
final int x = frames.field("pos.x");
final int y = frames.field("pos.y");
for (int i = 0; i < frames.size(); i++) {
    batch.add(frames.getInt(i, x), frames.getInt(i, y));
}
```

**Binding rules.** A record component binds from a field of the same name, with the name rules of `BindOptions`
(relaxed by default, `exactNames()`). A field without a component is `XINI5002` (unknown key) under `strict()`, and
ignored otherwise, as for sections. A component without a field is `XINI5051`. A field converts like a key of the
same type: `int` from an integer field with a range check, `XiniQuantity` from a quantity field, an application
record registered with `BindOptions.withQuantity(type, record)` from a quantity field, an enum from a data enum
field, a nested record from a nested struct field, `List<R>` from a list of structs.

One option is new, because a game engine wants `record Vec2(int x, int y)` for pixel values:

```java
/**
 * Returns a copy that binds the count of the named quantity type, in its base unit, to int and long components
 * and to Integer and Long elements. A count that does not fit is XINI5003. Without this option a quantity never
 * binds to a bare number, as in 0.1.0.
 *
 * @throws NullPointerException if typeName is null
 */
@NotNull
@Contract(value = "_ -> new", pure = true)
public BindOptions withQuantityCounts(@NotNull String typeName);
```

**Writing.** `XiniTransaction.set(path, XiniValue)` accepts a `XiniValue.Struct` of the key's struct type, and a
record through the existing record codec path, which `StructArguments` already uses for function arguments.

**Save.** An unchanged file saves byte for byte: the struct literal is part of the lossless syntax tree like every
value. A changed struct value is written as a minimal edit. When the old value is a struct literal, only the field
values that changed are respelled, each with the spelling rules of 0.1.0 (a quantity in the unit the old spelling
used when exact, otherwise in its base unit); field order, line breaks, comments, `..` and the anonymous or named
form stay. A field that the old literal took from a default or from `..` and that now differs is added at the end
of the literal, before `..`. When the old value was not a struct literal, the canonical literal is written.

### Command line

- `xini check` reports the new codes and `--enable-preview=data.structs` grants the feature.
- `xini fmt` writes a struct literal on one line when it fits in the line width, otherwise one field per line with a
  trailing comma, and keeps the named or anonymous form the author wrote.
- `xini export --json` writes a data struct value as a JSON object of its fields in declaration order; a script
  struct stays not exportable, as in 0.1.0. A secret key is masked as every secret key is.
- `xini doc` lists data structs with their fields, types, defaults and documentation (XIP-0005).

### Language server

- Semantic tokens: the type name of a declaration and of a literal as `struct`, field names in declarations and
  literals as `property`, as for script structs.
- Hover on a field of a literal shows its type, its default and its `///` documentation; hover on the type name shows
  the declaration and its documentation. Hover on a value taken by `..` shows the file and line it came from.
- Completion inside a literal offers the fields not yet written, those without default first; after `:` the values
  of the field's type (enum variants, units). A quick fix adds every missing field (`XINI8432`) with a placeholder of
  its type, and one fills the rest of an override with `..`.
- Go to definition from a literal's type or field opens the declaration.

### Documentation

A `///` comment documents a data struct and each of its fields, as XIP-0005 specifies for script structs: the
declaration is a `type`, each field a `field` target (`#field.Vec2.x`). A field with a default shows it on the
generated page. `//!` file documentation and the lint for undocumented `pub` members apply unchanged.

### Diagnostics

While `data.structs` is unfinished, the conditions only its forms raise have codes in the block `XINI8430`-`XINI8439`,
as XIP-0003 requires. The last column gives the permanent code intended at stabilization, in the type block.

| Code | Severity | Message | Help | Permanent |
|---|---|---|---|---|
| `XINI8430` | error | `{type}` cannot be the type of a field of a data struct | "use a built-in, quantity, enum, restricted or data struct type, or a list or map of them; for an optional field give a default" | `XINI1150` |
| `XINI8431` | error | data struct `{name}` contains itself through `{fields}` | "break the cycle; a value must be finite" | `XINI1151` |
| `XINI8432` | error | `{type}` literal is missing {fields} | "write them, give them a default in the declaration, or end the literal with `..` to take them from the lower definition" | `XINI1152` |
| `XINI8433` | error | `{type}` has no field `{name}` | "did you mean `{suggestion}`?" when one is close | `XINI1153` |
| `XINI8434` | error | field `{name}` is given twice | "remove one" | `XINI1154` |
| `XINI8435` | error | `..` has nothing to take fields from: no lower file defines `{path}` | "remove `..` and write every field" | `XINI1155` |
| `XINI8436` | error | `..` cannot take fields from a computed value | "write every field; a partial override reads data only" | `XINI1156` |
| `XINI8437` | error | a struct literal needs a struct type here | "write the type: `Name { ... }`, or write a map with `=`"; for a misplaced `..`: "`..` may end only the value of a key" | `XINI1157` |
| `XINI8438` | error | a field of a data struct cannot be `secret` | "mark the key `secret`; a struct value is secret as a whole" | `XINI1158` |
| `XINI8439` | error | `{name}` is not a data struct | for a script struct: "declare it at file level as `struct {name} { ... }` so that it exists in every script mode" | `XINI1159` |

Existing codes keep their meaning: `XINI1100` unknown type, `XINI1112` wrong type, `XINI1011` bare text, `XINI1012`
mixed list, `XINI1140` malformed declaration, `XINI1141` duplicate member, `XINI1143` facet, `XINI0228` feature off,
`XINI0008` version too low, `XINI5001`-`XINI5051` binding. Every code above labels a field name, a type name or
`..`, never a field value of a `secret` key.

### Benchmarks

The benchmarks come first: they are added to `xini-benchmarks` with the first stage of this proposal, run against
0.1.0-style fixtures, and their numbers are recorded in the release notes before and after.

A new JMH class `facade.ValueObjectBenchmark` with a smoke test in `src/test`, `@Fork(2)`, five warm-up and five
measurement iterations, as `TypedReadBenchmark`. Allocation is measured with JMH's GC profiler (`-prof gc`,
`gc.alloc.rate.norm`, bytes per operation), which ships with `jmh-core`. Retained heap is measured by a separate
`@Benchmark` that loads, holds and reports `MemoryMXBean` used heap after `System.gc()` as an auxiliary counter.
Fixtures, all of 10,000 leaf values:

| Fixture | Text |
|---|---|
| `sections` | 2,500 sections `[sprite.sN]` with four `Px` keys `x y w h` (0.1.0 form) |
| `structKeys` | 2,500 keys `sN: Rect = { pos: { x: 16px, y: 32px }, size: { x: 16px, y: 16px } }` |
| `structList` | one key `frames: List<Rect>` of 2,500 elements |
| `pxList` | one key `tiles: List<Px>` of 10,000 elements |

Benchmarks: `load` (ms per load), `allocPerValue` (`gc.alloc.rate.norm` of `load` divided by 10,000),
`retainedPerValue`, `readGetInt` (`getInt` by path, 0.1.0 form), `readStructArray` (all 10,000 leaves through
`XiniStructArray`, ns and bytes per leaf), `bindSheet` (`bind` to `record Sheet(List<Rect> frames)` and, for
`sections`, to `record Sheet(Map<String, Rect> sprite)`), `reload` of `structList` after a one-field change.

Baseline of 0.1.0, measured once with the method of Motivation; JMH replaces these numbers when the class exists:
sections 19.3 KB allocated and 1,098 B retained per value, `getInt` about 500 B and 5 µs per read, `bind` 2,977 B per
value; `List<int>` 3.1 KB allocated and 340 B retained per element; `List<Px>` 6.4 KB and 262 B.

Targets, to reach before `data.structs` leaves preview; a target that is missed is reported in the release notes
with its number, and the representation stays internal until it is met:

| Measure | Fixture | Target |
|---|---|---|
| retained per leaf value | `structList` | at most 24 B (today about 300 B per list element, 1,577 B per `Px` key) |
| retained per leaf value | `structKeys` | at most 300 B, a quarter of the `sections` form |
| allocated during load per leaf value | `structList` | at most 1,000 B (today 6.4 KB per `Px` element) |
| allocated during load per leaf value | `pxList` | at most 1,000 B |
| allocated per leaf read | `readStructArray` | 0 B |
| time per leaf read | `readStructArray` | at most 20 ns |
| allocated per element bound | `bindSheet` on `structList` | at most the records themselves: 2 `Vec2` and 1 `Rect` per element, plus the list |
| load time | `structList` against `sections` | at most a third |

## Versioning

- **Feature entry.** Every form of this proposal is one feature, `data.structs`, which enters at the stage
  **preview** in release line `0.3`, with the lowest language version 1.1 (XIP-0003). A file uses it with
  `#feature preview data.structs for 0.3` and the host's grant `XiniLoader.Builder.preview("data.structs")` or
  `previewAll()`; on the command line `--enable-preview=data.structs`.
- **Why version 1.1.** The declaration follows the recognition mechanism, the qualified type names and the
  visibility rules that version 1.1 brings for data enums and restricted types (XIP-0001).
- **Why preview.** The language part is small, but the targets of section Benchmarks are not met yet, and the
  literal, the partial override and the binding rules should meet one real application before they freeze. The
  representation is not part of the language and can change at any time.
- **What a file without the feature sees.** The declaration line `struct Vec2 { ... }` is an error at 1.0
  (`XINI1300`, probed); with recognition it is `XINI0228` naming `data.structs`, with the help "raise the header to
  `#xini 1.1` and add `#feature preview data.structs for 0.3`". `{ x: 1 }` is `XINI1010` at 1.0 and stays so, with
  the same help added when a struct type is expected. A bare value `Vec2 { x: 64px }` is **text** in a file without
  the feature, at every version, forever: it loads so today, and a file never changes meaning without its own
  opt-in. A key of a struct type that such a file writes is `XINI0228` at the value, so the text is never stored
  under a struct type.
- **Without the host's grant** the `#feature` line is `XINI0231`, and every form is `XINI0228`.
- **0.1.0 and 0.2.0.** `#xini 1.1` is `XINI0001` in 0.1.0; in 0.2.0 the `#feature` line names a newer release line
  (`XINI0224`). No release before 0.3.0 reads such a file with another meaning.
- **Stabilization.** When `data.structs` becomes stable it joins the language version of that release, 1.2 or later,
  its codes take `XINI1150`-`XINI1159`, and `xini migrate` removes the `#feature` lines.

## Compatibility

- **Files.** A file that loads in 0.1.0 or 0.2.0 loads with the same meaning. The declaration line and the
  anonymous literal are errors today; the named literal is text today and stays text in every file that does not
  enable the feature. A file that enables the feature and holds a text value of the shape `Name { ... }` gets
  `XINI1100` or `XINI8439` at it, with the help to quote it; this needs the author's own `#feature` line.
- **Script structs** keep every rule, their text form `Vec2(64, 128)` and their restriction to computed keys.
- **Java API.** Additions only: `XiniStructField`, `XiniType.structFields()`, `XiniValue.Struct.field`,
  `XiniStructArray`, `getStructArray`, `BindOptions.withQuantityCounts`. `bind(path, type)` binds a key only when
  the path names a key of a data struct type, which no 0.1.0 configuration has; a path that names a section binds
  as before. `XiniValue.Struct.sourceText()` stays `null` for every value 0.1.0 can produce.
- **Representation.** The packed layout is internal. `XiniValue.equals`, `hashCode`, `text()` and `sourceText()`
  give the same results for every list of scalars as in 0.1.0; a conformance case and the existing `XiniValue`
  tests pin that.
- **Outputs.** JSON export gains objects for data structs only; every other output is unchanged.

`INI-1` is untouched: an INI-level file has no declarations, no `#feature` line and no XINI value forms, so nothing
of this proposal can occur in it, and its text means and saves what it did before.

## Security

- **Authority.** None is added. Declarations, literals, defaults and `..` are data. They are read at load in every
  script mode and run nothing; `..` reads only data definitions (`XINI8436`). No file, network, process, clock or
  environment access.
- **Secrets.** Secrecy stays a property of the key. A `secret` key of a struct type is masked as a whole in every
  view - `text()`, `toString()`, diagnostics and their source lines, exception messages, events, audit, export and
  protocol responses - and leaves only through typed getters, `getStructArray` on an unmasked view and binding.
  Diagnostics at a struct literal of a secret key name the field and the expected type, never the value. A field
  cannot be `secret` (`XINI8438`), because a mask inside a composite would need every view of every composite to
  handle it; a secret belongs in its own key. A script that reads a secret struct key is `secret` itself, as today.
  `..` copies fields of a lower definition; when that definition is secret the overriding key is secret too, by
  the existing rule that protective modifiers are united across files.
- **Limits.** At most 64 fields per struct; acyclic types, so every value is a finite tree; literal nesting counts
  against the existing nesting ceiling of 512; a `..` chain is bounded by the include depth. A packed list is
  proportional to its text, which the existing input size limit bounds. Defaults are shared, so a struct with a
  large default list costs that list once per load.
- **Supply chain.** None. No dependency is added; JMH's GC profiler is part of `jmh-core`, which `xini-benchmarks`
  already uses.

## Conformance

A new group `data/structs/`, and cases in existing groups:

| Group / case | Expectation |
|---|---|
| `data/structs/declare` | S1 and S2 are recognised; `struct = x` and `[struct]` stay an entry and a section; placement after a section is `XINI1131` |
| `data/structs/field-types` | every allowed field type loads; `T?`, a script struct and an alias are `XINI8430`; 65 fields is `XINI8430` |
| `data/structs/cycle` | a struct through itself, through another struct and through `List` is `XINI8431` at the closing field |
| `data/structs/literal-named` | `Vec2 { x: 64px, y: 128px }` loads under a declared and an undeclared key, in `deny`, `text` and `allow` |
| `data/structs/literal-anon` | `{ x: 1px, y: 2px }` under `spawn: Vec2`, in `List<Vec2>`, in `Map<string, Vec2>`, as a field; without an expected struct type it is `XINI8437` |
| `data/structs/fields` | any order; defaults fill; missing is `XINI8432` listing all; unknown is `XINI8433` with suggestion; twice is `XINI8434` |
| `data/structs/field-values` | adaptable integers, ranges, unit literals of the field's quantity type, enum variants, facets (`XINI1143`), bare text (`XINI1011`) |
| `data/structs/text-form` | `text()` of a data struct is the canonical literal; a script struct still prints `Vec2(64, 128)` |
| `data/structs/override-whole` | an includer replaces the whole value; `final` forbids it (`XINI1600`) |
| `data/structs/override-partial` | `{ y: 96px, .. }` takes `x` from the lower file; precedence literal, lower, default; chains over three files |
| `data/structs/override-errors` | `..` without lower definition `XINI8435`; over a computed value `XINI8436`; nested `..` `XINI8437`; other type `XINI1112` |
| `data/structs/scripts` | field access, `==`, struct patterns with `..`, `impl` in the declaring file, a computed key of struct type |
| `data/structs/older-file` | a 1.0 file passes a struct value on and compares it; field access is `XINI0008`; writing a literal under the key is `XINI0228` |
| `data/structs/feature-off` | the declaration in a 1.0 file and a 1.1 file without `#feature` is `XINI0228`; without host grant `XINI0231` and `XINI0228`; inactive branch `XINI1716`; `Vec2 { x: 1 }` without the feature is text |
| `data/structs/secret` | a secret struct key renders `***` everywhere; a type error names field and type only; `secret` field is `XINI8438`; `..` over a secret lower key is secret |
| `data/structs/save` | unchanged file saves byte for byte; changing one field respells only that field; a field from `..` or a default is added before `..` |
| `data/structs/bind` | `bind` of a struct key to `record Vec2(XiniQuantity x, XiniQuantity y)`; to `record Vec2(int x, int y)` only with `withQuantityCounts("Px")`, else `XINI5001`; `List<Rect>` to `List<Rect>`; `XiniStructArray` reads |
| `data/structs/export` | JSON export writes an object in declaration order |
| `data/structs/packed-equality` | a packed list and a list built element by element are `equals`, have the same `hashCode` and `text()` |
| `core/values/lists#scalar-spelling` | every 0.1.0 list case keeps `text()`, `sourceText()` and equality with the packed layout |

## Alternatives

- **Do nothing.** Subsections and parallel lists work. They cost about 1 KB retained and 19 KB allocated per value,
  give no type for the value as a whole, cannot form lists, and do not bind `int` from units. Rejected for the use
  case: a game engine with thousands of values pays all of it at every start and reload.
- **Allow script structs as data key types.** Rejected: item blocks do not exist in `deny` and `text` files, so the
  same key would mean different things by mode. A data declaration at file level is the pattern `unit` set.
- **Typed maps instead of structs:** `spawn: Map<string, Px> = { x = 64px, y = 128px }`. Rejected: no required
  fields, no different types per field, no defaults, no `match`, and the field names are data instead of a type.
- **Sections as values (path addressing `player.spawn.x`).** Rejected: a struct value then has to be a section and
  a value at once; every key costs its full price; overrides per field already exist for sections, and a value
  object is the case where they are not wanted.
- **Implicit partial overrides, as Pkl amends.** Rejected: a reader cannot tell a full value from a partial one,
  and a forgotten field silently keeps an old value. `..` makes it visible and is the update syntax that scripts
  already use.
- **Map syntax with `=` for struct literals:** `Vec2 { x = 64px }`. Rejected: `:` is the script form of the same
  literal, so a value reads the same in a key and in a script, and it tells a struct literal from a map without
  looking up names.
- **Positional literals:** `Vec2(64px, 128px)`. Rejected for now: positional fields break when a field is added,
  and the script language reserves tuple structs for XIP-0020. A later proposal may add them for data.
- **Field-level `secret`.** Rejected for this proposal (see Security); kept as an open question.
- **Wait for Valhalla.** Rejected: the representation gains are available in Java 25 through primitive arrays and
  sharing; Valhalla adds the last step, flat bound records, without a change in XINI.
- **Optional fields `T?`.** Rejected: a struct with an optional field is not storable in a key in 0.1.0, and absence
  inside a value has no model. Defaults cover the need.

## Prior art

- **Java records and value classes.** A record is "a shallowly immutable, transparent carrier for a fixed set of
  values" ([`java.lang.Record`][record]). JEP 401 lets classes give up identity so the JVM can flatten them
  ([JEP 401][jep401]); it is a preview, not available to XINI. XINI takes the record as binding target and designs
  so that nothing depends on identity; it avoids any dependence on preview features.
- **C# structs.** "A variable of a struct type directly contains the data"; `readonly struct` and `with` give
  immutable values and changed copies ([Structure types][csharp]). XINI takes value semantics with a flat layout,
  but keeps the layout inside the runtime instead of in the language.
- **Rust struct literals.** "The syntax `..` specifies that the remaining fields not explicitly set should have the
  same value as the fields in the given instance" ([Struct Update Syntax][rust]). XINI scripts already use this
  form; the data level takes the literal and uses `..` for "the rest from the lower definition".
- **Pkl.** Classes declare typed objects, `new Bird { ... }`; an object "can be amended to form a new object that only
  differs in selected properties"; objects are immutable ([Language reference][pkl]). XINI takes typed objects with
  defaults and partial overrides across layers; it avoids implicit amending.
- **TOML inline tables.** "Inline tables are fully self-contained and define all keys and sub-tables within them"
  ([Inline Table][toml]); TOML has no user types. XINI takes the self-contained literal and adds a declared type.

[record]: https://raw.githubusercontent.com/openjdk/jdk/master/src/java.base/share/classes/java/lang/Record.java
[jep401]: https://openjdk.org/jeps/401
[csharp]: https://raw.githubusercontent.com/dotnet/docs/main/docs/csharp/language-reference/builtin-types/struct.md
[rust]: https://raw.githubusercontent.com/rust-lang/book/main/src/ch05-01-defining-structs.md
[pkl]: https://raw.githubusercontent.com/apple/pkl/main/docs/modules/language-reference/pages/index.adoc
[toml]: https://raw.githubusercontent.com/toml-lang/toml/main/toml.md

## Open questions

1. **Target.** Default 0.3.0 as preview: it needs version 1.1, the data enums and qualified type names of XIP-0001
   and the feature lifecycle of XIP-0003, all planned for 0.2.0, and it has a concrete user. The representation
   work can slip to a later 0.3.x patch without a language change, because it is invisible. The alternative is
   `unscheduled` until the engine's configuration exists as a test corpus.
2. **Field-level `secret`.** Default: not allowed; the key is secret as a whole. Allowing it needs a mask inside
   composites in the model, every view and export.
3. **Short names in data annotations.** Default: a type of another file is written `glazz.geom::Vec2`, as quantity
   types are in 0.1.0. A data-level `use` would shorten annotations; it belongs to a proposal of its own.
4. **Partial override of nested structs** (`{ pos: { x: 8px, .. }, .. }`). Default: not allowed; a nested struct is
   replaced as a whole. It can be added later without changing any accepted file.
5. **Packed layout for every list of scalars.** Default: yes, for fixed-width scalars and quantities, because tile
   maps are often `List<int>`; the alternative limits it to lists of data structs.
6. **Quantity counts in binding.** Default: opt-in per quantity type with `withQuantityCounts`. The alternative is
   an annotation on the record component naming a unit, which reads counts in units other than the base unit.
