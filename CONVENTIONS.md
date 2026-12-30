# 📐 XINI conventions

The long form of the rules for code, JavaDoc, API design, tests, modules and diagnostics. A change is measured against
it. [CONTRIBUTING.md](CONTRIBUTING.md) is the short version and the place to start.

---

## 1. Hard rules

Each rule fails the build or comes up in review.

1. **Everything a reader needs is in the repository.** Code, JavaDoc, comments and documentation never cite private
   notes or documents a reader cannot open. Say what the document says; do not name it.
2. **No JPMS. Ever.** No `module-info.java`, no module-path launch, no `--add-opens` or `--add-exports` in any XINI
   artifact, test fork, tool, script or instruction to a user. XINI is a class-path library. Every jar carries an
   `Automatic-Module-Name` in its manifest and package sets are disjoint across artifacts. The compiler flags in
   `.mvn/jvm.config` belong to the build's own Maven JVM and are the only place such flags appear.
3. **No preview or incubator features** in any class file.
4. **Banned dependencies.** No reactor module declares (in any scope) and no source imports: ASM, Javassist, Byte
   Buddy, cglib, the Chicory compiler, jqwik, LSP4J, Truffle or the GraalVM SDK, Gson, Jackson, Guava, Lombok,
   Mockito or any mocking library, logging frameworks, reflective command-line frameworks (picocli). Build plugins
   may use such libraries internally. XINI generates no bytecode. A new dependency of any kind needs the
   maintainer's approval before it is declared; that includes an Aether Nodes artifact that section 6 does not
   grant to the module, a build plugin, and an npm or Gradle dependency of an editor build. The one allowed
   exception to the list is JMH including its annotation processor in the unpublished `xini-benchmarks`.
5. **No magic.** No code generated from grammar descriptions, no annotation processors in artifacts, no bytecode
   rewriting. Reflection follows this list:
   - forbidden everywhere: `setAccessible`/`trySetAccessible`; reflective invocation or field access of non-public
     members except through a user-supplied `MethodHandles.Lookup`; `Class.forName` with initialization of classes
     XINI does not own; class-path or module scanning; `sun.misc.Unsafe` and internal JDK APIs; dynamic proxies;
   - allowed: read-only `Class` metadata (`isRecord`, `getRecordComponents`, `getEnumConstants`,
     `getDeclaredMethods` for validation), public lookups, `Class.forName(name, false, loader)`,
     `Class#getResourceAsStream` for the class's own jar resources, `StackWalker` class references;
   - `catch (StackOverflowError` only at the evaluation-thread boundary of `xini-runtime`, and at one site per
     module;
   - no module uses `ServiceLoader`: resolvers, host functions, the isolation executor and every other extension
     are registered explicitly by the host. The service file `xini-cli` ships for the Aether Nodes Maven plugin is a
     resource, read by the plugin;
   - `System.exit` and `Runtime.exit`/`halt` only in `cli.XiniMain` and `lsp.XiniServer`.
6. **Module boundaries** (section 6) hold for main sources and for test sources. A module never imports another
   module's `internal` package, never imports an `internal` package of Aether Nodes, and public or protected
   signatures never expose a type from an `internal` package.
7. **Every production package has a `package-info.java`** with a package comment.
8. **Malformed input never throws below the facade.** Lexers, parsers, profile loaders, include resolvers,
   conditional evaluators, type checkers and evaluators return results with diagnostics. Exceptions signal API
   misuse or a broken internal contract; budget and cancellation aborts are stackless exceptions converted to
   results at API boundaries. Only the facade's documented throwing forms turn a failed result into a
   `XiniException`.
9. **Iterative and bounded.** Every traversal of a tree, an include graph or a dependency graph is iterative. Every
   loop proportional to input size checks cancellation at a bounded interval and has an explicit, documented limit.
   No limit has an "unlimited" value.
10. **Every ERROR or WARNING diagnostic code** in the XINI code space ships its explanation resource
    `META-INF/aether-nodes/explain/XINI/XINInnnn.md` in the change that introduces the code. BUG codes are exempt.
    The directory name is defined by Aether Nodes for every language and is not a mistake. An explanation has a
    floor of content: 40 to 300 words of prose outside fenced blocks and headings, at least three sentences in at
    least two paragraphs, and a first paragraph of at least eight words that shares a word of four or more letters
    with the summary of the code. It has no `## ` heading, no tab and no trailing space, ends with exactly one line
    feed, and its body is not repeated by another explanation.
11. **JavaDoc examples are compiled.** Every example lives in `xini-examples` as a compiled region
    (`// @start region="name"` ... `// @end`) and appears in the JavaDoc as an inline snippet
    `{@snippet lang=java id=name : ...}` with the same code, so IDEs render it. Region and id names are camelCase:
    IntelliJ stops rendering a snippet whose id contains a hyphen. Regions and inline copies sit between
    `@formatter:off` and `@formatter:on` markers, so an IDE reformat leaves them equal. `SnippetConsistencyTest`
    fails when the inline code and the region differ; documentation comments inside a region are left out of the
    inline copy. External `{@snippet class=...}` or `file=...` tags are not used, because IDEs cannot resolve them
    across modules.
