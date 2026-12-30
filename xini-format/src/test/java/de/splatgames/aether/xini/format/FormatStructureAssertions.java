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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares parsed formatter input and output without using formatter verification code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatStructureAssertions {

    /**
     * Prevents construction of the test-only assertion container.
     *
     * @throws AssertionError always
     */
    private FormatStructureAssertions() {
        throw new AssertionError("no instances");
    }

    /**
     * Asserts that formatting preserves token structure and comment attachment.
     *
     * <p>Commas are omitted because multi-line unit lists intentionally gain one. Modifier sorting is disabled by each
     * caller, so ordered token-to-ancestor sequences remain an independent structural oracle.
     * Comment text is represented by its deterministic length and content hash.
     * A failed fuzz assertion therefore does not render input data.
     *
     * @param name source-unit name used for level detection
     * @param input source before formatting
     * @param output source after formatting
     * @param options parser options used by the formatter
     */
    static void assertPreserved(@NotNull final String name, @NotNull final String input,
                                @NotNull final String output, @NotNull final XiniFormatOptions options) {
        final XiniParse original = parse(name, input, options);
        final XiniParse formatted = parse(name, output, options);

        assertThat(tokenToAncestorKinds(formatted)).isEqualTo(tokenToAncestorKinds(original));
        assertThat(commentAnchors(formatted)).isEqualTo(commentAnchors(original));
    }

    /**
     * Returns options that preserve token categories and order for a structural comparison pass.
     *
     * <p>Layout options and the parser profile remain unchanged. The three disabled transformations have their own
     * literal-output tests and would otherwise alter an independently parsed structural sequence by design.
     *
     * @param options original formatter options
     * @return a copy with structural token rewrites disabled
     */
    @NotNull
    static XiniFormatOptions structurePreservingOptions(@NotNull final XiniFormatOptions options) {
        return options.toBuilder()
                .addMarker(false)
                .sortModifiers(false)
                .quoteIncludePaths(false)
                .build();
    }

    /**
     * Parses one text with the level and profile selected by the supplied formatter options.
     *
     * @param name source-unit name used for level detection
     * @param text source to parse
     * @param options parser options used by the formatter
     * @return a fresh parse of {@code text}
     */
    @NotNull
    private static XiniParse parse(@NotNull final String name, @NotNull final String text,
                                   @NotNull final XiniFormatOptions options) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(name, text));
        final LevelDetection detection = XiniLanguage.detectLevel(unit.text(), options.forcedLevel(), name);
        final XiniLanguage language = XiniLanguage.of(detection.level(),
                options.parseOptions().forVersion(detection));
        return language.parse(unit);
    }

    /**
     * Returns one ordered signature for every non-synthetic token and its ancestor nodes.
     *
     * @param parse parsed source whose tokens are examined
     * @return token-to-ancestor-kind signatures in document order
     */
    @NotNull
    private static List<String> tokenToAncestorKinds(@NotNull final XiniParse parse) {
        final ArrayList<String> result = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            if (XiniKind.of(token.kind()) != XiniKind.COMMA) {
                result.add(tokenSignature(token));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns one signature for each comment and the meaningful token on its attached side.
     *
     * @param parse parsed source whose comment trivia is examined
     * @return comment-to-token anchor signatures in document order
     */
    @NotNull
    private static List<String> commentAnchors(@NotNull final XiniParse parse) {
        final List<SyntaxToken> tokens = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            tokens.add(token);
        }
        final ArrayList<String> result = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            final SyntaxToken token = tokens.get(index);
            for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                addCommentAnchor(result, trivia, nextMeaningfulToken(tokens, index));
            }
            for (final SyntaxTrivia trivia : token.trailingTrivia()) {
                addCommentAnchor(result, trivia, previousMeaningfulToken(tokens, index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Adds one comment signature when the trivia is a language comment.
     *
     * @param result destination in source order
     * @param trivia candidate comment trivia
     * @param anchor nearest meaningful token on the attached side, or a boundary marker
     */
    private static void addCommentAnchor(@NotNull final List<String> result, @NotNull final SyntaxTrivia trivia,
                                         @NotNull final String anchor) {
        if (XiniKindSets.COMMENTS.contains(trivia.kind())) {
            result.add(trivia.kind().name() + ':' + trivia.isLeading() + ':' + trivia.text().length() + ':'
                    + trivia.text().hashCode() + ':' + anchor);
        }
    }

    /**
     * Finds the next non-comma token without treating an inserted unit comma as an anchor move.
     *
     * @param tokens tokens in document order
     * @param start token carrying leading trivia
     * @return the next meaningful token signature, or the end marker
     */
    @NotNull
    private static String nextMeaningfulToken(@NotNull final List<SyntaxToken> tokens, final int start) {
        for (int index = start; index < tokens.size(); index++) {
            final SyntaxToken token = tokens.get(index);
            if (XiniKind.of(token.kind()) != XiniKind.COMMA) {
                return tokenSignature(token);
            }
        }
        return "<end>";
    }

    /**
     * Finds the previous non-comma token without treating an inserted unit comma as an anchor move.
     *
     * @param tokens tokens in document order
     * @param start token carrying trailing trivia
     * @return the previous meaningful token signature, or the start marker
     */
    @NotNull
    private static String previousMeaningfulToken(@NotNull final List<SyntaxToken> tokens, final int start) {
        for (int index = start; index >= 0; index--) {
            final SyntaxToken token = tokens.get(index);
            if (XiniKind.of(token.kind()) != XiniKind.COMMA) {
                return tokenSignature(token);
            }
        }
        return "<start>";
    }

    /**
     * Builds the token kind followed by its nearest-to-root ancestor kind sequence.
     *
     * @param token token whose tree position is described
     * @return deterministic token-to-ancestor-kind signature
     */
    @NotNull
    private static String tokenSignature(@NotNull final SyntaxToken token) {
        final ArrayList<String> ancestors = new ArrayList<>();
        SyntaxNode current = token.parent();
        while (current != null) {
            ancestors.add(current.kind().name());
            current = current.parent();
        }
        final StringBuilder result = new StringBuilder();
        for (int index = ancestors.size() - 1; index >= 0; index--) {
            result.append(ancestors.get(index)).append('/');
        }
        return result.append(token.kind().name()).toString();
    }
}
