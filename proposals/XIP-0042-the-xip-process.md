# XIP-0042: The XIP process

| Field | Value |
|---|---|
| XIP | 0042 |
| Title | The XIP process |
| Project | Kaizen |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

This proposal records how a XINI change is proposed, decided and tracked: the proposal file, its fixed header and
sections, its states and who changes them, the `unscheduled` target, the index and the check that enforces the
form. Most of it exists in `proposals/README.md`, `proposals/TEMPLATE.md` and `check-proposals.py`; this proposal
states it as one process and names what is missing: the check in the gate, a rule for diagnostic code numbers, the
step from proposals to published issues, and a proposal tool of its own that may replace the folder later.

## Motivation

XINI changes are discussed as text before they are built. The folder `proposals/` holds more than forty proposals,
written in parallel by several authors, most of them drafts without a planned version. Without one fixed form the
owner cannot compare them, a reader cannot find the same answer in the same place, and two authors can take the same
number or the same diagnostic code.

Today the form is defined and checked, but parts of the process exist only as practice:

- The rules live in `proposals/README.md` and are enforced by `build-config/proposals/check-proposals.py`. Before
  this proposal nothing ran the check automatically: it is not part of the Maven gate.
- Several proposals add diagnostic codes in the same blocks at the same time (`XINI7100`-`7199` alone is claimed by
  XIP-0001, XIP-0003 and XIP-0005). Drafts say their numbers are provisional; no rule says when a number becomes
  final or which proposal wins.
- The `Issues` header field reads `none yet` everywhere. The step from a proposal to an issue that people outside can
  comment on is not described, although the proposals are public with the repository since the first release.
- The owner may build a proposal tool of his own later. The folder is the interim, and nothing says what a tool must
  keep.

## Design

### Overview

A XIP ("XINI Improvement Proposal") specifies one change to the language, the library, the Java API or the tools. The
process has four parts: the file and its form, the states, the index and the check, and the way out of the
repository. The parts that exist are stated here as they are; the parts that are new are marked **new**.

### The proposal file

- **Name.** `proposals/XIP-NNNN-<kebab-title>.md`: four digits, then the title in lower case ASCII, words joined by
  hyphens, parenthesised parts left out. Nothing else lies in `proposals/` except `README.md`, `TEMPLATE.md` and the
  folder `research/`.
- **Numbers.** Start at `0001`, contiguous, never reused or freed. When several authors write at once, numbers are
  assigned before writing, so that no two drafts take one number. A dropped proposal keeps its number as `Withdrawn`
  or `Rejected`.
- **Header.** Line 1 `# XIP-NNNN: <Title>`, then a table with exactly the fields XIP, Title, Project, Author,
  Status, Target, Language level, Created and Issues, in this order.
  - **Project** is one of seven names, each a line of work: Bonsai (the standard library), Origami (types and the
    script language), Samurai (safety and lifecycle), Kanji (the file format), Kabuki (the runtime and the Java
    API), Kanna (tooling) and Kaizen (the XIP process itself). `proposals/README.md` gives the scope of each.
  - **Target** is a release version `X.Y.0`, or exactly `unscheduled` when no version is planned. A proposal may
    be written long before it is planned; the owner replaces `unscheduled` with a version when he schedules it.
  - **Language level** is the `#xini` version the change needs, in code font, or `none` for a change no file can
    see.
  - **Issues** is `none yet` or Markdown links to the issues.
- **Sections.** Exactly ten `##` sections in this order: Summary, Motivation, Design, Versioning, Compatibility,
  Security, Conformance, Alternatives, Prior art, Open questions. None is empty; "None." with the reason is content.
  The Summary has three sentences and 120 words at most.
- **Text.** English, plain words, present tense for the design, prose lines of 120 characters at most, long URLs as
  reference links, balanced fences, no trailing whitespace, no template placeholder.
- **No planning material.** A proposal does not refer to research notes, design chapters, decision records, stage
  briefs or agent folders. It uses what they say. A proposal is read by people who have none of them.
- **Research note.** Optional, in the folder `research/` beside the proposals, with the proposal's file name. A
  note without a proposal of that name is rejected.

