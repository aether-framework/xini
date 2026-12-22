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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which unknown types keep their text in a load that contains a secret, and what is shown of them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeptTypesTest {

    /**
     * Section with a secret that every file of these tests has.
     */
    @NotNull
    private static final String SECRET = "[db]\nsecret password = \"Hunter2\"\n";

    @Test
    @DisplayName("only the reviewed codes can keep their text")
    void codesEqualTheReviewedList() {
        assertThat(KeptTypes.CODES).containsExactly(XiniTypeCodes.UNKNOWN_TYPE);
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("the masked line shows the head of the entry and nothing else")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, quoteCharacter = '`', value = {
            "port: Portt = 5432|port: Portt = ***|6",
            "  port:  Portt  =  5432  |  port:  Portt  =  ***|9",
            "port: Portt = \"a b\" # Hunter2|port: Portt = ***|6",
            "deprecated(\"Hunter2\") port: Portt = 5|deprecated*** port: Portt = ***|0",
            "final port: Portt = 5|final port: Portt = ***|12",
            "port: Portt = [1, 2]|port: Portt = ***|6"})
    void maskedLineShowsTheHead(@NotNull final String line, @NotNull final String masked, final int column) {
        final String head = "#xini 1\n" + SECRET + "[web]\n";
        final CheckedLoad load = CheckedLoad.of(head + line + "\n");
        final SecretJudge judge = load.judge();
        assertThat(judge.kept()).hasSize(1);
        final SecretJudge.Shown shown = onlyType(load);
        assertThat(shown.kept()).isTrue();
        assertThat(shown.diagnostic().message().toPlainString()).isEqualTo("unknown type `Portt`");
        assertThat(shown.diagnostic().anchorSpan().start() - head.length()).isEqualTo(column);
        assertThat(shown.line().text()).isEqualTo(masked);
        assertThat(shown.line().text().substring(shown.line().start(), shown.line().end())).isEqualTo("Portt");
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("an entry that is incomplete or near a secret stays a summary")
    @ValueSource(strings = {
            "[web]\ntoken: Hunter2\n",
            "[web]\ntoken: aGVsbG8=\n",
            "[web]\ntoken: Hunter2= 5\n",
            "[web]\ntoken: Hunter2 =\n",
            "[web]\ntoken: Hunter2 = \"\"\"\na\n\"\"\"\n",
            "[web]\ntoken: Hunter2 = \"\"\n",
            "[web]\ntoken: Hunter2 = ''\n",
            "[web]\ntoken: Hunter2 = \"\" # note\n",
            "[web]\ntoken: Hunter2 = {}\n",
            "[web]\ntoken: Hunter2 = { } # note\n",
            "[web]\ntoken: Hunter2 = []\n",
            "[web]\ntoken: Hunter2 = # note\n",
            "[web]\ntoken: Hunter2 = #note\n",
            "[web]\ntoken: Hunter2 = ; note\n",
            "[web]\ntoken: Hunter2 = \\\n",
            "[web]\ntoken: Hunter2 = = 1\n",
            "[web]\ntoken: Hunter2 == 1\n",
            "[db]\nport: Hunter2 = 5\n",
            "[DB]\nport: Hunter2 = 5\n",
            "[db.web]\nport: Hunter2 = 5\n",
            "[a]\nsecret b.c.d = 1\n[a.b]\nport: Hunter2 = 5\n",
            "[a]\nsecret b.c.d = 1\n[a]\nport: Hunter2 = 5\n",
            "[secret web]\n[web.port]\nport: Hunter2 = 5\n",
            "[web]\nport: Hunter2 = 5\nx = \"open\n",
            "[web]\nport: Hunter2 = 5\nmagic k = 1\n",
            "[web]\nport: Hunter2 = 5\n# the secret\n",
            "[web]\n#if false\nport: Hunter2 = 5\n#endif\n"})
    void doubtfulEntryStaysASummary(@NotNull final String text) {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + SECRET + text);
        final SecretJudge judge = load.judge();
        for (final Diagnostic diagnostic : load.diagnostics()) {
            final SecretJudge.Shown shown = judge.project(diagnostic, diagnostic.code());
            assertThat(shown.diagnostic().toString()).doesNotContain("Hunter2").doesNotContain("aGVsbG8");
            assertThat(shown.line()).isNull();
        }
        assertThat(judge.kept()).isEmpty();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a secret function protects its section like a secret key")
    @ValueSource(strings = {
            "[a]\nsecret fn f() -> string { return \"x\" }\nuser: Hunter2 = 5\n",
            "[a]\nuser: Hunter2 = 5\nsecret fn f() -> string { return \"x\" }\n",
            "[a]\nsecret fn f() -> string { return \"x\" }\n[A.b]\nuser: Hunter2 = 5\n",
            "[a.b]\nsecret fn f() -> string { return \"x\" }\n[a]\nuser: Hunter2 = 5\n",
            "[a]\n#if false\nsecret fn f() -> string { return \"x\" }\n#endif\nuser: Hunter2 = 5\n",
            "[a]\n#if false\n[b]\nk = 1\n#endif\n[a]\nsecret fn f() -> string { return \"x\" }\nuser: Hunter2 = 5\n",
            "secret fn f() -> string { return \"x\" }\nuser: Hunter2 = 5\n",
            "secret fn f() -> string { return \"x\" }\n[f]\nuser: Hunter2 = 5\n"})
    void secretFunctionProtectsItsSection(@NotNull final String text) {
        final CheckedLoad load = CheckedLoad.of(ModelLoads.load(CheckedLoad.ROOT,
                "#xini 1\n#scripts allow\n" + text + "[web]\nport: Portt = 5\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))));
        assertThat(load.judge().kept()).extracting(shown -> shown.line().text()).containsExactly("port: Portt = ***");
    }

    @Test
    @DisplayName("a secret in another file protects its section in every file")
    void secretInAnotherFileProtectsTheSection() {
        final CheckedLoad load = CheckedLoad.of(Map.of(CheckedLoad.ROOT,
                "#xini 1\n#include 'b.xini'\n[db]\nport: Hunter2 = 5\n[web]\nport: Portt = 5\n",
                "b.xini", "#xini 1\n" + SECRET));
        assertThat(load.judge().kept()).extracting(shown -> shown.line().text()).containsExactly("port: Portt = ***");
    }

    @Test
    @DisplayName("a secret in front of the first header protects only that part")
    void secretWithoutASectionProtectsTheTop() {
        final CheckedLoad load = CheckedLoad.of(
                "#xini 1\nsecret k = 1\nport: Hunter2 = 5\n[web]\nport: Portt = 5\n");
        assertThat(load.judge().kept()).extracting(shown -> shown.line().text()).containsExactly("port: Portt = ***");
    }

    @Test
    @DisplayName("nothing keeps its text when the load stopped at a limit, a file is missing or a branch has a problem")
    void stoppedLoadKeepsNothing() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + SECRET + "[web]\nport: Portt = 5\n");
        assertThat(load.judge().kept()).hasSize(1);
        for (final DiagnosticCode code : List.of(XiniPreprocessCodes.INACTIVE_BRANCH, XiniIncludeCodes.TOO_MANY_FILES,
                XiniIncludeCodes.INCLUDE_NOT_FOUND)) {
            final List<Diagnostic> found = new ArrayList<>(load.diagnostics().all());
            found.add(Diagnostic.builder(code, Message.text("stopped")).build());
            assertThat(load.judge(DiagnosticList.of(found), Cancellation.NONE).kept()).as(code.id()).isEmpty();
        }
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("a warning about text that the parser understood keeps the message")
    @CsvSource(delimiter = '|', value = {
            "XINI0005|[db]~secret password = 1~[web]~port: Portt = 5~",
            "XINI0028|#xini 1~[db]~secret password = 1~[web]~k = # note~port: Portt = 5~",
            "XINI2015|#xini 1~[db]~secret password = 1~[web]~k = ${1 + 1}~port: Portt = 5~"})
    void harmlessWarningKeepsTheMessage(@NotNull final String code, @NotNull final String text) {
        final CheckedLoad load = CheckedLoad.of(text.replace('~', '\n'));
        assertThat(load.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).contains(code);
        assertThat(load.judge().kept()).extracting(shown -> shown.line().text()).containsExactly("port: Portt = ***");
    }

    @Test
    @DisplayName("every other warning of the parser counts as an error")
    void doubtfulWarningKeepsNothing() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + SECRET + "[web]\nport: Portt = 5\n");
        final List<String> kept = new ArrayList<>();
        final List<DiagnosticCode> codes = Stream.<DiagnosticCode[]>of(XiniSyntaxCodes.values(),
                XiniDirectiveCodes.values(), XiniDocSyntaxCodes.values(), XiniModifierSyntaxCodes.values(),
                XiniPathSyntaxCodes.values(), XiniPreprocessSyntaxCodes.values(), XiniScriptSyntaxCodes.values(),
                XiniTypeSyntaxCodes.values(), XiniValueSyntaxCodes.values()).flatMap(Stream::of).toList();
        for (final DiagnosticCode code : codes) {
            final List<Diagnostic> found = new ArrayList<>(load.diagnostics().all());
            found.add(Diagnostic.builder(code, Message.text("other")).build().withSeverity(Severity.WARNING));
            if (!load.judge(DiagnosticList.of(found), Cancellation.NONE).kept().isEmpty()) {
                kept.add(code.id());
            }
        }
        assertThat(kept).containsExactlyInAnyOrder("XINI0005", "XINI0028", "XINI2015");
    }

    @Test
    @DisplayName("a similar type of the language is named, one of the file is not")
    void onlyLibraryTypesAreNamed() {
        assertThat(helps("[web]\nport: imt = 5\n")).containsExactly("did you mean `int`?");
        assertThat(helps("unit Hunter2 { t = 1, sec = 20t }\n[web]\nport: Hunter3 = 5\n")).isEmpty();
    }

    /**
     * Returns the help of the only unknown type of a load that keeps its text.
     *
     * @param text text in front of the section with the secret
     * @return texts of its notes
     */
    @NotNull
    private static List<String> helps(@NotNull final String text) {
        final SecretJudge.Shown shown = onlyType(CheckedLoad.of("#xini 1\n" + text + SECRET));
        assertThat(shown.kept()).isTrue();
        return shown.diagnostic().notes().stream().map(note -> note.message().toPlainString()).toList();
    }

    /**
     * Returns the safe form of the first unknown type of a load.
     *
     * @param load failed load
     * @return what a view shows of it
     */
    @NotNull
    private static SecretJudge.Shown onlyType(@NotNull final CheckedLoad load) {
        for (final Diagnostic diagnostic : load.diagnostics()) {
            if (XiniTypeCodes.UNKNOWN_TYPE.equals(diagnostic.code())) {
                return load.judge().project(diagnostic, diagnostic.code());
            }
        }
        throw new AssertionError("no unknown type: " + load.diagnostics());
    }
}
