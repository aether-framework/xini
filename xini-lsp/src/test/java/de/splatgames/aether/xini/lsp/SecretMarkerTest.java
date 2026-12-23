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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies what of a file with a secret the server shows: its diagnostics in full, its structure without values, and
 * nothing of it in the log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class SecretMarkerTest {

    /**
     * Value marker of the cases.
     */
    private static final String MARKER = "MARKER_7f3a";

    /**
     * Root document of the cases.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the cases.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Cases that write a secret and have a message that quotes {@link #MARKER}: the root text, optionally followed by
     * the text of {@link #INCLUDED}.
     */
    @NotNull
    private static final List<List<String>> QUOTING_CASES = List.of(
            List.of("#xini 1\n#scripts allow\nsecret k = ${ " + MARKER + " }\n"),
            List.of("#xini 1\nsecret k: " + MARKER + " = 1\n"),
            List.of("#xini 1\n#include 'b.xini'\n[db]\npw: " + MARKER + " = 1\n", "#xini 1\nsecret [db]\n"),
            List.of("#xini 1\n[secret]\nsecret password " + MARKER + "\n"),
            List.of("#xini 1\n#scripts allow\nsecret " + MARKER + " = \"x\"\nr = ${ self." + MARKER + " }\n"));

    /**
     * Secret value forms spanning recovery, also in an inactive branch, text blocks, computed values and collections.
     */
    @NotNull
    private static final List<String> TEXTS = List.of(
            "#xini 1\n[secret]\nsecret pw = \"" + MARKER,
            "#xini 1\n[secret]\nsecret pw = \"\"\"\n" + MARKER + "\n\"\"\"\nbroken = \"",
            "#xini 1\n[secret]\nsecret pw = ${ \"" + MARKER + "\" }\nbroken = \"",
            "#xini 1\n[secret]\nsecret pw = [\"" + MARKER + "\"]\nbroken = \"",
            "#xini 1\n[secret]\nsecret password " + MARKER + "\n",
            "#xini 1\n#if false\nsecret password " + MARKER + "\n#endif\n");

    /**
     * Verifies direct analysis symbols and folding summaries remain value-free for every secret form.
     */
    @Test
    @DisplayName("secret markers remain absent from analysis structure")
    void secretMarkersRemainAbsentFromAnalysisStructure() {
        for (int index = 0; index < TEXTS.size(); index++) {
            try (XiniAnalysis fixture = XiniAnalysis.open(
                    "file:///analysis-secret-" + index + ".xini", TEXTS.get(index))) {
                final List<DocumentSymbol> roots = fixture.analysis().symbols(fixture.file(), Cancellation.NONE);
                final ArrayDeque<DocumentSymbol> pending = new ArrayDeque<>(roots);
                while (!pending.isEmpty()) {
                    final DocumentSymbol symbol = pending.removeFirst();
                    assertThat(symbol.name()).doesNotContain(MARKER);
                    assertThat(symbol.detail()).isNull();
                    pending.addAll(symbol.children());
                }
                assertThat(fixture.analysis().folding(fixture.file(), Cancellation.NONE))
                        .allMatch(range -> range.collapsedText() == null);
            }
        }
    }

    /**
     * Verifies that the editor shows the messages of a file with a secret in full.
     */
    @Test
    @DisplayName("diagnostics of a file with a secret are published in full")
    void diagnosticsOfASecretFileAreShownInFull() {
        for (final List<String> files : QUOTING_CASES) {
            assertThat(analysed(files)).as("analysed for %s", files).anyMatch(text -> text.contains(MARKER));
            assertThat(published(files)).as("published for %s", files).anyMatch(text -> text.contains(MARKER));
        }
    }

    /**
     * Verifies that the server sends no part of a secret file but its diagnostics to the client on its own: nothing of
     * it reaches the log of the client.
     */
    @Test
    @DisplayName("the log of the server holds no value of a secret file")
    void logHoldsNoValueOfASecretFile() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            final List<String> texts = new ArrayList<>(TEXTS);
            QUOTING_CASES.stream().filter(files -> files.size() == 1).forEach(files -> texts.add(files.getFirst()));
            for (int index = 0; index < texts.size(); index++) {
                final String uri = "file:///workspace/secret-" + index + ".xini";
                client.open(uri, "xini", texts.get(index));
                client.awaitDiagnostics(uri);
            }
            assertThat(client.notifications())
                    .filteredOn(notification -> !"textDocument/publishDiagnostics".equals(notification.method()))
                    .allSatisfy(notification -> assertThat(notification.toString()).doesNotContain(MARKER));
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Verifies that the lints of a secret computed value do not quote its identifiers, while the same lints of a value
     * that is not secret do.
     */
    @Test
    @DisplayName("the lints of a secret script show no identifier of it")
    void lintsOfASecretScriptAreMasked() {
        final List<String> secret = List.of("#xini 1\n#scripts allow\nsecret k = ${ let " + MARKER + " = 1; 2 }\n"
                + "secret m = ${ let " + MARKER + " = 1; let " + MARKER + " = \"x\"; " + MARKER + " }\n");
        final List<String> open = new ArrayList<>(secret.size());
        for (final String text : secret) {
            open.add(text.replace("secret ", ""));
        }
        assertThat(analysed(open)).anyMatch(text -> text.contains(MARKER));
        assertThat(published(open)).anyMatch(text -> text.contains(MARKER));
        assertThat(analysed(secret)).isNotEmpty().allSatisfy(text -> assertThat(text).doesNotContain(MARKER));
        assertThat(published(secret)).isNotEmpty().allSatisfy(text -> assertThat(text).doesNotContain(MARKER));
    }

    /**
     * Opens the files of a case in a fresh server and returns every message of the published diagnostics.
     *
     * @param files root text, optionally followed by the text of {@link #INCLUDED}
     * @return diagnostic and related-information messages published for the root
     */
    @NotNull
    private static List<String> published(@NotNull final List<String> files) {
        final List<String> messages = new ArrayList<>();
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            if (files.size() > 1) {
                client.open(INCLUDED, "xini", files.get(1));
            }
            client.open(ROOT, "xini", files.getFirst());
            collect(client.awaitDiagnostics(ROOT), messages);
            assertThat(client.shutdownAndExit()).isZero();
        }
        return messages;
    }

    /**
     * Adds the messages of one notification.
     *
     * @param params published diagnostics
     * @param messages destination
     */
    private static void collect(@NotNull final LspPublishDiagnosticsParams params,
                                @NotNull final List<String> messages) {
        for (final LspDiagnostic diagnostic : params.diagnostics()) {
            messages.add(diagnostic.message());
            for (final LspRelatedInformation related : diagnostic.relatedInformation()) {
                messages.add(related.message());
            }
        }
    }

    /**
     * Checks the root of a case on the host and returns every text of its diagnostics in every file.
     *
     * @param files root text, optionally followed by the text of {@link #INCLUDED}
     * @return messages, label messages and note messages
     */
    @NotNull
    private static List<String> analysed(@NotNull final List<String> files) {
        final MapFileLoader loader = new MapFileLoader();
        if (files.size() > 1) {
            loader.put(INCLUDED, files.get(1));
        }
        final List<String> texts = new ArrayList<>();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, files.getFirst(), XiniLanguageFeatures.create(), loader)) {
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                texts.add(item.diagnostic().message().toPlainString());
                for (final Label label : item.diagnostic().labels()) {
                    final Message message = label.message();
                    if (message != null) {
                        texts.add(message.toPlainString());
                    }
                }
                for (final Note note : item.diagnostic().notes()) {
                    texts.add(note.message().toPlainString());
                }
            }
        }
        return texts;
    }
}
