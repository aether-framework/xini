# Documentation site - style and structure standard

This file is the contract for every page of the XINI documentation site in `docs/`. Page writers follow it,
page reviewers measure against it, and the page gate checks what a script can check.

**The site is written for people.** A reader arrives with a goal, scans, and leaves as soon as the goal is met. A
page that makes the reader dig through prose has failed, however correct it is.

How to read the rules:

| Mark | Meaning |
| --- | --- |
| `[gate]` | Checked by the page gate. A violation fails the page. |
| `[warn]` | Reported by the page gate. The clarity reviewer confirms or dismisses each report with a reason. |
| `[review]` | Cannot be checked by a script. The clarity reviewer checks it. |

Numbers in this file are house limits. Section 14 says where each one comes from.

---

## 1. Five principles

1. **Answer first.** The first screen of a page shows what the reader came for: the sample, the steps, the diagram or
   the table. Background comes after, or on another page.
2. **One page, one purpose.** A page answers one question for one kind of need. Its kind (section 3) decides what
   belongs on it and what does not.
3. **Every page is an entry page.** Readers arrive from search, not from the previous page. Each page says what it
   is for and what it assumes, and can be finished without following a link.
4. **Show, then tell.** Code, output, a diagram or a table carries the content. Prose connects and explains what
   the reader cannot see. Neither stands alone: no wall of text, and no pile of fragments without explanation.
5. **One home per fact.** JavaDoc owns signatures and contracts. The site owns tasks, models, choices and lookups
   that are not API. A fact needed on several pages comes from one include.

---

## 2. Structure of the site

### 2.1 Sections

The tree is organised by what the reader comes for, never by page kind, Maven module or audience.

| # | Section | The reader wants to |
| --- | --- | --- |
| 1 | Get started | decide, install, load a first file, learn the spine |
| 2 | Language reference | know exactly what a XINI file means: values, types, sections, header, includes, conditionals, scripts |
| 3 | User guide | write and maintain configuration files: from a plain INI file to typed, checked XINI |
| 4 | Java API guide | load, read, bind, watch and save configuration from a Java application |
| 5 | Tooling | check, format and convert files on the command line, and edit them with language support |
| 6 | Reference | look something up |

Rules for the tree:

- Section titles name what the reader comes for, in a few words; the order above is fixed. `[gate]`
- At most six top-level sections. `[gate]`
- Depth is three levels: section, group, page. `[gate]`
- A level holds three to nine entries. Ten or more: regroup. Fewer than three: merge upward. `[warn]`
- Module names never appear in section or group titles. `[review]`
- Every page is in the tree and linked from at least one other page. `[gate]`

### 2.2 Order inside a section

Every section uses the same order, so that a reader who has seen one section can predict the next:

1. hub
2. concept pages, the overview of the area first
3. how-to pages
4. example pages
5. reference pages of the area
6. troubleshooting

Groups name the thing being worked on. The order holds inside each group. The area's reference pages form the last
group, and its troubleshooting page is the last page of that group.

### 2.3 Get started

The first ten minutes decide whether a reader stays. This section has a fixed shape:

| Page | Kind | Content |
| --- | --- | --- |
| Home | hub | One sentence, cards to the paths, a link for readers who hold an error code. The first card leads to the quickstart, which shows the code. |
| What XINI is | concept | What it does, what it does not do, how it relates to plain INI, when to use something else, requirements |
| Install | howto | The one dependency, how to check that it worked |
| Quickstart | quickstart | One file, one class, one run, one deliberate error and its rendered diagnostic |
| Choose your path | hub | One ordered reading list per kind of reader, built from existing pages |
| Tutorial parts | tutorial | The configuration of one small application, grown from a plain INI file to typed, checked XINI |

Readers differ: someone who reads configuration in a Java application, someone who writes and maintains the
configuration files, someone moving an existing INI file to XINI, someone who only runs the command-line tools. They
are served by reading lists on "Choose your path", never by a section of their own.

### 2.4 Reference

The Reference section holds only lookups that cut across the site: diagnostic codes, glossary, modules and
artifacts, command-line options, limits and defaults, stability levels, the link to the API documentation. Reference
that belongs to one area lives in that area's section.

A reference page that can be generated from the source is generated. The site never restates a signature.

---

## 3. Page kinds

