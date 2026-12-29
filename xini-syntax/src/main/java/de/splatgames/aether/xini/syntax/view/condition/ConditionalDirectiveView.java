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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to one conditional control directive.
 *
 * <p>This view is deliberately separate from {@link DirectiveView}: conditional directives are structural children of
 * branches and groups rather than ordinary section directives. Accessors tolerate recovered syntax and do not report
 * diagnostics. The view is immutable and thread-safe.
 *
 * @param syntax wrapped conditional directive node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ConditionalDirectiveView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Classifies the eight source-level conditional directive forms.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Form {
        /**
         * Opens a group with an expression condition.
         */
        IF,
        /**
         * Opens a group when a symbol is defined.
         */
        IFDEF,
        /**
         * Opens a group when a symbol is not defined.
         */
        IFNDEF,
        /**
         * Continues a group with another expression condition.
         */
        ELIF,
        /**
         * Introduces the fallback branch.
         */
        ELSE,
        /**
         * Closes a group.
         */
        ENDIF,
        /**
         * Continues a group when a symbol is defined, from language version 1.1 on.
         *
         * @since 0.2.0
         */
        ELIFDEF,
        /**
         * Continues a group when a symbol is not defined, from language version 1.1 on.
         *
         * @since 0.2.0
         */
        ELIFNDEF
    }

    /**
     * Keyword kinds accepted by this view.
     */
    @NotNull
    private static final KindSet KEYWORDS = XiniKind.KINDS.setOf(XiniKind.KW_IF, XiniKind.KW_IFDEF,
            XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ELIFDEF,
            XiniKind.KW_ELIFNDEF);

    /**
     * Describes every conditional directive node kind.
     */
    @NotNull
    public static final ViewType<ConditionalDirectiveView> TYPE =
            ViewType.of(XiniKindSets.CONDITIONAL_DIRECTIVES, ConditionalDirectiveView::new);

    /**
     * Validates that the wrapped node is a conditional directive without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionalDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKindSets.CONDITIONAL_DIRECTIVES,
                "IF_DIRECTIVE, ELIF_DIRECTIVE, ELSE_DIRECTIVE or ENDIF_DIRECTIVE");
    }

    /**
     * Returns the source keyword.
     *
     * @return first conditional keyword token, or {@code null} under recovery
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken keyword() {
        return ViewSupport.firstToken(this.syntax, KEYWORDS);
    }

    /**
     * Classifies this directive from its retained keyword.
     *
     * @return source-level form, or {@code null} when the keyword is absent
     */
    @Nullable
    @Contract(pure = true)
    public Form form() {
        final SyntaxToken keyword = this.keyword();
        if (keyword == null) {
            return null;
        }
        return switch (XiniKind.of(keyword.kind())) {
            case KW_IF -> Form.IF;
            case KW_IFDEF -> Form.IFDEF;
            case KW_IFNDEF -> Form.IFNDEF;
            case KW_ELIF -> Form.ELIF;
            case KW_ELSE -> Form.ELSE;
            case KW_ENDIF -> Form.ENDIF;
            case KW_ELIFDEF -> Form.ELIFDEF;
            case KW_ELIFNDEF -> Form.ELIFNDEF;
            default -> null;
        };
    }

    /**
     * Returns the parsed condition of an if or elif directive.
     *
     * @return condition view, or {@code null} for another form or recovery
     */
    @Nullable
    @Contract(pure = true)
    public ConditionView condition() {
        final SyntaxNode condition = this.syntax.child(XiniKind.CONDITION.kind());
        return condition == null ? null : ConditionView.TYPE.cast(condition);
    }

    /**
     * Returns the direct symbol argument of an ifdef, ifndef, elifdef or elifndef directive.
     *
     * @return first direct argument token, or {@code null} when absent
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken symbol() {
        final Form form = this.form();
        return form == Form.IFDEF || form == Form.IFNDEF || form == Form.ELIFDEF || form == Form.ELIFNDEF
                ? ViewSupport.firstToken(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS) : null;
    }

    /**
     * Reports whether the directive has a keyword and no recovered error descendant.
     *
     * @return whether the directive has a complete syntax shape
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.keyword() != null && !this.syntax.containsError();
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
        return ViewSupport.describe("ConditionalDirectiveView", this.syntax);
    }
}
