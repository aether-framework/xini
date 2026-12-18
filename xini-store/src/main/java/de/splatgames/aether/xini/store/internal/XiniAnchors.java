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
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.nodes.syntax.anchor.AnchorMap;
import de.splatgames.aether.nodes.syntax.anchor.AnchorPolicy;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Defines stable syntax anchors for XINI sections, entries and conditional scopes.
 *
 * <h2>Stability</h2>
 * An id survives a reparse, value and trivia edits, and insertion or removal of another name or kind in the same scope.
 * Conditional groups and branches are positional scopes, so equal key names in different branches remain independent.
 * Equal names in one scope use document-order disambiguators; inserting or removing an equal predecessor renumbers
 * later
 * ids. Groups are positional as well and are renumbered by a preceding group. Renaming or moving an item to another
 * branch produces another id. Callers rebuild a map after every applied batch.
 *
 * <p>Names preserve path-segment spelling, including quotes. An anchor id can therefore contain arbitrarily long key
 * text and must be bounded before it is used in a diagnostic or exception message.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnchorMap
 */
@ApiStatus.Internal
public final class XiniAnchors {

    /**
     * Node kinds that open stable item scopes.
     */
    @NotNull
    private static final KindSet ITEMS = XiniKind.KINDS.setOf(
            XiniKind.ROOT_SECTION, XiniKind.SECTION, XiniKind.ENTRY, XiniKind.CONDITIONAL_GROUP,
            XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH, XiniKind.ELSE_BRANCH);

    /**
     * Shared pure item policy.
     */
    @NotNull
    private static final AnchorPolicy POLICY = AnchorPolicy.of(ITEMS, XiniAnchors::nameOf);

    /**
     * Prevents construction of the stateless namespace.
     */
    private XiniAnchors() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared item and naming policy.
     *
     * @return immutable policy for sections, entries, groups and branches
     */
    @NotNull
    public static AnchorPolicy policy() {
        return POLICY;
    }

    /**
     * Builds an anchor map without a cancellation request.
     *
     * @param tree immutable syntax tree
     * @return a new map in document order
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    public static AnchorMap map(@NotNull final SyntaxTree tree) {
        return AnchorMap.build(Objects.requireNonNull(tree, "tree"), POLICY);
    }

    /**
     * Builds an anchor map with the framework's bounded cancellation checks.
     *
     * @param tree immutable syntax tree
     * @param cancellation cooperative cancellation token
     * @return a new map in document order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static AnchorMap map(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        return AnchorMap.build(Objects.requireNonNull(tree, "tree"), POLICY,
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Derives the stable spelled name of one policy item.
     *
     * <p>Malformed paths, roots, groups, branches and nodes outside the policy return {@code null}. The function does
     * not
     * normalize, decode or canonicalize a segment.
     *
     * @param item candidate syntax node
     * @return dotted spelled path, direct INI name, or {@code null} for a positional or malformed item
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String nameOf(@NotNull final SyntaxNode item) {
        Objects.requireNonNull(item, "item");
        final XiniKind kind = XiniKind.of(item.kind());
        if (kind == XiniKind.ENTRY) {
            final EntryView entry = new EntryView(item);
            final KeyPathView path = entry.keyPath();
            if (path != null) {
                return path.isWellFormed() ? join(path.segments()) : null;
            }
            return entry.key();
        }
        if (kind == XiniKind.SECTION) {
            final SectionView section = new SectionView(item);
            final SectionPathView path = section.path();
            if (path != null) {
                return path.isWellFormed() ? join(path.segments()) : null;
            }
            return section.name();
        }
        return null;
    }

    /**
     * Finds the nearest strict ancestor that is a conditional branch.
     *
     * @param node node whose containing branch is requested
     * @return nearest IF, ELIF or ELSE branch, or {@code null} outside a branch
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static SyntaxNode enclosingBranch(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        SyntaxNode current = node.parent();
        while (current != null) {
            if (XiniKindSets.CONDITIONAL_BRANCHES.registry().equals(current.kind().registry())
                    && XiniKindSets.CONDITIONAL_BRANCHES.contains(current.kind())) {
                return current;
            }
            current = current.parent();
        }
        return null;
    }

    /**
     * Reports whether an anchor path contains a conditional branch step.
     *
     * @param id anchor id to inspect
     * @return {@code true} when the id or an enclosing step is an IF, ELIF or ELSE branch
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isConditional(@NotNull final AnchorId id) {
        AnchorId current = Objects.requireNonNull(id, "id");
        while (current != null) {
            if (XiniKindSets.CONDITIONAL_BRANCHES.registry().equals(current.kind().registry())
                    && XiniKindSets.CONDITIONAL_BRANCHES.contains(current.kind())) {
                return true;
            }
            current = current.parent();
        }
        return false;
    }

    /**
     * Joins at least one well-formed path segment without decoding its spelling.
     *
     * @param segments path segment tokens
     * @return dotted source spelling, or {@code null} for an empty path
     */
    @Nullable
    private static String join(@NotNull final List<SyntaxToken> segments) {
        if (segments.isEmpty()) {
            return null;
        }
        final StringBuilder result = new StringBuilder();
        for (final SyntaxToken segment : segments) {
            if (!result.isEmpty()) {
                result.append('.');
            }
            result.append(segment.text());
        }
        return result.toString();
    }
}
