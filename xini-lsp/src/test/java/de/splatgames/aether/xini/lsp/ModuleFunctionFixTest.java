/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.action.LspCodeAction;
import de.splatgames.aether.nodes.lsp.protocol.action.LspTextDocumentEdit;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.analysis.XiniCodeActions;
import de.splatgames.aether.xini.lsp.analysis.XiniDiagnostics;
import de.splatgames.aether.xini.lsp.navigation.ClosedIncludingTexts;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the report about a function that a module does not have and the change that creates it in the module.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ModuleFunctionFixTest {

    /**
     * Start of a file with scripts.
     */
    private static final String HEAD = "#xini 1.1\n#scripts allow\n";

    /**
     * The file that stands for the module {@code shop}, with a script block and a part.
     */
    private static final String DOOR = "#xini 1.1\n#module shop\n#scripts allow\n#include 'rates.xini'\nscript {\n"
            + "    pub fn tax(n: int) -> int = n;\n}\n";

    /**
     * A part of the module {@code shop}.
     */
    private static final String PART = "#xini 1.1\n#module shop\n#scripts allow\nrate = 1\n";

    /**
     * The title of the change for the function {@code levy}.
     */
    private static final String LEVY = "Create function 'levy' in module 'shop'";

    @Test
    @DisplayName("a function that a module lacks is reported like Java, with the similar name as help")
    void similarName(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, DOOR, PART);
        final String text = HEAD + "#include 'shop/module.xini'\na: int = ${ shop::taxs(5) }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final LspDiagnostic shown = only(client, folder);

            assertThat(shown.message()).startsWith("cannot resolve function `taxs` in module `shop`")
                    .contains("did you mean `tax`?").doesNotContain("no candidates");
        }
    }

    @Test
    @DisplayName("a call without a similar name says that no candidate was found, and the function is created")
    void noCandidates(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, DOOR, PART);
        final String text = HEAD + "#include 'shop/module.xini'\na: int = ${ shop::levy(5) }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final LspDiagnostic shown = only(client, folder);

            assertThat(shown.message()).startsWith("cannot resolve function `levy` in module `shop`")
                    .contains("no candidates found for the call `shop::levy(5)`");
            assertThat(changed(client, folder, text, shown, "shop/module.xini")).isEqualTo(
                    "#xini 1.1\n#module shop\n#scripts allow\n#include 'rates.xini'\nscript {\n"
                            + "    pub fn tax(n: int) -> int = n;\n\n"
                            + "    pub fn levy(value: int) -> int = todo();\n}\n");
        }
    }

    @Test
    @DisplayName("the parameters of the new function have the types of the arguments")
    void typedArguments(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, DOOR, PART);
        final String text = HEAD + "#include 'shop/module.xini'\n"
                + "a: int = ${ let price: float = 2.5; shop::levy(price, \"eu\") }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final LspDiagnostic shown = only(client, folder);

            assertThat(changed(client, folder, text, shown, "shop/module.xini")).isEqualTo(
                    "#xini 1.1\n#module shop\n#scripts allow\n#include 'rates.xini'\nscript {\n"
                            + "    pub fn tax(n: int) -> int = n;\n\n"
                            + "    pub fn levy(price: float, value: string) -> int = todo();\n}\n");
        }
    }

    @Test
    @DisplayName("a module file without a script block gets a new one behind its header")
    void newBlock(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, "#xini 1.1\n#module shop\n#scripts allow\n#include 'rates.xini'\nname = \"shop\"\n", PART);
        final String text = HEAD + "#include 'shop/module.xini'\na: int = ${ shop::levy(5) }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final LspDiagnostic shown = only(client, folder);

            assertThat(changed(client, folder, text, shown, "shop/module.xini")).isEqualTo(
                    "#xini 1.1\n#module shop\n#scripts allow\n#include 'rates.xini'\nscript {\n"
                            + "    pub fn levy(value: int) -> int = todo();\n}\nname = \"shop\"\n");
        }
    }

    @Test
    @DisplayName("a module file that runs no scripts leaves the function to the first part that does")
    void doorWithoutScripts(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, "#xini 1.1\n#module shop\n#include 'rates.xini'\nname = \"shop\"\n", PART);
        final String text = HEAD + "#include 'shop/module.xini'\na: int = ${ shop::levy(5) }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final LspDiagnostic shown = only(client, folder);

            assertThat(changed(client, folder, text, shown, "shop/rates.xini")).isEqualTo(
                    "#xini 1.1\n#module shop\n#scripts allow\nscript {\n"
                            + "    pub fn levy(value: int) -> int = todo();\n}\nrate = 1\n");
        }
    }

    @Test
    @DisplayName("a module whose files run no scripts and a module of the library get no change")
    void noChange(@NotNull @TempDir final Path folder) throws IOException {
        module(folder, "#xini 1.1\n#module shop\n#include 'rates.xini'\nname = \"shop\"\n",
                "#xini 1.1\n#module shop\nrate = 1\n");
        final String text = HEAD + "#include 'shop/module.xini'\na: int = ${ shop::levy(5) }\n";
        try (LspTestClient client = inFolder(folder, text)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(uri(folder)).diagnostics();

            assertThat(actions(client, folder, text, shown)).extracting(LspCodeAction::title)
                    .noneMatch(title -> title.startsWith("Create function"));
        }
        final String library = HEAD + "a: int = ${ clock::nwo() }\n";
        try (LspTestClient client = inFolder(folder, library)) {
            final List<LspDiagnostic> shown = client.awaitDiagnostics(uri(folder)).diagnostics();

            assertThat(shown).extracting(LspDiagnostic::message)
                    .anyMatch(message -> message.startsWith("cannot resolve function `nwo` in module `clock`"));
            assertThat(actions(client, folder, library, shown)).extracting(LspCodeAction::title)
                    .noneMatch(title -> title.startsWith("Create function"));
        }
    }

    /**
     * Writes the module {@code shop} into the folder.
     *
     * @param folder the folder
     * @param door the text of {@code shop/module.xini}
     * @param part the text of {@code shop/rates.xini}
     * @throws IOException if a file cannot be written
     */
    private static void module(@NotNull final Path folder, @NotNull final String door, @NotNull final String part)
            throws IOException {
        Files.createDirectories(folder.resolve("shop"));
        Files.writeString(folder.resolve("shop/module.xini"), door);
        Files.writeString(folder.resolve("shop/rates.xini"), part);
    }

    /**
     * Returns the one diagnostic of the document.
     *
     * @param client the client
     * @param folder the folder of the document
     * @return the diagnostic
     */
    @NotNull
    private static LspDiagnostic only(@NotNull final LspTestClient client, @NotNull final Path folder) {
        final List<LspDiagnostic> shown = client.awaitDiagnostics(uri(folder)).diagnostics();
        assertThat(shown).hasSize(1);
        return shown.getFirst();
    }

    /**
     * Applies the change for {@code levy} and returns the text of the file that it changes.
     *
     * @param client the client
     * @param folder the folder of the document
     * @param text the text of the document
     * @param shown the diagnostic of the call
     * @param file the file of the module that is changed, relative to the folder
     * @return the changed text of that file
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String changed(@NotNull final LspTestClient client, @NotNull final Path folder,
                                  @NotNull final String text, @NotNull final LspDiagnostic shown,
                                  @NotNull final String file) throws IOException {
        final LspCodeAction action = actions(client, folder, text, List.of(shown)).stream()
                .filter(one -> one.title().equals(LEVY)).findFirst().orElseThrow();
        final List<LspTextDocumentEdit> edits = Objects.requireNonNull(Objects.requireNonNull(action.edit(), "edit")
                .documentChanges(), "documentChanges");
        assertThat(edits).hasSize(1);
        assertThat(edits.getFirst().textDocument().uri()).isEqualTo(folder.resolve(file).toUri().toString());
        final String before = Files.readString(folder.resolve(file));
        final List<LspTextEdit> changes = new ArrayList<>(edits.getFirst().edits());
        changes.sort(Comparator.comparingInt((LspTextEdit change) -> offset(before, change.range().start()))
                .reversed());
        final StringBuilder after = new StringBuilder(before);
        for (final LspTextEdit change : changes) {
            after.replace(offset(before, change.range().start()), offset(before, change.range().end()),
                    change.newText());
        }
        return after.toString();
    }

    /**
     * Asks for the quick fixes of the whole document.
     *
     * @param client the client
     * @param folder the folder of the document
     * @param text the text of the document
     * @param shown the diagnostics that the editor shows
     * @return the actions in the order of the server
     */
    @NotNull
    private static List<LspCodeAction> actions(@NotNull final LspTestClient client, @NotNull final Path folder,
                                               @NotNull final String text, @NotNull final List<LspDiagnostic> shown) {
        final long lines = text.chars().filter(unit -> unit == '\n').count();
        final JsonValue answer = client.request("textDocument/codeAction", Json.parse("{\"textDocument\":{\"uri\":\""
                + uri(folder) + "\"},\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":" + lines
                + ",\"character\":0}},\"context\":{\"diagnostics\":"
                + Json.write(JsonCodecs.listOf(LspDiagnostic.CODEC).encode(shown)) + ",\"only\":[\"quickfix\"]}}"));
        return answer instanceof final JsonArray array
                ? array.elements().stream().map(LspCodeAction.CODEC::decode).toList() : List.of();
    }

    /**
     * Opens the document {@code a.xini} of a workspace folder.
     *
     * @param folder the folder
     * @param text the text of the document
     * @return the client of the server
     */
    @NotNull
    private static LspTestClient inFolder(@NotNull final Path folder, @NotNull final String text) {
        final LanguageServer.Builder server = XiniServer.builder(XiniLanguageFeatures.builder(
                XiniParseOptions.defaults()).codeActions(new XiniCodeActions(
                new ClosedIncludingTexts(Runnable::run, () -> 0L), () -> 0L, XiniDiagnostics.INSTANCE, line -> { }),
                Set.of(CodeActionKind.QUICK_FIX)).build());
        final LspTestClient client = LspTestClient.start(server, Duration.ofSeconds(20));
        client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(), null,
                null, List.of(new LspWorkspaceFolder(folder.toUri().toString(), "own"))));
        client.open(uri(folder), "xini", text);
        return client;
    }

    /**
     * Returns the address of the document.
     *
     * @param folder the folder of the document
     * @return the address of {@code a.xini} there
     */
    @NotNull
    private static String uri(@NotNull final Path folder) {
        return folder.resolve("a.xini").toUri().toString();
    }

    /**
     * Finds a position in a text.
     *
     * @param text the text
     * @param position the line and the character, from zero
     * @return the offset
     */
    private static int offset(@NotNull final String text, @NotNull final LspPosition position) {
        int start = 0;
        for (int line = 0; line < position.line(); line++) {
            start = text.indexOf('\n', start) + 1;
        }
        return start + position.character();
    }
}
