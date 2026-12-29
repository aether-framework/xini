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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides total typed access to the root node of one parsed file.
 *
 * <p>The optional root section contains entries before the first named section. Ordinary sections retain file order and
 * do not include that root section. Accessors tolerate recovered syntax and never report diagnostics. The view is an
 * immutable, thread-safe value over an immutable positioned node.
 *
 * @param syntax wrapped {@code FILE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FileView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<FileView> TYPE = ViewType.of(XiniKind.FILE.kind(), FileView::new);

    /**
     * Validates that the wrapped node is a file without exposing source text in failures.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a {@code FILE} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FILE), "FILE");
    }

    /**
     * Returns the leading directive header.
     *
     * @return header view, or {@code null} when no directive precedes the first body item
     */
    @Nullable
    @Contract(pure = true)
    public HeaderView header() {
        return this.child(HeaderView.TYPE);
    }

    /**
     * Returns entries before the first section header as a root-section view.
     *
     * @return the root section, or {@code null} when no ordinary item precedes the first section
     */
    @Nullable
    @Contract(pure = true)
    public SectionView rootSection() {
        return this.child(SectionView.ROOT_TYPE);
    }

    /**
     * Returns ordinary sections in file order, excluding the root section.
     *
     * @return a fresh unmodifiable list of ordinary sections
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SectionView> sections() {
        return this.children(SectionView.SECTION_TYPE);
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
        return ViewSupport.describe("FileView", this.syntax);
    }
}
