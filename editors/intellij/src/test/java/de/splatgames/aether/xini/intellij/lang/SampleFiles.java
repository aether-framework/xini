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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.openapi.util.text.StringUtil;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code .xini} and {@code .ini} files of the repository, as the IDE would hold their texts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class SampleFiles {

    /**
     * Root of the repository, seen from the directory of the plugin, where Gradle runs the tests.
     */
    @NotNull
    private static final Path ROOT = Path.of("..", "..");

    /**
     * Directory with the texts of the XINI library.
     */
    @NotNull
    private static final String LIBRARY = "xini-model/src/main/stdlib";

    /**
     * Files of the repository, read once.
     */
    @NotNull
    private static final @Unmodifiable List<Sample> ALL = read();

    /**
     * Prevents instances of a class with static members only.
     */
    private SampleFiles() {
    }

    /**
     * Returns the files, after a check that they are there: a wrong directory must not make a test pass.
     *
     * @return the files in the order of their paths
     */
    @NotNull
    public static @Unmodifiable List<Sample> all() {
        assertTrue(ALL.size() >= 1_500, () -> "only " + ALL.size() + " files found below " + ROOT.toAbsolutePath());
        assertTrue(ALL.stream().anyMatch(Sample::library), "no library text found");
        return ALL;
    }

    /**
     * Returns ten different files between 200 and 2,000 characters.
     *
     * @return the files, taken at equal distances
     */
    @NotNull
    public static @Unmodifiable List<Sample> ten() {
        return spread(all());
    }

    /**
     * Returns ten different files between 200 and 2,000 characters without a syntax error, for a test that wants to
     * see that a change causes none.
     *
     * @return the files, taken at equal distances
     */
    @NotNull
    public static @Unmodifiable List<Sample> tenWithoutErrors() {
        return spread(all().stream().filter((@NotNull final Sample sample) ->
                sample.errorNodes(sample.text()) == 0 && sample.errors(sample.text()) == 0).toList());
    }

    /**
     * Chooses ten files between 200 and 2,000 characters.
     *
     * @param samples files to choose from
     * @return the files, taken at equal distances
     */
    @NotNull
    private static @Unmodifiable List<Sample> spread(@NotNull final List<Sample> samples) {
        final List<Sample> fitting = samples.stream()
                .filter((@NotNull final Sample sample) ->
                        sample.text().length() >= 200 && sample.text().length() <= 2_000)
                .toList();
        assertTrue(fitting.size() >= 10, () -> "only " + fitting.size() + " files fit");
        final List<Sample> chosen = new ArrayList<>();
        for (int position = 0; position < 10; position++) {
            chosen.add(fitting.get(position * (fitting.size() / 10)));
        }
        return List.copyOf(chosen);
    }

    /**
     * Reads all files.
     *
     * @return the files in the order of their paths
     */
    @NotNull
    private static @Unmodifiable List<Sample> read() {
        final List<Sample> samples = new ArrayList<>();
        try {
            for (final String directory : List.of("xini-conformance", "xini-examples", "docs", LIBRARY)) {
                Files.walkFileTree(ROOT.resolve(directory), new SimpleFileVisitor<>() {

                    @Override
                    @NotNull
                    public FileVisitResult preVisitDirectory(@NotNull final Path visited,
                                                             @NotNull final BasicFileAttributes attributes) {
                        return visited.endsWith("target") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    @NotNull
                    public FileVisitResult visitFile(@NotNull final Path file,
                                                     @NotNull final BasicFileAttributes attributes)
                            throws IOException {
                        final String name = file.getFileName().toString();
                        if (name.endsWith(".xini") || name.endsWith(".ini")) {
                            samples.add(new Sample(ROOT.relativize(file).toString(), name, textOf(file),
                                    directory.equals(LIBRARY)));
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
        } catch (final IOException exception) {
            throw new IllegalStateException("The sample files cannot be read.", exception);
        }
        samples.sort(Comparator.comparing(Sample::path));
        return List.copyOf(samples);
    }

    /**
     * Reads a file as the IDE does: without a byte order mark and with {@code \n} as the only line end. The sign
     * {@code <|>}, with which the cases for tools mark a caret, is no part of the text; {@code <|name>} is the same
     * with the new name for a rename.
     *
     * @param file file to read
     * @return its text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String textOf(@NotNull final Path file) throws IOException {
        final String text = StringUtil.convertLineSeparators(Files.readString(file, StandardCharsets.ISO_8859_1))
                .replaceAll("<\\|[^<>|\\s]*>", "");
        final String decoded = new String(text.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        return decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
    }

    /**
     * One file.
     *
     * @param path path below the root of the repository
     * @param name name of the file
     * @param text text as the IDE holds it
     * @param library whether the file belongs to the XINI library
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Sample(@NotNull String path, @NotNull String name, @NotNull String text, boolean library) {

        /**
         * Parses the text.
         *
         * @return the root of the tree
         */
        @NotNull
        public SyntaxNode parse() {
            return this.parse(this.text);
        }

        /**
         * Parses another text under the name of this file.
         *
         * @param other text to parse
         * @return the root of the tree
         */
        @NotNull
        public SyntaxNode parse(@NotNull final String other) {
            return XiniTreeSource.parse(other, this.name, this.library, () -> {
            });
        }

        /**
         * Counts the error nodes in the tree of a text under the name of this file.
         *
         * @param other text to parse
         * @return the number
         */
        public int errorNodes(@NotNull final String other) {
            int errors = 0;
            for (final SyntaxNode node : this.parse(other).descendants()) {
                if (XiniKind.KINDS.require(node.kind()) == XiniKind.ERROR) {
                    errors++;
                }
            }
            return errors;
        }

        /**
         * Counts the errors the parser reports in a text under the name of this file.
         *
         * @param other text to parse
         * @return the number
         */
        public int errors(@NotNull final String other) {
            final SourceText source = SourceText.of(this.name, other);
            final LevelDetection detection = XiniLanguage.detectLevel(source, null, source.name());
            final XiniLanguage language = this.library ? XiniLanguage.library()
                    : detection.level() == XiniLevel.INI ? XiniLanguage.ini()
                    : XiniLanguage.xini(XiniParseOptions.defaults()
                            .withScriptStructure(ScriptStructure.STRUCTURED).forVersion(detection));
            return (int) language.parse(SourceUnit.standalone(source)).diagnostics().stream()
                    .filter((@NotNull final Diagnostic found) -> found.severity() == Severity.ERROR)
                    .count();
        }
    }
}
