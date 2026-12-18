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
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Provides typed access to the declarations in a structured script item block.
 *
 * <p>An opaque or empty block has no structured projection. Items are syntax only: constructing this immutable,
 * thread-safe view never resolves, checks or executes a declaration.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=structuredItems :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of(
 *         "app.xini", "script {\n  fn double(x: int) -> int = x * 2;\n}\n"));
 * final XiniParseOptions options = XiniParseOptions.defaults()
 *         .withScriptStructure(ScriptStructure.STRUCTURED);
 * final XiniParse parse = XiniLanguage.xini(options).parse(unit);
 * final FileView file = new FileView(parse.tree().root());
 * final ScriptBlockView block = file.rootSection().scriptBlocks().getFirst();
 * final ItemBlockBodyView body = Objects.requireNonNull(ItemBlockBodyView.find(block), "body");
 * final FnDeclView function = (FnDeclView) body.items().getFirst();
 * return Objects.requireNonNull(function.nameToken(), "nameToken").text();
 * }
 * <!-- @formatter:on -->
 *
 * @param syntax wrapped {@code SCRIPT_BODY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ItemBlockBodyView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<ItemBlockBodyView> TYPE =
            ViewType.of(XiniKind.SCRIPT_BODY.kind(), ItemBlockBodyView::new);

    /**
     * Validates the wrapped syntax node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ItemBlockBodyView {
        syntax = NodeAccess.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SCRIPT_BODY), "SCRIPT_BODY");
    }

    /**
     * Finds the structured body of one existing script block.
     *
     * @param block script block to inspect
     * @return structured body, or {@code null} for an opaque or empty block
     * @throws NullPointerException if {@code block} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ItemBlockBodyView find(@NotNull final ScriptBlockView block) {
        final ScriptBodyView body = Objects.requireNonNull(block, "block").body();
        if (body == null) {
            return null;
        }
        final SyntaxNode syntax = body.syntax();
        for (int index = 0; index < syntax.elementCount(); index++) {
            final SyntaxElement element = syntax.element(index);
            if (element instanceof SyntaxNode) {
                return new ItemBlockBodyView(syntax);
            }
        }
        return null;
    }

    /**
     * Returns direct declarations in document order, skipping recovery wrappers.
     *
     * @return a fresh unmodifiable item list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ScriptItemView> items() {
        return NodeAccess.children(this.syntax, ScriptItemView.TYPE);
    }

    /**
     * Returns kind and semantic range without source text.
     *
     * @return bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return NodeAccess.describe("ItemBlockBodyView", this.syntax);
    }
}