`proposals/TEMPLATE.md` is the starting point of every new proposal; the check verifies that the template itself has
the header fields and sections of the format.

### States

| Status | Meaning |
|---|---|
| Draft | Being written or reworked. Every new proposal starts here. |
| Review | Complete; under review by the owner. |
| Accepted | Approved to be built. Its Open questions section reads `None.` |
| Rejected | Not to be built. The text stays as the record of the decision. |
| Implemented | Built and released; the design is now the specification of record. |
| Withdrawn | Dropped by its author before a decision, or replaced by another proposal. |

```
Draft    -> Review -> Accepted -> Implemented
Review   -> Draft                     (sent back for rework)
Review   -> Rejected
Draft    -> Withdrawn
Review   -> Withdrawn
Accepted -> Withdrawn                 (replaced before it was built)
```

`Rejected`, `Implemented` and `Withdrawn` are final. Only the owner changes a status. A Draft without a target is
normal: "every backlog item gets a proposal" means the backlog can be discussed concretely, not that it is planned.

**New:** a proposal that replaces another names it in its Motivation, and the replaced one becomes `Withdrawn` in the
same change, with one line at the top of its Summary naming the replacement. An `Implemented` proposal is never
edited to describe a later change; the later change is a new proposal.

### Roles

- **Author.** Writes the proposal from the template and, where useful, a research note. Keeps the status.
- **Reviewer.** Reads the proposal against the code and the rules and reports what is wrong; the author answers by
  changing the text. The reviewer is not the author.
- **Owner.** Decides: moves a proposal to Review, Accepted, Rejected or Implemented, sets its target, answers the
  open questions that are his.

### The index and the check

`proposals/README.md` holds the format, the projects and an index table (XIP, Title, Project, Status, Target),
grouped by project in the order of the projects and sorted by number inside a project, whose values equal each
proposal's header. Whoever changes a header changes its row in the same commit.

`python3 build-config/proposals/check-proposals.py` checks every rule above: `file-name`, `numbering`, `title`,
`header`, `sections`, `summary`, `open-questions`, `placeholder`, `index`, `fences`, `line-length`, `whitespace`,
`template`, `research` and `planning`. It exits with status 1 on any finding. `--self-test` proves that each rule
detects what it claims. It needs no network and reads only `proposals/`.

**New: the check runs automatically.** The build of every pull request runs it. A finding fails the run like a failing
test. The check stays a Python script beside the other build scripts; it is not reimplemented as a Java test, which
would duplicate it.

### Diagnostic code numbers (new)

A proposal that adds diagnostics gives each a number in the block that the project's code table assigns to its
topic. While it is a draft, it says that the numbers are provisional.

- A number stays provisional while the proposal is `Draft` or `Review`. Two drafts may claim the same number.
- When the owner accepts a proposal, its numbers are checked against the codes declared in the sources and against
  every other `Accepted` proposal; a taken number moves to the next free number of the same block, and the proposal
  is changed in the same commit. From then on the numbers are final.
- The check gains a rule `codes`: two `Accepted` or `Implemented` proposals that claim one number with different
  messages are a finding. Drafts are not compared, so parallel drafting stays possible.

### From proposal to issue (new)

The proposals are public with the repository since the first release, 0.1.0. Issues are the owner's step; he
publishes:

1. One issue per proposal that is to be discussed in public, or several for a proposal that the owner splits (the
   standard library is planned as several issues). Each issue links the proposal file; the proposal's `Issues` field
   lists the issues, in the same change.
2. Discussion happens on the issue. Its outcome comes back as a change of the proposal text; the proposal, not the
   thread, is the record.
3. A proposal whose issue is closed without a decision keeps its status.

### A proposal tool (new, later)

The owner may build a tool of his own for proposals, outside this repository. Until then the folder is the record.
The form above is chosen so that a tool can import it without loss: the header is a fixed table, the sections are
fixed headings, the status and target have closed value sets, and the index is derived data. A tool that replaces
the folder must keep the numbers, the states and their transitions, and the history of each proposal; the folder
then becomes read-only and links to the tool.

### Publication of the proposals

