# XINI for VS Code

This extension gives `.xini` files the XINI language server: diagnostics, hover, go to definition, find references,
highlighting of the name under the cursor, semantic highlighting (quantity units included), an outline, folding,
document links, and formatting. A TextMate grammar colours comments, directives, sections, strings, and numbers until
the server has started, and wherever it cannot start. Version 0.1.1 is experimental and offers no completion, rename or
code actions.

The [XINI releases](https://github.com/aether-framework/xini/releases) carry the extension as `xini-0.1.1.vsix`; it has
no marketplace listing. The [documentation](https://docs.splatgames.de/user/aether/xini/edit-xini-in-vs-code.html)
describes the installation. The rest of this page is about building the extension and how it works.

## Requirements

- VS Code 1.91 or newer
- Java 25 or newer
- Node.js 22 or newer with npm, for building the extension only

## Build the server

Run this command in the XINI project directory:

```shell
mvn -B -pl xini-lsp -am package -DskipTests
```

It creates the shaded server jar `xini-lsp/target/xini-lsp-<version>-all.jar`, for example
`xini-lsp-0.2.0-SNAPSHOT-all.jar`.

## Build and try the extension

Run these commands in `editors/vscode`:

```shell
npm ci
npm test
```

Open `editors/vscode` as a folder in VS Code and press F5. The Extension Development Host opens `sample/` and starts the
server from the development checkout.

## Server lookup and settings

The extension looks for Java in this order:

1. `xini.server.javaHome`, interpreted as a Java installation directory
2. `JAVA_HOME`
3. `java` or `java.exe` on the `PATH`

It looks for the server jar in this order:

1. the absolute path in `xini.server.jar`
2. the environment variable `XINI_SERVER_JAR`, an absolute path
3. `out/server/xini-lsp-all.jar` inside the extension
4. the one file named `xini-lsp-<version>-all.jar` in `xini-lsp/target/` of a development checkout; only an extension
   started from a development checkout looks there, an installed extension never leaves its own folder

An explicit setting or environment variable that names a missing file is reported instead of being ignored. Two or more
matching jars in `xini-lsp/target/` are reported by name: remove the stale ones or set `xini.server.jar`. Location and
configuration failures offer **Open Settings** and leave the language configuration and fallback grammar active. A
connection failure is reported once by the **XINI Language Server** client. Reload the VS Code window after changing a
server setting.

`xini.trace.server` takes `off`, `messages`, or `verbose` and controls protocol tracing. A verbose trace contains the
text of open files, secrets included; leave it `off` unless you are diagnosing the server. The extension itself never
reads, logs, or echoes document values.

## Overrides of a key

Above a key stand `overrides 1` and `overridden by 2` when other entries of the same key are below or above it in the
include chain, in any file of the workspace. A click jumps to a single place and lists several. `at least` stands before
the number when the server could not read every file in time. The extension sends the request `xini/keyOverrides` once a
document has been unchanged for a second, and again when a XINI document is saved. The setting `editor.codeLens` of VS
Code turns the entries off.

## Library texts

The types, functions and methods that XINI brings along are declared in texts that exist in no directory. The server
names them by addresses such as `xini:prelude/collections/list`, and the extension opens such an address as a read-only
document. It asks the server for the text with the request `xini/libraryText`. The document has the colours, hovers,
outline and **Go to Definition** of other XINI documents, also for a name in a comment such as `[List::push]`. Find
References and formatting give nothing there. When the server does not run, or has no text for the address, the document
holds a comment that says so.

The sources of the library in this repository, `xini-model/src/main/stdlib`, are ordinary files that you can edit. The
file `.xini-library` in that folder tells the server to read them as library files: they have the same colours, hovers,
outline and **Go to Definition**, which stays in the folder, and real mistakes are marked: an unknown type, an unknown
attribute, a module that the tree does not have, a key or a section, a function without a body that is no
`#[intrinsic]`, a name declared twice, and a link in a comment that names nothing.

A file below the marker is a library file only if its header has `#module xini...` and its text has the word `secret`
nowhere. Every other file there is an ordinary XINI file with the checks of one, so a file with a secret never gets the
reading of a library file. The library has no secrets.

The server knows the files of the folder that the extension ships and every open document of the folder. A new file that
is closed, and that no open file shows, is not known to the others until you open it; the host gives the server no list
of a directory. Restart the server after you create or delete the marker. It has no effect on a program that loads XINI
files.

## Fallback grammar limits

The TextMate grammar colours line by line and knows text blocks. It cannot tell that a line starting with `[` inside an
open multi-line list is no section header, and it colours such a line as one. The language server's semantic tokens
override the grammar once the server runs.

## Unit tokens

The server marks the units of quantity types, such as `t` in `20t`, with the token type `unit`. The extension declares
that type with the super type `enumMember`, so every theme colours units like enum members, and a theme or an
`editor.semanticTokenColorCustomizations` rule for `unit` takes precedence.

The fields of structs and enum variants have the token type `field` with the super type `variable`, so a theme colours
them like variables and not like keys, which are `property` tokens.

## Package for local installation

Build the server first (see above). Then, in `editors/vscode`:

```shell
npm ci
npm run bundle
npm run package
```

`npm run bundle` copies the development-checkout jar to `out/server/xini-lsp-all.jar` and prints both paths; it stops
with the lookup message when `xini-lsp/target/` holds no matching jar or more than one. `npm run package` writes
`out/xini-0.2.0.vsix`. Install it with **Extensions: Install from VSIX...** or
`code --install-extension out/xini-0.2.0.vsix`.

The package command never publishes or signs the extension. It supplies the packaging tool's `--skip-license` option
because this directory holds no copy of the license file, so packaging does not stop for interactive confirmation. The
committed lock file fixes every direct and transitive npm package to a registry URL and SHA-512 integrity value. The
committed `.npmrc` disables audit submission, funding and update notices, and every dependency install script.
`@vscode/vsce-sign@2.1.1` declares the only install script in the locked dependency graph; `npm ci` does not run it.
Because install scripts and their `pre`/`post` hooks are off, every npm script that needs compiled code runs `compile`
itself.

## Manual check in VS Code

With the server jar built, press F5 and verify that `sample/app.xini` reports language **XINI**, shows one error on
`0.5t`, colours units, shows the `server` and `world` sections in the outline, folds a section, hovers a key, and
formats a badly spaced file. Set `xini.server.jar` to a relative path or `null` in settings JSON and reload to verify
the startup notification while the fallback colours remain. Set `xini.trace.server` to `verbose` and verify messages
appear in the **XINI Language Server** output channel. Close the window and verify the server stops cleanly.

## License

Apache License 2.0. See the project's `LICENSE` file.
