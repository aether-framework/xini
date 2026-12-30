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

package de.splatgames.aether.xini.syntax.view;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides total typed access to a root or ordinary section.
 *
 * <p>A root section has no header or name. At INI level an ordinary header exposes one opaque name token. At XINI
 * level modifiers and a hierarchical path are nested in the header, so {@link #nameToken()} and {@link #name()} return
 * {@code null}. An ordinary section without either form represents empty or recovered syntax. Error children are
 * excluded from {@link #entries()}. The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code ROOT_SECTION} or {@code SECTION} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SectionView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Accepted section node kinds.
     */
    @NotNull
    private static final KindSet KINDS = XiniKind.KINDS.setOf(XiniKind.ROOT_SECTION, XiniKind.SECTION);

    /**
     * Describes both root and ordinary section nodes.
     */
    @NotNull
    public static final ViewType<SectionView> TYPE = ViewType.of(KINDS, SectionView::new);

    /**
     * Describes root-section nodes for file accessors.
     */
    @NotNull
    static final ViewType<SectionView> ROOT_TYPE = ViewType.of(XiniKind.ROOT_SECTION.kind(), SectionView::new);

    /**
     * Describes ordinary section nodes for file accessors.
     *
     * <p>Duplicated: {@link de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView} keeps its own
     * {@code SECTION_TYPE} with the same kind and factory, since it lies in another package. A change to one is made
     * to both.
     *
     * @since 0.2.0
     */
    @NotNull
    static final ViewType<SectionView> SECTION_TYPE = ViewType.of(XiniKind.SECTION.kind(), SectionView::new);

    /**
     * Describes ordinary section nodes for file accessors.
     *
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public static final ViewType<SectionView> NAMED_TYPE = SECTION_TYPE;

    /**
     * Validates that the wrapped node is one of the two section forms.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a section node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SectionView {
        syntax = ViewSupport.requireKind(syntax, KINDS, "ROOT_SECTION or SECTION");
    }

    /**
     * Reports whether the view wraps entries before the first section header.
     *
     * @return {@code true} exactly for a {@code ROOT_SECTION} node
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.syntax.kind().equals(XiniKind.ROOT_SECTION.kind());
    }

    /**
     * Returns contextual modifiers attached to an ordinary section header.
     *
     * @return a fresh unmodifiable list, empty for a root section or absent modifiers
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ModifierView> modifiers() {
        final SyntaxNode header = this.syntax.child(XiniKind.SECTION_HEADER.kind());
        if (header == null) {
            return Collections.unmodifiableList(new ArrayList<>());
        }
        final SyntaxNode list = header.child(XiniKind.MODIFIER_LIST.kind());
        return list == null ? Collections.unmodifiableList(new ArrayList<>())
                : ViewSupport.children(list, ModifierView.TYPE);
    }

    /**
     * Returns the XINI-level section path.
     *
     * @return path view, or {@code null} for a root, INI-level or recovered header
     */
    @Nullable
    @Contract(pure = true)
    public SectionPathView path() {
        final SyntaxNode header = this.syntax.child(XiniKind.SECTION_HEADER.kind());
        if (header == null) {
            return null;
        }
        final SyntaxNode path = header.child(XiniKind.SECTION_PATH.kind());
        return path == null ? null : SectionPathView.TYPE.cast(path);
    }

    /**
     * Returns the INI-level name token nested in the section-header child.
     *
     * @return the trimmed name token, or {@code null} for root, XINI-level, empty or recovered headers
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        final SyntaxNode header = this.syntax.child(XiniKind.SECTION_HEADER.kind());
        return header == null ? null : header.token(XiniKind.SECTION_TEXT.kind());
    }

    /**
     * Returns the opaque section name exactly as written after profile trimming.
     *
     * @return the name text, or {@code null} when {@link #nameToken()} is absent
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        final SyntaxToken token = this.nameToken();
        return token == null ? null : token.text();
    }

    /**
     * Returns direct directive children in file order.
     *
     * <p>Header-only directives are retained after a placement diagnostic for lossless tooling, but are void in a
     * section even when their syntax is well formed. Directives inside conditional groups are reached through those
     * groups. Consumers must not report that placement diagnostic again.
     *
     * @return a fresh unmodifiable list, empty when the section has no directives
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<DirectiveView> directives() {
        return this.children(DirectiveView.TYPE);
    }

    /**
     * Returns valid entries in document order, excluding recovered error nodes.
     *
     * @return a fresh unmodifiable list of entries
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<EntryView> entries() {
        return this.children(EntryView.TYPE);
    }

    /**
     * Returns function items declared directly in this section.
     *
     * @return a fresh unmodifiable list of functions in document order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<FunctionItemView> functions() {
        return this.children(FunctionItemView.TYPE);
    }

    /**
     * Returns check items declared directly in this section.
     *
     * @return a fresh unmodifiable list of checks in document order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<CheckItemView> checks() {
        return this.children(CheckItemView.TYPE);
    }

    /**
     * Returns script blocks declared directly in this section.
     *
     * @return a fresh unmodifiable list of script blocks in document order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ScriptBlockView> scriptBlocks() {
        return this.children(ScriptBlockView.TYPE);
    }

    /**
     * Returns direct conditional group children in file order.
     *
     * @return a fresh unmodifiable list, excluding groups nested in branches
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ConditionalGroupView> conditionalGroups() {
        return this.children(ConditionalGroupView.TYPE);
    }

    /**
     * Returns unit declarations that are direct children of the section in document order.
     *
     * <p>A declaration retained in a named section is included even though it carries a placement diagnostic.
     * Declarations nested inside a conditional group belong to that group rather than this direct-child list.
     *
     * @return a fresh unmodifiable list of unit declarations
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<UnitDeclarationView> unitDeclarations() {
        return this.children(UnitDeclarationView.TYPE);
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
        return ViewSupport.describe("SectionView", this.syntax);
    }
}