Every page has exactly one kind, recorded in `PAGES.tsv`. `[gate]`

| Kind | The reader's need | Title form | Example title |
| --- | --- | --- | --- |
| `hub` | find the right page | the section or set | Parse source |
| `quickstart` | see it work once, fast | what runs | Parse your first expression |
| `tutorial` | learn by building | what gets built | Add expressions with operator precedence |
| `howto` | reach one known goal | verb phrase | Recover from a missing token |
| `concept` | understand how and why | noun phrase | How parser events become a tree |
| `reference` | look up the exact rule | the thing listed | Command-line options |
| `troubleshooting` | get from a symptom to a fix | the area | Parser problems and fixes |
| `example` | tour one complete example | the example | The configuration language |
| `diagnostics` | understand a reported code | the code range | Parser diagnostics |

Banned titles: Overview, Introduction, About, Basics, General, Details, Miscellaneous. `[gate]`

### 3.1 Contract per kind

Each kind has parts that must be present and content that must not appear. `[review]`, except where marked.

**`hub`**

- Must contain: a one-sentence lead; cards whose summaries say what the reader gets; the start page of the
  section marked.
- Must not contain: body prose beyond 150 words `[gate]`, facts that exist nowhere else, more than fourteen cards
  `[gate]`.

**`quickstart`**

- Must contain: what the reader has at the end; prerequisites; one complete sample; the exact output; two or three
  next steps, one of them a concept page.
- Must not contain: alternatives, options, reasons, a step that needs another page.

**`tutorial`**

- Must contain: the finished result shown at the start; prerequisites; numbered steps; the visible result after
  every step; the complete code of the part at its end; what was built; exactly one "next" link `[gate]`.
- Must not contain: choices between approaches, complete option lists, more than two sentences of explanation per
  step.

**`howto`**

- Must contain: the outcome in the lead; prerequisites; the steps as a procedure; how to check the result; the
  failure the reader will most likely hit, with its diagnostic code and remedy.
- Must not contain: a second goal, a second way to do it, parameter tables that belong in reference, more than
  one short paragraph of concept per chapter.

**`concept`**

- Must contain: the one-sentence version first; a diagram, a table or a real dump that carries the structure
  `[gate]`; the parts and what each does; limits and consequences; a decision table where the reader has a choice;
  links to the how-to and reference pages of the same area.
- May contain: one chapter of rationale, titled as such, at most 200 words.
- Must not contain: step-by-step instructions, complete enumerations, history, plans.

**`reference`**

- Must contain: a lead of at most two sentences that says what is listed and how to read an entry; a table or
  definition list per enumerated thing; every entry in the same field order; an anchor per entry.
- Must not contain: narrative, recommendations, procedures, a copy of generated material.

**`troubleshooting`**

- Must contain, per symptom: the literal message or the symptom in the reader's words as the heading; what the
  reader sees; the cause; the fix as steps; how to confirm; the diagnostic code if there is one.
- Must not contain: a symptom without a fix, unless marked as a known limitation.

**`example`**

- Must contain: what the example demonstrates and what it leaves out; how to run it; a table of its files; three to
  six excerpts from the compiled source, each with what to notice; where each technique is explained.
- Must not contain: code that is not in the compiled example, a second copy of a concept explanation.

**`diagnostics`**

- Generated from the explanation resources of the artifact that declares the codes. One chapter per code, with
  the code as its anchor.
- Each code, in fixed order: the code and its summary as the heading; the severity; the explanation as the artifact
  ships it: what the code means, then how to fix it.

### 3.2 Size per kind

Words are prose words: code, tables, cards and navigation do not count.

| Kind | Prose words per page | Payload starts within | Payload |
| --- | --- | --- | --- |
| `hub` | up to 150 | 40 words | cards |
| `quickstart` | 300 - 600 | 100 words | code block |
| `tutorial` | 500 - 1,300 | 100 words | code block or the finished result |
| `howto` | 200 - 900 | 150 words | procedure or code block |
| `concept` | 400 - 1,400 | 200 words | diagram, table or dump |
| `reference` | no page limit; 40 per entry | 60 words | table or definition list |
| `troubleshooting` | 150 per symptom | 60 words | first symptom |
| `example` | 400 - 1,000 | 150 words | run command or file table |
| `diagnostics` | up to 300 per code; no lower bound | 30 words | first code chapter |

