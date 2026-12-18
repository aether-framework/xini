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

package de.splatgames.aether.xini.syntax.view.item;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Provides opaque access to the tokens of one embedded script body.
 *
 * <p>The script parser deliberately does not assign expression or statement structure at this layer. Source text is
 * therefore available exactly as retained by the body node, excluding exterior trivia. Instances are immutable and
 * thread-safe.
 *
 * @param syntax wrapped {@code SCRIPT_BODY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ScriptBodyView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Describes the sole node kind accepted by the view.
     */
    @NotNull
    public static final ViewType<ScriptBodyView> TYPE = ViewType.of(XiniKind.SCRIPT_BODY.kind(), ScriptBodyView::new);

    /**
     * Validates the wrapped script-body node.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScriptBodyView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.SCRIPT_BODY), "SCRIPT_BODY");
    }

    /**
     * Returns the opaque script source retained inside the delimiters.
     *
     * @return body source, or the empty string when the body has no token
     */
    @NotNull
    @Contract(pure = true)
    public String sourceText() {
        return this.syntax.text();
    }

    /**
     * Reports whether the body contains no token.
     *
     * @return {@code true} when the body has no first token
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.syntax.firstToken() == null;
    }

    /**
     * Returns kind and range without script source text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("ScriptBodyView", this.syntax);
    }
}
