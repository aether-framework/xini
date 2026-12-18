# XIP-0040: Maven plugin for XINI

| Field | Value |
|---|---|
| XIP | 0040 |
| Title | Maven plugin for XINI |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

XINI gets its own Maven plugin, `de.splatgames.aether.xini:xini-maven-plugin`, with the goals `check`, `export` and
`format`, configured in XINI's terms and defaulting to the configuration files where Maven projects keep them,
`src/main/resources`. It replaces the route through the Aether Nodes Maven plugin and the driver provider in
`xini-cli` for users, while that route keeps working. No version is planned, because the route works today.

## Motivation

`xini-cli` registers `XiniDriverProvider` under the language name `xini` in
`META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider`. The Aether Nodes Maven plugin finds it
on its class path and runs it as `xini check`: scripts denied, no output files, no build cache. A project that wants
its configuration files checked in the build writes:

```xml
<plugin>
    <groupId>de.splatgames.aether.nodes</groupId>
    <artifactId>aether-nodes-maven-plugin</artifactId>
    <version>${aether-nodes.version}</version>
    <executions>
        <execution>
            <goals><goal>compile</goal></goals>
            <configuration>
                <language>xini</language>
                <sourceDirectories>
                    <sourceDirectory>src/main/resources</sourceDirectory>
                </sourceDirectories>
            </configuration>
        </execution>
    </executions>
    <dependencies>
        <dependency>
            <groupId>de.splatgames.aether.xini</groupId>
            <artifactId>xini-cli</artifactId>
            <version>${xini.version}</version>
        </dependency>
    </dependencies>
</plugin>
```

It works, but:

- **The names are a compiler's.** The goal is `compile`, bound to `generate-sources`; the default source directory is
  `src/main/xini`; the properties are `aether.nodes.skip` and `aether.nodes.failOnWarning`. A user checks
  configuration and must know the framework underneath.
- **Two versions to align.** The plugin version is Aether Nodes', the dependency XINI's.
- **Only `check`.** `xini export` (JSON or one flattened XINI file for a deployment) and `xini format --check` have
  no build goal; projects call the command line through an exec plugin.
- **No XINI options.** `--root`, the export's `--secrets` and `--omit-computed` reach the driver only as raw
  `<arguments>`.

## Design

### Overview

A new module `xini-maven-plugin` (published, not part of the `xini` facade dependency) with three goals. Each goal
uses the same internals as the command, so a build reports exactly what `xini check`, `xini export` and
`xini format --check` report. The driver provider stays, so the Aether Nodes plugin route keeps working.

### Goals

| Goal | Default phase | Does |
|---|---|---|
| `check` | `process-resources` | checks `.xini` and `.ini` files, fails the build on an error (and on a warning with `failOnWarning`) |
| `export` | `generate-resources` | writes JSON or flattened XINI per file to `target/generated-resources/xini`, added as a resource directory |
| `format` | `validate` | with `check` (default `true`) fails when a file is not formatted; with `check` false formats in place |

### Configuration

```xml
<plugin>
    <groupId>de.splatgames.aether.xini</groupId>
    <artifactId>xini-maven-plugin</artifactId>
    <version>${xini.version}</version>
    <executions>
        <execution>
            <goals><goal>check</goal></goals>
        </execution>
    </executions>
    <configuration>
        <directories>
            <directory>src/main/resources</directory>
        </directories>
        <includes><include>config/**</include></includes>
        <failOnWarning>true</failOnWarning>
    </configuration>
</plugin>
```

Parameters, each with a user property `xini.*`: `directories` (default `src/main/resources`), `includes`, `excludes`,
`root` (default: the first directory), `skip`, `failOnWarning`, and for `export` `format` (`json` or `xini`),
`outputDirectory`, `secrets` (`redact` or `omit`, default `redact`) and `omitComputed`. There is no option that
grants scripts; the goals deny them as the command does (XIP-0041 decides whether the command line ever grants).
Symbols for conditional directives may be given as `<symbols><DEBUG>true</DEBUG></symbols>`, typed as the editor's
`xini.symbols.*` are.

### Output

Diagnostics are printed through Maven's log in the human form of the command line, with ASCII boxes, because a build
log is a file more often than a terminal. A `secret` value is masked exactly as in `xini check`.

### Syntax

None.

### Meaning

None.

### Java API

None for users. The mojos are internal to the plugin module.

### Command line

None. The goals share the command's internals.

### Language server

None.

### Diagnostics

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI7400` | warning | no `.xini` or `.ini` files below {directories} | "check `directories` and `includes`" |

The number is provisional: `XINI7300`-`7999` is reserved for tooling, and other proposals may claim numbers in it at
the same time. A number that is taken when this is built moves to the next free number of the block.

## Versioning

No `#xini` level is involved. The plugin version equals the XINI version; it reads every level that release reads.

## Compatibility

Nothing changes for existing builds: `XiniDriverProvider` and its service entry stay, and the Aether Nodes plugin
route keeps working. `INI-1` is untouched: `.ini` files are checked at INI level, as by `xini check`.

## Security

- **Authority.** The goals run no script and grant nothing. They read files below the configured directories and
  write only below `outputDirectory`.
- **Secrets.** The log and the export mask `secret` values as the command does; `secrets` has no value that reveals.
- **Limits.** The command's limits apply; the goal is cancelled when Maven is interrupted.
- **Supply chain.** The module needs the Maven plugin API and annotations, which are new dependencies of XINI and need
  the owner's approval; they are `provided` scope and not part of any other artifact.

## Conformance

None in `xini-conformance`; the goals add no language behaviour. An opt-in integration test runs each goal on a small
project: `check` passes and fails, `export` writes the expected files, `format` reports an unformatted file. Today
`ProviderTest` and `AllJarTest` in `xini-cli` cover the driver provider; no test runs Maven.

## Alternatives

- **Keep the Aether Nodes plugin route only.** Kept as the default until a user needs `export` or `format` in a
  build; this proposal is then the better answer than exec-plugin calls.
- **Contribute XINI goals to the Aether Nodes plugin.** Rejected: the framework plugin is language-neutral, and XINI
  terms (`secrets`, `omitComputed`) do not belong there.
- **A Gradle plugin first.** Not rejected, but out of scope; the owner's projects use Maven.
- **Do nothing.** Users keep the compiler-shaped configuration and the exec-plugin workarounds.

## Prior art

- **Apache Maven Checkstyle Plugin** ([documentation][checkstyle]): a `check` goal that fails the build, bound to an
  early phase, with `failOnViolation`. XINI takes the shape.
- **Spotless** ([Maven plugin][spotless]): `check` and `apply` goals for formatting. XINI takes `format` with a check
  mode.
- **Maven plugin development** ([guide][maven-plugin]): mojo annotations and user properties.

[checkstyle]: https://maven.apache.org/plugins/maven-checkstyle-plugin/
[spotless]: https://github.com/diffplug/spotless/tree/main/plugin-maven
[maven-plugin]: https://maven.apache.org/guides/plugin/guide-java-plugin-development.html

## Open questions

1. **Default directory.** Default: `src/main/resources`; an alternative is `src/main/xini` as the framework does.
2. **Default phase of `check`.** Default: `process-resources`, so that filtered resources are checked as packaged.
3. **New dependencies.** The Maven plugin API needs the owner's approval. Default: not built until approved.
4. **Code number.** `XINI7400` is provisional.
