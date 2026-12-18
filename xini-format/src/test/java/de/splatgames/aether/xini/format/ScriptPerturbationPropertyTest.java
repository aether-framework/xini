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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks idempotence and parse-diagnostic preservation across seeded script whitespace variations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptPerturbationPropertyTest {

    /**
     * Committed script corpora spanning expressions, declarations, comments and physical encodings.
     */
    @NotNull
    private static final List<String> CORPORA = List.of(
            "expressions.xini", "statements.xini", "items.xini", "impl.xini", "match.xini", "closures.xini",
            "interpolation.xini", "text-blocks.xini", "unit-literals.xini", "comments.xini",
            "windows-crlf.xini", "bom.xini");

    /**
     * Number of deterministic variations produced from each random seed and corpus.
     */
    private static final int VARIATIONS = 40;

    /**
     * Explicit structure used only to locate every whitespace trivia piece before perturbation.
     */
    @NotNull
    private static final XiniParseOptions STRUCTURED = XiniParseOptions.defaults()
            .withScriptStructure(ScriptStructure.STRUCTURED);

    /**
     * Formats each original corpus and 120 deterministic whitespace variations.
     *
     * @throws IOException if a committed corpus resource cannot be read
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("script corpus and seeded whitespace variations format idempotently")
    void formattingIsIdempotentAcrossWhitespaceVariations() throws IOException {
        for (final String name : CORPORA) {
            final String source = resource(name);
            assertThat(parse(source).diagnostics()).as(name).isEmpty();
            this.assertStable(name + " original", source);
            final List<TextRange> whitespace = whitespaceRanges(source);
            for (int seed = 1; seed <= 3; seed++) {
                final Random random = new Random(seed);
                for (int variation = 0; variation < VARIATIONS; variation++) {
                    final String input = perturb(source, whitespace, random);
                    this.assertStable(name + " seed=" + seed + " variation=" + variation, input);
                }
            }
        }
    }

    /**
     * Verifies refusal policy, parse diagnostics and a second format pass for one source.
     *
     * @param description assertion description
     * @param input complete source text
     */
    private void assertStable(@NotNull final String description, @NotNull final String input) {
        final XiniFormatter formatter = XiniFormatter.create();
        final XiniFormatResult result = formatter.format(unit(input));
        if (result.status() == XiniFormatResult.Status.REFUSED) {
            assertThat(result.diagnostics()).as(description)
                    .extracting(diagnostic -> diagnostic.code().id()).contains("XINI7005");
            assertThat(result.text()).as(description).isEqualTo(input);
        }

        final List<String> beforeCodes = parse(input).diagnostics().stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
        final List<String> afterCodes = parse(result.text()).diagnostics().stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
        assertThat(afterCodes).as(description).containsExactlyElementsOf(beforeCodes);
        assertThat(formatter.format(unit(result.text())).text()).as(description).isEqualTo(result.text());
    }

    /**
     * Parses one source with the default formatter script policy.
     *
     * @param text complete source text
     * @return lossless parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini(XiniFormatOptions.defaults().parseOptions()).parse(unit(text));
    }

    /**
     * Collects every whitespace trivia range from one structured parse in source order.
     *
     * @param text complete source text
     * @return sorted non-overlapping whitespace ranges
     */
    @NotNull
    private static List<TextRange> whitespaceRanges(@NotNull final String text) {
        final XiniParse parse = XiniLanguage.xini(STRUCTURED).parse(unit(text));
        final ArrayList<TextRange> ranges = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            addWhitespaceRanges(token.leadingTrivia(), ranges);
            addWhitespaceRanges(token.trailingTrivia(), ranges);
        }
        ranges.sort(Comparator.comparingInt(TextRange::start));
        return List.copyOf(ranges);
    }

    /**
     * Appends ranges of whitespace trivia from one token side.
     *
     * @param trivia trivia pieces in source order
     * @param ranges destination ranges
     */
    private static void addWhitespaceRanges(@NotNull final List<SyntaxTrivia> trivia,
                                            @NotNull final List<TextRange> ranges) {
        for (final SyntaxTrivia piece : trivia) {
            if (XiniKind.of(piece.kind()) == XiniKind.WHITESPACE) {
                ranges.add(piece.range());
            }
        }
    }

    /**
     * Replaces each indexed whitespace run according to one seeded random sequence.
     *
     * @param source original corpus source
     * @param whitespace sorted whitespace ranges
     * @param random seeded pseudo-random generator
     * @return one perturbed source
     */
    @NotNull
    private static String perturb(@NotNull final String source, @NotNull final List<TextRange> whitespace,
                                  @NotNull final Random random) {
        final StringBuilder result = new StringBuilder(source.length() + whitespace.size() * 2);
        int copied = 0;
        for (final TextRange range : whitespace) {
            result.append(source, copied, range.start());
            final double choice = random.nextDouble();
            if (choice < 0.6) {
                result.append(source, range.start(), range.end());
            } else if (choice < 0.8) {
                result.append("  ");
            } else if (choice < 0.9) {
                result.append(' ');
            } else {
                result.append("\n  ");
            }
            copied = range.end();
        }
        return result.append(source, copied, source.length()).toString();
    }

    /**
     * Reads one committed corpus as UTF-8, retaining BOM and physical line endings.
     *
     * @param name resource file name
     * @return exact resource text
     * @throws IOException if the resource is absent or unreadable
     */
    @NotNull
    private static String resource(@NotNull final String name) throws IOException {
        final String path = "scripts/" + name;
        try (InputStream input = ScriptPerturbationPropertyTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing script corpus: " + name);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Creates the standalone unit used by parsing and formatting.
     *
     * @param text complete source text
     * @return standalone unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("property.xini", text));
    }
}
