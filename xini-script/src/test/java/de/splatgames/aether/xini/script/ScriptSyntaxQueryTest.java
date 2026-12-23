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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.internal.ScriptProviders;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structured script reparsing and eligibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptSyntaxQueryTest {
    @Test
    @DisplayName("an allowed opaque load is reparsed without changing source text or spans")
    void reparsesOpaqueLoadAndPreservesLoadedDocumentSpans() {
        final String text = """
                #xini 1
                #scripts allow
                [before]
                first = one
                script { const Braces: string = "}"; }
                [after]
                second = "}"
                """;
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        final SyntaxTree loadedTree = document.syntax();
        final List<NodeSpan> loadedNodes = nonScriptNodesOf(loadedTree);
        final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
        final ScriptSyntax sameDocumentTree = ScriptSyntax.of(document, loadedTree);
        final XiniDocument retained = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        final int expectedHash = 31 * document.hashCode() + 1;

        assertAll(
                () -> assertThat(syntax.isReparsed()).isTrue(),
                () -> assertThat(syntax).isEqualTo(sameDocumentTree),
                () -> assertThat(syntax.hashCode()).isEqualTo(expectedHash),
                () -> assertThat(syntax.tree()).isNotNull().isNotSameAs(loadedTree),
                () -> assertThat(syntax.tree().root().text()).isEqualTo(text),
                () -> assertThat(syntax.tree().root().span()).isEqualTo(loadedTree.root().span()),
                () -> assertThat(syntax.tree().root().span().unit()).isEqualTo(loadedTree.root().span().unit()),
                () -> assertThat(nonScriptNodesOf(syntax.tree())).containsExactlyElementsOf(loadedNodes),
                () -> assertThat(retained).isSameAs(document),
                () -> assertThat(retained.syntax()).isSameAs(loadedTree),
                () -> assertThat(nonScriptNodesOf(retained.syntax())).containsExactlyElementsOf(loadedNodes));
    }

    @Test
    @DisplayName("a file without a script body keeps the loaded tree, which equals the structured one")
    void keepsTreeWithoutScripts() {
        final String text = """
                #xini 1
                #scripts allow
                #if windows && true
                [a.b]
                list = [1, "}", { x = 2 }]
                fnord = check
                #else
                unit Speed { base = "m/s" }
                #endif
                scripted = "${ 1 }"
                open = { a = [
                """;
        for (int end = "#xini 1\n#scripts allow\n".length(); end <= text.length(); end++) {
            final ScriptLoads.Load load = ScriptLoads.load("app.xini", text.substring(0, end));
            final FileKey file = new FileKey(load.key(), load.key().root());
            final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
            final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
            final XiniParse structured = ScriptProviders.structured(document, document.unit(), Cancellation.NONE);
            assertThat(syntax.isReparsed()).as("up to %d", end).isFalse();
            assertThat(syntax.tree().green().isEquivalentTo(structured.tree().green())).as("up to %d", end).isTrue();
            assertThat(XiniLanguage.of(document.level(), document.options()).parse(document.unit()).diagnostics())
                    .as("up to %d", end).isEqualTo(structured.diagnostics());
        }
    }

    @Test
    @DisplayName("every form of a script is parsed with its structure, also while it is typed")
    void reparsesEveryForm() {
        for (final String form : List.of("fn f() -> int { 1 }", "pub fn f() { }", "check c = true",
                "script { fn g() { } }", "k = ${ 1 }")) {
            for (int end = 0; end <= form.length(); end++) {
                final String typed = form.substring(0, end);
                final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                        "#xini 1\n#scripts allow\n" + typed + "\n");
                final FileKey file = new FileKey(load.key(), load.key().root());
                final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
                final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
                final XiniParse structured = ScriptProviders.structured(document, document.unit(), Cancellation.NONE);
                assertThat(syntax.tree().green().isEquivalentTo(structured.tree().green())).as(typed).isTrue();
                assertThat(syntax.isReparsed() || end < form.length()).as(typed).isTrue();
            }
        }
    }

    @Test
    @DisplayName("diagnostics already present on the loaded document are not forwarded twice")
    void suppressesDiagnosticsAlreadyReportedByTheDocument() {
        final String text = "#xini 1\n#scripts allow\nkey = \"unterminated\n";
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniDocument document = load.evaluator().get(XiniModelQueries.DOCUMENT, file);
        load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_SYNTAX, file, Accumulator.DIAGNOSTICS);

        assertThat(document.diagnostics()).isNotEmpty();
        assertThat(diagnostics).containsExactlyElementsOf(document.diagnostics());
    }

    @Test
    @DisplayName("structured syntax errors in inactive branches are demoted and forwarding is capped")
    void demotesInactiveDiagnosticsAndCapsForwarding() {
        final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\n#if false\nscript {\n");
        for (int index = 0; index < 5_000; index++) {
            text.append("struct {}\n");
        }
        text.append("}\n#endif\n");
        final ScriptLoads.Load load = ScriptLoads.load("app.xini", text.toString());
        final FileKey file = new FileKey(load.key(), load.key().root());
        load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
        final var diagnostics = load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_SYNTAX, file, Accumulator.DIAGNOSTICS);
        final var demoted = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1716"))
                .toList();

        assertThat(demoted).hasSize(4_096)
                .allMatch(diagnostic -> diagnostic.severity().name().equals("WARNING"))
                .allSatisfy(diagnostic -> assertThat(diagnostic.notes())
                        .anyMatch(note -> note.message().toPlainString().startsWith("reported as XINI21")));
    }

    @Test
    @DisplayName("a file that does not request allow has no structured script result")
    void leavesDeniedFileAbsent() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts text\nscript { struct Endpoint {} }\n");
        final FileKey file = new FileKey(load.key(), load.key().root());

        assertThat(load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file).tree()).isNull();
    }

    @Test
    @DisplayName("a restrictive host ceiling prevents structured analysis of an allow file")
    void respectsHostCeilingMoreRestrictiveThanHeader() {
        final ScriptLoads.Load load = ScriptLoads.load("app.xini",
                "#xini 1\n#scripts allow\nscript { struct Endpoint {} }\n",
                ScriptCeiling.of(ScriptMode.TEXT));
        final FileKey file = new FileKey(load.key(), load.key().root());

        assertThat(load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file).tree()).isNull();
    }

    /**
     * Captures non-script node kinds and ranges in stable tree order.
     *
     * @param tree syntax tree to inspect
     * @return non-script node descriptions before or after a script reparse
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    private static List<NodeSpan> nonScriptNodesOf(@NotNull final SyntaxTree tree) {
        final List<NodeSpan> nodes = new ArrayList<>();
        final ArrayDeque<SyntaxElement> pending = new ArrayDeque<>();
        pending.push(Objects.requireNonNull(tree, "tree").root());
        while (!pending.isEmpty()) {
            final SyntaxElement element = pending.pop();
            if (!(element instanceof final SyntaxNode node)) {
                continue;
            }
            if (node.kind().equals(XiniKind.SCRIPT_BLOCK.kind())) {
                continue;
            }
            nodes.add(new NodeSpan(node.kind().name(), node.span(), node.fullSpan()));
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                pending.push(node.element(index));
            }
        }
        return List.copyOf(nodes);
    }

    /**
     * Captures one non-script node's kind and source ranges.
     *
     * @param kind stable syntax kind name
     * @param span semantic source span
     * @param fullSpan source span including trivia
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NodeSpan(@NotNull String kind, @NotNull Span span, @NotNull Span fullSpan) {
    }
}
