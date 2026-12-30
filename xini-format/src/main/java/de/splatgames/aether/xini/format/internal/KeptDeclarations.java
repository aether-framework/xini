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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Remembers the declarations of a file that have no safe layout and therefore stay as the author wrote them.
 *
 * <p>A layout that loses a comment or changes again in a second run is an error of one declaration, not of the file.
 * The formatter asks for the declaration around the place of such an error and tries again without it. A declaration
 * is known by its number in the order of the file, because the parse of the formatted text has the same declarations
 * with other nodes. Instances belong to one request and are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class KeptDeclarations {

    /**
     * Largest number of further attempts for one file, each of which costs as much as formatting it once.
     */
    private static final int MAX_ROUNDS = 16;

    /**
     * Numbers of the declarations that stay.
     */
    @NotNull
    private final Set<Integer> numbers = new HashSet<>();

    /**
     * Declaration that stays by the offset of the error in it. A place whose declaration was not large enough has the
     * one around that.
     */
    @NotNull
    private final Map<Integer, TextRange> places = new TreeMap<>();

    /**
     * Number of attempts asked for.
     */
    private int rounds;

    /**
     * Creates the empty set of a request.
     */
    public KeptDeclarations() {
    }

    /**
     * Keeps the declarations in which an attempt went wrong.
     *
     * @param root root of the file
     * @param failures findings of the attempt; those that are no formatter error do not count
     * @param cancellation token that ends the walk
     * @return whether another attempt can succeed, because a declaration was added
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    public boolean add(@NotNull final SyntaxNode root, @NotNull final List<Diagnostic> failures,
                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(failures, "failures");
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.rounds++ == MAX_ROUNDS) {
            return false;
        }
        final NavigableSet<Integer> failed = new TreeSet<>();
        for (final Diagnostic failure : failures) {
            final Span span = failure.severity() == Severity.BUG ? failure.anchorSpan() : null;
            if (span != null) {
                failed.add(span.start());
            }
        }
        final Iterator<Map.Entry<Integer, SyntaxNode>> declarations =
                declarations(root, cancellation).entrySet().iterator();
        final Deque<Map.Entry<Integer, SyntaxNode>> around = new ArrayDeque<>();
        final Set<Integer> added = new HashSet<>();
        Map.Entry<Integer, SyntaxNode> next = declarations.hasNext() ? declarations.next() : null;
        // An outer declaration comes before those in it, so one pass over the file meets each place with all around it.
        for (final int place : failed) {
            while (next != null && next.getValue().range().start() <= place) {
                cancellation.checkCancelled();
                around.push(next);
                next = declarations.hasNext() ? declarations.next() : null;
            }
            around.removeIf(declaration -> declaration.getValue().range().end() <= place);
            for (final Map.Entry<Integer, SyntaxNode> declaration : around) {
                if (!this.numbers.contains(declaration.getKey())) {
                    if (added.add(declaration.getKey())) {
                        this.places.put(place, declaration.getValue().range());
                    }
                    break;
                }
            }
        }
        return this.numbers.addAll(added);
    }

    /**
     * Returns the nodes of the declarations that stay.
     *
     * @param root root of the file or of its formatted text
     * @param cancellation token that ends the walk
     * @return the nodes
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public @Unmodifiable Set<SyntaxNode> nodes(@NotNull final SyntaxNode root,
                                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.numbers.isEmpty()) {
            return Set.of();
        }
        final Map<Integer, SyntaxNode> declarations = declarations(root, cancellation);
        final Set<SyntaxNode> nodes = new HashSet<>();
        for (final Integer number : this.numbers) {
            cancellation.checkCancelled();
            final SyntaxNode node = declarations.get(number);
            if (node != null) {
                nodes.add(node);
            }
        }
        return Collections.unmodifiableSet(nodes);
    }

    /**
     * Reports the declarations that stay.
     *
     * @param unit identity of the file
     * @return a note for each place without a safe layout, with the declaration as its second label
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<Diagnostic> notes(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        return this.places.entrySet().stream().map(place -> Diagnostic.builder(
                        XiniFormatCodes.DECLARATION_KEPT, XiniFormatCodes.DECLARATION_KEPT.message())
                .label(Label.primary(Span.of(unit, place.getKey(), place.getKey())))
                .label(Label.secondary(Span.of(unit, place.getValue().start(), place.getValue().end()),
                        "this part keeps its layout"))
                .build()).toList();
    }

    /**
     * Numbers the declarations of a file.
     *
     * @param root root of the file
     * @param cancellation token that ends the walk
     * @return the declarations by their number, an outer one before those in it
     */
    @NotNull
    private static Map<Integer, SyntaxNode> declarations(@NotNull final SyntaxNode root,
                                                         @NotNull final Cancellation cancellation) {
        final Map<Integer, SyntaxNode> declarations = new TreeMap<>();
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            cancellation.checkCancelled();
            final SyntaxNode node = pending.pop();
            if (isDeclaration(node)) {
                declarations.put(declarations.size(), node);
            }
            for (final SyntaxNode child : node.children().reversed()) {
                pending.push(child);
            }
        }
        return declarations;
    }

    /**
     * Reports whether a node can stay as it is while the text around it is formatted.
     *
     * @param node the node
     * @return whether it is an entry, a unit, an item of a script or a part of the file that holds them
     */
    private static boolean isDeclaration(@NotNull final SyntaxNode node) {
        return XiniKindSets.SCRIPT_ITEMS.contains(node.kind()) || switch (XiniKind.KINDS.require(node.kind())) {
            case ENTRY, UNIT_DECLARATION, FN_ITEM, CHECK_ITEM, SCRIPT_BLOCK, SECTION, ROOT_SECTION, HEADER -> true;
            default -> false;
        };
    }
}
