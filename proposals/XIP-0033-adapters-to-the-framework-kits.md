# XIP-0033: Adapters to the framework kits

| Field | Value |
|---|---|
| XIP | 0033 |
| Title | Adapters to the framework kits |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

An optional artifact `xini-kits` converts between XINI and two building blocks of Aether Nodes: it turns a XINI
snapshot into the layered configuration of `aether-nodes-kit-config`, and offers a `kit-lines` line format with the
lexical rules of `INI-1`. It is for tools built on Aether Nodes that already speak those kits and want to read XINI
without depending on the XINI facade's model. No part of the facade or the core modules changes; the proposal waits
for a consumer.

## Motivation

XINI has its own lexer, parser and value model and uses neither kit in its core, by design: the kits are generic, and
XINI's lossless syntax tree, override rules and secrets need more than they model. Aether Nodes, however, offers
`kit-config` (layered definitions with provenance, `LayeredConfig`, `Layer`, `ConfigValue`) and `kit-lines`
(physical to logical lines, `LineFormat`) to every language built on it. A tool that resolves configuration from
several formats through `kit-config` today has no way to feed a XINI file into it except by reading values through
the facade and building `Definition`s by hand:

```java
XiniConfig config = Xini.load(Path.of("app.xini"));
LayeredConfig.Builder layers = LayeredConfig.builder();
for (Map.Entry<String, Object> e : config.toMap().entrySet()) {
    // convert each value, invent a layer per file, lose the origin of each key
}
```

The conversion is mechanical but full of decisions: which layer a key belongs to, how an override maps to a
priority, what happens to a secret, a computed key, a quantity. Writing it once, next to the code that knows the
answers, avoids each tool getting it slightly wrong.

No such tool exists yet. This proposal records the design so that it is ready when one appears.

## Design

### Overview

A new optional module and artifact `de.splatgames.aether.xini:xini-kits`, outside the facade. Because it exists to
connect XINI to framework types, its public API names Aether Nodes types; the facade rule ("the configuration API
exposes no Aether Nodes type") does not extend to it, exactly as it does not extend to the layer modules. The facade
`xini` does not depend on it, and it is not part of the single dependency users declare.

### `kit-config` adapter

```java
public final class XiniKitConfig {

    /**
     * Converts a snapshot into a layered configuration: one layer per file of the load, ranked as XINI ranks them.
     *
     * @param snapshot the state to convert
     * @param options how to treat secrets and computed keys
     * @return a layered configuration whose resolution gives the snapshot's values
     */
    @NotNull
    public static LayeredConfig layers(@NotNull XiniSnapshot snapshot, @NotNull XiniKitOptions options);
}
```

Rules:

- **Layers.** Each file of `snapshot.files()` becomes a `Layer` named by its shown name, ranked by its override rank,
  the root highest. Pending changes of a live configuration form one more layer above all, named `unsaved`.
- **Values.** Integers, floats, booleans and strings map to the kit's value types; lists and maps to its list and
  map values; quantities, durations, sizes and temporal values to strings in their XINI literal form, because the kit
  has no unit types.
- **Provenance.** Each `Definition` carries the file, line and column of the XINI origin.
- **Secrets.** Masked as `***` by default; `XiniKitOptions.revealSecrets()` writes the value, the same explicit act
  as `XiniExport.Secrets.REVEAL`.
- **Computed keys.** `EVALUATE`, `OMIT` or `SOURCE` as in `XiniExport.Computed`; `EVALUATE` needs script mode
  `allow`, as for export.

### `kit-lines` adapter

```java
public final class XiniLineFormats {

    /**
     * Returns a line format with the lexical rules of {@code INI-1}: comments, sections, entries, no continuation.
     *
     * @return the format
     */
    @NotNull
    public static LineFormat ini1();
}
```

It lets a tool that classifies lines with `kit-lines` treat an INI-level file as XINI does: the same comment
characters, the same section and entry heads. It is a lexical view only; values and overrides need the facade. A
conformance test compares its classification with XINI's parser over the `INI-1` corpus.

### Java API

The two classes above, an options class `XiniKitOptions`, all in `de.splatgames.aether.xini.kits`. The module depends
on the facade, `aether-nodes-kit-config` and `aether-nodes-kit-lines`. Both kits are new dependencies of XINI and
need the maintainer's approval before the module is built.

### Command line

None.

### Language server

None.

### Diagnostics

None. Conversion failures are programming errors (`IllegalArgumentException`); the source's own diagnostics stay in
the snapshot.

## Versioning

No file can see the change: language level none. The module enters as `@ApiStatus.Experimental` as a whole
(`japicmp.skip` until its first stable type), under XIP-0034.

## Compatibility

None: a new optional artifact; no existing module, signature or output changes. `INI-1` is untouched; the line
format reproduces its lexical rules and is tested against its corpus.

## Security

- **Authority.** None; the adapter reads a snapshot that is already loaded.
- **Secrets.** Masked unless the caller asks for them, as in export.
- **Limits.** The size of the output is bounded by the snapshot.
- **Supply chain.** Two more framework artifacts, from the same project and release, in an optional module only.

## Conformance

`KitConfigAdapterTest` resolves the converted layers and compares every key with the snapshot; checks the ranking of
an include chain; checks masking. `IniLineFormatTest` classifies every input of `ini-1/ok` and `ini-1/err` and
compares with XINI's parser.

## Alternatives

- **Do nothing.** Each tool writes the conversion. Acceptable until a tool exists; this is the default for now.
- **Use the kits in XINI's core.** Rejected in the design of XINI: they cannot hold its lossless tree, override
  rules or secrets.
- **Put the adapter into the facade.** It would expose framework types in the configuration API. Rejected.

## Prior art

- **Apache Commons Configuration** combines sources of many formats into one `CombinedConfiguration`, with an adapter
  per format; the model of the `kit-config` adapter. [Combined configuration][commons]
- **Lightbend Config** converts Java properties and JSON into its own tree with origins. XINI keeps origins in the
  conversion. [Config origins][lightbend]

[commons]: https://commons.apache.org/proper/commons-configuration/userguide/howto_combinedconfiguration.html
[lightbend]: https://github.com/lightbend/config#readme

## Open questions

1. **Scheduling.** Default: unscheduled until a tool needs it.
2. **Quantities in `kit-config`.** Default: literal strings. If the kit gains unit values, the adapter uses them.
3. **The reverse direction** (a `kit-config` resolution written as XINI). Default: not proposed; `XiniDocument`
   covers writing.
4. **One module or two.** Default: one, `xini-kits`; two would let a tool take only `kit-lines`.
