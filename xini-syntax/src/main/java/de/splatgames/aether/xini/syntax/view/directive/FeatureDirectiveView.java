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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeatureStage;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Provides typed access to a {@code #feature} directive, the request of an experimental or preview feature.
 *
 * <p>A well-formed line reads {@code #feature <stage> <name> for <release line>}, for example
 * {@code #feature preview syntax.tables for 0.3}. Every accessor answers {@code null} for a malformed line, also for
 * the parts that precede the error, so that a consumer never builds a request from a malformed line. The view is
 * immutable and thread-safe.
 *
 * <p>Well-formed does not mean accepted. A line has then passed only its syntax shape: a line that stands behind the
 * header or in a conditional group, repeats a name, or fails the check against the feature table answers all three
 * accessors although a diagnostic rejects it. A consumer must therefore not grant a feature from
 * {@link DirectiveView#isWellFormed()} alone; it also has to know that no diagnostic rejected the line and that the
 * host grants the feature.
 *
 * @param syntax wrapped {@code FEATURE_DIRECTIVE} node
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record FeatureDirectiveView(@NotNull SyntaxNode syntax) implements DirectiveView {

    /**
     * Describes the sole accepted node kind.
     */
    @NotNull
    public static final ViewType<FeatureDirectiveView> TYPE =
            ViewType.of(XiniKind.FEATURE_DIRECTIVE.kind(), FeatureDirectiveView::new);

    /**
     * Number of direct arguments of a well-formed line: stage, name, {@code for} and release line.
     */
    private static final int ARGUMENTS = 4;

    /**
     * Validates the wrapped node without exposing source text.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} has another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FeatureDirectiveView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.FEATURE_DIRECTIVE),
                "FEATURE_DIRECTIVE");
    }

    /**
     * Returns the requested stage.
     *
     * @return {@link XiniFeatureStage#PREVIEW} or {@link XiniFeatureStage#EXPERIMENTAL}, or {@code null} when the line
     *         is malformed
     */
    @Nullable
    @Contract(pure = true)
    public XiniFeatureStage stage() {
        final String word = this.argument(0);
        if (word == null) {
            return null;
        }
        return word.equals("preview") ? XiniFeatureStage.PREVIEW : XiniFeatureStage.EXPERIMENTAL;
    }

    /**
     * Returns the requested feature name.
     *
     * @return the name as written, for example {@code syntax.tables}, or {@code null} when the line is malformed
     */
    @Nullable
    @Contract(pure = true)
    public String name() {
        return this.argument(1);
    }

    /**
     * Returns the release line the request is written for.
     *
     * @return the release line as written, for example {@code 0.3}, or {@code null} when the line is malformed
     */
    @Nullable
    @Contract(pure = true)
    public String releaseLine() {
        return this.argument(3);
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
        return ViewSupport.describe("FeatureDirectiveView", this.syntax);
    }

    /**
     * Returns the text of one direct argument of a well-formed line.
     *
     * @param index zero-based argument index
     * @return argument text, or {@code null} when the line is malformed
     */
    @Nullable
    private String argument(final int index) {
        if (!this.isWellFormed()) {
            return null;
        }
        final List<SyntaxToken> tokens = ViewSupport.tokens(this.syntax, ViewSupport.DIRECTIVE_ARGUMENTS);
        return tokens.size() == ARGUMENTS ? tokens.get(index).text() : null;
    }
}
