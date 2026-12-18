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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Selects a shared insertion placement for planner and document-editor operations.
 *
 * <p>The selector prefers the last unconditional top-level matching section and can optionally fall back to the last
 * active conditional section. It has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Placement {

    /**
     * Prevents construction of the stateless namespace.
     */
    private Placement() {
        throw new AssertionError("no instances");
    }

    /**
     * Selects a placement against one unchanged syntax tree.
     *
     * @param tree owning tree
     * @param rootSection top-level root-section node, tree root as an empty-root sentinel, or {@code null}
     * @param headers matching non-root sections in document order
     * @param admitConditional whether the final conditional header may be selected as fallback
     * @return immutable placement choice
     * @throws NullPointerException if {@code tree}, {@code headers}, or an element is {@code null}
     * @throws IllegalArgumentException if a candidate belongs to another tree or has another kind
     */
    @NotNull
    @Contract(pure = true)
    public static Choice choose(@NotNull final SyntaxTree tree, @Nullable final SyntaxNode rootSection,
                                @NotNull final List<Candidate> headers, final boolean admitConditional) {
        return choose(tree, rootSection, headers, admitConditional, Cancellation.NONE);
    }

    /**
     * Selects a placement with cooperative cancellation of input-shaped scans.
     *
     * @param tree owning tree
     * @param rootSection top-level root-section node, tree root as an empty-root sentinel, or {@code null}
     * @param headers matching non-root sections in document order
     * @param admitConditional whether the final conditional header may be selected as fallback
     * @param cancellation cooperative token
     * @return immutable placement choice
     * @throws NullPointerException if {@code tree}, {@code headers}, {@code cancellation}, or an element is
     *         {@code null}
     * @throws IllegalArgumentException if a candidate belongs to another tree or has another kind
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Choice choose(@NotNull final SyntaxTree tree, @Nullable final SyntaxNode rootSection,
                                @NotNull final List<Candidate> headers, final boolean admitConditional,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (rootSection != null) {
            if (rootSection.equals(tree.root())) {
                return new Choice(tree.root(), null, false, false);
            }
            requireNode(tree, rootSection, XiniKind.ROOT_SECTION);
            return new Choice(rootSection, lastDirectEntry(rootSection, cancellation), false, false);
        }
        Candidate unconditional = null;
        Candidate conditional = null;
        for (final Candidate candidate : headers) {
            cancellation.checkCancelled();
            Objects.requireNonNull(candidate, "headers element");
            requireNode(tree, candidate.section(), XiniKind.SECTION);
            if (!candidate.conditional() && Objects.equals(candidate.section().parent(), tree.root())) {
                unconditional = candidate;
            } else if (candidate.conditional()) {
                conditional = candidate;
            }
        }
        if (unconditional != null) {
            return inSection(unconditional, cancellation);
        }
        if (admitConditional && conditional != null) {
            return inSection(conditional, cancellation);
        }
        return new Choice(tree.root(), null, true, false);
    }

    /**
     * Selects an entry or header inside one section candidate.
     *
     * @param candidate selected candidate
     * @param cancellation cooperative token
     * @return choice after its last direct line entry or header
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Choice inSection(@NotNull final Candidate candidate,
                                    @NotNull final Cancellation cancellation) {
        final SyntaxNode section = candidate.section();
        final SyntaxNode entry = lastDirectEntry(section, cancellation);
        final SyntaxNode header = section.child(XiniKind.SECTION_HEADER.kind());
        return new Choice(section, entry == null ? Objects.requireNonNull(header, "section header") : entry,
                false, candidate.conditional());
    }

    /**
     * Finds the final direct entry that owns one complete line.
     *
     * @param section section or root-section node
     * @return final line entry, or {@code null}
     * @throws NullPointerException if {@code section} is {@code null}
     * @throws IllegalArgumentException if the node has another kind
     */
    @Nullable
    @Contract(pure = true)
    public static SyntaxNode lastDirectEntry(@NotNull final SyntaxNode section) {
        return lastDirectEntry(section, Cancellation.NONE);
    }

    /**
     * Finds the final direct line entry with cooperative cancellation.
     *
     * @param section section or root-section node
     * @param cancellation cooperative token
     * @return final line entry, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node has another kind
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static SyntaxNode lastDirectEntry(@NotNull final SyntaxNode section,
                                              @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final XiniKind kind = XiniKind.of(section.kind());
        if (kind != XiniKind.SECTION && kind != XiniKind.ROOT_SECTION) {
            throw new IllegalArgumentException("expected SECTION or ROOT_SECTION");
        }
        final List<SyntaxNode> children = section.children();
        for (int index = children.size() - 1; index >= 0; index--) {
            cancellation.checkCancelled();
            final SyntaxNode child = children.get(index);
            if (XiniKind.of(child.kind()) == XiniKind.ENTRY && ItemExtent.of(child).isLineItem()) {
                return child;
            }
        }
        return null;
    }

    /**
     * Returns a bounded node identity without reading source text.
     *
     * @param node syntax node to identify
     * @return node kind and absolute range
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    private static String nodeIdentity(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        return node.kind().name() + '@' + node.range().start() + ".." + node.range().end();
    }

    /**
     * Validates one candidate's tree and kind.
     *
     * @param tree expected tree
     * @param node candidate node
     * @param kind required kind
     * @throws IllegalArgumentException if the node does not belong or has another kind
     */
    private static void requireNode(@NotNull final SyntaxTree tree, @NotNull final SyntaxNode node,
                                    @NotNull final XiniKind kind) {
        if (!node.tree().equals(tree) || XiniKind.of(node.kind()) != kind) {
            throw new IllegalArgumentException("placement node does not match its tree and required kind");
        }
    }

    /**
     * Describes one matching active section header.
     *
     * @param section complete {@code SECTION} node
     * @param conditional whether it lies in an active conditional branch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Candidate(@NotNull SyntaxNode section, boolean conditional) {

        /**
         * Validates one candidate.
         *
         * @throws NullPointerException if {@code section} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Candidate {
            Objects.requireNonNull(section, "section");
        }

        /**
         * Returns a bounded source-text-free candidate summary.
         *
         * @return node identity and conditional flag
         */
        @NotNull
        @Override
        public String toString() {
            return "Placement.Candidate[" + nodeIdentity(this.section) + ", conditional=" + this.conditional + ']';
        }
    }

    /**
     * Captures one placement selected against an unchanged tree.
     *
     * @param container section or file container used for style inference
     * @param after item after which to insert, or {@code null} for body start or a new section
     * @param newSection whether append creates a new non-root section
     * @param conditional whether the chosen location is conditional
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Choice(@NotNull SyntaxNode container, @Nullable SyntaxNode after, boolean newSection,
                         boolean conditional) {

        /**
         * Validates one choice.
         *
         * @throws NullPointerException if {@code container} is {@code null}
         * @throws IllegalArgumentException if a new section has a preceding item or is conditional
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Choice {
            Objects.requireNonNull(container, "container");
            if (newSection && (after != null || conditional)) {
                throw new IllegalArgumentException("a new-section placement has no preceding or conditional item");
            }
        }

        /**
         * Returns the unchanged-source insertion offset.
         *
         * @param tree owning syntax tree
         * @return insertion or append offset
         * @throws NullPointerException if {@code tree} is {@code null}
         * @throws IllegalArgumentException if the choice belongs to another tree
         */
        public int offset(@NotNull final SyntaxTree tree) {
            Objects.requireNonNull(tree, "tree");
            if (!this.container.tree().equals(tree)) {
                throw new IllegalArgumentException("choice belongs to another tree");
            }
            if (this.newSection) {
                return tree.textLength();
            }
            if (this.after == null) {
                return TreeEdits.startOfBody(tree);
            }
            return ItemExtent.of(this.after).lineEnd();
        }

        /**
         * Returns a bounded source-text-free placement summary.
         *
         * @return node identities and placement flags
         */
        @NotNull
        @Override
        public String toString() {
            final String afterText = this.after == null ? "none" : nodeIdentity(this.after);
            return "Placement.Choice[container=" + nodeIdentity(this.container) + ", after=" + afterText
                    + ", newSection=" + this.newSection + ", conditional=" + this.conditional + ']';
        }
    }
}
