# XINI plugin for IntelliJ IDEA

This directory builds the XINI plugin for IntelliJ-based IDEs. It connects `.xini` files to the XINI language server
(`xini-lsp`) through the LSP client that the IntelliJ Platform provides. The server runs as a separate Java process.
The plugin itself carries XINI's parser, cut out of the same server jar, and gives the IDE the tree of a file. Version
0.2.0 is experimental.

The plugin is on the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37502-xini). The
[XINI releases](https://github.com/aether-framework/xini/releases) carry it as `xini-intellij-0.2.0.zip` as well. The
[documentation](https://docs.splatgames.de/user/aether/xini/edit-xini-in-intellij.html) describes the installation. The
rest of this page is about building the plugin and how it works.

## Requirements

- IntelliJ IDEA 2026.2 or newer, build 262 or newer. The LSP API is available in IntelliJ IDEA and the other supported
  JetBrains IDEs, but not in Android Studio or IntelliJ IDEA open-source builds.
- JDK 25 to build the plugin and to run the server.
- Network access for the first build. The wrapper downloads Gradle 9.8.0 (152 MB), the IntelliJ Platform Gradle Plugin
  2.19.0 and the IntelliJ IDEA 2026.2 distribution (1.6 GB, about 4 GB unpacked) into the Gradle user home. The
  platform resolver also reads JetBrains product-release metadata to locate the fixed 2026.2 installer. After a
  successful first build has cached these artifacts and the JUnit 6.1.3 test dependencies, run later builds with
  `--offline`.

The first build reaches these hosts over HTTPS; a firewall must let them through:

| Host | Used for |
| --- | --- |
| `services.gradle.org`, `github.com`, `release-assets.githubusercontent.com` | Gradle distribution of the wrapper |
| `plugins.gradle.org` | plugin portal metadata |
| `plugins-artifacts.gradle.org` | POMs, module files and jars of the IntelliJ Platform Gradle Plugin |
| `repo.maven.apache.org` | JUnit, Kotlin and other transitive libraries |
| `cache-redirector.jetbrains.com` | the test framework of the platform and its libraries |
| `www.jetbrains.com`, `jb.gg`, `data.services.jetbrains.com` | JetBrains product-release metadata |
| `download.jetbrains.com`, `download-cdn.jetbrains.com` | the IntelliJ IDEA 2026.2 distribution |

The wrapper pins the Gradle distribution checksum. Plugin, platform and test versions are exact. The build disables the
IntelliJ Platform Gradle Plugin update check (`selfUpdateCheck=false`) and source downloads (`downloadSources=false`),
and disables automatic Gradle toolchain downloads (`org.gradle.java.installations.auto-download=false`).
Gradle telemetry and build scans are not enabled; publication and signing are not configured; the maintainer uploads each version.

## Build and install

Build the executable language server from the XINI project root:

```text
mvn -B -pl xini-lsp -am package -DskipTests
```

Then test and build the plugin from this directory:

```text
./gradlew test ideCheck buildPlugin
```

The server jar has to exist first, also for `test`, which prints a line for each class when it is done. `ideCheck` starts
IDEs without a window, opens projects below `build/ide-check` and looks at what the plugin does in them. It has five
parts, each with an IDE and a folder of its own: `ideCheckCompletion`, `ideCheckNavigation`, `ideCheckView`,
`ideCheckLibrary` and `ideCheckEditing` also run alone. A part takes about a minute, two run at the same time, and
`-PidesAtOnce=1` to `5` changes that; an IDE needs up to 2 GB of memory. A part ends after three minutes in any case. It
names the step that stands still, and after the first failure it waits only a little longer for all others.
On a slow or shared machine, `-Ppatience=5` multiplies its time limits; the value is a whole number from 1 to 20.
The IDE sometimes receives the server's colours of a file and does not paint them. Where the check misses them, it opens
the file once more and prints how often it had to; more than one time in ten fails the check. Patience allows more of
both.

The workflow `.github/workflows/editors.yml` runs the same three tasks for each pull request and keeps the archive for
seven days. It then checks IDEA 2026.3: `-PideVersion=2026.3` compiles and tests against that IDE, and `-PpluginZip`
makes `ideCheck` start it with the archive built against 2026.2.

```bash
./gradlew test ideCheck -PideVersion=2026.3 -PpluginZip=build/distributions/xini-intellij-0.2.0.zip
```

The installable archive is `build/distributions/xini-intellij-0.2.0.zip`. In an IDE, choose **Install Plugin from
Disk** and select that archive. After the first successful build, use `./gradlew --offline test buildPlugin`.
`./gradlew runIde` starts a sandbox IDE, includes the bundled server jar, and requires a graphical display.

The archive holds the plugin jar and the parser below `xini-intellij/lib/` and the server below
`xini-intellij/server/`:

```text
xini-intellij/lib/xini-intellij-0.2.0.jar
xini-intellij/lib/xini-parser-0.2.0.jar
xini-intellij/server/xini-lsp-all.jar
```

The server jar is read from `../../xini-lsp/target/xini-lsp-0.2.0-SNAPSHOT-all.jar` (set in `gradle.properties`). Pass
`-PserverJar=<path>` to package a different jar. The jar is copied to `server/xini-lsp-all.jar` inside the plugin, not
to `lib/`: it runs as a separate process and never enters the plugin class path. The task `xiniParserJar` packs only
the packages of the parser from it and fails when they are not where it looks for them.

## Server process

The plugin starts the server as:

```text
<java> -jar <server jar> --stdio
```

The IDE starts the process in the environment the project lives in. Which paths the command uses depends on it.

### Local projects

Java comes from the IDE runtime by default, and the jar is `<plugin>/server/xini-lsp-all.jar`. Set `XINI_JAVA_HOME` to
an absolute Java 25 home path to override Java, and `XINI_SERVER_JAR` to an absolute jar path to replace the bundled
server. Both variables are read from the IDE's environment.

### Dev containers, WSL and SSH projects

When the project lives in a dev container, a WSL distribution or on an SSH host, the IDE runs the server inside that
environment, so the IDE's own Java and the plugin directory on the IDE's machine are not usable there. Every path of
the command is then a path inside the project environment:

- Java is `$XINI_JAVA_HOME/bin/java` when the environment sets `XINI_JAVA_HOME`, otherwise the first `java` on the
  environment's `PATH`. When neither exists, the server does not start and the error asks to install Java 25 in the
  environment or to set `XINI_JAVA_HOME` there. Java 25 must be installed in the environment; for a dev container, add
  it to the image or as a dev container feature.
- The jar is the path in the environment's `XINI_SERVER_JAR` when that is set. Otherwise the plugin copies the bundled
  jar into the environment, to `~/.cache/xini-intellij/server/<digest>/xini-lsp-all.jar` in the home directory of the
  environment's user. `<digest>` identifies the server build: the copy is made once per build and reused afterwards.
  Older copies may be deleted at any time.
- Both variables are read from the environment, for example from `containerEnv` or `remoteEnv` of
  `devcontainer.json`, not from the IDE's machine, and must be absolute paths in the environment's syntax.
- The server's working directory is the project's base directory.

A path of the IDE's machine is never used for a project in another environment.

The plugin reaches the environment through the IntelliJ Platform's environment API (Eel). In IntelliJ IDEA 2026.2 that
API is marked `@ApiStatus.Experimental`, and the JetBrains Plugin Verifier reports its use as experimental API usage.
The plugin uses `EelProviderUtil.getEelDescriptor(Project)` and `toEelApiBlocking`, `LocalEelDescriptor`,
`EelApi.getPlatform` and `getUserInfo().getHome()`, `EelExecApi.environmentVariables` and `findExeFilesInPath`,
`EelPath.parse`, and `EelNioBridgeServiceKt.asNioPath` and `asEelPath`. It does not use `EelPathUtils`, which is
`@ApiStatus.Internal`; the jar is copied with standard `java.nio.file.Files` calls on the platform's view of the
environment's file system.

### Errors

A configured but missing override is reported instead of falling back to the default. If Java or the jar cannot be
found, the client appears as terminated in the Language Services widget and the IDE log contains the path error. The
project must be trusted before the platform starts the server.

## Supported features

The IntelliJ 2026.2 client shows the XINI server's diagnostics, semantic highlighting, quick documentation on hover, go
to declaration, find usages, the occurrences of the name under the caret, completion, the parameters of a call, quick
fixes, rename, and whole-file or selection reformatting.

Every way to format a file goes through `XiniFormattingService`, which sends the text in the request `xini/format`. The
platform itself would ask only a server that registers formatting for the file while it runs, and report every other
file as formatted.

The platform renames through a server only in files without a language of their own. `XiniRenameSupport` allows it in
XINI files as well, and `XiniRenameHandler` stands in front of it: it asks the server which files a rename would change.
If one of them is read-only, in an excluded folder or not part of the project, nothing is renamed and a message names
that file. Without a server the message says so. The platform shows the reason when the server refuses a new name.

*Go to declaration* on a declared name shows its uses. The server names no place for a declaration, so
`XiniDeclarations` tells the platform which names in the tree are declared where they stand, and `XiniUsageSearcher`
asks the server for the uses. While the server starts, the search waits, and `XiniStartingNavigation` repeats the way
from a use to its declaration as soon as the server answers, and takes away the platform's message that there is none.
`XiniServerFiles` knows which files the server was told about. When a question cannot be asked or gets no answer, a
message gives the reason, at once for a file that is not part of the project.

Where the server knows a place, that place wins: a key that overrides another one leads to that key. Declared names in
library texts lead nowhere, and neither do the names of `#define`, whose uses the server does not list.

The quick fixes come from the platform without code of the plugin. The platform asks for the fixes of one message at a
time, so the server's action for the whole file, `source.fixAll`, does not appear.

The plugin adds little to completion and the parameters of a call: the platform asks the server and shows its answer.
The platform ignores where the server's edit ends, and it writes the further edits, such as a `use` line, once for each
caret. `XiniItemInsertion` corrects both when a suggestion is accepted, and opens the list again after a folder in an
include path. `XiniAcceptingCharacters` keeps a space and `=` from accepting a suggestion. `XiniEnterInList` breaks the
line when Enter accepts a word that is complete already, unless the suggestion adds something or was chosen by hand, and
when a list opened by itself behind `=`, `,` or an opening bracket and nothing was typed for it. `XiniGotoSuper` leads
from an overriding key to the overridden one, like *Go to super* in Java. The plugin turns the server's document links
off: *Go to definition* opens the same files, and the platform can lose the colours of a file when it draws links as
well.

The plugin closes typed brackets itself. The platform counts the brackets of the whole file, and in an unfinished file the
count is wrong. `XiniBracketLayout` decides by the layout instead: a closing bracket below belongs to the typed one only
if it stands at the indentation of its line, with nothing but deeper lines between.

The structure view, the breadcrumbs, the sticky lines and the folds come from the plugin's own reading of the file, so
they also cover the functions in scripts and work before the server has started. The plugin turns the server's document
symbols and folding ranges off, so no part appears twice.

The documentation of a name looks like that of Java: what holds it, the declaration in the colours of the file, the
comment, then the facts beside grey labels and the file. A click on the place, a type or the file leads there. The server sends the
parts with its own request `xini/documentation`, `XiniPage` reads them, and `XiniPageHtml` lays them out with the elements
and colours of the platform, so the plugin turns the server's hovers off. `XiniPages` waits at most 300 ms for an answer
and adds the places that override a key, which the icons in the gutter know already. While the key for *Go to
declaration* is held, the small hint shows the declaration alone; `XiniUses` finds it, because the platform asks a
server only when an action runs.

Icons in the gutter mark the keys that override an entry of another place and those that are overridden, like the icons
of overriding methods in Java. The answers come from the server's own request `xini/keyOverrides`, which
`XiniOverridesServer` declares, together with `xini/documentation` for the documentation and with `xini/uses` and
`xini/renameFiles` for the uses and the rename. It is the only class of the plugin that names the types with which the
IDE speaks the protocol: the platform takes such an interface in no other form, and `PluginSourcesTest` keeps them out
of every other class. `XiniOverridesService` asks in the background, for the files that are shown only, and once after a
pause of 0.7 seconds, however many keys were pressed. Until the next answer the icons move with their lines.

When a file is read again from the disk without a difference, the platform counts a new version of its text and tells the
server nothing. It would then drop every message, which is about the version before. `XiniReloadedFiles` notices such a
change and sends `xini/publishAgain`, after which the server sends the messages without a version, and quick fixes and
renames too. The platform would refuse a fix that the server made before it read this request, so the plugin waits up to
half a second for the answer before the IDE asks for fixes, and never on the thread that draws the IDE. The list of
intentions at the caret does not wait, because IntelliJ IDEA 2026.2 asks for it under a lock that this thread needs too.
After the answer the plugin sends `xini/readAgain`, with which the server looks for included files that changed.

The types, functions and methods that XINI brings along are declared in texts that exist in no directory. The server
names them by addresses such as `xini:prelude/collections/list`, and the plugin opens such an address as a read-only
file. In a project with a XINI file, the library modules are listed under **External Libraries**.

The build runs the bundled server once (`exportLibrary`), which writes the texts and an index of their colours, links,
documentation and foldable parts. Both are packed into the plugin jar, below `xini-library/` and `xini-library-index/`,
so they belong to the version of the plugin, also when `XINI_SERVER_JAR` selects another server. The IDE asks a language
server only about files of the project, so these files are never sent to it: the plugin answers from the index. Find
usages does not cover them; the structure view does. An address without a text opens nothing. The colour element types
of these texts are registered for the XINI language and are not released when the plugin is unloaded; installing or
updating the plugin therefore asks for a restart of the IDE. A XINI file that is created, copied, moved or renamed
into a project later also brings the library entries.

Documentation comments take part in the rendered view of the IDE, with the icon beside the comment, **Toggle Rendered
View** and the setting for all files. These are the `///` comments in scripts, in library texts and in files of the
project, and the `//!` comments in the header of a library text or of a library source below a directory with the file
`.xini-library`. `XiniDocComments` finds them in the text of the editor, without the server, and `XiniDocHtml` writes
them as HTML. It shows HTML inside a comment as text and loads no image. The tags `@param`, `@return`, `@throws`,
`@trap`, `@author`, `@since` and `@see` become sections; a new tag is one more entry of its enum `Tag`. Names in square
brackets are links in library texts, where the index knows the declaration. The view is built on
`InlineDocumentation`, an API that the platform marks as experimental.

## The tree of a file

XINI files have a language of their own in the IDE. `XiniParserDefinition` builds their tree with XINI's parser, so it
has the parser's nodes, tokens and ranges, also for a broken file. The elements have no references or errors:
problems, declarations, usages and the colours of names come from the language server, and each appears once.
`XiniSemanticTokensSupport` asks for the server's colours, which the platform otherwise leaves out for a file with a
language of its own. The IDE checks the spelling of comments; keys and values are not checked.

The tree is built in the background after an edit. While you type, the editor needs only the tokens near the caret.
`XiniEditorLexer` can start again at the beginning of each line, also inside a script, and the editor stops reading as
soon as the tokens after the change are the old ones.

## Problems

The language server finds the problems, and `XiniOverridesServer.Problems` gives them the look that Java gives its own.
`XiniProblems` lists the codes for a name that leads nowhere, such as a type, a key, a unit or an included file: these
have the colour scheme's entry for an unknown symbol, and other errors have the wavy line. What is unused is grey and
what is deprecated is struck through; the server marks both. A new code for a name that is not found belongs into the
list.

## Colours

A file has colours from two sources. `XiniLexerColors` gives each kind of token its colour at once and while you type:
keys, sections, values, numbers, comments, keywords, directives and operators. It needs no server. The server adds the
names in scripts, the types and the units, because only it knows what a name stands for; until it answers they have the
plain text colour. A built-in type behind a colon or an arrow, as in `n: int`, has its colour at once, also in the
examples of a documentation, which no server colours.

Both sources use the same words, such as `property` for a key, and `XiniColors` turns a word into a colour. So nothing
changes its colour when the answer arrives. `XiniLexerColorsTest` compares every kind with the table inside the bundled
server, and `XiniSteadyColorsTest` compares every sample file of the repository with the server's answer. The two
differ on purpose in three places: the unit in `40sec`, the `@` in a pattern, and `///` and `//!` in a file of version
1.0, which has no documentation comments.

`XiniColorLexer` looks at the rest of a line to tell a modifier such as `secret` from a key. It leaves the names between
braces to the server. An amount such as `20t` also stays plain, because only its type tells whether it is a text, unless
the line itself names a type that holds no amount, as `string` or `int` do, or the file is read as INI.

The server colours XINI through semantic tokens. The plugin maps every token to a colour-scheme entry of its own,
listed under **Settings | Editor | Color Scheme | XINI** with a preview of a small server configuration. Each entry
inherits the colour of the Java element that plays the same role, so a colour scheme that colours Java colours XINI the
same way, and a user changes an entry there only where XINI should differ from Java. The one exception is the scheme
"GitHub Dark (Material)": it leaves several Java elements at the plain text colour, so the plugin brings its own colours
for keys, parameters, enum names, function and method calls, module paths and attributes there. Fields keep the plain
text colour in that scheme, so they differ from the orange keys. A field written in short form, as in
`Contested { hearts }`, has the colour of the local variable it stands for.

The Java entries are named by their scheme names, with the same fallback the Java plugin gives them; the plugin
loads no class of the Java plugin and does not depend on it. A scheme that colours a Java element explicitly, as
themes such as Material Theme UI do, therefore colours its XINI counterpart too; an IDE without Java falls back to the
language defaults.

| XINI element | Token from the server | XINI entry | Inherits from Java | Why |
| --- | --- | --- | --- | --- |
| section name and read, extern capability | `namespace` | `XINI_SECTION` | Class name | a section declares a named structure, like a class |
| key name and key read | `property` | `XINI_KEY` | Instance field | a key is a field declared in its section |
| directive (`#xini`, `#include`, `#if` ...) | `macro` | `XINI_DIRECTIVE` | Annotation name | Java has no preprocessor; annotations are its metadata |
| attribute (`@deprecated`), its `@` and its name | `decorator` | `XINI_DECORATOR` | Annotation name | the same sign as in Java |
| modifier (`secret`, `final`, `open` ...) | `modifier` | `XINI_MODIFIER` | Keyword | Java's modifiers are keywords |
| keyword (`unit`, `fn`, `check`, `let` ...) | `keyword` | `XINI_KEYWORD` | Keyword | |
| string, template, bare value | `string` | `XINI_STRING` | String | |
| number, amount of a quantity | `number` | `XINI_NUMBER` | Number | |
| unit name, declared, used or built in | `unit` | `XINI_UNIT` | Constant (static final field) | Java colours enum constants with it |
| comment | `comment` | `XINI_COMMENT` | Line comment | |
| operator, `:` and `=` | `operator` | `XINI_OPERATOR` | Operator sign | |
| function declaration | `function` + `declaration` | `XINI_FUNCTION_DECLARATION` | Method declaration | |
| function call | `function` | `XINI_FUNCTION_CALL` | Method call | |
| method declaration | `method` + `declaration` | `XINI_FUNCTION_DECLARATION` | Method declaration | |
| method call | `method` | `XINI_METHOD_CALL` | Method call | |
| module path before `::` | `module` | `XINI_MODULE` | none; the default identifier | Java gives package names that colour |
| parameter, declared or read | `parameter` | `XINI_PARAMETER` | Parameter | |
| local variable, declared or read | `variable` | `XINI_LOCAL_VARIABLE` | Local variable | |
| `_` as a pattern or placeholder | `wildcard` | `XINI_WILDCARD` | Parameter, through `XINI_PARAMETER` | it binds no variable |
| field of a struct or enum variant, declared, read or assigned | `field` | `XINI_FIELD` | Instance field | an entry of its own, so fields and keys can differ |
| constant, declared or read | `variable` + `readonly` | `XINI_CONSTANT` | Constant (static final field) | a `const` is a constant |
| built-in type (`int`, `string`, `List` ...) | `type` + `defaultLibrary` | `XINI_BUILTIN_TYPE` | Keyword | Java's primitive types are keywords |
| quantity type, type alias | `type` | `XINI_TYPE` | Class name | |
| type parameter (`T`), declared or used | `typeParameter` | `XINI_TYPE_PARAMETER` | Type parameter | |
| struct | `struct` | `XINI_STRUCT` | Record name | a struct is a record of named values |
| enum | `enum` | `XINI_ENUM` | Enum name | |
| enum variant, declared or used | `enumMember` | `XINI_ENUM_MEMBER` | Constant (static final field) | |

The Java entries in turn inherit the language defaults (**Language Defaults | Classes | Class name**, **Instance
field**, **Static field**, **Identifiers | Function declaration**, **Function call**, **Metadata**, **Keyword**,
**String**, **Number**, **Line comment** and **Operator sign**). Token types the server does not send keep the
platform's colour, with `unit` still mapped to a static `enumMember` there.

The server sends key declarations and key reads, and section declarations and section reads, with the same token type
and no modifier, so each pair shares one entry.

## `.ini` files

The plugin claims `.xini` files only, because other programs use `.ini` for files that are not XINI. To have `.ini`
files served, open **Settings | Editor | File Types**, select **XINI** and add `*.ini` to its file name patterns. The
plugin then starts the server for every file name mapped to the XINI file type. The IDE caches the mapping for a running
server: after changing the association, restart the language server from the Tools menu or restart the IDE.

## Troubleshooting

Enable the `#com.intellij.platform.lsp` log category under **Help | Diagnostic Tools | Debug Log Settings**. The log
shows process-start failures and server standard error; the Language Services widget shows the client state.

## Manual verification

After installing the archive in IntelliJ IDEA 2026.2 or newer, in a trusted project:

- create `app.xini` with this content, the conformance case `quantity-for-int` of
  `xini-conformance/src/test/resources/conformance/core/quantity/literals/literals.diagnostics.corpus` followed by one
  valid entry:

  ```text
  #xini 1
  unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
  unit Health: int { hp = 1, heart = 2hp }
  x: int = 40t
  wait: Ticks = 2sec
  ```

- confirm exactly one diagnostic, `XINI1102`, on `40t` in line 4;
- confirm that `sec` in `2sec` has the colour of **XINI | Values | Unit**, by default the colour of a Java constant,
  and that the key names `x` and `wait` have the colour of a Java instance field;
- open **Settings | Editor | Color Scheme | XINI** and confirm that the preview shows every entry and that changing
  **Structure | Key** recolours the key names in the editor;
- confirm that hovering over `sec` shows quick documentation for the unit;
- confirm that the Structure view lists the entries; and
- run the JetBrains Plugin Verifier against the archive and IntelliJ IDEA 2026.2, then confirm it reports no
  compatibility errors.
