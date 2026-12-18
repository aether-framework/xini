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

package de.splatgames.aether.xini.audit;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit.ExternDeclaration;
import de.splatgames.aether.xini.audit.XiniAudit.IncludeEdge;
import de.splatgames.aether.xini.audit.XiniAudit.Kind;
import de.splatgames.aether.xini.audit.XiniAudit.OverrideEdge;
import de.splatgames.aether.xini.audit.XiniAudit.ScriptItem;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolRead;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolReference;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the validation, equality and text form of the audit rows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniAuditRowsTest {

    /**
     * A file of a real load that every row refers to.
     */
    @NotNull
    private static final XiniFile FILE = Xini.load(XiniSource.text("rows.xini", "#xini 1\na = 1\n"))
            .snapshot().files().getFirst();

    /**
     * A key path that rows refer to.
     */
    @NotNull
    private static final XiniPath PATH = XiniPath.parse("server.port");

    @Test
    @DisplayName("every component that may not be null is refused as null")
    void refusesNullComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new IncludeEdge(null, 1, 1, "a", "a",
                        false, XiniAudit.Outcome.MISSING, null, null, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new IncludeEdge(FILE, 1, 1, null, "a",
                        false, XiniAudit.Outcome.MISSING, null, null, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new IncludeEdge(FILE, 1, 1, "a", null,
                        false, XiniAudit.Outcome.MISSING, null, null, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new IncludeEdge(FILE, 1, 1, "a", "a",
                        false, null, null, null, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> script(null, Kind.COMPUTED,
                        ScriptMode.DENY, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> script(FILE, null, ScriptMode.DENY,
                        List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> script(FILE, Kind.COMPUTED, null,
                        List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> script(FILE, Kind.COMPUTED,
                        ScriptMode.DENY, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> script(FILE, Kind.COMPUTED,
                        ScriptMode.DENY, nullList())),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExternDeclaration(null, "f", 1, 1,
                        null, false, false, false)),
                () -> assertThatNullPointerException().isThrownBy(() -> new ExternDeclaration(FILE, null, 1, 1,
                        null, false, false, false)),
                () -> assertThatNullPointerException().isThrownBy(() -> new SymbolRead(null, "S", null, false,
                        null, false, true, false, false)),
                () -> assertThatNullPointerException().isThrownBy(() -> new SymbolRead(FILE, null, null, false,
                        null, false, true, false, false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new SymbolRead(FILE, "S",
                        XiniSymbols.Origin.HOST, true, "v", true, true, false, false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new SymbolRead(FILE, "S", null, false,
                        "v", false, true, false, false)),
                () -> assertThat(new SymbolRead(FILE, "S", XiniSymbols.Origin.HOST, true, null, true, true, false,
                        false).value()).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> new SymbolReference(null, PATH, "S", 1,
                        1)),
                () -> assertThatNullPointerException().isThrownBy(() -> new SymbolReference(FILE, null, "S", 1,
                        1)),
                () -> assertThatNullPointerException().isThrownBy(() -> new SymbolReference(FILE, PATH, null, 1,
                        1)),
                () -> assertThatNullPointerException().isThrownBy(() -> new OverrideEdge(null, FILE, 1, FILE, 1,
                        1, ScriptMode.DENY, false, true)),
                () -> assertThatNullPointerException().isThrownBy(() -> new OverrideEdge(PATH, null, 1, FILE, 1,
                        1, ScriptMode.DENY, false, true)),
                () -> assertThatNullPointerException().isThrownBy(() -> new OverrideEdge(PATH, FILE, 1, null, 1,
                        1, ScriptMode.DENY, false, true)),
                () -> assertThatNullPointerException().isThrownBy(() -> new OverrideEdge(PATH, FILE, 1, FILE, 1,
                        1, null, false, true)));
    }

    @Test
    @DisplayName("a line or a column below one is refused")
    void refusesPositionsBelowOne() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new IncludeEdge(FILE, 0, 1, "a", "a",
                        false, XiniAudit.Outcome.MISSING, null, null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new IncludeEdge(FILE, 1, 0, "a", "a",
                        false, XiniAudit.Outcome.MISSING, null, null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ExternDeclaration(FILE, "f", 0, 1,
                        null, false, false, false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new SymbolReference(FILE, PATH, "S",
                        1, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new OverrideEdge(PATH, FILE, 0, FILE,
                        1, 1, ScriptMode.DENY, false, true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new OverrideEdge(PATH, FILE, 1, FILE,
                        1, 0, ScriptMode.DENY, false, true)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ScriptItem(FILE, Kind.COMPUTED,
                        PATH, null, null, 0, 1, ScriptMode.DENY, false, false, List.of(), List.of(), List.of(),
                        List.of(), false, false, false, false, false)));
    }

    @Test
    @DisplayName("lists are copied and cannot be changed through the row")
    void copiesLists() {
        final List<String> names = new ArrayList<>(List.of("now"));
        final ScriptItem item = script(FILE, Kind.FUNCTION, ScriptMode.ALLOW, names);
        names.add("later");

        assertAll(
                () -> assertThat(item.hostFunctions()).containsExactly("now"),
                () -> assertThatThrownBy(() -> item.hostFunctions().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> item.writes().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("rows with equal components are equal and have equal hash codes")
    void equalRowsHaveEqualHashCodes() {
        final IncludeEdge edge = new IncludeEdge(FILE, 2, 1, "b.xini", "b.xini", false,
                XiniAudit.Outcome.MISSING, "XINI1403", null, null);
        final SymbolRead read = new SymbolRead(FILE, "S", XiniSymbols.Origin.HOST, true, "v", false, true, false,
                false);
        final OverrideEdge override = new OverrideEdge(PATH, FILE, 1, FILE, 2, 1, ScriptMode.TEXT, true, false);

        assertAll(
                () -> assertThat(edge).isEqualTo(new IncludeEdge(FILE, 2, 1, "b.xini", "b.xini", false,
                        XiniAudit.Outcome.MISSING, "XINI1403", null, null)),
                () -> assertThat(edge.hashCode()).isEqualTo(new IncludeEdge(FILE, 2, 1, "b.xini", "b.xini", false,
                        XiniAudit.Outcome.MISSING, "XINI1403", null, null).hashCode()),
                () -> assertThat(edge).isNotEqualTo(new IncludeEdge(FILE, 2, 1, "b.xini", "b.xini", false,
                        XiniAudit.Outcome.CYCLE, "XINI1403", null, null)),
                () -> assertThat(read.hashCode()).isEqualTo(new SymbolRead(FILE, "S", XiniSymbols.Origin.HOST,
                        true, "v", false, true, false, false).hashCode()),
                () -> assertThat(new SymbolRead(FILE, "S", null, false, null, false, true, false, false).hashCode())
                        .isEqualTo(new SymbolRead(FILE, "S", null, false, null, false, true, false, false)
                                .hashCode()),
                () -> assertThat(override.hashCode()).isEqualTo(new OverrideEdge(PATH, FILE, 1, FILE, 2, 1,
                        ScriptMode.TEXT, true, false).hashCode()),
                () -> assertThat(script(FILE, Kind.CHECK, ScriptMode.ALLOW, List.of("f")).hashCode())
                        .isEqualTo(script(FILE, Kind.CHECK, ScriptMode.ALLOW, List.of("f")).hashCode()));
    }

    @Test
    @DisplayName("the text of a row is one bounded line even for a long name with line breaks")
    void textIsOneBoundedLine() {
        final String written = "a\nb c\r" + "x".repeat(10_000);
        final String text = new IncludeEdge(FILE, 1, 1, written, written, true,
                XiniAudit.Outcome.MISSING_OPTIONAL, null, null, null).toString();
        final String extern = new ExternDeclaration(FILE, written, 3, 1, null, true, false, false).toString();

        assertAll(
                () -> assertThat(text).doesNotContain("\n", "\r", " ").startsWith("IncludeEdge["),
                () -> assertThat(text.length()).isLessThan(400),
                () -> assertThat(extern).doesNotContain("\n", "\r", " ").startsWith("ExternDeclaration["),
                () -> assertThat(extern.length()).isLessThan(400));
    }

    @Test
    @DisplayName("the text of a symbol row never shows the value, which the row itself still holds")
    void textNeverShowsAValue() {
        final SymbolRead read = new SymbolRead(FILE, "TOKEN", XiniSymbols.Origin.HOST, true, "QZJVWK-value",
                false, true, false, false);

        assertAll(
                () -> assertThat(read.toString()).contains("TOKEN").doesNotContain("QZJVWK"),
                () -> assertThat(read.value()).isEqualTo("QZJVWK-value"));
    }

    /**
     * Creates a script row that varies only in the given components.
     *
     * @param file the file, may be {@code null} for the refusal cases
     * @param kind the kind, may be {@code null} for the refusal cases
     * @param mode the mode, may be {@code null} for the refusal cases
     * @param hostFunctions the host functions, may be {@code null} for the refusal cases
     * @return the row
     */
    @NotNull
    private static ScriptItem script(@Nullable final XiniFile file, @Nullable final Kind kind,
                                     @Nullable final ScriptMode mode, @Nullable final List<String> hostFunctions) {
        return new ScriptItem(file, kind, PATH, null, null, 1, 1, mode, true, false, hostFunctions, List.of(),
                List.of(), List.of(), false, false, false, false, false);
    }

    /**
     * Returns a list that contains {@code null}.
     *
     * @return a mutable list with one {@code null} element
     */
    @NotNull
    private static List<String> nullList() {
        final List<String> list = new ArrayList<>();
        list.add(null);
        return list;
    }
}
