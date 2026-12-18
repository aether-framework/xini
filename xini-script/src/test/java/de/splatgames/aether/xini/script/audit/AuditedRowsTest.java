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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.ContentHash;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the contracts of the audit rows: refused input, copied lists and equality by value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditedRowsTest {

    /**
     * A file identity.
     */
    private static final ResourceId FILE = ResourceId.parse("mem:/a.xini");
    /**
     * Another file identity.
     */
    private static final ResourceId OTHER = ResourceId.parse("mem:/b.xini");

    /**
     * Creates a script row.
     *
     * @param kind the kind
     * @param hosts the host functions
     * @return the row
     */
    @NotNull
    private static AuditedScript script(@NotNull final AuditedScript.Kind kind, @NotNull final List<String> hosts) {
        return new AuditedScript(FILE, kind, XiniPath.of("a"), null, null, 8, 2, 1, ScriptMode.ALLOW, true, false,
                hosts, List.of("clock"), List.of(XiniPath.of("b")), List.of("REGION"), AuditedScript.Effects.NONE);
    }

    /**
     * Creates a file row.
     *
     * @param secrets the secret paths
     * @param scripts the script rows
     * @param truncated whether the file is truncated
     * @return the row
     */
    @NotNull
    private static AuditedFile file(@NotNull final List<XiniPath> secrets, @NotNull final List<AuditedScript> scripts,
                                    final boolean truncated) {
        return new AuditedFile(FILE, 0, XiniLevel.XINI, ModuleName.of("app.main"), ScriptMode.ALLOW, true,
                ScriptMode.TEXT, ScriptMode.TEXT, ContentHash.of(new byte[] {1}), true, List.of(), List.of("clock"),
                List.of(new AuditedFile.Symbol("A", XiniSymbols.Origin.HOST, true, SymbolValue.ofLong(1), false, true,
                        false, false)), List.of(new AuditedFile.SymbolReference(XiniPath.of("k"), "A", 8, 2, 1)),
                secrets, scripts, truncated);
    }

    /**
     * Creates an include row.
     *
     * @param outcome the outcome
     * @param failure the failure
     * @return the row
     */
    @NotNull
    private static AuditedInclude include(@NotNull final AuditedInclude.Outcome outcome,
                                          @Nullable final IncludeEdgeInfo.Failure failure) {
        return new AuditedInclude(FILE, 8, 2, 1, "b.xini", "b.xini", false, outcome, OTHER, failure);
    }

    @Test
    @DisplayName("an empty report is complete and has no scripts or secrets")
    void createsEmptyReport() {
        final XiniAuditReport report = XiniAuditReport.of(List.of(), List.of(), List.of(), true);

        assertAll(
                () -> assertThat(report.files()).isEmpty(),
                () -> assertThat(report.includes()).isEmpty(),
                () -> assertThat(report.scripts()).isEmpty(),
                () -> assertThat(report.overrides()).isEmpty(),
                () -> assertThat(report.secrets()).isEmpty(),
                () -> assertThat(report.containsScripts()).isFalse(),
                () -> assertThat(report.isComplete()).isTrue(),
                () -> assertThat(report).isEqualTo(XiniAuditReport.of(List.of(), List.of(), List.of(), true))
                        .isNotEqualTo(XiniAuditReport.of(List.of(), List.of(), List.of(), false)));
    }

    @Test
    @DisplayName("the report takes scripts and distinct sorted secrets from its files, and truncation from them")
    void derivesScriptsAndSecrets() {
        final AuditedScript site = script(AuditedScript.Kind.COMPUTED, List.of());
        final AuditedFile first = file(List.of(XiniPath.of("z"), XiniPath.of("a")), List.of(site), false);
        final AuditedFile second = file(List.of(XiniPath.of("a"), XiniPath.of("m")), List.of(), true);
        final XiniAuditReport report = XiniAuditReport.of(List.of(first, second), List.of(), List.of(), true);

        assertAll(
                () -> assertThat(report.scripts()).containsExactly(site),
                () -> assertThat(report.containsScripts()).isTrue(),
                () -> assertThat(report.secrets())
                        .containsExactly(XiniPath.of("a"), XiniPath.of("m"), XiniPath.of("z")),
                () -> assertThat(report.isComplete()).isFalse());
    }

    @Test
    @DisplayName("lists are copied and refuse null elements")
    void copiesLists() {
        final List<String> hosts = new ArrayList<>(List.of("b"));
        final AuditedScript site = script(AuditedScript.Kind.FUNCTION, hosts);
        hosts.add("c");
        final List<AuditedFile> files = new ArrayList<>();
        final XiniAuditReport report = XiniAuditReport.of(files, List.of(), List.of(), true);
        files.add(file(List.of(), List.of(), false));

        assertAll(
                () -> assertThat(site.hostFunctions()).containsExactly("b"),
                () -> assertThat(report.files()).isEmpty(),
                () -> assertThatThrownBy(() -> site.hostFunctions().add("d"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> script(AuditedScript.Kind.FUNCTION, Arrays.asList("a", null)))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniAuditReport.of(Arrays.asList((AuditedFile) null), List.of(),
                        List.of(), true)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> file(Arrays.asList((XiniPath) null), List.of(), false))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("null components, bad positions and inconsistent flags are refused")
    void refusesBadComponents() {
        assertAll(
                () -> assertThatThrownBy(() -> new AuditedInclude(null, 0, 1, 1, "a", "a", false,
                        AuditedInclude.Outcome.ENTERED, null, null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new AuditedInclude(FILE, -1, 1, 1, "a", "a", false,
                        AuditedInclude.Outcome.ENTERED, null, null)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedInclude(FILE, 0, 0, 1, "a", "a", false,
                        AuditedInclude.Outcome.ENTERED, null, null)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> include(AuditedInclude.Outcome.FAILED, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> include(AuditedInclude.Outcome.MISSING,
                        IncludeEdgeInfo.Failure.NOT_FOUND)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedFile.Symbol("A", XiniSymbols.Origin.HOST, true,
                        SymbolValue.ofLong(1), true, false, false, false))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedFile.Symbol("A", XiniSymbols.Origin.HOST, false, null,
                        false, false, false, false)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedFile.Symbol(null, null, false, null, false, false, false,
                        false)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new AuditedOverride(XiniPath.of("a"), FILE, 0, OTHER, 0, 1, 1,
                        ScriptMode.DENY, false, false)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedFile.Extern("f", 0, 1, 0, FunctionSignature.of("f",
                        List.of(), CheckType.INT), false, false, false)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedFile(FILE, -1, XiniLevel.XINI, null, ScriptMode.DENY, false,
                        ScriptMode.DENY, ScriptMode.DENY, null, false, List.of(), List.of(), List.of(), List.of(),
                        List.of(), List.of(), false)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new AuditedScript(FILE, null, null, null, "f", 0, 1, 1,
                        ScriptMode.DENY, false, false, List.of(), List.of(), List.of(), List.of(),
                        AuditedScript.Effects.NONE)).isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("rows are equal by value and hash alike")
    void comparesByValue() {
        final AuditedOverride override = new AuditedOverride(XiniPath.of("a"), FILE, 3, OTHER, 8, 2, 1,
                ScriptMode.ALLOW, true, false);
        final AuditedFile.Extern extern = new AuditedFile.Extern("f", 8, 2, 1, FunctionSignature.of("f",
                List.of(), CheckType.INT), true, true, false);
        assertAll(
                () -> assertThat(file(List.of(), List.of(), false)).isEqualTo(file(List.of(), List.of(), false))
                        .hasSameHashCodeAs(file(List.of(), List.of(), false))
                        .isNotEqualTo(file(List.of(), List.of(), true)),
                () -> assertThat(script(AuditedScript.Kind.CHECK, List.of("h")))
                        .isEqualTo(script(AuditedScript.Kind.CHECK, List.of("h")))
                        .hasSameHashCodeAs(script(AuditedScript.Kind.CHECK, List.of("h")))
                        .isNotEqualTo(script(AuditedScript.Kind.METHOD, List.of("h"))),
                () -> assertThat(include(AuditedInclude.Outcome.FAILED, IncludeEdgeInfo.Failure.UNREADABLE))
                        .isEqualTo(include(AuditedInclude.Outcome.FAILED, IncludeEdgeInfo.Failure.UNREADABLE))
                        .hasSameHashCodeAs(include(AuditedInclude.Outcome.FAILED,
                                IncludeEdgeInfo.Failure.UNREADABLE))
                        .isNotEqualTo(include(AuditedInclude.Outcome.FAILED, IncludeEdgeInfo.Failure.MALFORMED)),
                () -> assertThat(override).isEqualTo(new AuditedOverride(XiniPath.of("a"), FILE, 3, OTHER, 8, 2, 1,
                        ScriptMode.ALLOW, true, false)).hasSameHashCodeAs(new AuditedOverride(XiniPath.of("a"), FILE,
                        3, OTHER, 8, 2, 1, ScriptMode.ALLOW, true, false)),
                () -> assertThat(extern).isEqualTo(new AuditedFile.Extern("f", 8, 2, 1, FunctionSignature.of("f",
                        List.of(), CheckType.INT), true, true, false)),
                () -> assertThat(new AuditedScript.Effects(true, false, false, false, false))
                        .isNotEqualTo(AuditedScript.Effects.NONE));
    }

    @Test
    @DisplayName("hash codes do not depend on enum identity and tell the outcomes apart")
    void hashesByOrdinal() {
        final Set<Integer> hashes = new HashSet<>();
        for (final AuditedInclude.Outcome outcome : AuditedInclude.Outcome.values()) {
            hashes.add(include(outcome, outcome == AuditedInclude.Outcome.FAILED
                    ? IncludeEdgeInfo.Failure.UNREADABLE : null).hashCode());
        }
        final Set<Integer> kinds = new HashSet<>();
        for (final AuditedScript.Kind kind : AuditedScript.Kind.values()) {
            kinds.add(script(kind, List.of()).hashCode());
        }

        assertAll(
                () -> assertThat(hashes).hasSize(AuditedInclude.Outcome.values().length),
                () -> assertThat(kinds).hasSize(AuditedScript.Kind.values().length),
                () -> assertThat(new AuditedFile.Symbol("A", null, false, null, false, true, false, false).hashCode())
                        .isEqualTo(new AuditedFile.Symbol("A", null, false, null, false, true, false, false)
                                .hashCode()));
    }

    @Test
    @DisplayName("descriptions name rows and positions and never show a symbol's value")
    void describesWithoutValues() {
        final AuditedFile.Symbol symbol = new AuditedFile.Symbol("A", XiniSymbols.Origin.HOST, true,
                SymbolValue.ofString("QZJVWK"), false, true, false, false);

        assertAll(
                () -> assertThat(symbol.toString()).contains("A").doesNotContain("QZJV", "JVWK"),
                () -> assertThat(include(AuditedInclude.Outcome.ENTERED, null).toString())
                        .contains("mem:/a.xini", "2:1", "b.xini", "ENTERED"),
                () -> assertThat(file(List.of(XiniPath.of("db", "pw")), List.of(), false).toString())
                        .contains("mem:/a.xini", "db.pw"),
                () -> assertThat(XiniAuditReport.of(List.of(), List.of(), List.of(), true).toString())
                        .contains("complete=true"));
    }

    @Test
    @DisplayName("the description of an include escapes the request like the rendering does")
    void escapesIncludeDescription() {
        final AuditedInclude row = new AuditedInclude(FILE, 8, 2, 1, "a\nb\"\u202E", "c\rd", false,
                AuditedInclude.Outcome.MISSING, null, null);

        assertThat(row.toString()).doesNotContain("\n", "\r", "\u202E")
                .contains("written=\"a\\u{000A}b\\\"\\u{202E}\"", "request=\"c\\u{000D}d\"");
    }
}
