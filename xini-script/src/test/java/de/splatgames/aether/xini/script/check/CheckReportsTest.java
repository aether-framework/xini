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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the report cap, the bounded literal text and the messages of the reports that need no source.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckReportsTest {
    private static final Span SPAN = Span.of(0, 0, 1);

    @Test
    @DisplayName("reports stop at the cap and the counter never passes it")
    void capsReports() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);

        for (int index = 0; index < TypeChecker.MAX_DIAGNOSTICS + 100; index++) {
            reports.mismatch(Span.of(0, index, index + 1), "int", "string");
        }

        assertThat(reports.count()).isEqualTo(TypeChecker.MAX_DIAGNOSTICS);
        assertThat(sink.snapshot().all()).hasSize(TypeChecker.MAX_DIAGNOSTICS);
    }

    @Test
    @DisplayName("a literal text in a message is cut to 48 units with an ellipsis")
    void boundsLiteralTexts() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);
        final String digits = "9".repeat(100);

        reports.literalDoesNotFit(SPAN, digits, "u8");
        reports.literalDoesNotFit(SPAN, "12", "u8");

        final List<Diagnostic> all = sink.snapshot().all();
        assertThat(all.get(0).message().toPlainString())
                .isEqualTo("`" + "9".repeat(48) + "...` does not fit `u8`");
        assertThat(all.get(1).message().toPlainString()).isEqualTo("`12` does not fit `u8`");
        assertThat(CheckReports.bounded("x".repeat(48))).hasSize(48);
        assertThat(CheckReports.bounded("x".repeat(49))).hasSize(51);
    }

    @Test
    @DisplayName("every report carries its code, severity and fixed wording")
    void wordsReports() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);

        reports.doNotMix(SPAN, "int", "long", "+");
        reports.cannotInfer(SPAN, "x", CheckReports.TYPE_AFTER_NAME);
        reports.notCallable(SPAN, "int");
        reports.expectedBoolean(SPAN, "int", "help");
        reports.unused(SPAN, "this value");
        reports.charLength(SPAN, 2);
        reports.tooDeep(SPAN, 256);
        reports.typeTooLarge(SPAN);
        reports.bug(SPAN, "broken contract");

        final List<Diagnostic> all = sink.snapshot().all();
        assertThat(all).extracting(item -> item.code() == null ? "none" : item.code().id())
                .containsExactly("XINI2302", "XINI2304", "XINI2306", "XINI2313", "XINI2801", "XINI2322", "XINI2118",
                        "XINI2300", "none");
        assertThat(all).extracting(item -> item.message().toPlainString()).containsExactly(
                "`int` and `long` do not mix in `+`; convert one side explicitly",
                "the type of `x` is not clear; write it after the name", "`int` is not a function",
                "expected `boolean`, but this is `int`", "this value is never used",
                "a char is exactly one character, found 2",
                "script nested deeper than 256", "type exceeds a structural limit", "broken contract");
        assertThat(all.get(4).severity().name()).isEqualTo("WARNING");
        assertThat(all.get(8).severity().name()).isEqualTo("BUG");
    }

    @Test
    @DisplayName("an unused variable is tagged as unnecessary and an unused value is not")
    void onlyUnusedVariablesAreUnnecessary() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);

        reports.unused(SPAN, "this value");
        reports.unusedVariable(SPAN, "x", null);

        final List<Diagnostic> all = sink.snapshot().all();
        assertThat(all.get(0).tags()).isEmpty();
        assertThat(all.get(1).tags()).containsExactly(DiagnosticTag.UNNECESSARY);
    }

    @Test
    @DisplayName("the name lints quote the names of an open script and mask them in a secret one")
    void nameLintsAreMaskedInASecretScript() {
        final Diagnostics open = Diagnostics.create();
        final CheckReports openReports = new CheckReports(open, false);
        final Diagnostics secret = Diagnostics.create();
        final CheckReports secretReports = new CheckReports(secret, true);
        for (final CheckReports reports : List.of(openReports, secretReports)) {
            reports.unusedVariable(SPAN, "hidden", null);
            reports.shadowChangesType(SPAN, "hidden");
            reports.bindingLooksLikeVariant(SPAN, "Hidden", "Color.Hidden");
        }

        assertThat(open.snapshot().all()).extracting(item -> item.message().toPlainString()).containsExactly(
                "variable `hidden` is never used", "this second `hidden` has another type than the first one",
                "`Hidden` binds a new variable; a variant is written `Color.Hidden`");
        assertThat(secret.snapshot().all()).extracting(item -> item.message().toPlainString())
                .allSatisfy(text -> assertThat(text).doesNotContainIgnoringCase("hidden"))
                .hasSize(3);
    }

    @Test
    @DisplayName("a secret script gets neither help nor a change about a name")
    void namesGetNoHelpInASecretScript() {
        final Diagnostics open = Diagnostics.create();
        final CheckReports openReports = new CheckReports(open, false);
        final Diagnostics secret = Diagnostics.create();
        final CheckReports secretReports = new CheckReports(secret, true);
        final Repair repair = new Repair("help", TextFixes.likely("Change to `y`", TextEdit.replace(SPAN, "y")));
        for (final CheckReports reports : List.of(openReports, secretReports)) {
            reports.nameNotFound(SPAN, "x", "this scope", repair);
            reports.noMember(SPAN, "x", "int", repair);
            reports.structField(SPAN, "P", "has no", "x", repair);
            reports.hostFunctionNotDeclared(SPAN, "x", "help");
            reports.expectedBoolean(SPAN, "int", "help");
        }

        assertThat(openReports.showsHelp()).isTrue();
        assertThat(secretReports.showsHelp()).isFalse();
        assertThat(open.snapshot().all()).hasSize(5).allSatisfy(item -> assertThat(item.notes()).hasSize(1));
        assertThat(secret.snapshot().all()).hasSize(5).allSatisfy(item -> assertThat(item.notes()).isEmpty());
        assertThat(open.snapshot().all()).filteredOn(item -> !item.suggestions().isEmpty()).hasSize(3);
        assertThat(secret.snapshot().all()).allSatisfy(item -> assertThat(item.suggestions()).isEmpty());
    }
}
