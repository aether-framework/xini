# XIP-0024: Host interop: host types and system properties

| Field | Value |
|---|---|
| XIP | 0024 |
| Title | Host interop: host types and system properties |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A file can declare a host type, `extern struct Endpoint { host: string, port: u16 }` or `extern enum Tier { ... }`,
that the host matches with a Java record or enum at load, so that host functions exchange structured values with
a checked shape. A file can also declare the Java system properties it reads, `extern property("app.mode")`, as a
fourth capability next to `clock`, `random` and `env`. Both are declarations in the file and grants by the host;
values cross as immutable copies, never as Java objects, so scripts keep no ambient authority.

## Motivation

The boundary between a script and its host is deliberately narrow: `extern fn` with key-storable types, and the
capabilities `clock`, `random` and `env`. Two needs fall outside it.

**Structured results without a shared shape.** A host function that answers with a record has no type that both
sides agree on. The file can declare a `struct` and name it as the result of an `extern fn`, but the host's
registration describes types as `XiniType` values and nothing ties the file's struct to the Java record the host
returns; a mismatch surfaces only when the call runs. The common workaround is a `Map<string, string>` result whose
keys and value types are a convention:

```xini
#xini 1
#scripts allow
script {
    extern fn endpoint(name: string) -> Map<string, string>;
}

[client]
target = ${ {
    let e = host::endpoint("billing");
    "\{e["host"]}:\{e["port"]}"
} }
```

With `endpoint` registered the file loads (without it, `XINI2611`, probed). `e["host"]` traps when the host forgot
the key, and the port is a string because a map has one value type.

**System properties.** A Java application is often configured with `-Dapp.mode=staging`. Environment variables are a
capability (`extern env("NAME")`), system properties are not: `extern property("app.mode")` is `XINI2100` "expected
`fn`, `clock`, `random` or `env`, found identifier" (probed), and `extern struct` is the same error with "found
`struct`". The host must copy each property into a preprocessor symbol or register one function per property.

## Design

### Host types

```
extern_item = "extern" ( fn_sig | "clock" | "random" | "env" "(" names ")"
                       | "struct" IDENT "{" fields "}" | "enum" IDENT "{" unit_variants "}"
                       | "property" "(" names ")" ) ";" ;
```

`extern struct` declares a struct whose fields are data types; `extern enum` an enum of unit variants. In the file
they are ordinary types: construction, field access, patterns, equality, and use in the signature of an `extern fn`
or a section-level function. They are private to their file, like every `extern` item.

**Matching.** In an `allow` file every host type must be matched by a registration with the same name, the same
field names in the same order and the same field types, or the same variants in the same order. The rules are those
of `extern fn` (`XINI2611`, `XINI2612`): a load error, showing both shapes, because a computed value is read by code
that does not know about scripts.

```java
// de.splatgames.aether.xini.runtime.host.ScriptPolicy.Builder
@NotNull
Builder type(@NotNull final Class<? extends Record> record);
@NotNull
Builder type(@NotNull final String name, @NotNull final Class<? extends Record> record);
@NotNull
<E extends Enum<E>> Builder enumType(@NotNull final Class<E> type);
```

The name is the simple class name unless given. A record component maps to a field type by the binding rules of the
facade (`String` to `string`, `int` to `int`, `Duration` to `duration`, a nested registered record to its host
type). A component that has no such mapping is `IllegalArgumentException` at `type(...)`.

```xini
#xini 1.1
#feature preview scripts.host_types for 0.4
#scripts allow
script {
    extern struct Endpoint { host: string, port: u16 }
    extern fn endpoint(name: string) -> Endpoint;
}

[client]
target = ${ {
    let e = host::endpoint("billing");
    "\{e.host}:\{e.port}"
} }
```

```java
record Endpoint(String host, int port) { }

ScriptPolicy policy = ScriptPolicy.allow()
        .type(Endpoint.class)                      // matched against `extern struct Endpoint`
        .function(endpointSignature, endpointImpl)  // registered as every host function is today
        .build();
XiniConfig config = Xini.loader().scripts(policy).load(Path.of("client.xini"));
```

`u16` and Java `int` match because the binding rules range-check a narrower script type against the wider Java
type, as `getInt` does for a `u16` key.

**Crossing.** A value crosses the boundary as a copy: the record is written by its record codec into a struct
value, and a struct value is read back into a new record. The script never holds the Java object, calls no method of
it and sees no identity. A host type is a shape, not an object.

### System properties

```xini
#xini 1.1
#feature preview scripts.properties for 0.4
#scripts allow
script {
    extern property("app.mode");
}

[app]
mode = ${ property::get("app.mode") ?? "production" }
```

- `extern property("a", "b")` declares the names; `property::get("a") -> string?` reads one. The argument must be a
  string literal that the declaration lists (`XINI2614`, as for `env`), so the names a file reads are decidable from
  its text.
- **Grant.** `ScriptPolicy.Builder.properties(Set<String> names)` grants named properties of
  `System.getProperties()`; `properties(Map<String, String> values)` hands over fixed values (for tests and
  isolation). Every declared name must be granted (`XINI2613`, a load error). A granted name that is not set reads
  `None`.
- **Snapshot.** The values are read once per load, like `env`, and are memoisable for the life of the load. A later
  `System.setProperty` changes nothing until the next load.
- **The qualifier.** `property::` is bound as a capability only in a file that declares `extern property`. Without
  that declaration, a module named `property` keeps its 0.1.0 meaning; with it, a visible module of that name is
  `XINI8242`.

### Java API

The methods above, on `ScriptPolicy.Builder`. They throw `IllegalStateException` on a builder whose ceiling is not
`allow`. `XiniAudit` lists the declared host types and property names with the grants, as it lists `env` names.