- Above the upper bound: split the page (section 11). `[gate]`
- Below the lower bound: merge it into its neighbour. `[warn]`
- The payload starts within the stated number of prose words after the title. `[gate]`

---

## 4. Anatomy of a page

Every page has the same frame, so readers learn it once.

1. **Title.** In the form of its kind (section 3).
2. **Lead.** One to three sentences, at most 50 words, before any heading, list or box. `[gate]`
   - Sentence one says what the reader will have, or what the thing is.
   - Sentence two says when to use it, or what it needs.
   - The lead never announces the page ("This page describes ...") `[gate]` and never repeats the title as a
     sentence.
3. **Payload.** The sample, procedure, diagram or table the reader came for (section 3.2).
4. **Body.** Chapters, each small enough to take in at a glance (section 5).
5. **Closing.** A see-also block with two to five links, none repeated from the body. `[gate]` A sequenced page
   (install, quickstart, tutorial part) puts exactly one "next" link first. No summary that restates the page;
   a tutorial part names what was built.

---

## 5. Density: neither wall nor shreds

These rules are the direct answer to "nobody reads a blob of text". They bound prose from above, and they bound
fragmentation from the other side.

### 5.1 Against the wall

| Rule | Limit | Mark |
| --- | --- | --- |
| Sentence | at most 25 words; the page median stays at or below 15 | `[gate]`, median `[warn]` |
| Paragraph | at most 4 sentences and 80 words | `[gate]` |
| Paragraphs in a row without a heading, list, table, code block, figure or box | at most 3 | `[gate]` |
| Prose under one heading | at most 300 words; aim for 80 to 200 | `[gate]` |
| Code on a quickstart, tutorial, how-to or example page | at least one block per 300 prose words | `[gate]` |
| Topic sentence | the first sentence of a paragraph says what the paragraph is about | `[review]` |

### 5.2 Against shreds

| Rule | Limit | Mark |
| --- | --- | --- |
| Introduction | every list, table, code block and figure follows a sentence that says what it shows | `[gate]` |
| Adjacent blocks | no list after list, table after table or box after box without a paragraph between; a code block followed by a `plain text` block is exempt | `[gate]` |
| One-sentence paragraphs | at most 2 in a row | `[gate]` |
| Paragraph share on a concept page | at least 40 % of the prose words stand in paragraphs | `[gate]` |
| Chapter content | no chapter consists of a single list or table; a chapter has at least 2 sentences of its own | `[gate]` |
| Bold | at most 5 words per run, at most 10 % of the prose, never a whole sentence, never as a heading | `[gate]` |
| After a sample | say what to notice in at most 3 points; never paraphrase the code line by line | `[review]` |

---

## 6. Wording

Write to one reader, in plain English that a non-native speaker reads without a dictionary.

| Rule | Detail | Mark |
| --- | --- | --- |
| Address | "you" and the imperative. Never "the user" or "the developer" for the reader. | `[warn]` |
| No first person | no we, our, us, I, let's | `[gate]` |
| Present tense | no "will", "going to" | `[gate]` |
| Active voice | passive only when the actor does not matter | `[warn]` as a figure per page |
| No filler | simply, just, easy, easily, obviously, clearly, of course, basically, actually, very, really, quite, please, note that, in order to, utilize | `[gate]` |
| Timeless | no currently, now, new, latest, recently, soon, "in a future release"; name the version | `[gate]` |
| No Latin | no e.g., i.e., etc., via, vs. | `[gate]` |
| No contractions | "do not", never "don't" | `[gate]` |
| Modal verbs | "must" for required, "can" for possible, "might" for uncertain; never "may" | `[gate]` for "may" |
| No self-reference | no "This page ...", "In this section ...", "As mentioned" | `[gate]` |
| Start from the reader | "Load a file with ...", not "XINI allows you to ..." | `[warn]` |
| One term per thing | the glossary names it; no synonym for variety | `[warn]` |
| Acronyms | spelled out at first use on the page, in the form `Language Server Protocol (LSP)`, unless on the allow list | `[gate]` |
| No idioms, jokes, exclamation marks, emoji | | `[gate]` for marks and emoji |
| Locators | "the following example", never "above", "below" | `[gate]` |
| Spelling | US spelling. The gate rejects the British forms on its list. | `[gate]` |

