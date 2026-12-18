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

package de.splatgames.aether.xini.syntax.view.value;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides total typed access to one computed configuration value.
 *
 * <p>A computed value begins with {@code $&#123;} and normally ends at its matching right brace. The body
 * remains opaque at this syntax layer and is available through {@link #body()}. Missing delimiters and bodies are
 * represented by
 * {@code null} rather than exceptions, so the view remains total over recovered trees.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptForms :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "x = ${ 1 + 2 }\nfn area() = 1\n")));
 * final SectionView root = new FileView(parse.tree().root()).rootSection();
 * final ComputedValueView computed = (ComputedValueView) root.entries().get(0).value();
 * final FunctionItemView area = root.functions().get(0);
 * return computed.body().sourceText() + " " + area.name();
 * }
 * <!-- @formatter:on -->
 *
 * @param syntax wrapped {@code COMPUTED_VALUE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ComputedValueView(@NotNull SyntaxNode syntax) implements ValueView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<ComputedValueView> TYPE = ViewType.of(
            XiniKind.COMPUTED_VALUE.kind(), ComputedValueView::new);

    /**
     * Validates the wrapped computed-value node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ComputedValueView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.COMPUTED_VALUE), "COMPUTED_VALUE");
    }

    /**
     * Returns the opening {@code $&#123;} token.
     *
     * @return opener, or {@code null} for recovered syntax without one
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken open() {
        return this.token(XiniKind.SCRIPT_OPEN.kind());
    }

    /**
     * Returns the opaque script body.
     *
     * @return body view, or {@code null} for recovered syntax without a body node
     */
    @Nullable
    @Contract(pure = true)
    public ScriptBodyView body() {
        final SyntaxNode body = this.syntax.child(XiniKind.SCRIPT_BODY.kind());
        return body == null ? null : ScriptBodyView.TYPE.cast(body);
    }

    /**
     * Returns the closing right-brace token.
     *
     * @return closer, or {@code null} when the computed value is unterminated
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken close() {
        return this.token(XiniKind.SCRIPT_CLOSE.kind());
    }

    /**
     * Reports whether the computed value has its closing delimiter.
     *
     * @return {@code true} when {@link #close()} is present
     */
    @Contract(pure = true)
    public boolean isClosed() {
        return this.close() != null;
    }

    /**
     * Returns kind and range without computed source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ComputedValueView", this.syntax);
    }
}
