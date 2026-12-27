# XIP-0029: Binding and typed reads

| Field | Value |
|---|---|
| XIP | 0029 |
| Title | Binding and typed reads |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Five refinements of reading a configuration from Java: nested lists and maps through a type token and in record
binding, a `size` key bound to a `long` component, relaxed enum spelling in binding, an opt-in strict mode in which
`getString` refuses a key declared with another type, and a schema scope so `UnknownKeys.WARN` stays quiet outside
the application's sections. Every change is additive or opt-in; no read that works today changes its result.
Interface binding is sketched and left out of 0.2.0.

## Motivation

Each item below was found by writing a real application against 0.1.0 and was probed:

```xini
#xini 1
[s]
matrix: List<List<int>> = [[1], [2, 3]]
cache: size = 64MiB
mode = very-fast
port: int = 8080
[other]
x = 1
```

```java
enum Mode { VERY_FAST, SLOW }
record S(List<List<Integer>> matrix, long cache, Mode mode) {}

config.getList("s.matrix", List.class);   // IllegalArgumentException: unsupported type: java.util.List
config.bind("s", S.class);                // XINI5054 for `matrix`: binding does not support List<List<Integer>>
                                          // XINI5001 for `cache`: `s.cache` is of type `size`, the application
                                          //   reads it as `long`
config.getSize("s.cache");                // 67108864: the getter reads the same key as long
config.lenient().getEnum("s.mode", Mode.class);   // VERY_FAST
config.getEnum("s.mode", Mode.class);     // XINI5007, help "the lenient accessor reads this value: `lenient()`"
config.getString("s.port");               // "8080": the declared `int` is not reported
```

- **Nested collections cannot be read.** The getters take a `Class`, which cannot say `List<List<Integer>>`, and the
  binder rejects the same type as a record component. The file can declare the type; Java cannot read it.
- **`size` and `long` disagree.** `getSize` returns bytes as `long`, but a `long` record component for the same key is
  `XINI5001`. An application must declare a codec for the most common case.
- **Enum spelling.** `lenient().getEnum` accepts `very-fast` and `Very_Fast`; binding has no such mode, yet the
  `XINI5007` it raises gives the help "the lenient accessor reads this value", which does not apply to `bind`.
- **`getString` hides a type.** A key declared `port: int` is read by `getString` without a diagnostic, and so is a
  list (`"[1,2]"`). For an INI-level file this is right: everything there is text. For a key whose author declared a
  type it hides a mistake in the application.
- **Schema warnings outside the schema.** A loader with `schema(XiniSchema.of(XiniKey.ofInt("s.n")))` and
  `unknownKeys(UnknownKeys.WARN)` warns `XINI5063` for `other.x` and `other.y`, keys of a section the application
  never reads. `XiniSchema.allowAnyBelow(prefix)` opens one prefix at a time, which is the wrong way round when the
  application owns one section of a shared file.

A Java reader knows each of these from Spring Boot's `@ConfigurationProperties`, which binds nested generics, `DataSize`
to `long`-like types and enums in any case.

## Design

### Overview

| Part | Change | Kind |
|---|---|---|
| A | `XiniTypeToken<T>` and `get(path, XiniTypeToken<T>)`; nested `List` and `Map` in binding | new API |
| B | `size` binds to `long`/`Long`; `duration` binds to `long`/`Long` milliseconds only through a codec | widened binding |
| C | `BindOptions.relaxedEnums()`; the `XINI5007` help names the matching remedy | new option |
| D | `XiniLoader.Builder.strictStrings()` | opt-in |
| E | `XiniSchema.scope(String...)` | new API |
| F | interface binding | sketch, not in 0.2.0 |

### A. Nested collections

A super-type token captures a generic type, as Jackson's `TypeReference` and Guice's `TypeLiteral` do. It reads the
type argument of its anonymous subclass with `Class.getGenericSuperclass()`, which is not on the banned list
(no `setAccessible`, no proxy, no scanning).

```java
/**
 * Captures a generic Java type for a read, for example {@code new XiniTypeToken<List<List<Integer>>>() {}}.
 *
 * @param <T> the captured type
 * @author Erik Pförtner
 * @since 0.2.0
 */
public abstract class XiniTypeToken<T> {

    /**
     * Captures the type argument of the anonymous subclass.
     *
     * @throws IllegalStateException if the subclass does not give a concrete type argument
     */
    protected XiniTypeToken();

    /**
     * Returns the captured type.
     *
     * @return a parameterized type or a class
     */
    @NotNull
    public final java.lang.reflect.Type type();
}
```

```java
// XiniSection, next to get(String, Class<T>)
@NotNull
<T> T get(@NotNull String path, @NotNull XiniTypeToken<T> type);

@Nullable
<T> T find(@NotNull String path, @NotNull XiniTypeToken<T> type);
```