Words inside code font, code blocks and quoted compiler output are exempt from every word check. An allow list
holds technical terms that look like filler, such as "simple name" and "just-in-time". An inline suppression needs
a reason.

**Planning material is never mentioned.** No design document, decision record, stage, research note or dossier is
cited or named. State the reason; do not cite its source. `[gate]`

---

## 7. Headings

| Rule | Mark |
| --- | --- |
| Sentence case | `[gate]` |
| At most 60 characters and 9 words | `[gate]` |
| Task headings start with an imperative verb; concept and reference headings are noun phrases; troubleshooting headings are the symptom or the literal message | `[warn]` |
| No gerund at the start ("Parsing files") | `[warn]` |
| Depth: page title plus two levels | `[gate]` |
| No skipped level; a level with sub-headings has at least two | `[gate]` |
| Text stands between a heading and its first sub-heading | `[gate]` |
| Unique within the page | `[gate]` |
| No link, bold or end punctuation; a question mark is allowed | `[gate]` |
| The first two words carry the topic: not "How to", "Using", "Working with" | `[warn]` |

---

## 8. Blocks

### 8.1 Lists

- Bullets for unordered items; numbers only for a sequence or a ranking. `[review]`
- Two to seven items. Eight or more: group them or use a table. `[gate]`
- At most two levels. `[gate]`
- An item has at most two sentences. `[gate]`
- Items are parallel: all sentences with a period, or all fragments without. `[warn]`
- Term-and-description pairs are a definition list, never bullets with a bold first word. `[gate]`

### 8.2 Procedures

- Two or more ordered steps are a `<procedure>` with an imperative title. `[gate]`
- One action per step. The step starts with an imperative verb, or with a location or condition followed by one.
  `[warn]`
- Aim for seven steps; more than ten is a finding. `[warn]` above 7, `[gate]` above 10
- A step has at most 60 words of prose and at most one command or sample. `[gate]`
- Every step that can fail says how to see that it worked. `[review]`
- Prerequisites stand before the steps, as a list. `[review]`
- The procedure ends with a check: the expected output or the visible state. `[review]`

### 8.3 Tables

- A table holds things with two or more attributes, or conditions with outcomes. A one-dimensional series is a
  list. `[warn]`
- Header row; the first column identifies the row. `[gate]`
- No empty cell: write "None" or "Not applicable". `[gate]`
- A cell holds a phrase or one sentence: no paragraph break, list or code block. `[gate]`
- No merged cells. `[gate]`
- At most 5 columns. `[gate]`
- No paragraph after the table repeats it. `[review]`

### 8.4 Boxes

| Element | Use for | Nothing else |
| --- | --- | --- |
| `<note>` | context that some readers need | |
| `<tip>` | an optional shortcut | |
| `<warning>` | data loss, an irreversible action, a security risk, a broken build | |

- At most 1 per chapter and 3 per page; never two in a row. `[gate]`
- At most 2 sentences and 50 words; no list, procedure or code block inside. `[gate]`
- Never the first element of a page and never directly under a heading. `[gate]`
- A warning stands before the step or sample it applies to. `[review]`
- Before boxing a sentence, try it as part of a paragraph. Most boxes are ordinary sentences. `[review]`

### 8.5 Links

- Link text names the target. Never "here", "this page", "more", or a bare URL. `[gate]`
- Each target is linked at most once in the body. `[gate]`
- At most 1 link per sentence, 2 per paragraph and 15 in the body. `[gate]` On a reference page, links inside table
  cells point each row at its API or diagnostic entry and count toward neither this cap nor the rule above.
- No link in a heading or a code block. `[gate]`
- **Self-containment.** Remove every link: the reader can still finish what the title promises. A link changes
  level or topic; it never carries a required step. `[review]`
- A term with a glossary entry carries a tooltip at its first use on the page, once. `[warn]`
- A page that uses framework types names the entry-point types, at most five, and links each to the API
  documentation. `[review]`
- The first mention of a diagnostic code on a page links to its anchor on the diagnostics page. `[gate]`

---

## 9. Code

**Code on a page is never typed into the page.** `[gate]`

- Java, and every build file that can be compiled or run, comes from a region of a compiled source in
  `xini-examples`. The regions are extracted into `docs/codeSnippets/`; a page names the extracted file in
  `src`. A Java `<code-block>` without `src` fails the gate.
