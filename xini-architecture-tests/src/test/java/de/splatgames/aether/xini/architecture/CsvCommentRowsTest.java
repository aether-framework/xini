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

package de.splatgames.aether.xini.architecture;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import de.splatgames.aether.xini.architecture.support.Repository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no row of a CSV source is silently dropped as a comment.
 *
 * <p>JUnit reads a line of a {@code @CsvSource} text block, or of a {@code @CsvFileSource} file, that starts with
 * {@code #} as a comment and runs the test without it. A table of configuration texts has such rows by nature, so an
 * annotation with one has to name its {@code commentCharacter}: another character keeps the row, and {@code '#'}
 * states that the line is meant as a comment. The strings of the {@code value} attribute are never comments.
 *
 * <p>The sweep reads every Java file of the repository, those outside the Maven reactor included.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CsvCommentRowsTest {

    @Test
    @DisplayName("no CSV row of the repository is read as a comment by accident")
    void noRowIsDroppedAsComment() {
        assertThat(findViolations(Repository.current())).as("CSV rows JUnit drops as comments").isEmpty();
    }

    @Test
    @DisplayName("dropped rows of a text block and of a file are found, rows that are kept are not")
    void findsDroppedRows(@TempDir @NotNull final Path root) throws IOException {
        final Path tests = root.resolve("m/src/test/java/p");
        Files.createDirectories(tests);
        Files.writeString(root.resolve("pom.xml"), "<project><artifactId>xini-parent</artifactId></project>");
        Files.createDirectories(root.resolve("m/src/test/resources/p"));
        Files.writeString(root.resolve("m/src/test/resources/p/rows.csv"), "a,1\n#b,2\n");
        Files.writeString(tests.resolve("ATest.java"), """
                package p;
                class ATest {
                    @CsvSource(delimiter = '|', textBlock = \"""
                            a | 1
                            #b | 2
                            \""")
                    void dropped() {
                    }
                    @CsvSource(commentCharacter = '%', textBlock = \"""
                            #b,2
                            \""")
                    void kept() {
                    }
                    @CsvSource({"#b,2"})
                    void values() {
                    }
                    @CsvFileSource(resources = "rows.csv")
                    void file() {
                    }
                }
                """);

        assertThat(findViolations(Repository.at(root))).containsExactly(
                "m/src/test/java/p/ATest.java:17: rows.csv has a line read as a comment: #b,2",
                "m/src/test/java/p/ATest.java:3: the text block has a row read as a comment: #b | 2");
    }

    /**
     * Reports every row of a CSV source that JUnit skips without the annotation saying so.
     *
     * @param repository repository to inspect
     * @return sorted immutable list of findings, each naming file and line of the annotation
     * @throws NullPointerException if {@code repository} is {@code null}
     * @throws UncheckedIOException if a source cannot be read
     */
    @NotNull
    private static @Unmodifiable List<String> findViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<Path> sources = repository.walk(repository.root(),
                (final Path path) -> path.getFileName().toString().endsWith(".java"));
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        final List<String> findings = new ArrayList<>();
        try (StandardJavaFileManager files = compiler.getStandardFileManager(
                null, Locale.ROOT, StandardCharsets.UTF_8)) {
            final List<Path> candidates = new ArrayList<>();
            for (final Path source : sources) {
                final String text = Files.readString(source);
                if (text.contains("@CsvSource") || text.contains("@CsvFileSource")) {
                    candidates.add(source);
                }
            }
            if (candidates.isEmpty()) {
                return List.of();
            }
            final Iterable<? extends JavaFileObject> objects = files.getJavaFileObjectsFromPaths(candidates);
            final JavacTask task = (JavacTask) compiler.getTask(
                    null, files, null, List.of("-proc:none"), null, objects);
            final SourcePositions positions = Trees.instance(task).getSourcePositions();
            for (final CompilationUnitTree unit : task.parse()) {
                scan(repository, unit, positions, findings);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return findings.stream().sorted().toList();
    }

    /**
     * Checks every CSV annotation of one parsed source.
     *
     * @param repository repository the source belongs to
     * @param unit parsed source
     * @param positions positions of the trees of that source
     * @param findings receives the findings
     */
    private static void scan(@NotNull final Repository repository, @NotNull final CompilationUnitTree unit,
                             @NotNull final SourcePositions positions, @NotNull final List<String> findings) {
        final Path source = Path.of(unit.getSourceFile().toUri());
        final List<AnnotationTree> annotations = new ArrayList<>();
        new Annotations().scan(unit, annotations);
        for (final AnnotationTree annotation : annotations) {
            final String name = annotation.getAnnotationType().toString();
            final boolean inline = name.endsWith("CsvSource");
            if ((inline || name.endsWith("CsvFileSource")) && argument(annotation, "commentCharacter") == null) {
                final long line = unit.getLineMap().getLineNumber(positions.getStartPosition(unit, annotation));
                final String location = repository.relative(source) + ":" + line + ": ";
                if (inline) {
                    checkTextBlock(annotation, location, findings);
                } else {
                    checkFiles(annotation, source, location, findings);
                }
            }
        }
    }

    /**
     * Returns the expression an annotation gives for one of its attributes.
     *
     * @param annotation annotation to read
     * @param name attribute name
     * @return the expression, or {@code null} when the attribute is not written
     */
    @Nullable
    private static ExpressionTree argument(@NotNull final AnnotationTree annotation, @NotNull final String name) {
        for (final ExpressionTree argument : annotation.getArguments()) {
            if (argument instanceof AssignmentTree assignment && assignment.getVariable().toString().equals(name)) {
                return assignment.getExpression();
            }
        }
        return null;
    }

    /**
     * Reports the rows of a text block that start with {@code #}.
     *
     * @param annotation CSV source without a comment character
     * @param location prefix of a finding
     * @param findings receives the findings
     */
    private static void checkTextBlock(@NotNull final AnnotationTree annotation, @NotNull final String location,
                                       @NotNull final List<String> findings) {
        final ExpressionTree block = argument(annotation, "textBlock");
        if (block == null) {
            return;
        }
        final String text = constant(block);
        if (text == null) {
            findings.add(location + "the text block is not a literal, so its rows cannot be checked");
            return;
        }
        text.lines().filter((final String row) -> row.startsWith("#"))
                .forEach((final String row) -> findings.add(location + "the text block has a row read as a comment: "
                        + row));
    }

    /**
     * Reports the lines of the files a CSV file source names that start with {@code #}.
     *
     * @param annotation CSV file source without a comment character
     * @param source Java file carrying the annotation
     * @param location prefix of a finding
     * @param findings receives the findings
     * @throws UncheckedIOException if a named file cannot be read
     */
    private static void checkFiles(@NotNull final AnnotationTree annotation, @NotNull final Path source,
                                   @NotNull final String location, @NotNull final List<String> findings) {
        Path module = source;
        while (module.getFileName() != null && !module.getFileName().toString().equals("src")) {
            module = module.getParent();
        }
        module = module.getParent();
        final Path resources = module.resolve("src/test/resources");
        final Path own = resources.resolve(module.resolve("src/test/java").relativize(source.getParent()));
        for (final String attribute : List.of("resources", "files")) {
            for (final String name : constants(argument(annotation, attribute))) {
                final Path file;
                if (attribute.equals("files")) {
                    file = module.resolve(name);
                } else {
                    file = name.startsWith("/") ? resources.resolve(name.substring(1)) : own.resolve(name);
                }
                try {
                    Files.readAllLines(file).stream().filter((final String row) -> row.startsWith("#"))
                            .forEach((final String row) -> findings.add(location + name
                                    + " has a line read as a comment: " + row));
                } catch (final IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            }
        }
    }

    /**
     * Returns the strings of an annotation attribute that takes one string or an array of them.
     *
     * @param expression attribute expression, or {@code null} when not written
     * @return the literal strings, empty when none is written
     */
    @NotNull
    private static @Unmodifiable List<String> constants(@Nullable final ExpressionTree expression) {
        if (expression == null) {
            return List.of();
        }
        final List<? extends ExpressionTree> elements = expression instanceof NewArrayTree array
                ? array.getInitializers() : List.of(expression);
        return elements.stream().map(CsvCommentRowsTest::constant).filter(Objects::nonNull).toList();
    }

    /**
     * Evaluates a string written as a literal or as a concatenation of literals.
     *
     * @param expression expression to evaluate
     * @return the string, or {@code null} when the expression is anything else
     */
    @Nullable
    private static String constant(@NotNull final ExpressionTree expression) {
        if (expression instanceof LiteralTree literal) {
            return String.valueOf(literal.getValue());
        }
        if (expression instanceof BinaryTree sum && sum.getKind() == Tree.Kind.PLUS) {
            final String left = constant(sum.getLeftOperand());
            final String right = constant(sum.getRightOperand());
            return left == null || right == null ? null : left + right;
        }
        return null;
    }

    /**
     * Collects every annotation of a syntax tree.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Annotations extends TreeScanner<Void, List<AnnotationTree>> {

        /**
         * Adds the annotation and looks for annotations nested in it.
         *
         * @param annotation annotation found
         * @param found receives the annotations
         * @return {@code null}
         */
        @Override
        @Nullable
        public Void visitAnnotation(@NotNull final AnnotationTree annotation,
                                    @NotNull final List<AnnotationTree> found) {
            found.add(annotation);
            return super.visitAnnotation(annotation, found);
        }
    }
}
