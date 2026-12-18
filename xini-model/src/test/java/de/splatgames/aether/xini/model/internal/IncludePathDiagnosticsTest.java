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

package de.splatgames.aether.xini.model.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-path diagnostic construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludePathDiagnosticsTest {

    /**
     * Shared arbitrary path-literal span.
     */
    private static final Span SPAN = Span.of(SourceId.of(0), 9, 23);

    @Test
    @DisplayName("invalid diagnostics carry only the stable reason")
    void invalidCarriesReasonAndSpan() {
        final Diagnostic diagnostic = IncludePathDiagnostics.invalid(SPAN,
                new IncludePathCheck.Rejected("*.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"));
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(XiniIncludeCodes.INVALID_INCLUDE_PATH),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("invalid include path: glob includes are reserved"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(SPAN),
                () -> assertThat(diagnostic.notes()).isEmpty());
    }

    @Test
    @DisplayName("non-portable diagnostics name every reason and ordered repair")
    void nonPortableNamesReasonsAndRepairs() {
        final Diagnostic diagnostic = IncludePathDiagnostics.nonPortable(SPAN,
                new IncludePathCheck.Accepted("C:\\conf\\base.xini", "c:/conf/base.xini",
                        IncludePathCheck.Form.DRIVE, true));
        assertAll(
                () -> assertThat(diagnostic).isNotNull(),
                () -> assertThat(diagnostic.code()).isSameAs(XiniIncludeCodes.NON_PORTABLE_INCLUDE),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "include path \"C:\\conf\\base.xini\" is not portable: "
                                + "it contains a backslash and is absolute"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("write 'C:/conf/base.xini'",
                                "an absolute path ties this file to one machine layout; "
                                        + "use a path relative to this file"));
    }

    @Test
    @DisplayName("non-portable diagnostics distinguish an absolute path from a backslash path")
    void nonPortableDistinguishesIndividualReasonsAndKeepsTheAnchor() {
        final Diagnostic absolute = IncludePathDiagnostics.nonPortable(SPAN,
                new IncludePathCheck.Accepted("/etc/app/base.xini", "/etc/app/base.xini",
                        IncludePathCheck.Form.ROOTED, false));
        final Diagnostic backslash = IncludePathDiagnostics.nonPortable(SPAN,
                new IncludePathCheck.Accepted("conf\\db.xini", "conf/db.xini", IncludePathCheck.Form.RELATIVE, true));
        assertAll(
                () -> assertThat(absolute.message().toPlainString()).isEqualTo(
                        "include path \"/etc/app/base.xini\" is not portable: it is absolute"),
                () -> assertThat(absolute.anchorSpan()).isEqualTo(SPAN),
                () -> assertThat(absolute.notes()).extracting(note -> note.message().toPlainString()).containsExactly(
                        "an absolute path ties this file to one machine layout; use a path relative to this file"),
                () -> assertThat(backslash.message().toPlainString()).isEqualTo(
                        "include path \"conf\\db.xini\" is not portable: it contains a backslash"),
                () -> assertThat(backslash.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("write 'conf/db.xini'"));
    }

    @Test
    @DisplayName("apostrophes select separator-only help and portable paths produce no diagnostic")
    void helpAvoidsAmbiguousQuotes() {
        final Diagnostic quoted = IncludePathDiagnostics.nonPortable(SPAN,
                new IncludePathCheck.Accepted("it's\\x.xini", "it's/x.xini",
                        IncludePathCheck.Form.RELATIVE, true));
        assertAll(
                () -> assertThat(quoted.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("use \"/\" as the separator"),
                () -> assertThat(IncludePathDiagnostics.nonPortable(SPAN,
                        new IncludePathCheck.Accepted("a.xini", "a.xini",
                                IncludePathCheck.Form.RELATIVE, false))).isNull());
    }

    @Test
    @DisplayName("diagnostic factories reject null arguments")
    void rejectsNullArguments() {
        final IncludePathCheck.Rejected rejected =
                new IncludePathCheck.Rejected("", IncludePathCheck.Rule.EMPTY, "empty include path");
        final IncludePathCheck.Accepted accepted =
                new IncludePathCheck.Accepted("a", "a", IncludePathCheck.Form.RELATIVE, false);
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludePathDiagnostics.invalid(null, rejected)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludePathDiagnostics.invalid(SPAN, null)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludePathDiagnostics.nonPortable(null, accepted)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IncludePathDiagnostics.nonPortable(SPAN, null)));
    }
}
