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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Finds the literals that a {@code mut fn} writes into a {@code secret} key, so that renderings can hide them.
 *
 * <p>The masked spans of a file cover the values of its secret entries. A script literal that a function assigns to a
 * secret key sits in the body of that function, outside those spans, and a source line of a diagnostic on the function
 * would show it. Every literal token in the body of a {@code mut fn} that writes a secret key by a path it names is
 * returned: the function is the unit, so a literal that only feeds the write is covered as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WrittenLiterals {

    /**
     * Prevents instances.
     */
    private WrittenLiterals() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the literal spans of the functions of one document that write a secret key.
     *
     * @param document the document
     * @param resource the resource of the document
     * @param scripts the audited script rows of the load
     * @param secrets the paths of the secret keys of the load
     * @param cancellation cooperative cancellation token
     * @return the spans in source order; empty when no function writes a secret key
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<Span> of(@NotNull final XiniDocument document, @NotNull final ResourceId resource,
                         @NotNull final List<AuditedScript> scripts, @NotNull final Set<XiniPath> secrets,
                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(scripts, "scripts");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Span> spans = new ArrayList<>();
        for (final AuditedScript script : scripts) {
            cancellation.checkCancelled();
            if (script.kind() != AuditedScript.Kind.MUT_FUNCTION || !script.file().equals(resource)
                    || script.writes().stream().noneMatch(secrets::contains)) {
                continue;
            }
            final SyntaxNode function = function(document.syntax().root(), script.offset(), cancellation);
            if (function != null) {
                literals(function, document.unit().id(), spans, cancellation);
            }
        }
        spans.sort(Comparator.comparingInt(Span::start));
        return spans;
    }

    /**
     * Finds the function item that holds an offset.
     *
     * @param root the root of the syntax tree
     * @param offset the offset
     * @param cancellation cooperative cancellation token
     * @return the item, or {@code null} when none holds the offset
     */
    @Nullable
    private static SyntaxNode function(@NotNull final SyntaxNode root, final int offset,
                                       @NotNull final Cancellation cancellation) {
        final ArrayDeque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = stack.pop();
            for (int index = 0; index < node.elementCount(); index++) {
                if (!(node.element(index) instanceof final SyntaxNode child)
                        || child.range().start() > offset || offset >= child.range().end()) {
                    continue;
                }
                if (XiniKind.of(child.kind()) == XiniKind.FN_ITEM) {
                    return child;
                }
                stack.push(child);
            }
        }
        return null;
    }

    /**
     * Adds the spans of every string and number literal below a node.
     *
     * @param start the node
     * @param unit the source id of the document
     * @param spans the destination
     * @param cancellation cooperative cancellation token
     */
    private static void literals(@NotNull final SyntaxNode start,
                                 @NotNull final SourceId unit,
                                 @NotNull final List<Span> spans, @NotNull final Cancellation cancellation) {
        final ArrayDeque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(start);
        while (!stack.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = stack.pop();
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    stack.push(child);
                } else if (element instanceof final SyntaxToken token
                        && (XiniKindSets.STRINGS.contains(token.kind())
                        || XiniKindSets.NUMBER_LITERALS.contains(token.kind()))) {
                    spans.add(Span.of(unit, token.range().start(), token.range().end()));
                }
            }
        }
    }

    /**
     * Merges spans into an ascending list of disjoint, non-adjacent spans.
     *
     * @param first the spans of the first list, ascending, disjoint and non-adjacent
     * @param second the spans of the second list, in any order
     * @return the union as ascending, disjoint, non-adjacent spans
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static List<Span> merge(@NotNull final List<Span> first, @NotNull final List<Span> second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        if (second.isEmpty()) {
            return first;
        }
        final List<Span> all = new ArrayList<>(first.size() + second.size());
        all.addAll(first);
        all.addAll(second);
        all.sort(Comparator.comparingInt(Span::start));
        final List<Span> merged = new ArrayList<>(all.size());
        Span current = all.getFirst();
        for (int index = 1; index < all.size(); index++) {
            final Span next = all.get(index);
            if (next.start() <= current.end()) {
                current = Span.of(current.unit(), current.start(), Math.max(current.end(), next.end()));
            } else {
                merged.add(current);
                current = next;
            }
        }
        merged.add(current);
        return merged;
    }
}
