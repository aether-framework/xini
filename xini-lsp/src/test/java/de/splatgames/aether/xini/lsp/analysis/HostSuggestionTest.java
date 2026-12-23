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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests how the changes of the model reach the files of the editor and which of them are certain.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class HostSuggestionTest {

    /**
     * The root document.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * The included document.
     */
    private static final String INCLUDED = "file:///w/b.xini";

    /**
     * The text of the root document.
     */
    private static final String TEXT = "#xini 1\n#include 'b.xini'\na = 1\n";

    @Test
    @DisplayName("a change of two files keeps both edits at their places in the texts that the editor holds")
    void files() {
        run((context, load) -> {
            final SourceId root = unit(load, "a.xini");
            final SourceId included = unit(load, "b.xini");
            final Suggestion host = Objects.requireNonNull(load.hostSuggestion(suggestion(
                    new TextEdit(new Span(root, 26, 27), "x"), new TextEdit(new Span(included, 8, 9), "y"))), "host");

            assertThat(host.message().toPlainString()).isEqualTo("Rename it");
            assertThat(host.applicability()).isEqualTo(Applicability.MACHINE_APPLICABLE);
            assertThat(host.edits()).extracting(TextEdit::replacement).containsExactlyInAnyOrder("x", "y");
            for (final TextEdit edit : host.edits()) {
                final FileRange place = context.locate(edit.span());
                final boolean first = edit.replacement().equals("x");
                assertThat(place.file().equals(context.file())).isEqualTo(first);
                assertThat(place.range()).isEqualTo(first ? TextRange.of(26, 27) : TextRange.of(8, 9));
            }
        });
    }

    @Test
    @DisplayName("a change with one edit outside of the files is dropped as a whole")
    void outside() {
        run((_, load) -> {
            final SourceId root = unit(load, "a.xini");
            final TextEdit good = new TextEdit(new Span(root, 26, 27), "x");

            assertThat(load.hostSuggestion(suggestion(good))).isNotNull();
            assertThat(load.hostSuggestion(suggestion(good, new TextEdit(new Span(root, 28, 999), "y")))).isNull();
            assertThat(load.hostSuggestion(suggestion(good,
                    new TextEdit(new Span(SourceId.of(4_711), 0, 1), "y")))).isNull();
        });
    }

    @Test
    @DisplayName("the request to run scripts and a change in an inactive branch are never certain")
    void certainty() {
        run((context, load) -> {
            final Suggestion change = Objects.requireNonNull(load.hostSuggestion(suggestion(
                    new TextEdit(new Span(unit(load, "a.xini"), 26, 27), "x"))), "change");
            final QuickFix scripts = fix(context, XiniScriptSyntaxCodes.SCRIPTS_WILL_NOT_RUN, change);
            final QuickFix inactive = fix(context, XiniPreprocessCodes.INACTIVE_BRANCH, change);
            final QuickFix other = fix(context, XiniScriptSyntaxCodes.EXPECTED_SYNTAX, change);

            assertThat(scripts.kind().value()).isEqualTo("quickfix.scripts.allow");
            assertThat(scripts.isPreferred()).isFalse();
            assertThat(scripts.isFixAll()).isFalse();
            assertThat(inactive.kind().value()).isEqualTo("quickfix");
            assertThat(inactive.isPreferred()).isFalse();
            assertThat(inactive.isFixAll()).isFalse();
            assertThat(other.isPreferred()).isTrue();
            assertThat(other.isFixAll()).isTrue();
        });
    }

    /**
     * Asks the policy for the quick fix of a forged diagnostic.
     *
     * @param context the context of the request
     * @param code the code of the diagnostic
     * @param change its change
     * @return the quick fix
     */
    @NotNull
    private static QuickFix fix(@NotNull final FeatureContext context, @NotNull final DiagnosticCode code,
                                @NotNull final Suggestion change) {
        final FileDiagnostic diagnostic = new FileDiagnostic(context.file(), TextRange.of(26, 27),
                Diagnostic.builder(code, Message.text("wrong")).build(), List.of(), List.of());
        return Objects.requireNonNull(XiniQuickFixes.INSTANCE.quickFix(context, diagnostic, change), "fix");
    }

    /**
     * Builds a certain change.
     *
     * @param edits its edits
     * @return the change
     */
    @NotNull
    private static Suggestion suggestion(@NotNull final TextEdit... edits) {
        return Suggestion.of(Message.text("Rename it"), Applicability.MACHINE_APPLICABLE, List.of(edits));
    }

    /**
     * Finds the unit of a loaded file.
     *
     * @param load the load
     * @param name the end of its address
     * @return the unit
     */
    @NotNull
    private static SourceId unit(@NotNull final XiniEditorLoad load, @NotNull final String name) {
        for (final XiniDocument document : load.graph().documents()) {
            if (String.valueOf(document.unit().resource()).endsWith(name)) {
                return document.unit().id();
            }
        }
        throw new AssertionError(name);
    }

    /**
     * Runs a check with the load of the root document, whose included file is open with a text that is not saved.
     *
     * @param check the check
     */
    private static void run(@NotNull final BiConsumer<FeatureContext, XiniEditorLoad> check) {
        final AtomicInteger runs = new AtomicInteger();
        final MapFileLoader disk = new MapFileLoader().put(INCLUDED, "#xini 1\nsaved = 1\n");
        try (XiniAnalysis open = XiniAnalysis.open(ROOT, TEXT, XiniLanguageFeatures.builder(
                XiniParseOptions.defaults()).documentHighlights((context, _) -> {
                    try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                        check.accept(context, load);
                        runs.incrementAndGet();
                    }
                    return List.of();
                }).build(), disk)) {
            open.overlay(INCLUDED, "#xini 1\nunsaved = 2\n");
            open.analysis().documentHighlights(new FilePosition(open.file(), 0), Cancellation.none());
        }
        assertThat(runs).hasValue(1);
    }
}
