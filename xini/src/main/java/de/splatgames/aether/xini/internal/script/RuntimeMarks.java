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

package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Narrows the mark of an error that a script raised while it ran.
 *
 * <p>The place of such an error is the whole expression that failed. Where it goes over several lines, the mark is
 * moved to the one part of it that stands for it, as the marks of the errors of a check of the scripts lie. Where only
 * what stands in front of the expression goes over lines, the mark is moved to the expression. In a load
 * whose marks keep their start the place stays as it is.
 *
 * @author Erik Pf\u00f6rtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class RuntimeMarks {

    /**
     * Holds no instance.
     */
    private RuntimeMarks() {
    }

    /**
     * Returns an error with its mark on one line.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @param diagnostic the error
     * @return the error with a narrowed primary label, or the given one if its mark lies on one line, is not the place
     *         of an expression, or the load keeps the starts of its marks
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic narrowed(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                                      @NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (span == null || queries.get(MessageMasking.MARKS_KEEP_STARTS, load)) {
            return diagnostic;
        }
        final SyntaxNode node = expression(queries, load, span);
        if (node == null) {
            return diagnostic;
        }
        if (TypeChecker.spansLines(node)) {
            return MissingPieces.moved(diagnostic, span, TypeChecker.mark(node));
        }
        return startsOnAnEarlierLine(node, span)
                ? MissingPieces.moved(diagnostic, span, node.span())
                : diagnostic;
    }

    /**
     * Reports whether a line ends between the start of a span and the expression that stands at its end, as it does
     * where the {@code =} of a check and its expression are written on different lines.
     *
     * @param node the expression
     * @param span the span of the error, which ends where the expression does or is its span
     * @return {@code true} if a line ends in front of the expression
     */
    private static boolean startsOnAnEarlierLine(@NotNull final SyntaxNode node, @NotNull final Span span) {
        if (node.span().start() <= span.start()) {
            return false;
        }
        SyntaxNode outer = node;
        while (outer.span().start() > span.start()) {
            outer = Objects.requireNonNull(outer.parent(), "parent");
        }
        final int from = span.start() - outer.span().start();
        final int to = node.span().start() - outer.span().start();
        return TypeChecker.spansLines(outer.text().substring(from, to));
    }

    /**
     * Finds the outermost expression that lies at a span, or that ends a body lying there.
     *
     * @param queries evaluator of the load
     * @param load the load
     * @param span the span
     * @return the expression, or {@code null} if there is none
     */
    @Nullable
    private static SyntaxNode expression(@NotNull final QueryEvaluator queries, @NotNull final LoadKey load,
                                         @NotNull final Span span) {
        SyntaxNode node = null;
        for (final XiniDocument document : queries.get(XiniModelQueries.SOURCE_GRAPH, load).documents()) {
            if (document.unit().id().equals(span.unit())) {
                final SyntaxTree tree = queries.get(XiniScriptQueries.SCRIPT_SYNTAX,
                        new FileKey(load, document.image().resource())).tree();
                node = (tree == null ? document.syntax() : tree).root();
                break;
            }
        }
        while (node != null && !(node.span().equals(span) && ExprView.TYPE.accepts(node.kind()))) {
            final SyntaxNode outer = node;
            node = node.children().stream()
                    .filter(child -> child.span().start() <= span.start() && child.span().end() >= span.end())
                    .findFirst()
                    // the place of a check is its whole body, which begins at the `=` before the expression
                    .or(() -> outer.children().stream()
                            .filter(child -> child.span().start() >= span.start() && child.span().end() == span.end())
                            .findFirst())
                    .orElse(null);
            if (node != null && node.span().end() == span.end() && node.span().start() > span.start()
                    && ExprView.TYPE.accepts(node.kind())) {
                break;
            }
        }
        return node;
    }
}