- Output shown on a page is the output of that code, taken from a test that asserts it.
- A command comes from a file under `codeSnippets/commands/`; sample input and output come from files the example
  tests assert, copied to `codeSnippets/samples/`. Generated diagnostics pages carry the code of the explanation
  resources as written. The build-tool snippets of `lib.topic` are the one typed place.
- A block with `src` never carries fallback text.

| Rule | Mark |
| --- | --- |
| Every block has a `lang` from the allow list | `[gate]` |
| A sentence before the block says what it shows | `[gate]` |
| At most 30 lines on a how-to, concept or reference page; at most 60 on a quickstart, tutorial or example page; longer code is collapsed or linked | `[gate]` |
| No line longer than 100 characters | `[gate]` |
| One concept per sample; the first sample on a page is the smallest that works | `[review]` |
| Output stands in its own block directly after the sample, introduced by a sentence | `[warn]` |
| No shell prompt in the text, no line numbers, no "..." inside a sample | `[gate]` |
| Placeholders are ALL_CAPS and explained directly after the block | `[warn]` |
| Names come from the domain of the example; never foo, bar, baz, MyClass | `[gate]` |
| Versions and coordinates come from variables, never from literals | `[gate]` |
| Alternatives (Maven, Gradle) stand in synchronized tabs with the same titles and order on every page | `[gate]` |
| Code font is for identifiers, file names, values and messages; never for emphasis | `[review]` |

A tutorial part ends with the complete code of that part in a collapsed block, so that a reader who got lost can
resume.

---

## 10. Diagrams and images

- A diagram shows order, flow, containment, relationship or state. Attributes go in a table. Nothing is drawn for
  decoration. `[review]`
- A concept page that describes a pipeline, a tree or a dependency structure has a diagram or a real dump. `[gate]`
- Diagrams are PlantUML in a `<code-block lang="plantuml">`: activity and sequence diagrams as they are, every
  other diagram type with `!pragma layout smetana`. `[gate]`
- A diagram sets no background colour; it is drawn on a white plate in both themes. `[gate]`
- One diagram answers one question and has at most 12 nodes. `[gate]`
- Labels are text of at most 4 words. `[warn]`
- A sentence before the diagram says what it shows. `[gate]`
- The page text carries the same information as the diagram, as a list or definition list that adds what the
  picture cannot. `[review]`
- Parts are told apart by shape, label or line style, never by color alone. `[review]`
- Every image has alt text of 40 to 150 characters. `[gate]`
- Screenshots only on editor pages. Code and terminal output are text. `[gate]`

---

## 11. Split and merge

**Split a page when any of these holds:**

1. Two chapters belong to different kinds.
2. The title needs "and" to be honest.
3. A typical reader needs only one chapter of it. Reference pages are exempt: they are scanned, not read.
4. A procedure exceeds ten steps and its halves have separate goals.
5. It exceeds the upper bound of its kind after lists, tables and links have done their work.

**Merge instead when any of these holds:**

1. One piece cannot be used without the other.
2. The page would have fewer than 150 words and no sample, table or diagram.
3. The page would consist of links only and is not a hub.
4. The split would separate a step from its check, or an error from its remedy.

---

## 12. Writerside markup

### 12.1 Format

- Every page is a semantic `.topic` file. Markdown topics are not used: several elements are not reachable from
  Markdown, and XML injected into Markdown fails without a message. `[gate]`
- Topic file names are lower case with dashes and unique across all directories. `[gate]`
- Every chapter, procedure and definition has an explicit `id`, so that renaming a heading does not break links.
  `[gate]`

### 12.2 Elements to use

| Need | Element |
| --- | --- |
| Section of a page | `<chapter title id>` |
| Steps | `<procedure title id>` with `<step>` |
| Terms with descriptions | `<deflist>` with `<def title id>` |
| Rows with attributes | `<table>` |
| Alternatives | `<tabs group>` with `<tab title group-key>` |
| Code | `<code-block lang src>` |
| Before and after | `<compare>` with two code blocks |
| Optional depth | `<chapter collapsible="true">`, `<code-block collapsible="true" collapsed-title>` |
| Glossary term | `<tooltip term>` |
| Stability and version | `<primary-label ref>`, `<secondary-label ref>` |
| Shared text | `<snippet id>` in the library topic, `<include from element-id>` |
| Coordinates and versions | variables from `v.list` |
| Related pages | `<seealso>` with categories from `c.list` |
| Hub | `<section-starting-page>`; reading lists on "Choose your path" are `<links>` groups of two to seven links and do not count as cards |
| Hover and card text | `<link-summary>`, `<card-summary>` |
| Text below the title in search results and shared links | `<web-summary>` |
| File names, UI labels, keys | `<path>`, `<control>`, `<code>` for a key (a written-out `<shortcut>` fails inspection SCT001) |

