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

package de.splatgames.aether.xini.syntax.view.unit;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides total typed access to one name and factor in a unit declaration.
 *
 * <p>A syntax-level unit name contains one or more ASCII letters. The factor remains one unclassified
 * {@code BARE_VALUE} token, such as {@code 20t}, {@code 0.5sec} or {@code -1}; its numeric and unit meaning is checked
 * above the syntax layer. Instances are immutable and thread-safe. Every accessor is linear in the direct children.
 *
 * @param syntax wrapped {@code UNIT_ENTRY} node
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitDeclarationView
 */
public record UnitEntryView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<UnitEntryView> TYPE = ViewType.of(XiniKind.UNIT_ENTRY.kind(), UnitEntryView::new);

    /**
     * Validates the wrapped unit-entry node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnitEntryView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.UNIT_ENTRY), "UNIT_ENTRY");
    }

    /**
     * Returns the ASCII-letter unit name token.
     *
     * @return direct name token, or {@code null} when recovery retained an invalid name
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return this.syntax.token(XiniKind.IDENT.kind());
    }

    /**
     * Returns the unit name exactly as written.
     *
     * @return name text, or {@code null} when {@link #nameToken()} is absent
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        final SyntaxToken token = this.nameToken();
        return token == null ? null : token.text();
    }

    /**
     * Returns the unclassified factor token behind the equals sign.
     *
     * @return direct bare-value token, or {@code null} when the factor is missing or has another form
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken factorToken() {
        return this.syntax.token(XiniKind.BARE_VALUE.kind());
    }

    /**
     * Returns the factor exactly as written and without splitting its amount and unit.
     *
     * @return factor text, or {@code null} when {@link #factorToken()} is absent
     */
    @Nullable
    @Contract(pure = true)
    public String factor() {
        final SyntaxToken token = this.factorToken();
        return token == null ? null : token.text();
    }

    /**
     * Reports whether the parser accepted the complete entry shape.
     *
     * <p>A lexer-flagged retained name or factor creates a recovery node, so an entry with a lexical diagnostic is not
     * well formed even when its tokens retain the expected kinds.
     *
     * @return {@code true} when name, equals sign and factor exist and no recovery node occurs below the entry
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.nameToken() != null && this.syntax.token(XiniKind.EQUALS.kind()) != null
                && this.factorToken() != null && !this.syntax.containsError();
    }

    /**
     * Returns kind and range without entry source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("UnitEntryView", this.syntax);
    }
}