```java
List<List<Integer>> matrix = config.get("s.matrix", new XiniTypeToken<List<List<Integer>>>() {});
```

Accepted types: every class the `Class` getters accept, and `List<E>` and `Map<String, V>` of accepted types, nested
to a depth of 16 collections, with `Optional<E>` allowed only as the outermost type, where an absent key reads as
`Optional.empty()`. A record inside a token collection is read only when its quantity type is registered; any other
record is read through `get(path, Class)` or binding. A type variable, a wildcard, a raw type, a map key other than
`String` or a deeper nesting is `IllegalArgumentException` when the token is made. Record binding accepts the same
nested `List` and `Map` components (a `List<List<E>>` component already bound in 0.1.0), so the record `S` above
binds. Each element is checked against the declared element type with the rules of the flat getters; a
mismatch is `XINI5001` naming the element's path (`s.matrix[1][0]`).

### B. `size` to `long`

A key of type `size` binds to a component of type `long` or `Long` and to an element of `List<Long>`, with the value
in bytes, exactly as `getSize` returns it. Every `size` fits: the largest size that loads is `9223372036854775807B`,
which is `Long.MAX_VALUE`. The widening is tried only after the strict conversion failed, so no binding that succeeded
before changes its result.
`duration` does not get the same rule: a `long` has no unit, and milliseconds against nanoseconds is
a choice the application makes with a codec. `getDuration` and `Duration` components stay the way to read it.

### C. Relaxed enums in binding

```java
// BindOptions
/**
 * Returns a copy that matches enum constants as {@code lenient().getEnum} does: ignoring case, and treating
 * {@code -} and {@code _} as equal.
 *
 * @return a copy with relaxed enum matching
 */
@NotNull
@Contract(pure = true)
public BindOptions relaxedEnums();
```

The rule is the one of `lenient().getEnum`, unchanged: `very-fast`, `Very_Fast` and `VERY_FAST` match `VERY_FAST`;
`veryfast` does not (probed). The copy reports the option through `BindOptions.relaxesEnums()`, and its `toString`
adds `enums=relaxed`; the `toString` of options without it is unchanged. The lenient rule is tried only after the
strict match failed. Two constants that match one text are `XINI5007` with both named. The help of
`XINI5007` depends on the read: for a getter it stays "the lenient accessor reads this value: `lenient()`", for a
binding it becomes "`BindOptions.relaxedEnums()` accepts this spelling".

### D. Strict strings

```java
// XiniLoader.Builder
/**
 * Makes {@code getString} refuse a key whose declared type is not {@code string}.
 *
 * <p>Without this option {@code getString} returns the text of any value, as in 0.1.0. With it, a key declared with
 * a type annotation other than {@code string}, and every list, map or struct value, is {@code XINI5001}; undeclared
 * text of an INI-level or XINI-level file is read as before. {@code lenient().getString} is not affected.
 *
 * @return this builder
 */
@NotNull
@Contract("-> this")
Builder strictStrings();
```

The default is the 0.1.0 behaviour. An INI-level file has no declared types, so its reads never change.

### E. Schema scope

```java
// XiniSchema
/**
 * Returns a copy that checks only the keys below the given prefixes.
 *
 * <p>A key outside every prefix is neither unknown nor checked. Keys the schema declares must lie below a prefix.
 *
 * @param prefixes section paths, at least one
 * @return a copy with the scope
 * @throws IllegalArgumentException if a prefix is malformed, or a declared key lies outside every prefix
 */
@NotNull
@Contract(pure = true)
public XiniSchema scope(@NotNull String... prefixes);
```

```java
XiniSchema schema = XiniSchema.of(XiniKey.ofInt("s.n")).scope("s");
// other.x and other.y are no longer XINI5063
```

A schema without a scope behaves as in 0.1.0. `allowAnyBelow` keeps its meaning inside a scope. A key is in scope
when it lies strictly below a prefix. Keys that a later `and` or `nest` adds must lie in the scope too, a schema with a
scope cannot be nested into another, a later `scope` call replaces the scope, and `scopePrefixes()` returns it.

### F. Interface binding (sketch)

Binding to an interface needs an object that implements it. Dynamic proxies (`java.lang.reflect.Proxy`) are banned
in XINI. Two designs stay possible: an annotation processor that writes a record implementing the interface at
compile time, which keeps the run time free of reflection; or a sealed interface whose one permitted record is bound.
Neither is in 0.2.0. Open question 3.

### Facade rule and stability

All new types and signatures take JDK and XINI types only. `XiniTypeToken` lives in the facade's root package.
`XiniSection`, `XiniLoader.Builder` and the binding types are `@ApiStatus.NonExtendable` or final, so the additions
break no implementer and no subclass. They are stable API from 0.2.0 under XIP-0034 and are checked against 0.1.0 by
japicmp: every change here is an addition.

### Command line

None. The command line reads no records.

### Language server

None.

### Diagnostics

