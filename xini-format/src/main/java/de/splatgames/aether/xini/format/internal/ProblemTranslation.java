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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Converts framework formatter problems to source-safe diagnostics in the XINI code space.
 *
 * <p>Framework messages are never copied because comment and token problems can contain source excerpts. The framework
 * identifier is retained in a fixed note, and the resulting primary message contains no source text. Operations are
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ProblemTranslation {

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private ProblemTranslation() {
        throw new AssertionError("no instances");
    }

    /**
     * Translates problems and sorts the resulting diagnostics by source location.
     *
     * @param problems framework formatter problems
     * @param tree input syntax tree used to count retained regions
     * @param unit source unit attached to translated spans
     * @param cancellation token checked during problem and tree walks
     * @return immutable XINI diagnostics in location order
     * @throws NullPointerException if an argument or problem is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static @Unmodifiable List<Diagnostic> translate(
            @NotNull final List<SyntaxProblem> problems,
            @NotNull final SyntaxTree tree,
            @NotNull final SourceId unit,
            @NotNull final Cancellation cancellation) {
        final List<SyntaxProblem> checked = List.copyOf(Objects.requireNonNull(problems, "problems"));
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        int retainedRegions = -1;
        final ArrayList<Diagnostic> diagnostics = new ArrayList<>();
        for (final SyntaxProblem problem : checked) {
            cancellation.checkCancelled();
            final String frameworkId = problem.code().id();
            final CodeDeclaration declaration;
            if (frameworkId.equals("AN0903")) {
                if (retainedRegions < 0) {
                    retainedRegions = countRetainedRegions(tree.root(), cancellation);
                }
                declaration = XiniFormatCodes.KEPT_ERROR_REGIONS;
            } else {
                declaration = switch (frameworkId) {
                    case "AN0901" -> XiniFormatCodes.COMMENT_DROPPED;
                    case "AN0902" -> XiniFormatCodes.COMMENT_DUPLICATED;
                    case "AN0904" -> XiniFormatCodes.NOT_IDEMPOTENT;
                    case "AN0905" -> XiniFormatCodes.TOKENS_CHANGED;
                    default -> XiniFormatCodes.TOKENS_CHANGED;
                };
            }
            final Diagnostic.Builder builder;
            if (declaration == XiniFormatCodes.KEPT_ERROR_REGIONS) {
                builder = Diagnostic.builder(declaration,
                        declaration.message(Arg.count("regions", retainedRegions, "region", "regions")));
            } else {
                builder = Diagnostic.builder(declaration, declaration.message());
            }
            final Span span = Span.of(unit, problem.range().start(), problem.range().end());
            diagnostics.add(builder.label(Label.primary(span))
                    .note("reported by the framework as " + frameworkId)
                    .build());
        }
        return DiagnosticList.of(diagnostics).sortedByLocation().all();
    }

    /**
     * Counts the outermost non-root error-containing nodes selected by the framework's verbatim policy.
     *
     * @param root syntax-tree root
     * @param cancellation token checked during the iterative walk
     * @return non-negative retained-region count
     */
    private static int countRetainedRegions(@NotNull final SyntaxNode root,
                                            @NotNull final Cancellation cancellation) {
        int count = 0;
        final Deque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode current = stack.pop();
            final List<SyntaxNode> children = current.children();
            for (int index = children.size() - 1; index >= 0; index--) {
                cancellation.checkCancelled();
                final SyntaxNode child = children.get(index);
                if (child.containsError()) {
                    count++;
                } else {
                    stack.push(child);
                }
            }
        }
        return count;
    }
}