12. **Never** delete, disable, skip or weaken a test to make a gate pass. A failing gate is repaired, whatever its
    cause.
13. **The `INI-1` expectations are frozen.** A change that alters a committed expectation below
    `xini-conformance/src/test/resources/conformance/ini-1/` changes what "100 % compatible" means and needs the
    maintainer's approval; adding cases is always allowed. The same holds for the literal grammar pin once 0.1.0 is
    released.
14. **Scripts have no ambient authority.** The interpreter is a closed world: the packages `runtime.compile`,
    `runtime.value`, `runtime.builtin` and `runtime.eval` import nothing from `java.lang.reflect`,
    `java.lang.invoke`, `java.io`, `java.nio.file`, `java.net`, and never name `ProcessBuilder`, `Runtime`,
    `ClassLoader` or `Thread`. The same import ban, without the `Thread` clause, holds for the packages that parse
    and check scripts: all of `xini-syntax` and all of `xini-script`. The set of built-in script functions equals
    a reviewed allow-list file, and every built-in has a cost row. No script runs unless the file requests `allow`
    and the host grants it; a silent header and a silent host both mean `deny`. A `${NAME}` whose body is exactly
    one defined symbol name is data, not a script, and resolves in every mode.
15. **Secrets leave through two doors only.** A typed getter and a binding return the real value of a `secret`
    key. Every other view carries the mask: rendered diagnostics and their source lines, exception messages,
    `toString`, untyped value views, change events, save previews, audit reports, language-server responses, and
    exports unless the caller asks for secrets explicitly. A script that reads a `secret` key is itself declared
    `secret`, or the load fails; its result is secret as a whole and there is no declassification. No diagnostic
    argument ever holds the value of a secret key.
16. **No test waits without a bound** (section 5).

## 2. Code style

Enforced by Error Prone with Aether Style Guard (main and test sources) and Checkstyle.

- `this.` on every instance field access (fields only, never methods).
- `final` on every parameter and every local variable; parameters are never reassigned.
- `@NotNull` or `@Nullable` (`org.jetbrains.annotations`) on every reference parameter and every non-void,
  non-primitive return, in main and test sources.
- Line length 120, JavaDoc included (a line containing a URL is exempt). Spaces, 4-space indentation, LF line endings,
  final newline.
- A parameter list that does not fit on one line keeps its first parameter on the line of the opening parenthesis;
  every further parameter gets a line of its own, and the closing parenthesis follows the last parameter. The same
  holds for record components.
- No star imports, no unused or redundant imports. An import used only by a `{@link}` still counts as an import;
  across a module boundary use a fully qualified `{@link}` instead.
- `@Override` always; braces always; modifier order per the JLS.
- Bytes become text only with an explicit charset (`new String(bytes, charset)`, never the platform default). A
  regular expression never splits lines with `\R`, which also matches U+000B, U+000C, U+0085, U+2028 and U+2029;
  split on `\n`, `\r\n` and `\r`. Published main sources only; the examples are exempt.
- The Apache-2.0 license header (`build-config/license-header.txt`) on every `.java` file.

### Annotation placement

- Methods and fields: nullness and other declaration annotations on their own lines directly above the declaration:

  ```java
  @NotNull
  public XiniPath path() {
  ```

- Parameters inline, the annotation before `final`: `void add(@NotNull final XiniPath path)`.
- Record components inline: `record KeyRef(@NotNull XiniPath path, int index)`.
- `@Unmodifiable`, `@UnmodifiableView` and `@Range` are TYPE_USE-only and attach to the type: on a return write
  `public @Unmodifiable List<XiniEntry> entries()` or place it on the line above together with `@NotNull`; qualified
  types need `Map.@Unmodifiable Entry<K, V>`; ranges read `@Range(from = 0, to = Integer.MAX_VALUE) int offset`.

JetBrains annotations 26.1.0 targets: `@NotNull`/`@Nullable` on methods, fields, parameters, local variables and type
uses; `@Contract` on methods and constructors; `@CheckReturnValue` on methods, constructors, types and packages;
`@Debug.Renderer` on types; `@ApiStatus.Internal`/`Experimental` on types, annotation types, methods, constructors,
fields and packages; `@ApiStatus.NonExtendable`/`OverrideOnly` on types and methods; `@Blocking`/`@NonBlocking` on
methods, constructors and types. All have CLASS retention.

## 3. JavaDoc

### 3.1 Never missing

- Every type (top-level and nested, any visibility) has JavaDoc with `@author Erik Pförtner` and `@since` (the version
  that introduced the type, `@since 0.1.0` for everything in the first release).
- `@since` appears only on types. A member introduced together with its type carries none; a member added in a later
  version than its type carries that version.
- Every field, constant, constructor and method has JavaDoc, in every visibility, including `@Override` methods and
  private members.
- Every method and constructor comment has `@param` for each type parameter and formal parameter in declaration order,
  `@return` for non-void methods, and `@throws` for every exception thrown on purpose, checked or unchecked, including
  `NullPointerException` for rejected nulls and `IllegalArgumentException`/`IllegalStateException` for contract
  violations.