The proposals are published with the repository, where Markdown is rendered. They are not part of the user
documentation at `docs.splatgames.de/user/aether/xini`; an `Implemented` proposal's design is written into the
language pages, which are the reference a user reads.

### Syntax

None.

### Meaning

None for files. The process decides what becomes part of the language; no proposal changes a file's meaning before
it is `Implemented`.

### Java API

None.

### Command line

None. The check is a build script, not part of `xini`.

### Language server

None.

### Diagnostics

None. The check reports findings as `proposals/<file>:<line>: [<rule>] <message>`, not as `XINI` codes.

## Versioning

No `#xini` level is involved. Each proposal states its own level in its header.

## Compatibility

Every proposal is written to the form and checked before it is committed; the only findings allowed in between are
index rows, which are added once a batch of drafts written in parallel is complete. The new rules (automatic check,
`codes`, replacement note) apply from the change that adds them; the `codes` rule compares the proposals that are
`Accepted` or `Implemented` at that time. `INI-1` is untouched.

## Security

- **Authority.** The check reads `proposals/` and writes nothing; it needs no network.
- **Secrets.** Proposals are public documents. They contain no credential, no host name of a private system and no
  secret value in an example; the `planning` rule keeps internal material out.
- **Limits.** None.
- **Supply chain.** None. The check uses the Python standard library only.

## Conformance

`check-proposals.py --self-test` is the specification of the check: for each rule it builds a conforming proposal,
breaks it in the way the rule detects, and requires exactly that finding. The new rule `codes` adds two cases: two
`Accepted` proposals with one number and different messages (a finding), and two `Draft` proposals with one number
(no finding). The language conformance suite is not affected.

## Alternatives

- **Free-form proposals with a template only.** Rejected: the owner asked for a strictly standardised form enforced
  by a check, and drafts written in parallel drift without one.
- **More states** (`Deferred`, `Superseded`, `Final` as in other processes). Rejected: `Target: unscheduled` covers
  "deferred", and `Withdrawn` with a replacement line covers "superseded".
- **Discussion in issues only, no files.** Rejected: an issue thread is not a specification, and a proposal is
  written and checked before its issue is opened.
- **A Java architecture test instead of the script.** Rejected: it would duplicate the script's rules.
- **Do nothing.** The form holds as long as authors remember to run the check, and code numbers collide at the moment
  two proposals are accepted.

## Prior art

- **Python** ([PEP 1][pep1]): proposal format with a header preamble, states, and an editor role. XINI takes the
  fixed preamble and the owner as the deciding role; it avoids the larger set of states.
- **Rust** ([RFC process][rust-rfc]): a template with fixed sections ("Drawbacks", "Rationale and alternatives",
  "Prior art", "Unresolved questions"), merged as files. XINI takes fixed sections and files in the repository.
- **OpenJDK** ([JEP 1][jep1]): a process with states and a target release field. XINI takes the target and its
  absence as a value. Its [projects][openjdk-projects], such as Valhalla, Loom, Amber and Panama, carry long lines of
  work under memorable names; XINI takes named projects as the grouping of its proposals.
- **Kotlin** ([KEEP][keep]) and **Swift** ([Swift Evolution][swift-evolution]): proposals as files with a review
  period and a decision recorded in the file. XINI takes "the file is the record".

[pep1]: https://peps.python.org/pep-0001/
[rust-rfc]: https://github.com/rust-lang/rfcs
[jep1]: https://openjdk.org/jeps/1
[openjdk-projects]: https://openjdk.org/projects/
[keep]: https://github.com/Kotlin/KEEP
[swift-evolution]: https://www.swift.org/swift-evolution/

## Open questions

None. The questions of the draft are settled:

- **Where the check runs.** In the build of every pull request.
- **The `codes` rule.** Compares `Accepted` and `Implemented` proposals only.
- **Issues per proposal.** One issue per proposal, more where the owner splits it.
- **Proposal tool.** None in 0.2.0; the folder stays the record until the owner's tool exists.
- **Proposals on the documentation site.** Not published there; the repository renders them.
- **Replacement line.** The first sentence of the replaced proposal's Summary names the replacement. This counts
  against the three-sentence limit.
