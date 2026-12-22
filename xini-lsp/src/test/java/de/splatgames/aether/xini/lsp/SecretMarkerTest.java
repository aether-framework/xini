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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspRelatedInformation;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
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
 * Verifies secret source values never appear in syntax feature output or diagnostic notifications.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class SecretMarkerTest {

    /**
     * Value marker that must remain absent from every observed output.
     */
    private static final String MARKER = "MARKER_7f3a";

    /**
     * Marker of the summary cases; no four characters of it in a row may appear in any message.
     */
    private static final String WINDOWED = "Qz7xVw9k";

    /**
     * Root document of the summary cases.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included document of the summary cases.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * Summary cases: the root text, optionally followed by the text of {@link #INCLUDED}. Each one writes a secret
     * and has an error. Without the {@code secret} modifier the cases from {@link #FIRST_CONTROL} on quote
     * {@link #WINDOWED}; the ones before it then have an unknown modifier, which is a summary as well.
     */
    @NotNull
    private static final List<List<String>> SUMMARY_CASES = List.of(
            List.of("#xini 1\nsecret k \"" + WINDOWED + "\"\n"),
            List.of("#xini 1\nsecret k = \"a\r" + WINDOWED + "\"\n"),
            List.of("#xini 1\n#include 'b.xini'\n[db]\npw = \"a\r" + WINDOWED + "\"\n", "#xini 1\nsecret [db]\n"),
            List.of("#xini 1\n#scripts allow\nsecret k = ${ " + WINDOWED + " }\n"),
            List.of("#xini 1\nsecret k: " + WINDOWED + " = 1\n"),
            List.of("#xini 1\n#include 'b.xini'\n[db]\npw: " + WINDOWED + " = 1\n", "#xini 1\nsecret [db]\n"));

    /**
     * Index of the first of the {@link #SUMMARY_CASES} that quotes the marker without {@code secret}.
     */
    private static final int FIRST_CONTROL = 3;

    /**
     * A computed value that reads a secret key and is not secret itself, which the script check reports with the
     * path of the secret.
     */
    private static final String DERIVED = "#xini 1\n#scripts allow\nsecret " + WINDOWED + " = \"x\"\n"
            + "r = ${ self." + WINDOWED + " }\n";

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
     * Verifies server diagnostic notifications remain value-free.
     */
    @Test
    @DisplayName("secret markers remain absent from diagnostic notifications")
    void secretMarkersRemainAbsentFromDiagnosticNotifications() {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            for (int index = 0; index < TEXTS.size(); index++) {
                final String uri = "file:///workspace/secret-" + index + ".xini";
                client.open(uri, "xini", TEXTS.get(index));
                final LspPublishDiagnosticsParams diagnostics = client.awaitDiagnostics(uri);
                assertThat(diagnostics.diagnostics()).extracting(diagnostic -> diagnostic.message())
                        .noneMatch(message -> message.contains(MARKER));
            }
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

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
     * Verifies that a check which writes a secret and fails publishes no part of any message about the secret.
     */
    @Test
    @DisplayName("a failed check that writes a secret publishes summaries only")
    void failedSecretChecksPublishSummariesOnly() {
        for (final List<String> files : SUMMARY_CASES) {
            assertThat(published(files)).as("published for %s", files)
                    .allSatisfy(SecretMarkerTest::assertNoWindow);
            assertThat(analysed(files)).as("analysed for %s", files)
                    .allSatisfy(SecretMarkerTest::assertNoWindow);
        }
    }

    /**
     * Verifies the oracle of the summary cases: without {@code secret} the same files quote the marker.
     */
    @Test
    @DisplayName("without secret the summary cases quote the marker")
    void summaryCasesQuoteTheMarkerWithoutSecret() {
        for (final List<String> files : SUMMARY_CASES.subList(FIRST_CONTROL, SUMMARY_CASES.size())) {
            final List<String> open = new ArrayList<>(files.size());
            for (final String text : files) {
                open.add(text.replace("secret ", ""));
            }
            assertThat(published(open)).as("published for %s", open).anyMatch(text -> text.contains(WINDOWED));
            assertThat(analysed(open)).as("analysed for %s", open).anyMatch(text -> text.contains(WINDOWED));
        }
    }

    /**
     * Verifies the oracle of every summary case: the diagnostics of the check itself, before any of them is reduced,
     * quote the marker.
     */
    @Test
    @DisplayName("before the summary rule every summary case quotes the marker")
    void summaryCasesQuoteTheMarkerBeforeTheSummaryRule() {
        for (final List<String> files : SUMMARY_CASES) {
            assertThat(unreduced(files)).as("raw diagnostics of %s", files)
                    .anyMatch(text -> text.contains(WINDOWED));
        }
    }

    /**
     * Verifies that the derived-from-secret error, which names the secret's path, is published as its summary.
     */
    @Test
    @DisplayName("the derived-from-secret error is published as its summary")
    void derivedFromSecretIsSummarised() {
        final List<String> files = List.of(DERIVED);
        assertThat(published(files)).allSatisfy(SecretMarkerTest::assertNoWindow)
                .contains("script that hides a secret it reads\n"
                        + "note: some messages are shortened, because this file may contain a secret");
        assertThat(analysed(files)).allSatisfy(SecretMarkerTest::assertNoWindow);

        final List<String> raw = new ArrayList<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics((context, diagnostics) -> {
                    final XiniEditorLoad load = XiniEditorLoad.open(context);
                    for (final Diagnostic diagnostic : load.evaluator().accumulated(
                            XiniScriptQueries.SCRIPT_CHECK, load.key(), Accumulator.DIAGNOSTICS)) {
                        raw.add(diagnostic.code() + " " + diagnostic.message().toPlainString());
                    }
                })
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, DERIVED, probing)) {
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)).isEmpty();
        }
        assertThat(raw).anyMatch(text -> text.startsWith("XINI2506 ") && text.contains(WINDOWED));
    }

    /**
     * Verifies that the lints of a secret computed value do not quote its identifiers, while the same lints of a value
     * that is not secret do.
     */
    @Test
    @DisplayName("the lints of a secret script show no identifier of it")
    void lintsOfASecretScriptAreMasked() {
        final List<String> secret = List.of("#xini 1\n#scripts allow\nsecret k = ${ let " + WINDOWED + " = 1; 2 }\n"
                + "secret m = ${ let " + WINDOWED + " = 1; let " + WINDOWED + " = \"x\"; " + WINDOWED + " }\n");
        final List<String> open = new ArrayList<>(secret.size());
        for (final String text : secret) {
            open.add(text.replace("secret ", ""));
        }
        assertThat(analysed(open)).anyMatch(text -> text.contains(WINDOWED));
        assertThat(published(open)).anyMatch(text -> text.contains(WINDOWED));
        assertThat(analysed(secret)).isNotEmpty().allSatisfy(SecretMarkerTest::assertNoWindow);
        assertThat(published(secret)).isNotEmpty().allSatisfy(SecretMarkerTest::assertNoWindow);
    }

    /**
     * Verifies that the summary rule counts the errors that the editor hides, as the library does.
     */
    @Test
    @DisplayName("a load whose only error is hidden is still summarised when it writes a secret")
    void hiddenErrorsStillTriggerTheSummaryRule() {
        final String text = "#xini 1\n#if NOPE\n#endif\nsecret " + WINDOWED + " = 1\n"
                + WINDOWED.toLowerCase(java.util.Locale.ROOT) + " = 2\n";
        final String open = text.replace("secret ", "");
        assertThat(analysed(List.of(open))).anyMatch(item -> item.contains(WINDOWED)
                || item.contains(WINDOWED.toLowerCase(java.util.Locale.ROOT)));
        assertThat(analysed(List.of(text))).allSatisfy(SecretMarkerTest::assertNoWindow);
        assertThat(published(List.of(text))).allSatisfy(SecretMarkerTest::assertNoWindow);
    }

    /**
     * Pins the rule that every open file is checked as its own root: a secret of the root does not reach the check
     * of an included file that is open, and does reach the check of the root.
     */
    @Test
    @DisplayName("a secret in the root summarises the included file's errors in the root's check only")
    void secretOfTheRootSummarisesOnlyTheRootsCheck() {
        final String root = "#xini 1\n#include 'b.xini'\nsecret other = 1\n";
        final String included = "#xini 1\nk: " + WINDOWED + " = 1\n";
        final MapFileLoader loader = new MapFileLoader().put(INCLUDED, included);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, root, XiniLanguageFeatures.create(), loader)) {
            final List<FileDiagnostic> viaRoot = fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE);
            assertThat(viaRoot).isNotEmpty();
            for (final FileDiagnostic item : viaRoot) {
                assertNoWindow(item.diagnostic().message().toPlainString());
                for (final Label label : item.diagnostic().labels()) {
                    assertThat(label.message() == null ? "" : label.message().toPlainString())
                            .satisfies(SecretMarkerTest::assertNoWindow);
                }
            }
            fixture.overlay(INCLUDED, included);
            final List<FileDiagnostic> own = fixture.analysis().diagnostics(fixture.file(INCLUDED), Cancellation.NONE);
            assertThat(own).extracting(item -> item.diagnostic().message().toPlainString())
                    .anyMatch(message -> message.contains(WINDOWED));
        }
    }

    /**
     * Checks the root of a case and returns the texts of the diagnostics as the check produces them, not as the editor
     * publishes them.
     *
     * @param files root text, optionally followed by the text of {@link #INCLUDED}
     * @return messages and label messages
     */
    @NotNull
    private static List<String> unreduced(@NotNull final List<String> files) {
        final MapFileLoader loader = new MapFileLoader();
        if (files.size() > 1) {
            loader.put(INCLUDED, files.get(1));
        }
        final List<String> texts = new ArrayList<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .diagnostics((context, diagnostics) -> {
                    final XiniEditorLoad load = XiniEditorLoad.open(context);
                    final List<Diagnostic> found = new ArrayList<>(load.evaluator().accumulated(
                            XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS));
                    found.addAll(load.evaluator().accumulated(
                            XiniScriptQueries.SCRIPT_CHECK, load.key(), Accumulator.DIAGNOSTICS));
                    for (final Diagnostic diagnostic : found) {
                        texts.add(diagnostic.message().toPlainString());
                        for (final Label label : diagnostic.labels()) {
                            final Message message = label.message();
                            texts.add(message == null ? "" : message.toPlainString());
                        }
                    }
                })
                .build();
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, files.getFirst(), probing, loader)) {
            assertThat(fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)).isEmpty();
        }
        return texts;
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

    /**
     * Fails when a text contains any four consecutive characters of {@link #WINDOWED}.
     *
     * @param text observed text
     */
    private static void assertNoWindow(@NotNull final String text) {
        for (int start = 0; start + 4 <= WINDOWED.length(); start++) {
            assertThat(text).doesNotContain(WINDOWED.substring(start, start + 4));
        }
    }
}
