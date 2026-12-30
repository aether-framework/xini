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

package de.splatgames.aether.xini.syntax.view.condition;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to one branch of a conditional group.
 *
 * <p>Item accessors select direct children only. Nested group content is reached through its own view. Content after a
 * section header is reached through that section. Recovered branches remain inspectable. The view is immutable and
 * thread-safe.
 *
 * @param syntax wrapped conditional branch node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionalBranchView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes ordinary section nodes, as the package-private type of {@link SectionView} does for the file view.
     *
     * <p>Duplicated: {@code SectionView.SECTION_TYPE} has the same kind and factory. A change to one is made to both.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final ViewType<SectionView> SECTION_TYPE = ViewType.of(XiniKind.SECTION.kind(), SectionView::new);

    /**
     * Classifies conditional branch positions.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * First branch opened by if, ifdef or ifndef.
         */
        IF,
        /**
         * Additional branch opened by elif.
         */
        ELIF,
        /**
         * Final fallback branch opened by else.
         */
        ELSE
    }

    /**
     * Describes every conditional branch node kind.
     */
    @NotNull
    public static final ViewType<ConditionalBranchView> TYPE =
            ViewType.of(XiniKindSets.CONDITIONAL_BRANCHES, ConditionalBranchView::new);

    /**
     * Validates that the wrapped node is a conditional branch without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionalBranchView {
        syntax = ViewSupport.requireKind(syntax, XiniKindSets.CONDITIONAL_BRANCHES,
                "IF_BRANCH, ELIF_BRANCH or ELSE_BRANCH");
    }

    /**
     * Returns the branch position represented by the wrapped node kind.
     *
     * @return branch kind
     * @throws IllegalStateException if the validated syntax kind becomes unavailable
     */
    @NotNull
    @Contract(pure = true)
    public Kind branchKind() {
        return switch (XiniKind.of(this.syntax.kind())) {
            case IF_BRANCH -> Kind.IF;
            case ELIF_BRANCH -> Kind.ELIF;
            case ELSE_BRANCH -> Kind.ELSE;
            default -> throw new IllegalStateException("validated conditional branch has an unsupported kind");
        };
    }

    /**
     * Returns the first direct conditional directive child.
     *
     * @return opening directive, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public ConditionalDirectiveView directive() {
        for (int index = 0; index < this.syntax.elementCount(); index++) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode node && ConditionalDirectiveView.TYPE.accepts(node.kind())) {
                return ConditionalDirectiveView.TYPE.cast(node);
            }
        }
        return null;
    }

    /**
     * Returns direct ordinary directive children in file order.
     *
     * @return a fresh unmodifiable list, excluding conditional directives
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<DirectiveView> directives() {
        return this.children(DirectiveView.TYPE);
    }

    /**
     * Returns direct entry children in file order.
     *
     * @return a fresh unmodifiable list of entries
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<EntryView> entries() {
        return this.children(EntryView.TYPE);
    }

    /**
     * Returns direct function item children in file order.
     *
     * @return a fresh unmodifiable list of functions
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FunctionItemView> functions() {
        return this.children(FunctionItemView.TYPE);
    }

    /**
     * Returns direct check item children in file order.
     *
     * @return a fresh unmodifiable list of checks
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<CheckItemView> checks() {
        return this.children(CheckItemView.TYPE);
    }

    /**
     * Returns direct script block children in file order.
     *
     * @return a fresh unmodifiable list of script blocks
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ScriptBlockView> scriptBlocks() {
        return this.children(ScriptBlockView.TYPE);
    }

    /**
     * Returns directly nested conditional groups in file order.
     *
     * @return a fresh unmodifiable list of groups
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ConditionalGroupView> conditionalGroups() {
        return this.children(ConditionalGroupView.TYPE);
    }

    /**
     * Returns direct named section children in file order.
     *
     * @return a fresh unmodifiable list, empty for a branch contained by the header
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SectionView> sections() {
        return this.children(ConditionalBranchView.SECTION_TYPE);
    }

    /**
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ConditionalBranchView", this.syntax);
    }
}
