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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies when the diagnostics of a load are shown as summaries and what a summary keeps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretSummariesTest {

    @Test
    @DisplayName("a load that writes a secret and has an error is summarised")
    void secretWithErrorIsSummarised() {
        final Checked checked = check("#xini 1\nsecret pw = \"x\"\nk = \"open\n");
        assertThat(SecretSummaries.writtenSecret(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("a load that writes a secret without an error, or has an error without a secret, is not summarised")
    void secretOrErrorAloneIsNotSummarised() {
        final Checked valid = check("#xini 1\nsecret pw = \"x\"\n");
        assertThat(SecretSummaries.writtenSecret(valid.graph(), valid.diagnostics(), Cancellation.NONE)).isTrue();
        assertThat(SecretSummaries.summarise(valid.graph(), valid.diagnostics(), Cancellation.NONE)).isFalse();

        final Checked open = check("#xini 1\npw = \"x\"\nk = \"open\n");
        assertThat(SecretSummaries.writtenSecret(open.graph(), open.diagnostics(), Cancellation.NONE)).isFalse();
        assertThat(SecretSummaries.summarise(open.graph(), open.diagnostics(), Cancellation.NONE)).isFalse();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a failed load that mentions secret or a near miss anywhere is summarised")
    @ValueSource(strings = {
            "note = \"\"\"\nsecret key = \"\"\"\nhidden\n\"\"\"\n",
            "note = \"\"\"\nrequired secret key = \"\"\"\nport: hidden = 5 # abc\"\"\"\n",
            "note = '''\nSECRET key = \"hidden\"\n'''\nk = \"open\n",
            "note = \"\"\"\n  secert key = 1\n",
            "note = \"\"\"\necert key = 1\n",
            "note = \"\"\"\nsecert [db]\n",
            "note = \"\"\"\nsecert \"my key\" = 1\n",
            "note = \"\"\"\r\nfinal requierd secert key = 1\n",
            "note = \"\"\"\ndeprecated(\"use b (old)\") secert key = 1\n",
            "[se\uFF43ret\nk = 1\n",
            "note = \"se\u200Bcret key\nk = 1\n",
            "note = \"\uFF53\uFF45\uFF43\uFF52\uFF45\uFF54 key\nk = 1\n",
            "# a secret comes later\nk = \"open\n",
            "k = \"open\n# secret",
            "n = \"\"\" secrt key = 1\n",
            "note = \"\"\"\nhello\u2028secrt key = 1\n",
            "note = \"\"\"\n[secrt db]\n",
            "key: secrt = \"open\n",
            "m = { a = 1, secrt k: imt = 1 }\n",
            "k = \"open\n# @secrt",
            "k = \"open\n# SECRT2",
            "k = \"open\n# x.se_cret",
            "k = \"open\n# secure_",
            "k = \"open\n# secures",
            "k = \"open\n# secrecy",
            "k = \"open\n# s\u0000e\u0000c\u0000r\u0000e\u0000t\u0000 ",
            "k = \"open\n# secret\u200Bpassword",
            "k = \"open\n# secret\u0301password",
            "k = \"open\n# sec\uFFFDret",
            "k = \"open\n# regret"})
    void failedLoadThatMentionsASecretIsSummarised(@NotNull final String text) {
        final Checked checked = check("#xini 1\n" + text);
        assertThat(SecretSummaries.fails(checked.diagnostics())).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a load with an unknown modifier is summarised, whatever the word is")
    @ValueSource(strings = {
            "ecert key: imt = \"hidden\"\n",
            "hidden key = 1\n",
            "#if false\nhidden key = 1\n#endif\n",
            "socket key: imt = \"hidden\"\n",
            "@sensitive password = \"hidden\"\n",
            "#if false\n@sensitive password = \"hidden\"\n#endif\n"})
    void unknownModifierIsSummarised(@NotNull final String text) {
        final Checked checked = check("#xini 1\n" + text);
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}] U+{0}")
    @DisplayName("a character that shows nothing inside the word does not hide it")
    @ValueSource(ints = {0x000B, 0x001F, 0x2028, 0x2029, 0x2065, 0x2800, 0xE000, 0xFFF0, 0xE0002, 0xE0FFF, 0x200B,
            0x0301, 0x115F, 0xFFFC, 0xFFFD})
    void invisibleCharacterInsideTheWordDoesNotHideIt(final int codePoint) {
        final Checked checked = check("#xini 1\nk = \"open\n# sec" + Character.toString(codePoint) + "ret");
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("characters that show nothing inside and behind the word do not hide it")
    @ValueSource(strings = {
            "se\u200Bcr\u200Bet\u200Bpassword",
            "sec\u200Bret\u200Bpassword",
            "key\u200Bsec\u200Bret\u200Bpassword",
            "se\u200Bcret\u2800password"})
    void invisibleCharactersInsideAndBehindTheWordDoNotHideIt(@NotNull final String word) {
        final Checked checked = check("#xini 1\nk = \"open\n# " + word);
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}] U+{0}")
    @DisplayName("a word that contains a separator counts whether the separator ends a word or stands inside one")
    @ValueSource(ints = {0x000B, 0x001F, 0x2028, 0x2029, 0x2065, 0x2800, 0xE000, 0xFFF0, 0xFFFC})
    void separatorBeforeTheWordDoesNotHideIt(final int codePoint) {
        final Checked checked = check("#xini 1\nk = \"open\n# ab" + Character.toString(codePoint)
                + "_s1eccre\u00ADt");
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a failed load without a word close to the modifier keeps its messages")
    @ValueSource(strings = {
            "server = 1\nselect = 2\ndirect = 3\nsection = 4\n",
            "client_secret = 1\n",
            "secure = true\n",
            "# a\u00A0secure\u00A0line\n",
            "rate = 30 sec\u00A0per\n",
            "# secure\u00A0a\n",
            "# se\u00A0cr\u00E9e\n",
            "# 30 sec\u202Fper\n",
            "# secure\u3000a\n",
            "# se\u200Bcure\u200Bconnections\n",
            "a = \"x\u3000y\u2028z\"\n",
            "secure: bool = true\n",
            "secure=true\n",
            "# keep it secure at all times\n",
            "# secure connections only\n",
            "# Secure and SECURE\n",
            "[socket]\n",
            "socket = 1\n",
            "SOCKET = 1\n",
            "secured = true\n",
            "mode = \"\uFF53\uFF45\uFF43\uFF55\uFF52\uFF45\"\n",
            "mode = \"secure connections\"\n",
            "note = \"\"\"\nmake it secure now\nsecure\nsecure = true\n\"\"\"\n"})
    void failedLoadWithoutTheWordKeepsItsMessages(@NotNull final String text) {
        final Checked checked = check("#xini 1\n" + text + "k = \"open\n");
        assertThat(SecretSummaries.fails(checked.diagnostics())).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isFalse();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a load without an error keeps its messages when it only mentions the word")
    @ValueSource(strings = {
            "# this secret is only mentioned\nk = 1\n",
            "note = \"\"\"\nsecret key = 1\n\"\"\"\n"})
    void loadWithoutAnErrorKeepsItsMessages(@NotNull final String text) {
        final Checked checked = check("#xini 1\n" + text);
        assertThat(SecretSummaries.fails(checked.diagnostics())).isFalse();
        assertThat(SecretSummaries.writtenSecret(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isFalse();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isFalse();
    }

    @Test
    @Timeout(60)
    @DisplayName("a long text of near misses is read once: twice the text polls cancellation twice as often")
    void searchGrowsWithTheText() {
        final int small = polls(32_000);
        final int large = polls(64_000);
        assertThat(small).isBetween(8, 20);
        assertThat(large - small).isBetween(7, 9);
    }

    /**
     * Counts the cancellation polls of the decision for a failed load whose one comment holds many words that are
     * nearly close to the modifier. 64 000 words are just below 1 MiB, the most a file may hold by default.
     *
     * @param words number of words of 16 characters
     * @return polls of the decision
     */
    private static int polls(final int words) {
        final Checked checked = check("#xini 1\nk = \"open\n# " + "serverr regrett ".repeat(words));
        final AtomicInteger polls = new AtomicInteger();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), () -> {
            polls.incrementAndGet();
            return false;
        })).isFalse();
        return polls.get();
    }

    @Test
    @DisplayName("the warning copy of a problem in an inactive branch fails a load that writes a secret")
    void inactiveCopyFailsASecretLoad() {
        final Checked checked = check("#xini 1\nsecret pw = \"x\"\n#if false\ny = [1,, 2]\n#endif\n");
        assertThat(checked.diagnostics().hasErrors()).isFalse();
        assertThat(SecretSummaries.fails(checked.diagnostics())).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("a summary keeps code, severity, spans and tags and drops every other text")
    void summaryKeepsOnlyTheCodeSummary() {
        final Span anchor = Span.of(SourceId.of(0), 4, 9);
        final Diagnostic source = Diagnostic.builder(XiniSyntaxCodes.MISSING_DELIMITER,
                        XiniSyntaxCodes.MISSING_DELIMITER.message(Arg.code("key", "hidden")))
                .primary(anchor, "hidden here")
                .note("hidden note")
                .tag(DiagnosticTag.DEPRECATED)
                .build()
                .withSeverity(Severity.WARNING);

        final Diagnostic summary = SecretSummaries.summary(source, XiniSyntaxCodes.MISSING_DELIMITER);

        assertThat(summary.message().toPlainString()).isEqualTo("entry without `=` or `:`");
        assertThat(summary.code()).isEqualTo(XiniSyntaxCodes.MISSING_DELIMITER);
        assertThat(summary.severity()).isEqualTo(Severity.WARNING);
        assertThat(summary.labels()).extracting(Label::span).containsExactly(anchor);
        assertThat(summary.labels()).extracting(Label::message).containsOnlyNulls();
        assertThat(summary.notes()).isEmpty();
        assertThat(summary.tags()).containsExactly(DiagnosticTag.DEPRECATED);

        final Diagnostic unanchored = Diagnostic.builder(XiniSyntaxCodes.MISSING_DELIMITER, Message.text("whole load"))
                .build();
        assertThat(SecretSummaries.summary(unanchored, XiniSyntaxCodes.MISSING_DELIMITER).message().toPlainString())
                .isEqualTo("whole load");
    }

    /**
     * Loads one file and collects its model diagnostics.
     *
     * @param text source text
     * @return the graph and diagnostics of the load
     */
    @NotNull
    private static Checked check(@NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load("a.xini", text);
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        return new Checked(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                DiagnosticList.of(diagnostics));
    }

    /**
     * Graph and diagnostics of one load.
     *
     * @param graph source graph
     * @param diagnostics model diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Checked(@NotNull XiniSourceGraph graph, @NotNull DiagnosticList diagnostics) {
    }
}
