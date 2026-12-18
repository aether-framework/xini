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
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides typed access to the leading directive header of a parsed file.
 *
 * <p>The header contains directive nodes before the first section or key in file order. Comments and blank lines may be
 * retained as their trivia, while comments between the final directive and first body item belong to that body item.
 * Accessors tolerate recovered directives and never report diagnostics.
 *
 * <h2>Usage</h2>
 * The path tokens retain their quotes and can be selected by directive subtype.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readHeader :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "#xini 1\n#include 'base.xini'\n#include? 'local.ini'\n[server]\n")));
 * final HeaderView header = new FileView(parse.tree().root()).header();
 * final List<String> paths = new ArrayList<>();
 * if (header != null) {
 *     for (final DirectiveView directive : header.directives()) {
 *         if (directive instanceof IncludeDirectiveView include && include.path() != null) {
 *             paths.add(include.path().text());
 *         }
 *     }
 * }
 * return String.join(" ", paths);   // 'base.xini' 'local.ini'
 * }
 * <!-- @formatter:on -->
 *
 * <p>The view is immutable and thread-safe.
 *
 * @param syntax wrapped {@code HEADER} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record HeaderView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<HeaderView> TYPE = ViewType.of(XiniKind.HEADER.kind(), HeaderView::new);

    /**
     * Validates that the wrapped node is a header without exposing source text in failures.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not a {@code HEADER} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public HeaderView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.HEADER), "HEADER");
    }

    /**
     * Returns directive views in file order.
     *
     * <p>The list includes malformed and placement-rejected direct children. Directives inside a conditional group are
     * reached through that group's branches. The first {@code #module} and {@code #scripts} directive is effective;
     * later well-formed views remain present so tools can preserve their source text.
     *
     * @return a fresh unmodifiable list, including malformed directives
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<DirectiveView> directives() {
        return this.children(DirectiveView.TYPE);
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
     * Returns the kind and semantic range without source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("HeaderView", this.syntax);
    }
}