No new codes. Changed text only: `XINI5007` gets the help per read kind (part C), and `XINI5001` gains the note
"`strictStrings()` is set; read it with `getInt` or `lenient().getString`" (part D). `XINI5054` is no longer raised
for nested `List` and `Map` components.

## Versioning

No file can see the change. The API is new in 0.2.0 and stable from its first release.

## Compatibility

- **Results.** No read that succeeds in 0.1.0 changes its result. Parts A and B turn errors (`IllegalArgumentException`,
  `XINI5054`, `XINI5001`) into results; parts C, D and E are opt-in.
- **API.** Additions only, on non-extendable interfaces and final classes; japicmp against 0.1.0 reports no
  incompatible change.
- **Diagnostics.** A host that expects `XINI5054` for a nested list component, or `XINI5001` for `size` to `long`,
  sees a successful binding. Both were limitations, not promises.
- **`INI-1`** is untouched: its reads are of undeclared text, which every part leaves as it is.

## Security

- **Authority.** None. `XiniTypeToken` reads a generic signature of a class the application wrote; it calls no
  constructor and opens no member.
- **Secrets.** A `secret` key bound through a nested type delivers its value, as a flat one does; it is masked in
  every diagnostic, element paths included.
- **Limits.** Collection nesting is bounded at 16 levels, below the binder's record depth of 64 (`XINI5057`); a
  deeper token is refused when the token is made.
- **Supply chain.** None.

## Conformance

The parts are Java API; the facade's tests specify them, and one conformance group covers the file side:

| Test or case | Expectation |
|---|---|
| `TypeTokenReadTest` | `List<List<Integer>>`, `Map<String, List<Long>>` and `Optional<List<String>>` read; a wildcard token is refused at creation; an element mismatch names `s.matrix[1][0]` |
| `RecordBindingTest#nestedCollections` | the record `S` above binds |
| `RecordBindingTest#sizeToLong` | `64MiB` binds as 67108864; the largest size binds as `Long.MAX_VALUE` |
| `RecordBindingTest#relaxedEnums` | `very-fast` binds with `relaxedEnums()`, fails without it with the binding help |
| `StrictStringsTest` | `port: int` is `XINI5001` under `strictStrings()`; undeclared text and INI-level files read as before |
| `SchemaScopeTest` | `scope("s")` silences `XINI5063` outside `s`; a declared key outside the scope is refused |
| `core/lenient/rules.access.corpus` (new rows) | the spellings `very-fast`, `Very_Fast` match and `veryfast` does not; shared with the binding tests |

## Alternatives

- **Do nothing.** Applications write codecs for nested lists and for `size`. Rejected: both are plain types of the
  file language.
- **A `Type` parameter instead of a token** (`get(path, java.lang.reflect.Type)`). Not type-safe: the result is an
  unchecked cast. Rejected for the token.
- **Make `getString` strict by default.** Breaks applications that read typed keys as text today. Rejected for
  0.2.0; open question 2 asks about 1.0.
- **Relaxed enums by default in binding.** Spring does it, but two constants can collide and a strict default is the
  safer surprise. Rejected; `relaxedEnums()` is one call.
- **Change what `WARN` means** (warn only in sections the schema touches). A silent change of a warning's scope;
  rejected for an explicit `scope`.

## Prior art

- **Spring Boot `@ConfigurationProperties`** binds nested generics, `DataSize` and enums with relaxed names. XINI
  takes relaxed enums and nested types, and keeps them opt-in. [Spring Boot binding][spring]
- **Jackson `TypeReference`** captures generic types with an anonymous subclass. XINI takes the pattern; Jackson
  itself is not a dependency. [TypeReference][jackson]
- **Gson `TypeToken`** is the same idea and documents the limits of type variables. XINI refuses type variables
  early. [TypeToken][gson]

[spring]: https://docs.spring.io/spring-boot/reference/features/external-config.html#features.external-config.typesafe-configuration-properties.relaxed-binding
[jackson]: https://fasterxml.github.io/jackson-core/javadoc/2.18/com/fasterxml/jackson/core/type/TypeReference.html
[gson]: https://www.javadoc.io/doc/com.google.code.gson/gson/latest/com.google.gson/com/google/gson/reflect/TypeToken.html

## Open questions

1. **`duration` to `long`.** Default: no; a codec chooses the unit. Spring binds `Duration` only to `Duration`.
2. **Strict strings by default in 1.0.** Default: keep opt-in in 0.x and decide with the API review before 1.0.
3. **Interface binding.** Default: not in 0.2.0. If wanted, an annotation processor is preferred, because it needs
   no reflection at run time; it would be a module of its own with its own proposal.
4. **Map keys other than `String`.** Default: `Map<String, V>` only, as today; enum keys could follow.
5. **Fold B into `size` getters.** `getSize` already returns `long`; nothing else is needed. Default: as designed.
