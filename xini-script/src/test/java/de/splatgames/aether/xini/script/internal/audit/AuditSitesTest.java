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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript.Kind;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the script sites that the audit lists in every script mode, and that {@code containsScripts()} agrees with
 * the model's count of script forms that will not run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditSitesTest {

    /**
     * Section sites, a secret section and sites in a branch that is not taken; the mode keyword follows the header.
     */
    private static final String SECTION_SITES = """
            [app]
            port = 8080
            total = ${ 1 + 2 }
            fn twice(x: int) -> int = x * 2
            mut fn bump() { }
            check positive = port > 0
            secret [vault]
            pin = ${ 7 }
            #if false
            hidden = ${ 2 }
            fn gone() -> int = 1
            #endif
            """;

    /**
     * A script block with a type, a method, a constant and a function.
     */
    private static final String BLOCK = """
            script {
              struct P { x: int }
              impl P { fn m(self) -> int = self.x; }
              const C: int = 1;
              fn f() -> int = 1;
            }
            """;

    /**
     * Pulls the number of forms out of the scripts-will-not-run warning.
     */
    private static final Pattern FORMS = Pattern.compile("^(\\d+) scripts? in this file");

    /**
     * Loads UTF-8 files with host symbols and every mode granted.
     *
     * @param symbols the host symbols
     * @param namesAndTexts names and texts in turn, the root first
     * @return the load
     */
    @NotNull
    private static AuditLoads load(@NotNull final XiniSymbols symbols, @NotNull final String... namesAndTexts) {
        return AuditLoads.bytes(AuditLoads.utf8(namesAndTexts), StandardCharsets.UTF_8, symbols,
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults());
    }

    /**
     * Returns the header of a file that requests a mode.
     *
     * @param mode the requested mode
     * @return the header
     */
    @NotNull
    private static String header(@NotNull final ScriptMode mode) {
        return "#xini 1\n#scripts " + mode.keyword() + "\n";
    }

    /**
     * Creates a row without analysed content.
     *
     * @param kind the kind
     * @param path the path, or {@code null}
     * @param owner the owner, or {@code null}
     * @param name the name, or {@code null}
     * @param offset the offset
     * @param line the line
     * @param column the column
     * @param mode the effective mode
     * @param analysed whether the file is analysed
     * @param secret whether the site is secret
     * @return the row
     */
    @NotNull
    private static AuditedScript row(@NotNull final Kind kind, @Nullable final String path,
                                     @Nullable final String owner, @Nullable final String name, final int offset,
                                     final int line, final int column, @NotNull final ScriptMode mode,
                                     final boolean analysed, final boolean secret) {
        return new AuditedScript(AuditLoads.id("root.xini"), kind, path == null ? null : XiniPath.parse(path),
                owner, name, offset, line, column, mode, analysed, secret, List.of(), List.of(), List.of(),
                List.of(), AuditedScript.Effects.NONE);
    }

    /**
     * Sums the form counts of the scripts-will-not-run warnings of every file of a load.
     *
     * @param loads the load
     * @param report its audit
     * @return the total, zero without a warning
     */
    private static int warnedForms(@NotNull final AuditLoads loads, @NotNull final XiniAuditReport report) {
        int total = 0;
        for (final AuditedFile file : report.files()) {
            final FileKey key = new FileKey(loads.key(), file.resource());
            loads.evaluator().get(XiniModelQueries.FILE_ENTRIES, key);
            for (final Diagnostic diagnostic : loads.evaluator().accumulated(XiniModelQueries.FILE_ENTRIES, key,
                    Accumulator.DIAGNOSTICS)) {
                if (diagnostic.code().id().equals("XINI2015")) {
                    final Matcher matcher = FORMS.matcher(diagnostic.message().toPlainString());
                    assertThat(matcher.find()).as("form count in the warning").isTrue();
                    total += Integer.parseInt(matcher.group(1));
                }
            }
        }
        return total;
    }

    @ParameterizedTest
    @EnumSource(ScriptMode.class)
    @DisplayName("computed values, functions and checks give the same rows and positions in every mode")
    void listsSectionSitesInEveryMode(@NotNull final ScriptMode mode) {
        final int shift = mode == ScriptMode.ALLOW ? 1 : 0;
        final boolean analysed = mode == ScriptMode.ALLOW;
        final XiniAuditReport report = load(XiniSymbols.builder().build(),
                "root.xini", header(mode) + SECTION_SITES).audit();

        assertAll(
                () -> assertThat(report.scripts()).containsExactly(
                        row(Kind.COMPUTED, "app.total", null, null, 40 + shift, 5, 1, mode, analysed, false),
                        row(Kind.FUNCTION, "app.twice", null, null, 59 + shift, 6, 1, mode, analysed, false),
                        row(Kind.MUT_FUNCTION, "app.bump", null, null, 91 + shift, 7, 1, mode, analysed, false),
                        row(Kind.CHECK, "app.positive", null, null, 109 + shift, 8, 1, mode, analysed, false),
                        row(Kind.COMPUTED, "vault.pin", null, null, 150 + shift, 10, 1, mode, analysed, true)),
                () -> assertThat(report.files().getFirst().scripts()).isEqualTo(report.scripts()),
                () -> assertThat(report.containsScripts()).isTrue());
    }

    @ParameterizedTest
    @EnumSource(value = ScriptMode.class, names = {"DENY", "TEXT"})
    @DisplayName("a script block of a file that is not analysed is one site")
    void listsScriptBlockOfUnanalysedFile(@NotNull final ScriptMode mode) {
        final XiniAuditReport report = load(XiniSymbols.builder().build(), "root.xini", header(mode) + BLOCK).audit();

        assertThat(report.scripts()).containsExactly(
                row(Kind.SCRIPT_BLOCK, null, null, null, 22, 3, 1, mode, false, false));
    }

    @Test
    @DisplayName("an analysed script block lists its functions and methods, not its types and constants")
    void listsItemsOfAnalysedFile() {
        final XiniAuditReport report = load(XiniSymbols.builder().build(),
                "root.xini", header(ScriptMode.ALLOW) + BLOCK).audit();

        assertThat(report.scripts()).containsExactly(
                row(Kind.METHOD, null, "P", "m", 65, 5, 12, ScriptMode.ALLOW, true, false),
                row(Kind.ITEM_FUNCTION, null, null, "f", 117, 7, 3, ScriptMode.ALLOW, true, false));
    }

    @Test
    @DisplayName("a script block in a branch that is not taken is no site")
    void skipsInactiveScriptBlock() {
        final XiniAuditReport report = load(XiniSymbols.builder().build(),
                "root.xini", header(ScriptMode.DENY) + "#if false\n" + BLOCK + "#endif\n").audit();

        assertThat(report.containsScripts()).isFalse();
    }

    @Test
    @DisplayName("a file of data, symbol references and unit declarations contains no scripts")
    void dataFileContainsNoScripts() {
        final String body = """
                unit Ticks { t = 1 }
                [server]
                region = ${REGION}
                timeout: Ticks = 60t
                name = "edge"
                """;
        final XiniSymbols symbols = XiniSymbols.builder().define("REGION", "eu").build();
        for (final ScriptMode mode : ScriptMode.values()) {
            final AuditLoads loads = load(symbols, "root.xini", header(mode) + body);
            final XiniAuditReport report = loads.audit();

            assertAll(
                    () -> assertThat(report.containsScripts()).as(mode.keyword()).isFalse(),
                    () -> assertThat(warnedForms(loads, report)).as(mode.keyword()).isZero());
        }
    }

    @Test
    @DisplayName("containsScripts() agrees with the model's count of forms that will not run in deny files")
    void agreesWithScriptsWillNotRunWarning() {
        final XiniSymbols symbols = XiniSymbols.builder().define("REGION", "eu").build();
        final String deny = header(ScriptMode.DENY);
        final List<AuditLoads> fixtures = List.of(
                load(symbols, "root.xini", deny + SECTION_SITES),
                load(symbols, "root.xini", deny + BLOCK),
                load(symbols, "root.xini", deny + "region = ${REGION}\nlater = ${UNDEFINED}\n"),
                load(symbols, "root.xini", deny + "#include 'base.xini'\nx = ${ REGION + \"\" }\n" + BLOCK,
                        "base.xini", deny + "[s]\ndup = ${ 1 }\ndup = ${ 2 }\nfn f() -> int = 1\n"),
                load(symbols, "root.xini", deny + "a = 1\n#if false\nb = ${ 1 }\n#endif\n"));
        final int[] expected = {5, 1, 1, 5, 0};
        for (int index = 0; index < fixtures.size(); index++) {
            final AuditLoads loads = fixtures.get(index);
            final XiniAuditReport report = loads.audit();
            final int warned = warnedForms(loads, report);

            assertAll("fixture " + index,
                    () -> assertThat(report.scripts()).hasSize(warned),
                    () -> assertThat(report.containsScripts()).isEqualTo(warned > 0));
            assertThat(warned).as("fixture %d", index).isEqualTo(expected[index]);
        }
    }

    @Test
    @DisplayName("rows of an included file carry that file and its own mode")
    void rowsCarryTheirFile() {
        final XiniAuditReport report = load(XiniSymbols.builder().build(),
                "root.xini", header(ScriptMode.ALLOW) + "#include 'base.xini'\n",
                "base.xini", header(ScriptMode.TEXT) + "v = ${ 1 }\n").audit();
        final ResourceId base = AuditLoads.id("base.xini");

        assertThat(report.scripts()).containsExactly(new AuditedScript(base, Kind.COMPUTED, XiniPath.parse("v"),
                null, null, 22, 3, 1, ScriptMode.TEXT, false, false, List.of(), List.of(), List.of(), List.of(),
                AuditedScript.Effects.NONE));
    }
}
