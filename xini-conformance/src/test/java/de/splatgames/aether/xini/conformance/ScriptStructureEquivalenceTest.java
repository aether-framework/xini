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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that script-structure selection never changes conformance-corpus source tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptStructureEquivalenceTest {

    /**
     * Parses one corpus input under every structure setting and compares lossless expanded tokens.
     *
     * @param file absolute corpus input path
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("inputFiles")
    @DisplayName("all script structure settings retain identical source tokens")
    void settingsRetainInput(@NotNull final Path file) {
        final String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read conformance input " + file, exception);
        }
        final XiniParse defaultParse = parse(file, text, null);
        final XiniParse opaque = parse(file, text, ScriptStructure.OPAQUE);
        final List<String> expectedTokens = expandedTokens(opaque.tree().root());

        assertThat(opaque.tree().text()).as(file.toString()).isEqualTo(text);
        assertThat(SyntaxDump.indented(opaque.tree().root())).as(file.toString())
                .isEqualTo(SyntaxDump.indented(defaultParse.tree().root()));
        for (final ScriptStructure structure : ScriptStructure.values()) {
            final XiniParse selected = parse(file, text, structure);
            assertThat(selected.tree().text()).as(file + " " + structure).isEqualTo(text);
            assertThat(expandedTokens(selected.tree().root())).as(file + " " + structure)
                    .containsExactlyElementsOf(expectedTokens);
        }
    }

    /**
     * Finds every INI or XINI input through one sorted bounded corpus walk.
     *
     * @return sorted immutable input paths
     */
    @NotNull
    private static List<Path> inputFiles() {
        final Path root = ConformanceLayout.resolved();
        try (Stream<Path> paths = Files.walk(root, 8)) {
            return paths.filter(Files::isRegularFile)
                    .filter(ScriptStructureEquivalenceTest::isInput)
                    .sorted(Comparator.comparing(Path::toString))
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot walk conformance inputs below " + root, exception);
        }
    }

    /**
     * Recognizes source input files by their case-insensitive extension.
     *
     * @param file candidate path
     * @return whether the file is an INI or XINI source
     */
    private static boolean isInput(@NotNull final Path file) {
        final String name = file.getFileName().toString();
        return endsWithIgnoreCase(name, ".ini") || endsWithIgnoreCase(name, ".xini");
    }

    /**
     * Accepts ASCII extension case variants without treating Unicode lookalikes as corpus inputs.
     */
    @Test
    @DisplayName("corpus discovery folds only ASCII extension letters")
    void recognizesOnlyAsciiInputExtensions() {
        assertThat(isInput(Path.of("sample.INI"))).isTrue();
        assertThat(isInput(Path.of("sample.XiNi"))).isTrue();
        assertThat(isInput(Path.of("sample.İNİ"))).isFalse();
        assertThat(isInput(Path.of("sample.ını"))).isFalse();
    }

    /**
     * Compares one ASCII extension without locale-sensitive folding.
     *
     * @param value complete file name
     * @param suffix lower-case ASCII suffix
     * @return whether the file name ends in the suffix ignoring ASCII case
     */
    private static boolean endsWithIgnoreCase(@NotNull final String value, @NotNull final String suffix) {
        if (value.length() < suffix.length()) {
            return false;
        }
        final int offset = value.length() - suffix.length();
        for (int index = 0; index < suffix.length(); index++) {
            final char actual = value.charAt(offset + index);
            final char expected = suffix.charAt(index);
            if (actual != expected && (actual < 'A' || actual > 'Z' || actual + ('a' - 'A') != expected)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Parses one source at XINI level under a selected setting.
     *
     * @param file source path used as the unit name
     * @param text decoded source text
     * @param structure structure setting, or {@code null} for the default entry point
     * @return completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final Path file, @NotNull final String text,
                                   @Nullable final ScriptStructure structure) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(file.toString(), text));
        if (structure == null) {
            return XiniLanguage.xini(XiniSyntax.versioned(XiniParseOptions.defaults(), text)).parse(unit);
        }
        final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(structure);
        return XiniLanguage.xini(XiniSyntax.versioned(options, text)).parse(unit);
    }

    /**
     * Materializes source-level token signatures, expanding parser-glued right-angle operators.
     *
     * @param root syntax-tree root
     * @return token signatures in document order
     */
    @NotNull
    private static List<String> expandedTokens(@NotNull final SyntaxNode root) {
        final List<String> result = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            final int start = token.range().start();
            final int end = token.range().end();
            if (token.kind().equals(XiniKind.GT_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.EQUALS, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, start + 2));
                result.add(signature(XiniKind.EQUALS, start + 2, end));
            } else {
                result.add(token.kind().name() + '@' + start + ".." + end);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Formats one source-token signature.
     *
     * @param kind token declaration
     * @param start inclusive source offset
     * @param end exclusive source offset
     * @return stable kind and range signature
     */
    @NotNull
    private static String signature(@NotNull final XiniKind kind, final int start, final int end) {
        return kind.name() + '@' + start + ".." + end;
    }
}
