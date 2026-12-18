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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Demonstrates foundational syntax-layer values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SyntaxBasicsExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private SyntaxBasicsExamples() {
    }

    /**
     * Builds a bounded copy of the default syntax limits.
     *
     * @return the configured limit value
     */
    @NotNull
    public static SyntaxLimits syntaxLimits() {
        // @formatter:off
        // @start region="syntaxLimits"
        final SyntaxLimits limits = SyntaxLimits.defaults()
                .withMaxTokens(200_000)
                .withMaxNesting(64);
        // @end
        // @formatter:on
        return limits;
    }

    /**
     * Classifies an XINI kind while handling a kind from another registry.
     *
     * @param kind syntax kind to classify
     * @return {@code modifier}, {@code other} or {@code foreign}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public static String kindSwitch(@NotNull final SyntaxKind kind) {
        // @formatter:off
        // @start region="kindSwitch"
        final XiniKind constant = XiniKind.of(kind);
        return constant == null ? "foreign" : switch (constant) {
            case READ_ONLY, VOLATILE -> "modifier";
            default -> "other";
        };
        // @end
        // @formatter:on
    }

    /**
     * Loads the Markdown explanation of a syntax diagnostic.
     *
     * @return the bundled explanation, or {@code null} when the resource cannot be loaded
     */
    @Nullable
    public static String explainCode() {
        // @formatter:off
        // @start region="explainCode"
        return XiniCodeSpace.SPACE.explanation(XiniSyntaxCodes.KEY_WITHOUT_VALUE);
        // @end
        // @formatter:on
    }
}
