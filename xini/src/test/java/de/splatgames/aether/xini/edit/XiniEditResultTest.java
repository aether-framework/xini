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

package de.splatgames.aether.xini.edit;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Tests immutable edit outcomes for success, warning, and failure branches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniEditResultTest {

    @Test
    @DisplayName("successful edit reports absolute paths in first touch order")
    void successfulEditReportsAbsolutePathsInFirstTouchOrder() {
        final XiniConfig config = Xini.parse("#xini 1\n[a]\nx = 1\ny = 2\n");

        final XiniEditResult result = config.tryEdit(transaction -> {
            transaction.set("a.y", 3);
            transaction.set("a.x", 4);
            transaction.set("a.y", 5);
        });

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.changedPaths()).extracting(Object::toString).containsExactly("a.y", "a.x"),
                () -> assertThat(result.failedChecks()).isEmpty(),
                () -> assertThat(result.toString()).isEqualTo("XiniEditResult[changed, 2 paths]"),
                () -> assertThat(result.render()).isEmpty(),
                result::orThrow);
    }

    @Test
    @DisplayName("warning does not turn a changed result into an error")
    void warningDoesNotTurnAChangedResultIntoAnError() {
        final XiniConfig config = Xini.parse("#xini 1\ndeprecated(\"use replacement\") old = 1\n");

        final XiniEditResult result = config.trySet("old", 2);

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.changed()).isTrue(),
                () -> assertThat(result.codes()).contains("XINI4009"),
                () -> assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).contains("XINI4009"),
                () -> assertThat(result.render()).contains("XINI4009"));
    }

    @Test
    @DisplayName("failed result rethrows the retained exception and contains no values")
    void failedResultRethrowsTheRetainedExceptionAndContainsNoValues() {
        final String marker = "Q7vK9mR2pL4x";
        final XiniConfig config = Xini.parse("#xini 1\nsecret read-only key = \"" + marker + "\"\n");

        final XiniEditResult result = config.trySet("key", "replacement");
        final XiniException thrown = org.junit.jupiter.api.Assertions.assertThrows(
                XiniException.class, result::orThrow);

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.changed()).isFalse(),
                () -> assertThat(result.changedPaths()).isEmpty(),
                () -> assertThat(result.codes()).containsExactly("XINI4000"),
                () -> assertThat(result.toString()).isEqualTo("XiniEditResult[XINI4000, failed]"),
                () -> assertThat(result.render()).doesNotContain(marker),
                () -> assertThat(result.toString()).doesNotContain(marker),
                () -> assertSame(thrown, org.junit.jupiter.api.Assertions.assertThrows(
                        XiniException.class, result::orThrow)));
    }

    @Test
    @DisplayName("diagnostic rendering is capped without splitting its suffix")
    void diagnosticRenderingIsCappedWithoutSplittingItsSuffix() {
        final String detail = "x".repeat(500);
        final StringBuilder source = new StringBuilder("#xini 1\n");
        for (int key = 0; key < 30; key++) {
            source.append("deprecated(\"").append(detail).append("\") k").append(key).append(" = 1\n");
        }
        final XiniConfig config = Xini.parse(source.toString());

        final XiniEditResult result = config.tryEdit(transaction -> {
            for (int key = 0; key < 30; key++) {
                transaction.set("k" + key, 2);
            }
        });
        final String rendered = result.render();

        assertAll(
                () -> assertThat(result.codes()).hasSize(30).allMatch("XINI4009"::equals),
                () -> assertThat(rendered).hasSize(8_192).endsWith(" ..."));
    }

    @Test
    @DisplayName("no op set uses the unchanged summary")
    void noOpSetUsesTheUnchangedSummary() {
        final XiniConfig config = Xini.parse("#xini 1\nk = 1\n");

        final XiniEditResult result = config.trySet("k", 1);

        assertThat(result.toString()).isEqualTo("XiniEditResult[unchanged]");
    }
}
