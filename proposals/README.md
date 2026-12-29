# XINI proposals (XIPs)

> [!TIP]
> New here? Read [How XIPs work](#-how-xips-work) first. The [rules](#-the-rules) are the exact format that
> `build-config/proposals/check-proposals.py` enforces, and the [index](#index) lists every proposal.

## 🏯 How XIPs work

### 📜 What a XIP is, and why XINI has them

A **XIP** ("XINI Improvement Proposal") describes one change to XINI - the file format, the script language, the
standard library, the Java API or the tools - *before* anyone builds it.

XINI makes a strong promise: within a major version, a new language version **only adds**. A file that loads today
keeps its meaning tomorrow. A mistake that ships cannot be taken back quietly, so ideas are argued out as text first,
where changing them costs nothing.

The idea is not new. Java has its **JEPs**, Python its **PEPs**, Rust its **RFCs**. A XIP is the same thing for XINI:
a numbered file in this folder, in a fixed form, that everyone can read, quote and discuss.

> [!NOTE]
> A XIP is a design, not a promise to ship. Most XIPs start as drafts that collect an idea and its open questions, so
> that a later discussion can start from something concrete.

### 🗾 The seven projects

Large lines of work in Java carry names - Valhalla, Loom, Amber, Panama. XINI groups its XIPs the same way, under
Japanese names that most people already know. Every XIP belongs to exactly one project.

| | Project | The word | What belongs here |
|---|---|---|---|
| 🌳 | **Bonsai** | A small tree grown with care over years | The standard library: the prelude without implicit magic, documentation comments, library value types. |
| 🦢 | **Origami** | Folding paper into forms | Types and the script language: traits, `mut self`, value objects, user type forms, numerics, collections, control flow, strings, quantity types. |
| ⚔️ | **Samurai** | The protector | Safety and lifecycle: `unsafe`, the feature lifecycle, attributes, reserved words, the bounded expression tier. |
| ✍️ | **Kanji** | The Japanese script | The file format: section forms, write forms, schemas, include options and integrity, `#open`, macros. |
| 🎭 | **Kabuki** | The classical theatre, where the written piece runs live | The runtime and the Java API: script modules, hooks, script writes, host interop, hot reload, binding, loader, script host, export, adapters, API stability. |
| 🪚 | **Kanna** | The Japanese woodworking plane | Tooling: the language server, editor plugins, the Maven plugin, the command line. |
| 📈 | **Kaizen** | Steady improvement | The XIP process itself. |

**Which project does my idea belong to?** Ask what it changes first:

- 📄 What a `.xini` file may *say* (syntax outside scripts) - **Kanji**.
- 🧩 What a *type* or a *script* can express - **Origami**.
- 📚 A module or declaration that ships *with* XINI - **Bonsai**.
- 🛡️ Who may do what, and how features mature - **Samurai**.
- ☕ How a Java program *loads, reads and runs* XINI - **Kabuki**.
- 🛠️ Editors, the language server, Maven or the command line - **Kanna**.
- 🔁 How XIPs themselves are written and decided - **Kaizen**.

If an idea touches two projects, it goes where its main question is decided.

### 🌱 The life of a XIP

```mermaid
stateDiagram-v2
    [*] --> Draft
    Draft --> Review
    Review --> Draft: sent back for rework
    Review --> Accepted
    Review --> Rejected
    Accepted --> Implemented
    Draft --> Withdrawn
    Review --> Withdrawn
    Accepted --> Withdrawn: replaced before it was built
    Implemented --> [*]
    Rejected --> [*]
    Withdrawn --> [*]
```

<details>
<summary>The same as plain text</summary>

```
Draft    -> Review -> Accepted -> Implemented
Review   -> Draft                     (sent back for rework)
Review   -> Rejected
Draft    -> Withdrawn
Review   -> Withdrawn
Accepted -> Withdrawn                 (replaced before it was built)
```

</details>

| State | What it means for the code |
|---|---|
| 📝 **Draft** | Nothing is built. The idea is written down and may still change completely. |
| 🔍 **Review** | Nothing is built. The text is complete and the owner reviews it. |
| ✅ **Accepted** | It **may** be built. Every open question is answered. |
| 🚀 **Implemented** | It has **shipped** in a release. The XIP is now the record of the design. |
| ❌ **Rejected** | It will not be built. The text stays, so the reasoning is not lost. |
| 🍂 **Withdrawn** | Dropped before a decision, or replaced by another XIP. |

> [!IMPORTANT]
> Only the owner moves a XIP from one state to another. Authors and reviewers improve the text; they never change its
> status.

### 🎯 Targets

Every XIP names a **Target**:

- a release version such as `0.2.0` - the XIP is planned for that release;
- or exactly `unscheduled` - the idea is worth writing down, but no release is planned for it yet.

`unscheduled` is not a verdict. It lets an idea be discussed long before it is planned. When the owner schedules it,
the target becomes a version.

### 🧪 XIPs and feature stages

A XIP decides *what* is built. **XIP-0003** (feature lifecycle) decides *how carefully* it reaches users. A language
form, a library member or an API can ship at one of these stages:

| Stage | Promise to users |
|---|---|
| 🧪 experimental | Try it, do not depend on it. It may change or disappear in the next release line. |
| 🔬 preview | Complete and expected to become stable, but it may still change; each change is in the release notes. |
| 🏛️ stable | Part of a language version, and keeps its meaning for every file that declares it. |

An unfinished feature is used only when the file asks for it *and* the host program allows it:

```xini
#xini 1.1
#feature preview syntax.unsafe for 0.3
```

A feature leaves experimental only with an **accepted** XIP that specifies it completely. A XIP may say that its
feature arrives as preview first - XIP-0002 (`unsafe`) does. The example names a feature and a release line that
no released version has yet: a file loads it only once a release ships that feature.

### 🧬 The anatomy of a XIP

Every XIP starts with a header table:

| Field | What it holds |
|---|---|
| XIP | The number, four digits. |
| Title | A short title in sentence case. |
| Project | One of the seven projects. |
| Author | Who wrote it. |
| Status | Draft, Review, Accepted, Rejected, Implemented or Withdrawn. |
| Target | A release version, or `unscheduled`. |
| Language level | The `#xini` version a file needs to use it, or `none`. |
| Created | The date it was first written. |
| Issues | Links to issues, or `none yet`. |

Then come ten sections, always the same, always in this order:

| # | Section | What belongs there |
|---|---|---|
| 1 | Summary | What changes and for whom, in three sentences. |
| 2 | Motivation | The problem, shown with a real file of today's XINI. |
| 3 | Design | The full specification: syntax, meaning, Java API, command line, editor support, diagnostics. |
| 4 | Versioning | Which language version gates it, and what an older file sees. |
| 5 | Compatibility | What changes meaning for existing files and programs - or the proof that nothing does. |
| 6 | Security | Authority, secrets, limits and supply chain, each answered. |
| 7 | Conformance | The test cases that will pin the behaviour down. |
| 8 | Alternatives | The designs that lost, and why - doing nothing included. |
| 9 | Prior art | How other languages and formats solve it, with sources. |
| 10 | Open questions | What is still undecided, each with a default. |

### 🔎 A worked example

> [!NOTE]
> This XIP is **made up** to show the format. It has no number and proposes nothing.

```markdown
# XIP-NNNN: Percent values

| Field | Value |
|---|---|
| XIP | NNNN |
| Title | Percent values |
| Project | Origami |
| Author | Jane Example |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A key can declare the type `percent` and be written as `75%`. A host reads it as a fraction between 0 and 1.
Files at version 1.0 are unchanged.

## Motivation

Today a file writes `opacity = 0.75` and a comment that says "percent"; nothing checks that `75` is a mistake.

## Design

`percent` accepts a decimal literal followed by `%`, from `0%` to `100%` ...

## Versioning

The type exists from `#xini 1.1`. A 1.0 file that names `percent` gets an error that asks to raise the header.

## Compatibility

Every file that loads today keeps its meaning: `75%` is accepted only for keys of type `percent`.

## Security

None, because the type adds no authority and no new resource use.

## Conformance

The group `types/percent` pins valid values, the bounds and the 1.0 error.

## Alternatives

Doing nothing keeps the comment. A plain decimal with a range check was rejected: it cannot be written as `75%`.

## Prior art

CSS writes percentages as `75%` ...

## Open questions

1. Should `percent` allow values above 100%? Default: no.
```

### ✍️ How to write one

1. 📋 Copy [TEMPLATE.md](TEMPLATE.md) to `XIP-NNNN-your-title.md`, with the next free number.
2. 🗂️ Pick the project, fill in the header and replace every `[[...]]` placeholder.
3. 📇 Add a row to the [index](#index), in the group of your project.
4. ✅ Run the check from the project directory:

   ```
   python3 build-config/proposals/check-proposals.py
   ```

The check enforces the file name and numbering, the header and its values, the ten sections and their order, the
length of the Summary, that the index matches the headers, balanced code fences, prose lines of at most 120
characters, no leftover placeholders, no emoji, and no references to internal planning notes. `--self-test` proves
that each rule catches what it claims.

### ⛩️ The ground rules every XIP respects

No XIP proposes these away:

- 🧊 **`INI-1` is frozen.** A plain INI file loads with the same meaning and is written back byte for byte.
- ➕ **A minor version only adds.** A new language version never changes what existing syntax means.
- 🏷️ **The library takes no name from a file.** A name that a file declares or imports keeps its meaning, whatever the
  library adds later. XIP-0001 lists what a raised header can still change.
- 🧭 **The syntax decides what is valid.** Beyond that, XINI forbids something only for a strong reason: secrets, the
  rights of scripts, or ambiguity. Code style is a recommendation that the library follows, never an error.
- 🔒 **Scripts have no ambient authority.** No script runs unless the file asks and the host allows; silence means no.
- 🤫 **Secrets stay masked.** A `secret` value leaves only through typed getters and binding, never in messages or
  logs.
- 🔍 **No implicit magic.** Whatever a XIP adds has a real declaration that an editor can open and explain.

### ❓ FAQ

**Why does almost every XIP have open questions?**

They are the agenda for the review. A draft names what is undecided and the default it would take; the owner answers
them, and a XIP can only be accepted once none are left.

**Can a XIP be withdrawn?**

Yes - while it is a draft, under review, or accepted but not yet built. It keeps its number and its text.

**Is a number ever reused?**

No. Numbers are contiguous and permanent, also for rejected and withdrawn XIPs.

**Does `Draft` mean it will happen?**

No. A draft is a well-described idea. Only `Accepted` allows it to be built.

**Where does the research behind a XIP go?**

Into `research/`, under the same file name as the XIP. The XIP itself stands on its own and never points there.

## 📏 The rules

This part is normative. `build-config/proposals/check-proposals.py` enforces it and rejects a proposal that does not
conform; run it from the project directory before a proposal or the index is committed. `--self-test` proves that
each rule of the check detects what it claims.

### Files

- A proposal is `proposals/XIP-NNNN-<kebab-title>.md`: four digits, then the title in lower case ASCII, words joined
  by hyphens, parenthesised parts left out. The title "Mutating methods (`mut self`)" gives
  `XIP-0007-mutating-methods.md`.
- New proposals start from [TEMPLATE.md](TEMPLATE.md).
- The research note of a proposal, if there is one, is `proposals/research/` with the same file name as the
  proposal. A research note without a proposal of that name is rejected. Proposals do not refer to research notes or
  other planning material.
- Nothing else lies in `proposals/` besides `README.md`, `TEMPLATE.md` and `research/`.

### Numbers

Numbers start at `0001` and are contiguous: a new proposal takes the next number after the highest one. A number is
never reused or freed; a proposal that is dropped keeps its number with the status `Withdrawn` or `Rejected`.

### Header

Line 1 is `# XIP-NNNN: <Title>`, line 2 is blank, and the header table follows with exactly these fields in this
order, then a blank line and `## Summary`.

| Field | Allowed value |
|---|---|
| XIP | The four-digit number of the file name. |
| Title | The title of line 1, in sentence case, without a full stop. |
| Project | Exactly one of `Bonsai`, `Origami`, `Samurai`, `Kanji`, `Kabuki`, `Kanna`, `Kaizen` (see [the seven projects](#-the-seven-projects)). |
| Author | The name of the author. |
| Status | One of the states below. |
| Target | A release version `X.Y.0`, such as `0.2.0`, or exactly `unscheduled` when no version is planned. |
| Language level | The language version the change needs, in code font: `` `#xini 1` `` or `` `#xini 1.1` ``. `none` for a change that no file can see, such as one of the Java API or the tools only. |
| Created | The date the proposal was first written, `YYYY-MM-DD`. |
| Issues | `none yet`, or Markdown links to the issues, separated by `, `. |

### States

| Status | Meaning |
|---|---|
| Draft | Being written or reworked. Every new proposal starts here. |
| Review | Complete; under review by the owner. |
| Accepted | Approved to be built. Its Open questions section reads `None.` |
| Rejected | Not to be built. The text stays as the record of the decision. |
| Implemented | Built and released; the design is now the specification of record. |
| Withdrawn | Dropped by its author before a decision, or replaced by another proposal. |

Transitions:

```
Draft    -> Review -> Accepted -> Implemented
Review   -> Draft                     (sent back for rework)
Review   -> Rejected
Draft    -> Withdrawn
Review   -> Withdrawn
Accepted -> Withdrawn                 (replaced before it was built)
```

`Rejected`, `Implemented` and `Withdrawn` are final. Only the owner changes the status; authors and reviewers keep it.

### Sections

After the header come exactly these ten sections, as `##` headings in this order. Subsections use `###` and below. No
section is empty: "None." with the reason is content.

1. **Summary** - what changes and for whom, in three sentences and 120 words at most.
2. **Motivation** - the problem with a real example of today's XINI, and why it matters.
3. **Design** - the complete specification: syntax, meaning, type rules, runtime behaviour, Java API, command line,
   language server and new diagnostics. Examples are fenced `xini` and `java` blocks.
4. **Versioning** - the language version that gates the change and what a file of an older version sees.
5. **Compatibility** - the files, API and outputs that change meaning, or the proof that none do; `INI-1` is untouched.
6. **Security** - authority, secrets, limits and supply chain, each answered.
7. **Conformance** - the conformance groups and cases that will specify the change.
8. **Alternatives** - each rejected design with the reason, including doing nothing.
9. **Prior art** - the systems compared, with a primary source each, and what XINI takes and avoids.
10. **Open questions** - what is still undecided, with the default that would apply. `None.` once accepted.

### Text

- English, plain words, short sentences, present tense for the design.
- Prose lines have 120 characters at most. Tables, code blocks and link definitions may be longer; a long URL goes into
  a reference link (`[text][label]`) with its definition `[label]: https://...` at the end of the section.
- Code fences are balanced. No trailing whitespace, no tabs outside code, one newline at the end of the file.
- No template placeholder `[[...]]` remains.
- No emoji in a proposal or in the template. Emojis belong to the explanatory part of this README only.

## Index

The index lists every proposal once, grouped by project in the order of the projects table and sorted by number
inside a project. Title, Project, Status and Target equal the proposal's header; whoever changes a header changes its
row in the same commit.

| XIP | Title | Project | Status | Target |
|---|---|---|---|---|
| [0001](XIP-0001-standard-library.md) | Standard library | Bonsai | Accepted | 0.2.0 |
| [0005](XIP-0005-documentation-comments.md) | Documentation comments | Bonsai | Accepted | 0.2.0 |
| [0015](XIP-0015-further-declared-value-types.md) | Further declared value types | Bonsai | Draft | unscheduled |
| [0006](XIP-0006-traits-and-generic-bounds.md) | Traits and generic bounds | Origami | Draft | 0.3.0 |
| [0007](XIP-0007-mutating-methods.md) | Mutating methods (`mut self`) | Origami | Draft | 0.3.0 |
| [0016](XIP-0016-control-flow-and-pattern-conveniences.md) | Control-flow and pattern conveniences | Origami | Draft | unscheduled |
| [0017](XIP-0017-string-formatting-and-literal-forms.md) | String formatting and literal forms | Origami | Draft | unscheduled |
| [0018](XIP-0018-wider-numerics-and-arithmetic-on-bigint-decimal-and-temporal-values.md) | Wider numerics and arithmetic on bigint, decimal and temporal values | Origami | Draft | unscheduled |
| [0019](XIP-0019-collections-sets-ranges-as-values-and-lazy-iterators.md) | Collections: sets, ranges as values and lazy iterators | Origami | Draft | unscheduled |
| [0020](XIP-0020-user-type-forms-tuple-structs-and-explicit-discriminants.md) | User type forms: tuple structs and explicit discriminants | Origami | Draft | unscheduled |
| [0026](XIP-0026-quantity-types-second-step.md) | Quantity types, second step | Origami | Draft | unscheduled |
| [0043](XIP-0043-value-objects-on-the-data-level.md) | Value objects on the data level | Origami | Draft | 0.3.0 |
| [0002](XIP-0002-unsafe.md) | Unsafe | Samurai | Accepted | unscheduled |
| [0003](XIP-0003-feature-lifecycle.md) | Feature lifecycle | Samurai | Accepted | 0.2.0 |
| [0004](XIP-0004-attributes.md) | Attributes | Samurai | Accepted | 0.2.0 |
| [0025](XIP-0025-bounded-expression-tier.md) | Bounded expression tier | Samurai | Draft | unscheduled |
| [0027](XIP-0027-review-of-the-reserved-words.md) | Review of the reserved words | Samurai | Accepted | 0.2.0 |
| [0008](XIP-0008-section-structure-forms.md) | Section structure forms | Kanji | Draft | unscheduled |
| [0009](XIP-0009-value-write-forms.md) | Value write forms | Kanji | Draft | unscheduled |
| [0010](XIP-0010-schemas-in-files.md) | Schemas in files | Kanji | Draft | 0.3.0 |
| [0011](XIP-0011-include-options-and-aliases.md) | Include options and aliases | Kanji | Draft | unscheduled |
| [0012](XIP-0012-include-integrity-and-remote-sources.md) | Include integrity and remote sources | Kanji | Draft | unscheduled |
| [0013](XIP-0013-file-level-override-grant.md) | File-level override grant | Kanji | Draft | unscheduled |
| [0014](XIP-0014-macros.md) | Macros | Kanji | Draft | unscheduled |
| [0021](XIP-0021-script-modules-visibility-and-aliases.md) | Script modules, visibility and aliases | Kabuki | Draft | 0.3.0 |
| [0022](XIP-0022-hooks-and-triggers.md) | Hooks and triggers | Kabuki | Draft | unscheduled |
| [0023](XIP-0023-script-writes-beyond-static-targets.md) | Script writes beyond static targets | Kabuki | Draft | unscheduled |
| [0024](XIP-0024-host-interop-host-types-and-system-properties.md) | Host interop: host types and system properties | Kabuki | Draft | unscheduled |
| [0028](XIP-0028-hot-reload-file-watching.md) | Hot reload: file watching | Kabuki | Draft | 0.3.0 |
| [0029](XIP-0029-binding-and-typed-reads.md) | Binding and typed reads | Kabuki | Accepted | 0.2.0 |
| [0030](XIP-0030-loader-and-limits-configuration.md) | Loader and limits configuration | Kabuki | Draft | unscheduled |
| [0031](XIP-0031-script-host-api-refinements.md) | Script host API refinements | Kabuki | Accepted | 0.2.0 |
| [0032](XIP-0032-export-and-tree-views-of-computed-and-typed-values.md) | Export and tree views of computed and typed values | Kabuki | Accepted | 0.2.0 |
| [0033](XIP-0033-adapters-to-the-framework-kits.md) | Adapters to the framework kits | Kabuki | Draft | unscheduled |
| [0034](XIP-0034-api-stability-from-0-2-0.md) | API stability from 0.2.0 | Kabuki | Accepted | 0.2.0 |
| [0035](XIP-0035-language-server-completion.md) | Language server completion | Kanna | Accepted | 0.2.0 |
| [0036](XIP-0036-language-server-editing-assistance.md) | Language server editing assistance | Kanna | Accepted | 0.2.0 |
| [0037](XIP-0037-language-server-analysis-settings.md) | Language server analysis settings | Kanna | Draft | unscheduled |
| [0038](XIP-0038-editor-plugin-colours.md) | Editor plugin colours | Kanna | Accepted | 0.2.0 |
| [0039](XIP-0039-editor-plugin-publication.md) | Editor plugin publication | Kanna | Draft | unscheduled |
| [0040](XIP-0040-maven-plugin-for-xini.md) | Maven plugin for XINI | Kanna | Draft | unscheduled |
| [0041](XIP-0041-command-line-refinements.md) | Command-line refinements | Kanna | Accepted | 0.2.0 |
| [0042](XIP-0042-the-xip-process.md) | The XIP process | Kaizen | Accepted | 0.2.0 |