- Records document their components with `@param` on the record type. A compact canonical constructor carries no
  `@param` tags; its comment states the validation and its `@throws`. Until the style guard accepts that, the compact
  constructor carries `@SuppressWarnings("RequireJavadocComplete")`.
- `@see` names the closely related type or member where one exists.
- Every production `package-info.java` has a package comment.

### 3.2 Depth by audience

- **Public API is documented as a specification.** A reader who has only the generated page must be able to use the
  element correctly and predict what happens: every constraint, every failure and the diagnostic code it reports, null
  behaviour, defaults and sentinel values, ordering, side effects, interactions with other features, thread safety,
  lifecycle, and cost where it matters. Type comments use `<h2>` sections as needed ("Usage", "Contract", "Thread
  safety", "Performance") and contain at least one complete, compiled example for anything whose correct use is not
  obvious. Several hundred lines on a central type is normal.
- **Internals** (`internal` packages, package-private and private members) explain what the code does that the
  signature cannot show and why it has this shape: the constraint, the measured fact, the trap it avoids. Never empty,
  never a restatement of the identifier, not padded. Examples only where they genuinely help.
- **Examples are not mechanical.** None on trivial accessors; always where a caller could get the shape wrong.

### 3.3 Form

- A JavaDoc comment is never written on one line: `/**` stands alone, the text follows on its own lines, and ` */`
  closes on its own line. A declaration never shares a line with its comment.
- The first sentence is a standalone summary ending in a period.
- Third person, declarative: `Returns the path`, never `Return the path` or `This method returns`.
- `@param`, `@return` and `@throws` are phrases: lower-case start, no closing period.
- Tag order: `@param` (type parameters, then formal parameters), `@return`, `@throws`; on types `@author`, `@since`,
  `@see`.
- `{@code}` and `{@link}`, never `<code>` or a raw `<a href>`. `<p>` opens a paragraph and is not closed.
- A `{@link}` on a public or protected declaration never targets a package-private type (it renders as dead text); use
  `{@code}`.
- Every diagnostic code named in JavaDoc exists in its code space: `{@code XINI0123}` in the XINI space,
  `{@code AN0123}` in the Aether Nodes space.
- No emoji, no first person, no self-reference ("this class"), no history ("previously", "the old"), no hedging
  ("probably", "should work"), no TODO, FIXME or XXX.
- Numbers (timings, sizes) only when measured on the current code, with units and conditions.

### 3.4 Tests

Test classes get a short class comment with `@author` and `@since`. Test methods get no JavaDoc; `@DisplayName` states
the behaviour in plain English. A helper whose logic is not obvious gets a comment.

## 4. API design

- **Progressive disclosure:** the `Xini` facade for the first steps, `XiniConfig`, `XiniSnapshot` and `XiniSection`
  for real applications, the document layer and the script-host API for tools and embedders, `internal` packages
  that users never need.
- **Records** only for small, stable values (a component added later breaks callers of the canonical constructor).
  Values that will grow are final classes with builders or `with*` copies.
- **Sealed types** only for sums that stay closed forever. A XINI sealed type's permitted set is frozen from its
  first release; adding a subtype breaks users' exhaustive switches. The one exception is a type whose JavaDoc
  announces from the start of the promise that minor releases may add subtypes, as `XiniValue` does.
- **Interfaces users consume but must not implement:** `@ApiStatus.NonExtendable`. Pure callback SPIs that users
  implement but never call: `@ApiStatus.OverrideOnly`. A method added to a user-implemented interface is a `default`
  method, after deliberate review.
- **Experimental API:** `@ApiStatus.Experimental`. **Internal types:** in `.internal` packages and annotated
  `@ApiStatus.Internal`.
- **Generics:** tree and parse types take at most one type parameter; functional, SPI, collection and memoization types
  at most two.
- **Naming:** record-style accessors without `get` for the properties of a value (`span()`, `path()`). Keyed lookups
  on configuration data are the one exception and use a fixed triad: `getInt(path)` throws, `getInt(path, fallback)`
  returns the fallback when the key is absent, `findInt(path)` returns `@Nullable`; the same three for every value
  type. No `Optional` in signatures. Factories `of`, `from`, `parse`, `builder`; `with*` copies, `as*` views, `to*`
  conversions; `try*` returns a result object instead of throwing; `require*` throws. No `Impl`, `Manager`, `Util` or
  `Helper` in public names. Kinds are named for what they are (`L_BRACKET`, `EQ`, `IDENT`).
- **Null:** public methods reject `null` for `@NotNull` parameters with `Objects.requireNonNull(param, "param")`,
  documented as `@throws NullPointerException if {@code param} is {@code null}`.
- **Collections:** returned collections are unmodifiable (`List.copyOf`, or documented views) and annotated
  `@Unmodifiable`/`@UnmodifiableView`; incoming collections are copied defensively. Arrays in records are copied in and
  out, with `equals`/`hashCode` overridden accordingly (or the record is avoided).
- **Contracts as annotations:** `@Contract` on pure methods (`pure = true`) and on argument relations (`"null -> fail"`,
  `"_ -> new"`); `@Range` on bounded integers; `@CheckReturnValue` on builders and on results that must be used;
  `@Blocking`/`@NonBlocking`; `@Debug.Renderer` on tree and view types. A wrong annotation is a bug: callers and tools
  trust it.
- **Thread safety** is stated in every public type comment: immutable and thread-safe, confined to one thread, or
  thread-safe with a stated locking model.
- **Resources** implement `AutoCloseable` with an idempotent `close()`; use after close throws
  `IllegalStateException`. Unregistration handles (listener registrations, and the framework's `CancellationSource`
  with its registrations) only detach on `close()` and stay usable afterwards.
- **Cancellation overloads:** every XINI operation proportional to input, tree or include-graph size offers an
  overload taking a `Cancellation`, checked at a bounded interval; the short form uses `Cancellation.NONE`. Exempt are
  walks over a model the caller already holds in memory; their JavaDoc states the linear bound instead.
- **Exceptions** are unchecked and actionable (what, where, how to fix). The facade's throwing forms throw
  `XiniException` or a subclass, carrying the rendered diagnostics; every fallible facade operation also has a `try*`
  form that returns the result with its diagnostics. Cancellation rethrows `CancelledException`.
- **Determinism:** identical inputs produce identical outputs, diagnostic order and bytes. No iteration over
  `HashMap`/`HashSet` into outputs, no identity hash codes, no timestamps or locale in outputs.
- **`toString`** is meaningful and bounded; it never dumps a whole tree recursively, and it never shows the value of
  a `secret` key (rule 1.15).

## 5. Tests

- JUnit 6 (the `org.junit:junit-bom` import in the parent POM is mandatory), AssertJ and Jazzer. Nothing else apart
  from the module exception in rule 1.4, which is JMH in `xini-benchmarks`. No mocking library: use fakes and
  in-memory implementations.
- AssertJ runs without Byte Buddy, so `SoftAssertions` and AssertJ `assumeThat` do not work. Use JUnit `assertAll(...)`
  and `org.junit.jupiter.api.Assumptions`. `xini-examples` has JUnit only on its test class path; its tests use JUnit
  assertions.
- A test class per production type (`FooTest`), plus scenario tests for behaviour that spans types.
- **No test waits without a bound.** Every `join`, `await`, latch, condition, future and poll in a test takes a
  timeout, and the test fails when it passes: `thread.join(millis)` followed by an assertion that the thread ended,
  `latch.await(millis, MILLISECONDS)` asserted to be true, `future.get(millis, MILLISECONDS)`, or `@Timeout` on the
  method. Pick the bound from the owned lifecycle with room to spare: several seconds for in-process coordination and
  tens of seconds for a child JVM or process; an enclosing timeout never undercuts an inner wait. A deadlock or a
  lost wake-up then ends as a red test naming itself, instead of a build that never returns. A bound identifies a
  hang; it never asserts machine-dependent throughput.
- Every documented contract has a test: null rejection, each exception and its trigger, defaults, ordering, idempotent
  `close()`, limits (at the limit and one over), empty and maximal input, deep nesting, cancellation mid-way, and text
  edge cases (surrogate pairs, combining marks, wide characters, CR/LF/CRLF, BOM, invalid UTF-8).
- Expected values are literal (bytes, offsets, rendered diagnostics, tree dumps), never computed the way the
  implementation computes them.
- Every module uses `aether-nodes-testkit` and `aether-nodes-testkit-junit` in test scope for snapshots, golden
  files, corpus files and invariants. There is no module that may not.
- Every parser, lexer, decoder, preprocessor and binary reader or writer has Jazzer `@FuzzTest`s with invariant oracles.
  Crashing inputs are committed under `src/test/resources/<package>/<TestClass>Inputs/<method>/` and replay on every
  build. `mvn -Pfuzz verify` fuzzes. Commit seed inputs there too: without them a `@FuzzTest` replays only the empty
  input during the build. The parent POM sets `argLine` to `-Xmx1g -XX:+EnableDynamicAgentLoading`, which caps every
  default test fork and lets Jazzer's agent attach. A module that needs more JVM arguments extends `@{argLine}` instead
  of replacing it; an opt-in test needing more than one gibibyte supplies an activating POM profile with an explicit
  larger heap and retains the agent-loading flag.
- Tests that need a platform or an external tool guard themselves with an assumption, say why in `@DisplayName`, and
  carry a tag (`windows`, `deep-nesting`, ...) that CI selects.
- No sleeping for timing: latches, fake clocks, budgets or deterministic executors.
- Benchmarks live in `xini-benchmarks` (JMH), never in unit tests; their results are recorded, not gating. Language
  behaviour that a second implementation would have to share is tested in `xini-conformance` as data, not as Java
  assertions.

### Equality and hashing

A type whose instances are meant to be map keys is hashed from fields that actually differ between the instances a
caller will hold at the same time. Deterministic, identity-free and consistent with `equals` is necessary and not
sufficient: if the hashed fields can all coincide across many distinct values, every one of them lands in one bucket
and each insertion pays the full cost of `equals`. Where `equals` walks a parent chain, a loop over such values is
quadratic and anything built on it worse.

A test pins this. For every `hashCode` on a published type, one test builds the shape in which the cheap fields
coincide - the same kind at the same position, an empty element repeated down a chain, whatever the type allows - and
asserts that the values still hash apart.

## 6. Modules

groupId `de.splatgames.aether.xini`. The facade is the artifact `xini` with the root package
`de.splatgames.aether.xini`; every other module is `xini-<name>` with the root package
`de.splatgames.aether.xini.<name>`, hyphens turned into dots. The `Automatic-Module-Name` is the root package. Every
published module is listed in `xini-bom`, which has no parent and manages the published XINI artifacts and nothing
else.

XINI is a project of its own. Its parent POM is `xini-parent`; it has no parent in another project and no relative
path out of its own directory. Aether Nodes is an ordinary dependency, resolved by version (section 8).

### Packages

An area divides itself into packages. A package holds the types that belong to one concept; when a second concept
grows inside it, that concept gets its own package below the area. There is no fixed size at which this happens and
no need to invent a package for a single type, but a package that has become a drawer for everything an area owns is
wrong, and so is a hierarchy that puts every class on its own floor.

Three things constrain where a type may go, and only these:

- **A sealed hierarchy lives in one package.** XINI is a class-path library, so permitted subtypes that are separate
  top-level classes must share their parent's package. Nested permitted types are unaffected.
- **Helpers that are package-private stay with what they serve.** Splitting a package publishes whatever is left
  behind; a helper that moves with its type keeps its visibility, and one that serves several packages of an area
  belongs in that area's `internal` package.
- **The area graph is not the package graph.** The package graphs in the architecture tests are statements about
  areas, and a node owns every package below it that is not a node of its own. A split inside a node therefore needs
  no new edge.

Implementations that are not API go into `<area>.internal`, which every area may have at any depth.

The facade owns the root package and every package below it that is not the root package of another module. It
therefore never creates a sub-package named `syntax`, `model`, `script`, `runtime`, `store`, `isolation`, `format`,
`cli`, `lsp`, `examples`, `architecture`, `conformance` or `benchmarks`. Its own sub-packages are `bind`, `schema`,
`event`, `audit`, `host`, `diagnostic` and `internal`.

### Allowed dependencies

The table is the data of `DependencyRulesTest`.

| Module | May use XINI modules | May use Aether Nodes artifacts | Third-party |
| --- | --- | --- | --- |
| `xini-syntax` | - | core | `org.jetbrains:annotations` |
| `xini-model` | syntax | core, preprocess | annotations |
| `xini-script` | syntax, model | core, analysis | annotations |
| `xini-runtime` | model, script | core, runtime | annotations |
| `xini-store` | syntax, model | core, json | annotations |
| `xini` | syntax, model, script, runtime, store | core, preprocess, runtime | annotations |
| `xini-isolation` | `xini`, model, script, runtime | core, runtime, json, process | annotations |
| `xini-format` | syntax | core, format | annotations |
| `xini-cli` | `xini`, syntax, model, script, store, format | core, json, driver | annotations |
| `xini-lsp` | `xini`, syntax, model, script, format | core, query, format, ide, lsp | annotations |
| `xini-bom` | - | - | - |

"syntax" stands for `xini-syntax` and "core" for `aether-nodes-core`, and so on. The table is the upper bound. A
module declares in its POM every XINI module and every Aether Nodes artifact its sources import and relies on no
transitive dependency; it references nothing the table does not grant to it. An artifact that arrives on the class
path through another one grants nothing: `aether-nodes-driver` brings json and process, `aether-nodes-ide` brings
query and format, `aether-nodes-lsp` brings ide and json, yet `xini-lsp` declares query and format itself, `xini-cli`
and `xini-isolation` declare json, and `aether-nodes-process` stays unusable in `xini-cli`.

Never on the class path of the five layer modules and the facade: `aether-nodes-format`, `-driver`, `-ide`, `-lsp`,
`-query`, `-process`, `-ir`, `-jvm`, `-wasm`, `-emit`, `-combinator`, `-kit-config`, `-kit-lines`, `-kit-jvmsig`. The
footprint of the one dependency `xini` is five XINI jars, five Aether Nodes jars - core, preprocess, analysis,
runtime, json - and the JetBrains annotations.

Unpublished: `xini-examples` (compiled examples and JavaDoc snippet sources; depends on the modules its snippets
use), `xini-conformance` (the data-driven language suite; every published XINI module, and `aether-nodes-json` to
read exported documents back), `xini-architecture-tests` (every published XINI module in test scope),
`xini-benchmarks` (JMH). Outside the reactor: `editors/vscode` (npm), `editors/intellij` (Gradle), `docs/`
(Writerside).

Further rules:

- A module is added to the reactor by the change that creates its first real class, never earlier.
- The six runtime-library modules - `xini-syntax`, `xini-model`, `xini-script`, `xini-runtime`, `xini-store` and
  `xini` - import only packages of the `java.base` module, `org.jetbrains.annotations`, the XINI modules they may
  depend on and the Aether Nodes artifacts granted above.
- `xini` never references `xini-isolation`, `xini-format`, `xini-cli` or `xini-lsp`.
- The root, `bind`, `schema`, `event` and `audit` packages of the facade expose no Aether Nodes type in a public or
  protected signature; the experimental `host` package and the `diagnostic` package, which holds the code enums, are
  the exceptions (`FacadeSignatureTest`).
- Packages that declare query providers do no I/O; the one place that touches the resolver is `model.load.internal`
  (`QueryPurityTest`). `xini-syntax` does no I/O at all, and `store.io` imports only the JDK.
- `xini-script` has no edge to `aether-nodes-runtime`: the typed tree is free of run-time types.
- In `xini-store`, JSON types stay inside `store.export`; `xini-isolation` uses them in `isolation.wire`. XINI has no
  JSON writer or escaper of its own; a hand-written one is duplicated logic and a RULE finding.
- Every module may use `aether-nodes-testkit` and `aether-nodes-testkit-junit` in test scope. Otherwise test sources
  follow the same arrows.
- Aether Nodes API marked `@ApiStatus.Experimental` may be used in every module. A stable XINI signature never names
  an experimental type, whether the framework's or XINI's own (`ApiLeakTest`); an experimental package is annotated
  in its `package-info.java`, and `ExperimentalApiTest` keeps the committed inventory equal to the annotations.
- Every layer module and the facade has a package graph the architecture tests enforce. The table below is the test
  data, with names relative to the module's root package and "->" read as "may import". A new edge is a reviewed
  change to this data. A node owns every package below it that is not a node of its own; an `internal` package that
  a graph does not name belongs to the node above it and is not an edge. The facade's graph is stated over three
  nodes, because its API is recursive across its six public packages: the node `api` owns the root package, `bind`,
  `schema`, `event`, `audit` and `host`; the edges are `api` -> `diagnostic`, `api` -> `internal` and `internal` ->
  `diagnostic`.

| Module | Package graph |
| --- | --- |
| `xini-syntax` | root -> `parse`, `lex`, `profile`, `kind`, `diagnostic`; `parse` -> `lex`, `kind`, `profile`, `diagnostic`; `lex` -> `kind`, `profile`, `diagnostic`; `view.script` -> `view`, `kind`; `view` -> `kind`; every package -> `internal` |
| `xini-model` | root -> all below; `load` -> `source`, `header`, `condition`, `path`; `modifier` -> `value`, `type`, `path`, `header`; `value` -> `type`, `path`; `header` -> `path`; `condition`, `type`, `path`, `source` -> `diagnostic` only |
| `xini-script` | root -> all below; `audit` -> `hir`, `type`, `name`; `check` -> `hir`, `type`, `name`, `diagnostic`; `hir` -> `type`, `name`; `type` -> `name` |
| `xini-runtime` | root -> `backend`, `diagnostic`; `eval` -> root, `backend`, `host`, `value`, `diagnostic`; `load` -> root, `eval`, `compile`, `backend`, `value`, `host`, `diagnostic`; `compile` -> `backend`, `builtin`, `value`, `host`, `diagnostic`; `builtin` -> `value`, `diagnostic`; `host` -> `value`; `backend` -> `value`; `value` -> `diagnostic` |
| `xini-store` | root -> `plan`, `io`, `document`, `diagnostic`, `internal`; `plan` -> `internal`; `document` -> `plan`, `internal`; `export` -> `diagnostic`, `internal`; `io` -> the JDK only |
| `xini` | nodes: `api` (root, `bind`, `schema`, `event`, `audit`, `host`), `diagnostic`, `internal`; edges between nodes: `api` -> `diagnostic`; `api` -> `internal`; `internal` -> `diagnostic`; imports inside `api`: root -> `bind`, `schema`, `event`, `audit`, `host`; `bind` -> root; `schema` -> root, `bind`; `event` -> root; `audit` -> root; `host` -> root |
| `xini-format` | root -> `diagnostic`, `internal`; `internal` -> `diagnostic` |
| `xini-isolation` | root -> `wire`, `diagnostic`, `internal`; `wire` -> `diagnostic`; `internal` -> `wire`, `diagnostic` |
| `xini-lsp` | root -> `analysis`, `diagnostic`, `internal`, `navigation`; `analysis` -> `diagnostic`; `internal` -> `diagnostic`; `navigation` -> `analysis`, `internal` |

## 7. Diagnostic codes

XINI codes use the form `XINI` + four digits. There is one code space, `XiniCodeSpace.SPACE`, in `xini-syntax`
(package `syntax.diagnostic`). It declares every range below, including those of higher modules: a code space has
identity equality and a registry rejects two spaces with the same key, so the lowest module owns it. Its explanation
requirement covers errors and warnings (rule 1.10).

The thousands digit names the topic, not the jar that raises the code: a user reads the area off the number. A code
is declared in an enum of the module that raises it, whatever its number, so a topic block can be divided between
the enums of two or three modules. Every enum lives in the `diagnostic` package of its module: `syntax.diagnostic`,
`model.diagnostic`, `script.diagnostic`, `runtime.diagnostic`, `store.diagnostic`, the facade's `diagnostic`
(`de.splatgames.aether.xini.diagnostic`), `isolation.diagnostic`, `format.diagnostic`, `cli.diagnostic`,
`lsp.diagnostic`. Codes are never reused.

| Range | Topic | Enums (module) |
| --- | --- | --- |
| `XINI0001`-`0099` | levels, lexical structure, entry syntax | `XiniSyntaxCodes` (`xini-syntax`) |
| `XINI0100`-`0199` | documentation comments | `XiniDocSyntaxCodes` (`xini-syntax`), `XiniDocCodes` (`xini-model`) |
| `XINI0200`-`0249` | header and directive recognition | `XiniDirectiveCodes` (`xini-syntax`); `XiniHeaderCodes` (`xini-model`) for what needs the host grant or the load graph |
| `XINI1000`-`1099` | values and literals | `XiniValueSyntaxCodes` (`xini-syntax`) for malformed strings, lists and maps; `XiniValueCodes` (`xini-model`) for classification, element typing and the literal lints; it also declares `XINI1011` (a bare-text element of a list or map: only the model classifies literals, so only the model can tell text from a value) and the lint `XINI1032` (a unit-shaped value on an untyped key) |
| `XINI1100`-`1199` | types and conversion, quantity types | `XiniTypeSyntaxCodes` (`xini-syntax`) for malformed type syntax, for a malformed unit declaration (`XINI1120`) and for a unit declaration behind the first section header (`XINI1131`, raised from the tree, also in an inactive conditional branch); `XiniTypeCodes` (`xini-model`) for the rest, with the other codes of quantity types, `XINI1121`-`1130` and `XINI1132` |
| `XINI1200`-`1299` | sections and paths | `XiniPathSyntaxCodes` (`xini-syntax`) for section headers, reserved section forms and profile structure; `XiniPathCodes` (`xini-model`) for duplicates and names across spellings and files |
| `XINI1300`-`1399` | modifiers | `XiniModifierSyntaxCodes` (`xini-syntax`) for modifier syntax; `XiniModifierCodes` (`xini-model`) for applicability, combinations, `required` and `deprecated` |
| `XINI1400`-`1449` | includes | `XiniIncludeCodes` (`xini-model`) |
| `XINI1500`-`1519` | named files | `XiniModuleCodes` (`xini-model`) |
| `XINI1600`-`1619` | overriding | `XiniOverrideCodes` (`xini-model`) |
| `XINI1700`-`1739` | preprocessor | `XiniPreprocessSyntaxCodes` (`xini-syntax`) for the structure of conditional groups; `XiniPreprocessCodes` (`xini-model`) for symbols and conditions, including the clash of a symbol with a script item or a quantity type (`XINI1726`), which `xini-script` reports through that declaration |
| `XINI2000`-`2999` | script language: lexing, names, types, checks, unit literals and postfix units in scripts | `XiniScriptSyntaxCodes` (`xini-syntax`) for script lexing and script syntax; `XiniScriptCodes` (`xini-script`); `XiniTypeCodes` (`xini-model`) for `XINI2812`, the warning for `pub` in a file without `#module`, and `XINI2813`, the warning for a unit named like a script word, which the model raises in every script mode |
| `XINI3000`-`3999` | script execution: traps, limits, capabilities, host functions | `XiniRuntimeCodes` (`xini-runtime`) |
| `XINI4000`-`4999` | save, reload, export | `XiniWriteCodes`, `XiniSaveCodes`, `XiniExportCodes` (`xini-store`); `XiniReloadCodes` and `XiniCommitCodes` (`xini`) for reload and for what the commit step finds with script knowledge |
| `XINI5000`-`5999` | API access and binding | `XiniAccessCodes`, `XiniBindCodes`, `XiniSchemaCodes` (`xini`) |
| `XINI6000`-`6999` | isolation: worker start, worker failure, protocol, rejected responses | `XiniIsolationCodes` (`xini-isolation`), assigned from `XINI6000` upwards |
| `XINI7000`-`7999` | formatter, command line, language server | `XiniFormatCodes` (`xini-format`), `XiniCliCodes` (`xini-cli`), `XiniLspCodes` (`xini-lsp`) |
| `XINI8000`-`8999` | reserved: unfinished features (owner-approved; no codes yet) | - |

Numbers of a topic block that are not assigned yet are reserved for that topic. The ranges between the blocks -
`XINI0250`-`0999`, `XINI1450`-`1499`, `XINI1520`-`1599`, `XINI1620`-`1699`, `XINI1740`-`1999` -
and `XINI9000`-`XINI9999` are not allocated; allocating one is a change to this table that needs the maintainer's
approval.

The tooling block is divided by module:

| Range | Enum | Module | Area |
| --- | --- | --- | --- |
| `XINI7000`-`7099` | `XiniFormatCodes` | `xini-format` | formatter |
| `XINI7100`-`7199` | `XiniCliCodes` | `xini-cli` | command line: dispatch, options, `check`, `explain`, `export`; from `XINI7150` the `ini -> xini` migration |
| `XINI7200`-`7299` | `XiniLspCodes` | `xini-lsp` | language server |
| `XINI7300`-`7999` | - | - | reserved for tooling |

Rules:

- **One enum per topic block and raising module,** in that module's `diagnostic` package. The number says what a
  code is about; the enum says where it is raised. A lower module cannot name an enum of a higher one, so the codes
  of a block that the lexer or the parser raises are declared in `xini-syntax` by the `...SyntaxCodes` enum of the
  block, and the rest by the enum of the module that finds the condition. A reload is an operation of the facade, so
  `XiniReloadCodes` is declared in `xini`; a failing check at commit and the removal of a key a script reads are
  found by the facade's commit step, so `XiniCommitCodes` is declared there too. A single code raised outside the
  modules of its block is declared by the main enum of the raising module, as the pub-without-module warning
  (`XINI2812`) is by `XiniTypeCodes`. A condition that two modules can raise is declared once, in the lower one,
  and the higher module reports it through that declaration. An enum that would have no code is not created.
- **The save block and the API block are divided by sub-topic:** write, save, export, reload and commit in
  `XINI4000`-`4999`; access, binding and schema in `XINI5000`-`5999`. The script block is not divided further: its
  phases stay in the two enums of the row.
- **`DiagnosticCodeRegistryTest` checks the allocation per enum, not per thousand.** Its table
  (`support/CodeAllocations`) has one entry per enum above, with the sub-ranges the enum declares and its module;
  the sub-ranges of two enums are disjoint and a sub-range may be a single number. The change that introduces a code
  adds its number to the entry of its enum.
- **The enum names carry the prefix `Xini`,** because XINI code refers to framework enums such as `PreprocessCodes`
  and `RuntimeCodes` in the same files, and they name the topic of the block.
- **The facade's enums are not in its root package:** a code enum implements the framework's `CodeDeclaration`, and
  the root package exposes no Aether Nodes type.

Framework codes (`AN####`) are declared and explained by Aether Nodes; XINI never declares a code outside its own
space, a framework code is never re-numbered, and `xini explain` answers both spaces. Every diagnostic a user sees
carries a `XINI` code: where a framework condition is the cause - lexical and syntactic basics, source and frontend
limits, include failures, traps and limit aborts, worker failures - XINI re-reports it under its own code and
carries the framework code in a note. A framework code is never the primary code of a rendered XINI diagnostic; the
conformance harness fails a case where it is.

Every code enum commits a lock file `src/test/resources/aether-codes/XINI/<EnumSimpleName>.codes` in the module that
declares it, verified by the testkit's `CodeSpaceVerifier`. XINI has no module that may not use the testkit, so no
lock file lives in the architecture tests.

## 8. Build gate

From the project directory, the one that holds the parent `pom.xml`:

```
mvn -B clean verify -Papi-compatibility
```

It runs the enforcer (Java and Maven minimums, dependency convergence, banned dependencies), Checkstyle (license
header, line length, imports, no module descriptors), compilation with Error Prone and Aether Style Guard on main and
test sources, all tests, the conformance suite, the architecture tests, and the JavaDoc build with
`doclint=all,-missing` that resolves every `{@link}` and snippet.

The profile `api-compatibility` runs japicmp: it compares the jar of every published module with the release that
`aether.api.baseline.version` names, always the newest one, and fails on a binary or source incompatible change.
Elements marked `@ApiStatus.Experimental` or `@ApiStatus.Internal` and the `internal` packages are left out, and so is
every module that sets `japicmp.skip`. japicmp reads the mark on a package, a class, a member and the directly
declaring class, not on a class further out. `ExperimentalApiTest` therefore requires every accessible nested type of a
marked type to carry the mark itself. A module first released in the version being built sets `japicmp.skip` and
`aether.api.firstRelease` with that version; `.github/RELEASING.md` has the steps. A patch release changes no API, which
`PromotionRuleTest` checks against the baseline listings. A new abstract method in a stable interface is source incompatible even when the
interface is `@ApiStatus.NonExtendable`; give it a default body. After each release the baseline property moves to
it, and `python3 build-config/release/render-api-baseline.py` writes the listings of that release, which
`PromotionRuleTest` reads, to `xini-architecture-tests/src/test/resources/api/baseline`.

The gate takes about ten minutes, longer on a small machine. There is no time limit to meet. The workflows carry wide
bounds that only end a hang, and no test is split, weakened or removed to make a hosted run faster.

The gate is `clean verify`: a build that is not clean keeps deleted resources in `target/classes`. Do not run
`mvn install`: an installed XINI snapshot lets a build without `-am` pass against the code of another checkout.

**The framework dependency.** XINI depends on Aether Nodes through the property `aether-nodes.version`, resolved from
Maven Central like any other dependency.

Before a release, `python3 build-config/release/check-release.py` performs the local artifact and documentation dry
run. The release check is separate from the Maven gate and never publishes, deploys or installs artifacts.

## 9. Commits

- Subject in the imperative with a closing period; the body says what changed and why.
- Every commit is signed off (`git commit -s`), certifying the [DCO](DCO).

## 10. Documentation outside JavaDoc

- Java code in documentation comes from compiled sources in `xini-examples`, never from hand-maintained code blocks.
- Every `.xini` and `.ini` sample in documentation is an input file of `xini-conformance` or of a golden test, and
  the output shown beside it is the committed expectation of that file.
- Diagnostic explanations are Markdown resources inside the artifact that declares the code; the documentation site
  renders them.
