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
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no row of a CSV source is silently dropped as a comment.
 *
 * <p>JUnit reads a line of a {@code @CsvSource} text block, or of a {@code @CsvFileSource} file, that starts with the
 * comment character as a comment and runs the test without it. That character is {@code #} unless the annotation
 * names another one in {@code commentCharacter}. A table of configuration texts has rows that start with {@code #} by
 * nature, so no row may start with the comment character of its annotation; such an annotation names one that none of
 * its rows starts with. A line inside a quoted field that spans lines is part of that field, and the strings of the
 * {@code value} attribute are never comments.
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

    @Test
    @DisplayName("a row starting with the comment character the annotation names is found too")
    void findsRowsOfAnExplicitCommentCharacter(@TempDir @NotNull final Path root) throws IOException {
        write(root, "m/src/test/java/p/ATest.java", """
                package p;
                class ATest {
                    @CsvSource(commentCharacter = '%', textBlock = \"""
                            #kept,1
                            %dropped,2
                            \""")
                    void percent() {
                    }
                    @CsvSource(commentCharacter = '#', textBlock = \"""
                            #dropped,2
                            \""")
                    void hash() {
                    }
                }
                """);

        assertThat(findViolations(Repository.at(root))).containsExactly(
                "m/src/test/java/p/ATest.java:3: the text block has a row read as a comment: %dropped,2",
                "m/src/test/java/p/ATest.java:9: the text block has a row read as a comment: #dropped,2");
    }

    @Test
    @DisplayName("a line inside a quoted field that spans lines is no comment")
    void keepsContinuationLinesOfQuotedFields(@TempDir @NotNull final Path root) throws IOException {
        write(root, "m/src/test/java/p/ATest.java", """
                package p;
                class ATest {
                    @CsvSource(textBlock = \"""
                            'first
                            #second', 1
                            a, 'it''s
                            #in', 2
                            it's, 3
                            #dropped, 4
                            \""")
                    void single() {
                    }
                    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = \"""
                            x | `a
                            #b`
                            \""")
                    void named() {
                    }
                }
                """);
        write(root, "m/src/test/resources/p/rows.csv", "a,\"b\n#c\"\n#d,1\n");
        write(root, "m/src/test/java/p/BTest.java", """
                package p;
                class BTest {
                    @CsvFileSource(resources = "rows.csv")
                    void file() {
                    }
                }
                """);

        assertThat(findViolations(Repository.at(root))).containsExactly(
                "m/src/test/java/p/ATest.java:3: the text block has a row read as a comment: #dropped, 4",
                "m/src/test/java/p/BTest.java:3: rows.csv has a line read as a comment: #d,1");
    }

    @Test
    @DisplayName("resources are found in any module, and what cannot be found is reported")
    void findsResourcesAnywhereAndReportsMissingOnes(@TempDir @NotNull final Path root) throws IOException {
        write(root, "m/src/main/resources/p/main.csv", "#a,1\n");
        write(root, "n/src/test/resources/shared.csv", "#b,1\n");
        write(root, "m/src/test/java/p/ATest.java", """
                package p;
                class ATest {
                    @CsvFileSource(resources = {"main.csv", "/shared.csv", "none.csv"}, files = "gone.csv")
                    void file() {
                    }
                }
                """);
        write(root, "loose/BTest.java", """
                class BTest {
                    @CsvFileSource(files = "here.csv")
                    void file() {
                    }
                }
                """);

        assertThat(findViolations(Repository.at(root))).containsExactly(
                "loose/BTest.java:2: here.csv cannot be read, so its rows cannot be checked",
                "m/src/test/java/p/ATest.java:3: /shared.csv has a line read as a comment: #b,1",
                "m/src/test/java/p/ATest.java:3: gone.csv cannot be read, so its rows cannot be checked",
                "m/src/test/java/p/ATest.java:3: main.csv has a line read as a comment: #a,1",
                "m/src/test/java/p/ATest.java:3: none.csv cannot be read, so its rows cannot be checked");
    }

    /**
     * Writes a file of a synthetic repository, with the root POM it needs.
     *
     * @param root root of the repository
     * @param path path below the root
     * @param content text of the file
     * @throws IOException if writing fails
     */
    private static void write(@NotNull final Path root, @NotNull final String path, @NotNull final String content)
            throws IOException {
        Files.writeString(root.resolve("pom.xml"), "<project><artifactId>xini-parent</artifactId></project>");
        final Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    /**
     * Reports every row of a CSV source that JUnit skips as a comment.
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
            if (inline || name.endsWith("CsvFileSource")) {
                final long line = unit.getLineMap().getLineNumber(positions.getStartPosition(unit, annotation));
                final String location = repository.relative(source) + ":" + line + ": ";
                // The two annotations have different default quote characters.
                final String comment = attribute(annotation, "commentCharacter", "#");
                final String quote = attribute(annotation, "quoteCharacter", inline ? "'" : "\"");
                final String text = attribute(annotation, "delimiterString", "");
                final String delimiter = text != null && text.isEmpty()
                        ? attribute(annotation, "delimiter", ",") : text;
                if (comment == null || quote == null || delimiter == null) {
                    findings.add(location + "a character of the annotation is not a literal");
                    continue;
                }
                // The annotation's own default for the delimiter is the character zero.
                final Format format = new Format(comment.charAt(0), quote.charAt(0),
                        delimiter.equals("\0") ? "," : delimiter);
                if (inline) {
                    checkTextBlock(annotation, format, location, findings);
                } else {
                    final String pack = unit.getPackageName() == null
                            ? "" : unit.getPackageName().toString().replace('.', '/') + "/";
                    checkFiles(repository, annotation, format, source, pack, location, findings);
                }
            }
        }
    }

    /**
     * Returns the value of an attribute that takes one character or string.
     *
     * @param annotation annotation to read
     * @param name attribute name
     * @param fallback value of an attribute that is not written
     * @return the value, or {@code null} when it is written as anything but literals
     */
    @Nullable
    private static String attribute(@NotNull final AnnotationTree annotation, @NotNull final String name,
                                    @NotNull final String fallback) {
        final ExpressionTree expression = argument(annotation, name);
        return expression == null ? fallback : constant(expression);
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
     * Returns the lines of a CSV text that are read as comments.
     *
     * <p>A line is a comment only where a record begins. A quote opens a quoted field only at the start of a field, and
     * until it closes, further lines belong to that field.
     *
     * @param text CSV text
     * @param format characters the text is read with
     * @return the comment lines in their order
     */
    @NotNull
    private static @Unmodifiable List<String> comments(@NotNull final String text, @NotNull final Format format) {
        final List<String> comments = new ArrayList<>();
        boolean quoted = false;
        for (final String row : text.lines().toList()) {
            if (!quoted && !row.isEmpty() && row.charAt(0) == format.comment()) {
                comments.add(row);
                continue;
            }
            boolean fieldStart = true;
            int at = 0;
            while (at < row.length()) {
                final char character = row.charAt(at);
                if (quoted) {
                    if (character == format.quote() && at + 1 < row.length() && row.charAt(at + 1) == format.quote()) {
                        at++;
                    } else if (character == format.quote()) {
                        quoted = false;
                    }
                } else if (row.startsWith(format.delimiter(), at)) {
                    fieldStart = true;
                    at += format.delimiter().length() - 1;
                } else if (fieldStart && character == format.quote()) {
                    quoted = true;
                    fieldStart = false;
                } else if (!Character.isWhitespace(character)) {
                    fieldStart = false;
                }
                at++;
            }
        }
        return List.copyOf(comments);
    }

    /**
     * Reports the rows of a text block that are read as comments.
     *
     * @param annotation CSV source
     * @param format characters its rows are read with
     * @param location prefix of a finding
     * @param findings receives the findings
     */
    private static void checkTextBlock(@NotNull final AnnotationTree annotation, @NotNull final Format format,
                                       @NotNull final String location, @NotNull final List<String> findings) {
        final ExpressionTree block = argument(annotation, "textBlock");
        if (block == null) {
            return;
        }
        final String text = constant(block);
        if (text == null) {
            findings.add(location + "the text block is not a literal, so its rows cannot be checked");
            return;
        }
        comments(text, format)
                .forEach((final String row) -> findings.add(location + "the text block has a row read as a comment: "
                        + row));
    }

    /**
     * Reports the lines read as comments in the files a CSV file source names, and the files that cannot be read.
     *
     * <p>A resource is looked for in the test and main resources of the module of the source, then in those of every
     * module, because it is read from the class path.
     *
     * @param repository repository the source belongs to
     * @param annotation CSV file source
     * @param format characters its files are read with
     * @param source Java file carrying the annotation
     * @param pack package of the source as a path, ending in {@code /} unless it is empty
     * @param location prefix of a finding
     * @param findings receives the findings
     */
    private static void checkFiles(@NotNull final Repository repository, @NotNull final AnnotationTree annotation,
                                   @NotNull final Format format, @NotNull final Path source,
                                   @NotNull final String pack, @NotNull final String location,
                                   @NotNull final List<String> findings) {
        Path src = source;
        while (src != null && !String.valueOf(src.getFileName()).equals("src")) {
            src = src.getParent();
        }
        final Path module = src == null ? null : src.getParent();
        for (final String name : constants(argument(annotation, "resources"))) {
            final String resource = name.startsWith("/") ? name.substring(1) : pack + name;
            List<Path> files = module == null ? List.of() : Stream.of("src/test/resources/", "src/main/resources/")
                    .map((final String directory) -> module.resolve(directory + resource))
                    .filter(Files::isRegularFile).toList();
            if (files.isEmpty()) {
                files = repository.walk(repository.root(), (final Path path) -> {
                    final String relative = "/" + repository.relative(path);
                    return relative.endsWith("/src/test/resources/" + resource)
                            || relative.endsWith("/src/main/resources/" + resource);
                });
            }
            if (files.isEmpty()) {
                findings.add(location + name + " cannot be read, so its rows cannot be checked");
            }
            files.forEach((final Path file) -> checkFile(file, format, name, location, findings));
        }
        for (final String name : constants(argument(annotation, "files"))) {
            if (module == null) {
                findings.add(location + name + " cannot be read, so its rows cannot be checked");
            } else {
                checkFile(module.resolve(name), format, name, location, findings);
            }
        }
    }

    /**
     * Reports the lines of one CSV file that are read as comments.
     *
     * @param file file to read
     * @param format characters it is read with
     * @param name name the annotation gives it
     * @param location prefix of a finding
     * @param findings receives the findings
     */
    private static void checkFile(@NotNull final Path file, @NotNull final Format format, @NotNull final String name,
                                  @NotNull final String location, @NotNull final List<String> findings) {
        try {
            comments(Files.readString(file), format).forEach((final String row) -> findings.add(location + name
                    + " has a line read as a comment: " + row));
        } catch (final IOException exception) {
            findings.add(location + name + " cannot be read, so its rows cannot be checked");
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
     * The characters a CSV text is read with.
     *
     * @param comment character that begins a comment line
     * @param quote character that encloses a quoted field
     * @param delimiter text between two fields
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Format(char comment, char quote, @NotNull String delimiter) {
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