### Command line

`xini check` reports the codes and `--enable-preview=<name>` grants the features. The command line grants no
capability today, and it grants neither properties nor host types: a file that declares a host type fails
`XINI2611` under `xini check`, as a file with an `extern fn` does today.

### Language server

Hover on a host type shows its fields; without the application, the editor type-checks against the declaration,
which is why the shape is written in the file.

### Diagnostics

Numbers are provisional, in the block `XINI8240`-`XINI8249`. Matching failures reuse `XINI2611` and `XINI2612` with
"host type" in place of "host function", and undeclared or ungranted property names reuse `XINI2613` and `XINI2614`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8240` | error | field `{field}` of host type `{type}` has no data type: `{found}` | "host types hold data: strings, numbers, lists, maps, other host types" |
| `XINI8241` | error | `extern enum {type}` may hold unit variants only | "declare the payload as a host struct" |
| `XINI8242` | error | `property::` is the property capability in this file, and a module of that name is visible | "rename the module, or read the property through a host function" |

At stabilization they take the next free codes of the host block `XINI2600`-`XINI2699`.

## Versioning

Two features, `scripts.host_types` and `scripts.properties`, enter at **preview** with the lowest language version
1.1 in the release line that builds them; the examples write `for 0.4`. In a file without the feature, `extern
struct`, `extern enum` and `extern property` stay `XINI2100`, reported as `XINI0228` where recognition applies (the
word after `extern`, which the parser already reads).

## Compatibility

Every new form is an error in 0.1.0 (see Motivation). A module named `property` keeps its meaning in every file that
does not declare the capability. `env`, `clock`, `random` and `extern fn` are unchanged. `INI-1` is untouched: an
INI-level file has no scripts.

## Security

- **Authority.** "Scripts have no ambient authority" holds. A property is read only when the file declares its name
  and the host grants that name; silence on either side means no access, and a file that declares nothing gets
  nothing. A host type adds no authority at all: it is a data shape, values are copied, and no Java object, method or
  reflection is reachable. The non-goals "no reflection" and "no host object access" are kept literally.
- **Secrets.** System properties can hold credentials (for example `javax.net.ssl.keyStorePassword`). They are
  granted by exact name only, never by prefix or pattern, and the audit lists every granted name. A script that
  returns a property's value is not secret by itself; a host that grants a credential property must mark the
  receiving key `secret`. Open question 2 asks whether to forbid such names outright.
- **Limits.** Matching is linear in the declared fields; a nested host type counts toward the struct nesting bound
  of the facade (64). A property read is one step, its text charged like `env`.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/host/types-match.results` | `Endpoint` registered from a record; the call returns a struct; field access and patterns work |
| `script/host/types-mismatch.diagnostics` | a missing type, a renamed field, a reordered field, a wrong field type are `XINI2611`/`XINI2612` with both shapes |
| `script/host/types-enum.results` | `extern enum Tier` against a Java enum; variant order checked |
| `script/host/types-errors.diagnostics` | a function-typed field `XINI8240`; a payload variant `XINI8241` |
| `script/host/properties-granted.results` | `property::get("app.mode")` from a granted fixed map; an unset granted name is `None` |
| `script/host/properties-denied.diagnostics` | a declared name not granted `XINI2613`; an undeclared name `XINI2614` |
| `script/host/properties-module.diagnostics` | a visible module `property` with the declaration is `XINI8242`; without it the module resolves |
| `script/host/interop-feature-off.diagnostics` | the three forms without their features are `XINI0228` |

## Alternatives

- **Do nothing.** Maps and preprocessor symbols cover the needs. Rejected as the end state: maps lose types, and
  copying properties into symbols moves them out of the script's declared capabilities.
- **Host types without a declaration in the file**, named only by the host. Rejected: the file could no longer be
  type-checked without the application, which the editor and `xini check` rely on.
- **Host objects with methods.** Rejected: a permanent non-goal; it would give scripts whatever authority the
  object has.
- **System properties through `env`.** Rejected: two namespaces with different owners and different secrets; one
  grant should not open the other.
- **Prefix grants for properties** (`app.*`). Rejected: credentials live under well-known prefixes too; names stay
  exact, as for `env`.

## Prior art

- **Deno.** Environment access is a permission, granted per variable name (`--allow-env=HOME`), and denied by
  default ([Security and permissions][deno-permissions]). XINI already follows this for `env` and extends it to
  properties.
- **WebAssembly component model.** Components exchange records and enums described in WIT and copied across the
  boundary; resources are separate and explicit ([WIT reference][wit]). XINI takes records and enums by copy and
  has no resources.
- **Java.** `System.getProperty` reads a process-wide mutable table ([System][java-system]). XINI snapshots the
  granted names once per load, so a script's result does not depend on when it runs.

[deno-permissions]: https://docs.deno.com/runtime/fundamentals/security/
[wit]: https://component-model.bytecodealliance.org/design/wit.html
[java-system]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/System.html

## Open questions

1. **The qualifier name.** Default: `property::get`. `sys::property` would avoid a new single-segment qualifier but
   reads worse.
2. **Credential properties.** Default: allowed when granted by exact name. The alternative refuses names under
   `javax.net.ssl.` and names ending in `password` at grant time.
3. **Host types in section-level functions.** Default: yes; a host calling `fn f(e: Endpoint)` passes the record,
   as records already convert to struct parameters.
4. **Host types as key types.** Default: yes where a struct may be a computed result; the tree shows a struct.
5. **Command line grants.** Default: none, as for every capability today. A later option could register host
   types from a description file for `xini check`.
6. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
