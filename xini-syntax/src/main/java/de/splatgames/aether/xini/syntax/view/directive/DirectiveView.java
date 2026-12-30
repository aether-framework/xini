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

package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides common, total access to every recognized directive node.
 *
 * <p>A view is well formed when it has a keyword and no error descendant. A malformed directive defines nothing and is
 * not meant to be diagnosed again by semantic consumers. A well-formed view has passed only its syntax shape: module
 * names, paths, literals and conditional placement still require semantic validation. Arguments retain source spelling;
 * strings are not decoded and script modes are not interpreted.
 *
 * <p>Placement diagnostics do not add an error child. A header-only directive in {@link SectionView#directives()} is
 * therefore well formed but has no effect. Of repeated {@code #module} and {@code #scripts} directives in
 * {@link HeaderView#directives()}, only the first has an effect. A {@code #xini} view never selects a language version:
 * only the marker-position line does that before parsing. Consumers must not report placement diagnostics again.
 *
 * <p>Implementations are immutable and thread-safe values over immutable positioned nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public sealed interface DirectiveView extends AstView
        permits XiniDirectiveView, ModuleDirectiveView, IncludeDirectiveView, ScriptsDirectiveView,
        FeatureDirectiveView, DefineDirectiveView, UndefDirectiveView, MessageDirectiveView, RegionDirectiveView,
        ReservedDirectiveView {

    /**
     * Describes the disjoint union of all directive node views.
     */
    @NotNull
    ViewType<DirectiveView> TYPE = DirectiveViewTypes.TYPE;

    /**
     * Returns the first direct directive keyword token.
     *
     * @return keyword token, or {@code null} for recovered foreign-shaped syntax
     */
    @Nullable
    @Contract(pure = true)
    default SyntaxToken keyword() {
        return ViewSupport.firstToken(this.syntax(), XiniKindSets.DIRECTIVE_KEYWORDS);
    }

    /**
     * Returns direct argument tokens in file order, excluding tokens nested in recovery nodes.
     *
     * @return a fresh unmodifiable argument list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    default @Unmodifiable List<SyntaxToken> arguments() {
        return ViewSupport.tokens(this.syntax(), ViewSupport.DIRECTIVE_ARGUMENTS);
    }

    /**
     * Reports whether syntax validation accepted the directive shape.
     *
     * @return {@code true} when a keyword exists and no error node occurs below the directive
     */
    @Contract(pure = true)
    default boolean isWellFormed() {
        return this.keyword() != null && !this.syntax().containsError();
    }
}
