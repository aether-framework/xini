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
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides total typed access to one file-level unit declaration.
 *
 * <p>A declaration consists of optional contextual modifiers, optional {@code pub}, a name, an optional base-type
 * annotation and a braced list of {@code name = factor} entries. The absence of a base annotation means {@code long} to
 * the language model; the syntax view returns {@code null} because no annotation was written. A declaration after the
 * first section remains structurally well formed even though the parser reports {@code XINI1131} for its placement.
 *
 * <p>{@link #isWellFormed()} is false when the declaration has no name, has no closing curly bracket or contains a
 * recovery node. A lexer-flagged retained unit name or factor creates such a node. Consumers define no units from such
 * a declaration, but may still use the available name to avoid a duplicate shape diagnostic. Instances are immutable
 * and thread-safe. Each accessor is linear in the number of direct children.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readUnitDeclaration :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "pub unit Ticks: long { t = 1, sec = 20t }\n[game]\n")));
 * final UnitDeclarationView unit = new FileView(parse.tree().root()).rootSection().unitDeclarations().get(0);
 * final UnitEntryView second = unit.entries().get(1);
 * return unit.name() + " " + unit.isPublic() + " " + second.name() + "=" + second.factor(); // Ticks true sec=20t
 * }
 * <!-- @formatter:on -->
 *
 * @param syntax wrapped {@code UNIT_DECLARATION} node
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitEntryView
 */
public record UnitDeclarationView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<UnitDeclarationView> TYPE = ViewType.of(
            XiniKind.UNIT_DECLARATION.kind(), UnitDeclarationView::new);

    /**
     * Validates the wrapped unit-declaration node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnitDeclarationView {
        syntax = ViewSupport.requireKind(
                syntax, XiniKind.KINDS.setOf(XiniKind.UNIT_DECLARATION), "UNIT_DECLARATION");
    }

    /**
     * Returns contextual modifiers retained before the declaration keyword.
     *
     * <p>Unit declarations admit no modifier. The parser retains known words here so the model can report each
     * inapplicable modifier.
     *
     * @return a fresh unmodifiable list, empty when no modifier list exists
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ModifierView> modifiers() {
        final SyntaxNode list = this.syntax.child(XiniKind.MODIFIER_LIST.kind());
        return list == null ? Collections.unmodifiableList(new ArrayList<>())
                : ViewSupport.children(list, ModifierView.TYPE);
    }

    /**
     * Reports whether the declaration carries the direct {@code pub} keyword.
     *
     * @return {@code true} when a direct {@code KW_PUB} token exists
     */
    @Contract(pure = true)
    public boolean isPublic() {
        return this.syntax.token(XiniKind.KW_PUB.kind()) != null;
    }

    /**
     * Returns the declaration name token without descending into its base type.
     *
     * @return direct name token, or {@code null} for a nameless recovered declaration
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken nameToken() {
        return this.syntax.token(XiniKind.IDENT.kind());
    }

    /**
     * Returns the declaration name exactly as written.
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
     * Returns the explicitly written base-type annotation.
     *
     * <p>A {@code null} result means no colon was written; the language model then uses {@code long}. A present view
     * may itself be malformed after parser recovery.
     *
     * @return base-type annotation, or {@code null} when the declaration has none
     */
    @Nullable
    @Contract(pure = true)
    public TypeAnnotationView baseType() {
        final SyntaxNode annotation = this.syntax.child(XiniKind.TYPE_ANNOTATION.kind());
        return annotation == null ? null : TypeAnnotationView.TYPE.cast(annotation);
    }

    /**
     * Returns parsed unit entries in document order.
     *
     * <p>Malformed entry nodes are included. Body tokens wrapped directly in recovery nodes are excluded.
     *
     * @return a fresh unmodifiable list, empty when no unit list exists
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<UnitEntryView> entries() {
        final SyntaxNode list = this.syntax.child(XiniKind.UNIT_LIST.kind());
        return list == null ? Collections.unmodifiableList(new ArrayList<>())
                : ViewSupport.children(list, UnitEntryView.TYPE);
    }

    /**
     * Reports whether the unit list ends with the expected closing curly bracket.
     *
     * @return {@code true} when a unit list exists and its last direct token is {@code R_BRACE}
     */
    @Contract(pure = true)
    public boolean isClosed() {
        final SyntaxNode list = this.syntax.child(XiniKind.UNIT_LIST.kind());
        if (list == null) {
            return false;
        }
        final List<SyntaxToken> tokens = list.tokens();
        return !tokens.isEmpty() && tokens.getLast().kind().equals(XiniKind.R_BRACE.kind());
    }

    /**
     * Reports whether the parser accepted the declaration's complete shape.
     *
     * @return {@code true} when the name and closer exist and no recovery node occurs below the declaration
     */
    @Contract(pure = true)
    public boolean isWellFormed() {
        return this.nameToken() != null && this.isClosed() && !this.syntax.containsError();
    }

    /**
     * Returns kind and range without declaration source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("UnitDeclarationView", this.syntax);
    }
}
