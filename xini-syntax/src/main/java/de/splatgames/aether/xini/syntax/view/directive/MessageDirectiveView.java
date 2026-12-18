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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Provides typed access to an error or warning message directive.
 *
 * <p>The message remains quoted and undecoded; firing the directive belongs to conditional evaluation. The view is
 * immutable and thread-safe.
 *
 * @param syntax wrapped {@code ERROR_DIRECTIVE} or {@code WARNING_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MessageDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Accepted message-directive kinds.
     */
    @NotNull
    private static final KindSet KINDS =
            XiniKind.KINDS.setOf(XiniKind.ERROR_DIRECTIVE, XiniKind.WARNING_DIRECTIVE);

    /**
     * Describes both accepted node kinds.
     */
    @NotNull
    public static final ViewType<MessageDirectiveView> TYPE = ViewType.of(KINDS, MessageDirectiveView::new);

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MessageDirectiveView {
        syntax = ViewSupport.requireKind(syntax, KINDS, "ERROR_DIRECTIVE or WARNING_DIRECTIVE");
    }

    /**
     * Reports whether the directive has error severity when evaluated.
     *
     * @return {@code true} for {@code #error}
     */
    @Contract(pure = true)
    public boolean isError() {
        return this.syntax.kind().equals(XiniKind.ERROR_DIRECTIVE.kind());
    }

    /**
     * Returns the first direct argument when it is a quoted message.
     *
     * @return quoted message token, or {@code null} when absent or malformed
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken message() {
        final SyntaxToken token = ViewSupport.firstToken(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS);
        if (token == null) {
            return null;
        }
        return token.kind().equals(XiniKind.STRING.kind()) || token.kind().equals(XiniKind.RAW_STRING.kind())
                ? token : null;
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
        return ViewSupport.describe("MessageDirectiveView", this.syntax);
    }
}
