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

import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedInclude.Outcome;
import de.splatgames.aether.xini.script.audit.AuditedInclude;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the file and include rows of the audit: modes, order, outcomes, completeness, symbol references and secret
 * paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditFilesTest {

    /**
     * Loads files through the host resolver of the tests, with every script granted.
     *
     * @param texts names and texts
     * @param root the root request
     * @param denied names that the policy refuses
     * @param unreadable names that cannot be read
     * @return the load
     */
    @NotNull
    private static AuditLoads host(@NotNull final Map<String, String> texts, @NotNull final String root,
                                   @NotNull final Set<String> denied, @NotNull final Set<String> unreadable) {
        return AuditLoads.of(new AuditLoads.HostResolver(texts, denied, unreadable), root,
                XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults());
    }

    /**
     * Loads one UTF-8 file with a host symbol {@code REGION} and a script ceiling.
     *
     * @param text the text
     * @param ceiling the script mode that the host grants at most
     * @return the load
     */
    @NotNull
    private static AuditLoads withRegion(@NotNull final String text, @NotNull final ScriptMode ceiling) {
        return AuditLoads.bytes(AuditLoads.utf8("root.xini", text), StandardCharsets.UTF_8,
                XiniSymbols.builder().define("REGION", "eu").build(), ScriptCeiling.of(ceiling),
                LoadLimits.defaults());
    }

    @Test
    @DisplayName("files come in load order with their modes, level and module, the root last")
    void listsFilesInLoadOrder() {
        final XiniAuditReport report = AuditLoads.bytes(AuditLoads.utf8(
                        "root.xini", "#xini 1\n#module app.main\n#scripts allow\n#include 'base.xini'\na = 1\n",
                        "base.xini", "#xini 1\nb = 1\n"), StandardCharsets.UTF_8, XiniSymbols.builder().build(),
                ScriptCeiling.of(ScriptMode.TEXT), LoadLimits.defaults()).audit();

        assertAll(
                () -> assertThat(report.files()).extracting(AuditedFile::resource, AuditedFile::rank)
                        .containsExactly(tuple(AuditLoads.id("base.xini"), 0), tuple(AuditLoads.id("root.xini"), 1)),
                () -> assertThat(report.files().get(1)).extracting(AuditedFile::level, AuditedFile::requested,
                                AuditedFile::requestWritten, AuditedFile::grant, AuditedFile::effective)
                        .containsExactly(XiniLevel.XINI, ScriptMode.ALLOW, true, ScriptMode.TEXT, ScriptMode.TEXT),
                () -> assertThat(String.valueOf(report.files().get(1).module())).isEqualTo("app.main"),
                () -> assertThat(report.files().get(0).module()).isNull(),
                () -> assertThat(report.files().get(0).requestWritten()).isFalse(),
                () -> assertThat(report.isComplete()).isTrue(),
                () -> assertThat(report.containsScripts()).isFalse());
    }

    @Test
    @DisplayName("a file included twice is entered once and shared once, with the directive's position")
    void entersThenShares() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#include 'b.xini'\n#include 'b.xini'\n", "b.xini", "#xini 1\nb = 1\n").audit();

        assertAll(
                () -> assertThat(report.includes()).extracting(AuditedInclude::offset, AuditedInclude::line,
                                AuditedInclude::column, AuditedInclude::outcome, AuditedInclude::target)
                        .containsExactly(tuple(8, 2, 1, Outcome.ENTERED, AuditLoads.id("b.xini")),
                                tuple(26, 3, 1, Outcome.SHARED, AuditLoads.id("b.xini"))),
                () -> assertThat(report.isComplete()).isTrue());
    }

    @Test
    @DisplayName("includes are ordered by the rank of the includer, then by the directive")
    void ordersIncludesByRankThenOffset() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#include 'a.xini'\n#include 'c.xini'\n",
                "a.xini", "#xini 1\n#include? 'x.xini'\n",
                "c.xini", "#xini 1\nc = 1\n").audit();

        assertThat(report.includes()).extracting(AuditedInclude::includer, AuditedInclude::written)
                .containsExactly(tuple(AuditLoads.id("a.xini"), "x.xini"),
                        tuple(AuditLoads.id("root.xini"), "a.xini"),
                        tuple(AuditLoads.id("root.xini"), "c.xini"));
    }

    @Test
    @DisplayName("a missing optional, a missing and a cyclic include have their own outcomes and no failure")
    void classifiesMissingAndCycle() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#include? 'none.xini'\n#include 'none.xini'\n#include 'b.xini'\n",
                "b.xini", "#xini 1\n#include 'root.xini'\n").audit();

        assertAll(
                () -> assertThat(report.includes()).extracting(AuditedInclude::written, AuditedInclude::optional,
                                AuditedInclude::outcome, AuditedInclude::failure)
                        .containsExactly(tuple("root.xini", false, Outcome.CYCLE, null),
                                tuple("none.xini", true, Outcome.MISSING_OPTIONAL, null),
                                tuple("none.xini", false, Outcome.MISSING, null),
                                tuple("b.xini", false, Outcome.ENTERED, null)),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @Test
    @DisplayName("an include that the path rules refuse is a failed row and the audit is not complete")
    void listsRefusedInclude() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#include 'ok.xini'\n#include ''\n#include? 'a//b.xini'\n"
                        + "#if false\n#include 'a//off.xini'\n#endif\n",
                "ok.xini", "#xini 1\nb = 1\n").audit();

        assertAll(
                () -> assertThat(report.includes()).extracting(AuditedInclude::written, AuditedInclude::line,
                                AuditedInclude::column, AuditedInclude::outcome, AuditedInclude::failure,
                                AuditedInclude::target)
                        .containsExactly(
                                tuple("ok.xini", 2, 1, Outcome.ENTERED, null, AuditLoads.id("ok.xini")),
                                tuple("", 3, 1, Outcome.FAILED, IncludeEdgeInfo.Failure.INVALID_REQUEST,
                                        null),
                                tuple("a//b.xini", 4, 1, Outcome.FAILED, IncludeEdgeInfo.Failure.INVALID_REQUEST,
                                        null)),
                () -> assertThat(report.includes()).extracting(AuditedInclude::optional)
                        .containsExactly(false, false, true),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @Test
    @DisplayName("a denied and an unreadable include are reported without the resolver's reason")
    void classifiesDeniedAndUnreadable() {
        final XiniAuditReport report = host(Map.of("root.xini", "#xini 1\n#include 'far.xini'\n#include 'bad.xini'\n"),
                "root.xini", Set.of("far.xini"), Set.of("bad.xini")).audit();

        assertAll(
                () -> assertThat(report.includes()).extracting(AuditedInclude::written, AuditedInclude::outcome,
                                AuditedInclude::failure)
                        .containsExactly(tuple("far.xini", Outcome.DENIED, null),
                                tuple("bad.xini", Outcome.FAILED, IncludeEdgeInfo.Failure.UNREADABLE)),
                () -> assertThat(report.includes().toString()).contains("bad.xini").doesNotContain("QZJVWK"),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @Test
    @DisplayName("a request with a backslash and an absolute request are shown as written")
    void showsRequestsAsWritten() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#include 'sub\\b.xini'\n#include '/abs.xini'\n",
                "abs.xini", "#xini 1\na = 1\n").audit();

        assertThat(report.includes()).extracting(AuditedInclude::written)
                .containsExactly("sub\\b.xini", "/abs.xini");
    }

    @Test
    @DisplayName("an include in a branch that is not taken is no row")
    void skipsInactiveIncludes() {
        final XiniAuditReport report = AuditLoads.files(
                "root.xini", "#xini 1\n#if false\n#include 'b.xini'\n#endif\n", "b.xini", "#xini 1\nb = 1\n").audit();

        assertAll(
                () -> assertThat(report.includes()).isEmpty(),
                () -> assertThat(report.files()).hasSize(1));
    }

    @Test
    @DisplayName("an unreadable root gives a report without files that is not complete")
    void auditsUnreadableRoot() {
        final XiniAuditReport report = host(Map.of(), "root.xini", Set.of(), Set.of("root.xini")).audit();

        assertAll(
                () -> assertThat(report.files()).isEmpty(),
                () -> assertThat(report.includes()).isEmpty(),
                () -> assertThat(report.secrets()).isEmpty(),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @Test
    @DisplayName("a file cut by the key limit is truncated and the report not complete")
    void marksTruncation() {
        final AuditLoads loads = AuditLoads.bytes(AuditLoads.utf8("root.xini", "#xini 1\na = 1\nb = 2\nc = 3\n"),
                StandardCharsets.UTF_8, XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.ALLOW),
                LoadLimits.defaults().withMaxKeys(2));
        final XiniAuditReport report = loads.audit();

        assertAll(
                () -> assertThat(report.files().getFirst().truncated()).isTrue(),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"deny", "text", "allow"})
    @DisplayName("a single symbol reference is a symbol reference in every script mode")
    void listsSymbolReferences(@NotNull final String mode) {
        final String header = "#xini 1\n#scripts " + mode + "\n";
        final AuditedFile file = withRegion(header + "server.region = ${REGION}\n", ScriptMode.ALLOW)
                .file("root.xini");

        assertAll(
                () -> assertThat(file.symbolReferences()).containsExactly(new AuditedFile.SymbolReference(
                        XiniPath.of("server", "region"), "REGION", header.length(), 3, 1)),
                () -> assertThat(file.symbols()).containsExactly(new AuditedFile.Symbol("REGION",
                        XiniSymbols.Origin.HOST, true, SymbolValue.ofString("eu"), false, false, true, false)),
                () -> assertThat(file.scripts()).isEmpty());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"${ REGION /* note */ }", "${ REGION + \"\" }"})
    @DisplayName("a computed value that is more than one symbol is no symbol reference")
    void refusesScriptsAsReferences(@NotNull final String value) {
        final AuditedFile file = withRegion(AuditLoads.ALLOW + "server.region = " + value + "\n", ScriptMode.ALLOW)
                .file("root.xini");

        assertThat(file.symbolReferences()).isEmpty();
    }

    @Test
    @DisplayName("a secret section header makes its keys secret")
    void listsSecretSection() {
        final AuditLoads loads = AuditLoads.files("root.xini",
                "#xini 1\nsecret [db]\npassword = \"x\"\nuser = \"u\"\n");

        assertAll(
                () -> assertThat(loads.file("root.xini").secrets())
                        .containsExactly(XiniPath.of("db", "password"), XiniPath.of("db", "user")),
                () -> assertThat(loads.audit().secrets())
                        .containsExactly(XiniPath.of("db", "password"), XiniPath.of("db", "user")));
    }

    @Test
    @DisplayName("a key marked secret by a section header of another file is secret in its own file")
    void listsKeyMarkedElsewhere() {
        final AuditLoads loads = AuditLoads.files("root.xini", "#xini 1\n#include 'base.xini'\nsecret [db]\n",
                "base.xini", "#xini 1\n[db]\nuser = \"u\"\n");

        assertAll(
                () -> assertThat(loads.file("base.xini").secrets()).containsExactly(XiniPath.of("db", "user")),
                () -> assertThat(loads.file("root.xini").secrets()).isEmpty());
    }

    @Test
    @DisplayName("a local secret and a secret that loses to a later file are both listed in their files")
    void listsLocalAndLosingSecrets() {
        final AuditLoads loads = AuditLoads.files("root.xini", "#xini 1\n#include 'base.xini'\nk = \"b\"\n",
                "base.xini", "#xini 1\nsecret k = \"a\"\nlocal secret own = \"o\"\nplain = 1\n");

        assertAll(
                () -> assertThat(loads.file("base.xini").secrets())
                        .containsExactly(XiniPath.of("k"), XiniPath.of("own")),
                () -> assertThat(loads.audit().secrets()).contains(XiniPath.of("k"), XiniPath.of("own"))
                        .doesNotContain(XiniPath.of("plain")));
    }

    @Test
    @DisplayName("no row holds a value, a source line or the reason of a failed include")
    void holdsNoValueLineOrFailureDetail() {
        final String marker = "QZJVWKZQ";
        final String root = """
                #xini 1
                #scripts allow
                #include 'base.xini'
                #include 'bad.xini'
                #define PASS "QZJVWKZQ"
                secret pw = ${PASS}
                #if HOSTSYM == "QZJVWKZQ"
                a = 1
                #endif
                shown = ${HOSTSYM}
                plain = "QZJVWKZQ!"
                script { fn g() -> string = "QZJVWKZQ"; }
                [app]
                secret token = ${ "QZJVWKZQ" }
                fn f() -> string = "QZJVWKZQ"
                """;
        final String base = """
                #xini 1
                secret k = "QZJVWKZQ"
                plain = "QZJVWKZQ"
                local secret own = "QZJVWKZQ"
                computed = ${ "QZJVWKZQ" }
                script { fn h() -> string = "QZJVWKZQ"; }
                """;
        final AuditLoads loads = AuditLoads.of(new AuditLoads.HostResolver(Map.of("root.xini", root,
                        "base.xini", base), Set.of(), Set.of("bad.xini")), "root.xini",
                XiniSymbols.builder().define("HOSTSYM", marker).build(), ScriptCeiling.of(ScriptMode.ALLOW),
                LoadLimits.defaults());
        final XiniAuditReport report = loads.audit();
        final StringBuilder rows = new StringBuilder(report.toString()).append(report.includes())
                .append(report.secrets()).append(report.scripts()).append(report.overrides());
        for (final AuditedFile file : report.files()) {
            rows.append(file).append(file.symbols()).append(file.symbolReferences()).append(file.secrets())
                    .append(file.externs()).append(file.capabilities());
        }
        final String text = rows.toString();
        final AuditedFile.Symbol host = loads.file("root.xini").symbols().stream()
                .filter(symbol -> symbol.name().equals("HOSTSYM")).findFirst().orElseThrow();

        assertAll(
                () -> assertThat(root + base).contains(marker),
                () -> assertThat(host.value()).isEqualTo(SymbolValue.ofString(marker)),
                () -> assertThat(loads.file("root.xini").symbols()).extracting(AuditedFile.Symbol::name,
                        AuditedFile.Symbol::masked).containsExactly(tuple("HOSTSYM", false), tuple("PASS", true)),
                () -> assertThat(text).contains("mem:/root.xini", "bad.xini", "pw", "own"),
                () -> assertThat(report.scripts()).extracting(AuditedScript::kind).containsExactly(
                        AuditedScript.Kind.COMPUTED, AuditedScript.Kind.SCRIPT_BLOCK,
                        AuditedScript.Kind.ITEM_FUNCTION, AuditedScript.Kind.COMPUTED, AuditedScript.Kind.FUNCTION),
                () -> assertThat(report.overrides()).extracting(AuditedOverride::path)
                        .containsExactly(XiniPath.of("plain")),
                () -> {
                    for (int start = 0; start + 4 <= marker.length(); start++) {
                        assertThat(text).doesNotContain(marker.substring(start, start + 4));
                    }
                },
                () -> {
                    for (final String line : (root + base).split("\n")) {
                        if (line.length() > 10) {
                            assertThat(text).doesNotContain(line);
                        }
                    }
                },
                () -> assertThat(text).doesNotContain("***", "disk"));
    }

    @Test
    @DisplayName("a file that is not in the graph of its load fails the row, it is not ranked first")
    void rejectsFileOutsideTheGraph() {
        final AuditLoads loads = AuditLoads.files("root.xini", "#xini 1\na = 1\n");

        assertThatThrownBy(() -> loads.evaluator().get(AuditQueries.AUDIT_FILE,
                new FileKey(loads.key(), AuditLoads.id("elsewhere.xini")))).hasStackTraceContaining("elsewhere.xini");
    }
}