Every page carries a `<link-summary>` of one sentence. `[gate]`

The site is public and meant to be found. Every page also has a search description that says what the reader gets: 70 to
160 characters of plain text that no other page has. `[gate]` Write it once, as the link summary, and reuse it:

```xml
<link-summary id="summary">Read a key as an int, a duration, an enum, a list or a map, with or without a fallback.</link-summary>
<web-summary rel="summary"/>
```

Describe the page as it is. Do not collect keywords. `[review]` The address the site is published at stands in `web-root` of
`docs/cfg/buildprofiles.xml` and nowhere else; the canonical links, the shared addresses and `sitemap.xml` follow it.

### 12.3 Elements not to use

`<br>`, `<format>`, `<inline-frame>`, `<video>`, remote images, remote `src`, `include-lines`, Mermaid, D2,
`<api-doc>`. `[gate]`

### 12.4 Labels

- A page or chapter about an experimental API carries the `experimental` label. `[gate]` against the list of
  experimental packages.
- Features that are not implemented are stated plainly where the reader would expect them, never left out.
  `[review]`

---

## 13. How a page is checked

A page is done when all three hold:

1. **The build is clean.** The Writerside builder runs on the module, and its report has no entry: neither an
   error nor a warning. The built pages contain no diagram error.
2. **The page gate is clean.** Every `[gate]` rule holds; every `[warn]` report is confirmed or dismissed with a
   reason by the clarity reviewer.
3. **Two reviews are closed.**
   - The correctness reviewer anchors every statement to a line of source, and reads no reasoning of the writer.
   - The clarity reviewer checks every `[review]` rule, the contract of the page kind and the questions below.

Questions the clarity reviewer answers with yes or no; "no" is a finding:

1. Can a reader arriving from search tell within the first screen whether this is the right page?
2. Does the first screen show the payload?
3. Can the reader finish what the title promises without following a link?
4. Does every step that can fail say how to see that it worked?
5. Does every sample show one thing, and does the text after it add something the code does not say?
6. Is every list a list, every table a table and every paragraph a paragraph for a reason?
7. Would the page lose nothing if its longest chapter were cut in half?
8. Is any sentence there for the writer and not for the reader?

---

## 14. Where the numbers come from

Measured means: taken from 107 pages of 33 admired documentation sites, read from their sources.

| Limit | Value | Basis |
| --- | --- | --- |
| Sentence | 25 words | GitLab and GOV.UK 25, Microsoft 30 |
| Paragraph | 4 sentences, 80 words | Measured median 2 sentences; the highest page average measured was 4.6, on pages named as weak |
| Paragraph run | 3 | House limit; three paragraphs fill the budget of one heading |
| Prose under a heading | 300 words, aim 80 - 200 | Measured median 109 to 138 per section |
| Page ranges | section 3.2 | Measured interquartile ranges, lower half; GitHub gives 600 for a quickstart |
| Words before the payload | 100 to 200 | Measured median before the first code: tutorial 99, guide 143, concept 218 |
| Lead | 50 words | Red Hat: 50 to 300 characters |
| Heading | 60 characters | Red Hat and GitHub |
| List | 2 - 7 items | Microsoft |
| Steps | aim 7, limit 10 | Microsoft and The Good Docs Project 7 |
| Boxes | 1 per chapter, 3 per page | GitHub 1 per section; measured median 1 per page |
| Links | 15 per page | GitLab |
| Code block | 30 or 60 lines | House limit: one screen |
| Diagram | 12 nodes | House limit |
| Paragraph share on concept pages | 40 % | House limit against fragmentation |

No study gives a threshold for page length. Both "bloated" and "fragmented" are documented problems, which is why
section 3.2 has a lower and an upper bound.
