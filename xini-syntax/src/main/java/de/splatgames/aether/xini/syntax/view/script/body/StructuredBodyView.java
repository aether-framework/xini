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

package de.splatgames.aether.xini.syntax.view.script.body;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.internal.NodeAccess;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.statement.StmtView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Provides typed, recovery-tolerant access to one structured body node.
 *
 * <p>The view inspects direct children only, is immutable and is safe to share between threads. Its description
 * contains no source text. The ordinary public parser keeps script bodies opaque, so callers must allow
 * {@link #find(ScriptBodyView)} to return {@code null}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structuredBody :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "port: int = ${ self.base + 1 }\n")));
 * final FileView file = new FileView(parse.tree().root());
 * final ComputedValueView value = (ComputedValueView) file.rootSection().entries().getFirst().value();
 * final StructuredBodyView structured = StructuredBodyView.find(value.body());
 * return structured == null ? "opaque" : structured.tail().toString();
 * }
 * <!-- @formatter:on -->
 *
 * @param syntax wrapped {@code SCRIPT_BODY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record StructuredBodyView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<StructuredBodyView> TYPE =
            ViewType.of(XiniKind.SCRIPT_BODY.kind(), StructuredBodyView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StructuredBodyView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SCRIPT_BODY),
                "SCRIPT_BODY");
    }

    /**
     * Finds the structured projection of a script body.
     *
     * <p>The ordinary public parser deliberately retains computed bodies as opaque token sequences, so the lookup
     * normally returns {@code null} for public parse results.
     *
     * @param body script-body view to inspect
     * @return structured body, or {@code null} for an opaque or empty body
     * @throws NullPointerException if {@code body} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static StructuredBodyView find(@NotNull final ScriptBodyView body) {
        final SyntaxNode syntax = Objects.requireNonNull(body, "body").syntax();
        for (int index = 0; index < syntax.elementCount(); index++) {
            if (syntax.element(index) instanceof SyntaxNode) {
                return new StructuredBodyView(syntax);
            }
        }
        return null;
    }

    /**
     * Returns direct statements in document order, skipping recovery wrappers.
     *
     * @return a fresh unmodifiable statement list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<StmtView> statements() {
        return NodeAccess.children(this.syntax, StmtView.TYPE);
    }

    /**
     * Returns the final direct child when it is a script expression.
     *
     * @return tail expression, or {@code null} for a statement-ending, empty or erroneous body
     */
    @Nullable
    @Contract(pure = true)
    public ExprView tail() {
        for (int index = this.syntax.elementCount() - 1; index >= 0; index--) {
            final SyntaxElement element = this.syntax.element(index);
            if (element instanceof SyntaxNode child) {
                return ExprView.TYPE.accepts(child.kind()) ? ExprView.TYPE.cast(child) : null;
            }
        }
        return null;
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
        return NodeAccess.describe("StructuredBodyView", this.syntax);
    }
}
