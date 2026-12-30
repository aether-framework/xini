# 🤝 Contributing to XINI

Thank you for being here. This page is the short version: what you need installed, the one command that has to stay
green, and the rules the build enforces rather than trusting to review.

The long form of the rules for code, JavaDoc, tests and diagnostics is [CONVENTIONS.md](CONVENTIONS.md), and the
[README](README.md) lists the modules. The configuration API in `xini` is stable from `0.1.0` on, so a change to it
needs a stronger reason than a change to the parts marked experimental.

---

## 🔧 What you need

| | |
| --- | --- |
| JDK | **25 or newer** |
| Maven | **3.9.9 or newer** |
| Gradle | only for `editors/intellij`, which is outside the Maven reactor |
| Node.js | 22 or newer, only for `editors/vscode`, which is outside the Maven reactor |
| Python | 3.11 or newer, only for the scripts in `build-config/`; regenerating the `configparser` expectations needs 3.13 |

The enforcer checks the JDK and Maven and stops the build on an older version. It does not check the other tools.

---

## 🚀 Getting started

```bash
git clone https://github.com/aether-framework/xini.git
cd xini
mvn -B clean verify -Papi-compatibility
```

That is **the gate**. It runs the enforcer, Checkstyle, the compiler with Error Prone and Aether Style Guard (main and
test sources), every module's tests, the architecture tests and the JavaDoc build that resolves every `{@link}`. The
profile `api-compatibility` compares the API of every published module with the last release and fails on a binary or
source incompatible change of API that is neither experimental nor internal. It takes about ten minutes, longer on a
small machine; there is no time limit to meet.

---

## ⚡ While you work

Run less than the gate after every change:

| What you changed | What to run |
| --- | --- |
| Code in one module | `mvn -B -pl <module> -am verify` |
| Imports or formatting | `mvn -B validate` |
| Anything, before you push | `mvn -B clean verify -Papi-compatibility` |

---

## 📏 Rules the build enforces

These are not style preferences. Each has a test, a compiler check or a plugin that fails the build, and working around
one is never the right fix.

1. **No Java Platform Module, ever.** No `module-info.java` anywhere, no module path, no `--add-opens` or
   `--add-exports` asked of a user. XINI is a class-path library. Consumers who use the module path by their own choice
   get a stable `Automatic-Module-Name` from each jar manifest, and nothing more.
2. **XINI generates no bytecode.** ASM, Javassist, Byte Buddy and cglib are banned as dependencies in every module,
   tests included.
3. **Banned dependencies:** jqwik, LSP4J, Truffle and the GraalVM SDK, Gson, Jackson, Guava, Lombok, Mockito and other
   mocking libraries, logging frameworks, picocli and other reflective command-line frameworks. A new dependency of any
   kind needs a stated reason and the maintainer's approval. One exception: a single class of the IntelliJ plugin,
   `XiniOverridesServer`, may use the LSP4J types that the IntelliJ Platform brings along, because the platform's
   interface for requests of our own is made of them. Nothing is added as a dependency and nothing is shipped.
4. **No preview or incubator features.** A class file compiled with `--enable-preview` does not load for consumers who
   do not pass the same flag.
5. **Code style is checked by the compiler.** Aether Style Guard requires `this.` on every instance field access,
   `final` on parameters, `@NotNull`/`@Nullable` (JetBrains annotations) on every reference parameter and return, and
   complete JavaDoc tags. Checkstyle checks the license header, line length and imports.
6. **Dependencies between modules point one way**, and public signatures never expose types from `internal` packages.
   The architecture tests read the sources to check this; a `{@link}` across a module boundary is fully qualified
   instead of importing the type.
7. **Malformed input yields diagnostics.** `Xini.tryLoad` returns them, `Xini.load` throws the documented
   `XiniLoadException` that carries them. Any other exception signals API misuse or a broken internal contract.

---

## 📝 Documentation is part of the change

- Every type, field, constructor and method carries JavaDoc, whatever its visibility. Types carry `@author` and
  `@since`; members never carry `@since` unless they were added after their type. `@param`, `@return` and `@throws`
  are never missing. A JavaDoc comment is never written on one line.
- Public API is documented as a specification: constraints, failure modes and their diagnostic codes, defaults, null
  behaviour, ordering, thread safety, and a compiled example where the shape is easy to get wrong.
- Examples in JavaDoc come from compiled sources in `xini-examples`.
- A change people notice gets an entry under `Unreleased` in [CHANGELOG.md](CHANGELOG.md).

One rule governs all documentation: **the past is not evidence.** Do not establish what the code does from commit
messages, older revisions or a deleted document. The current source is the only source of truth. Where behaviour is not
visible in it, measure it again or leave it out.

---

## 💡 Changing the language

A new syntax, type or directive starts as a **XIP**, a XINI Improvement Proposal. [`proposals/`](proposals/README.md)
explains the process, and [`proposals/TEMPLATE.md`](proposals/TEMPLATE.md) is the form. What a file means is specified
by data: a change to it adds its cases to `xini-conformance` in the same pull request. The expectations of the reference
profile `INI-1` are frozen, because existing INI files rely on them.

---

## 🌿 Branches

The repository follows Git Flow. `develop` is the default branch and the target of every pull request; `main` holds the
released versions and receives only release and hotfix branches.

| Branch | Starts from | Goes into |
| --- | --- | --- |
| `feature/<name>`, `bugfix/<name>` | `develop` | `develop` |
| `release/<version>` | `develop` | `main`, then back into `develop` |
| `hotfix/<version>` | `main` | `main`, then back into `develop` |

While the version starts with `0.`, a minor release may change the API and a patch release only fixes. The
[release runbook](.github/RELEASING.md) is for maintainers.

---

## 🔁 How a change gets in

1. **Open an issue first** for anything larger than a fix.
2. **Write the change and the test that fails without it.** Revert the fix, watch the test fail, put it back.
3. **Document it.**
4. **Run the gate:** `mvn -B clean verify -Papi-compatibility`.
5. **Sign off your commits** (`git commit -s`), certifying the [DCO](DCO).
6. **Open the pull request** and fill in the template.

### Commit messages

A subject line in the imperative that says what the change does, as a sentence. The body explains *why*; the diff
already shows what. If a commit fixes an issue, name it.

```
Keep the comment of a key when its value moves to another file.

Fixes #123.

Signed-off-by: Your Name <you@example.com>
```

---

## 🤖 AI-assisted contributions

This project is developed with AI assistance and says so. The rules are about accountability rather than about the
tool: see [AI_USAGE.md](AI_USAGE.md).

---

## 🚫 What a change never does

- Deletes, skips or weakens a test to make a gate pass. If a gate fails for a reason that is not your change, say so
  and stop.
- Changes code to make a comment or a documentation page correct.
- Adds a dependency without a stated reason.

---

## 📢 Need help?

- The [documentation](https://docs.splatgames.de/user/aether/xini) and the
  [JavaDoc](https://docs.splatgames.de/java/aether/xini).
- [Open a question issue](https://github.com/aether-framework/xini/issues/new/choose).

Security problems go to `security@splatgames.de`, never to a public issue. See [SECURITY.md](SECURITY.md).

Everyone taking part is expected to follow the [Code of Conduct](CODE_OF_CONDUCT.md).
