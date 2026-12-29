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

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import javax.lang.model.element.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that every public enum of the published API states whether constants may be added to it.
 *
 * <p>A constant added to an enum breaks every exhaustive {@code switch} over it at compile time. Each published enum
 * therefore says in its JavaDoc either that it is open, so callers keep a {@code default} branch, or that it is closed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class EnumOpennessTest {

    /**
     * Sentence that declares an enum open for constants added in minor versions.
     */
    static final String OPEN = "Constants may be added in later minor versions. "
            + "A {@code switch} over the constants keeps a {@code default} branch.";

    /**
     * Sentence that declares an enum closed.
     */
    static final String CLOSED = "The constants are closed: they are the complete set, and adding one is a major "
            + "change.";

    /**
     * Simple and qualified names of the annotation that removes a type from the published API.
     */
    private static final Set<String> INTERNAL_ANNOTATIONS = Set.of("ApiStatus.Internal",
            "org.jetbrains.annotations.ApiStatus.Internal");

    /**
     * Repository-relative file that classifies the stable enums as frozen or open.
     */
    private static final String ENUM_RESOURCE = "xini-architecture-tests/src/test/resources/api/enums.txt";

    /**
     * Older wording that calls the constant set or the declaration order frozen.
     */
    private static final Pattern FROZEN = Pattern.compile(
            "(?i)\\b(?:constant set|constants|declaration order)\\b[^.]*\\bfrozen\\b");

    @Test
    @DisplayName("every published public enum declares itself open or closed, and not both")
    void everyPublishedEnumStatesItsOpenness() {
        assertThat(scan(Repository.current()).findings())
                .as("public enums without one clear statement; add to the JavaDoc of each either \"%s\" or \"%s\"",
                        OPEN, CLOSED)
                .isEmpty();
    }

    @Test
    @DisplayName("the frozen lines of the enum classification are exactly the closed enums")
    void classificationMatchesTheStatements() {
        final Repository repository = Repository.current();
        assertThat(classificationViolations(scan(repository).statements(), readLines(repository)))
                .as("enum classification in %s against the JavaDoc statements", ENUM_RESOURCE)
                .isEmpty();
    }

    /**
     * Scans the published public enums for their statements.
     *
     * @param repository repository to scan
     * @return findings in source order and the statement of each enum by binary name
     */
    @NotNull
    static Scan scan(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        final Map<String, Boolean> statements = new TreeMap<>();
        JavaSources.forEach(repository, EnumOpennessTest::published,
                (@NotNull final ParsedSource source) -> scanSource(source, findings, statements));
        return new Scan(findings.list(), Map.copyOf(statements));
    }

    /**
     * Compares the classification lines with the statements of the scanned enums.
     *
     * <p>A {@code frozen} line names a closed enum and an {@code open} line an open one, and every closed enum has a
     * {@code frozen} line. Open enums need no line: experimental ones are not classified.
     *
     * @param statements whether each scanned enum is closed, by binary name
     * @param lines lines of the classification file
     * @return one message for each mismatch: lines in file order, then closed enums without a line by name
     */
    @NotNull
    static @Unmodifiable List<String> classificationViolations(@NotNull final Map<String, Boolean> statements,
                                                               @NotNull final List<String> lines) {
        final List<String> violations = new ArrayList<>();
        final Set<String> frozen = new TreeSet<>();
        for (final String raw : lines) {
            final String line = raw.strip();
            final boolean isFrozen = line.startsWith("frozen ");
            if (!isFrozen && !line.startsWith("open ")) {
                continue;
            }
            final String rest = line.substring(isFrozen ? "frozen ".length() : "open ".length());
            final int equals = rest.indexOf(" =");
            final String name = (equals < 0 ? rest : rest.substring(0, equals)).strip();
            final Boolean closed = statements.get(name);
            if (isFrozen) {
                frozen.add(name);
            }
            if (closed != null && closed != isFrozen) {
                violations.add(name + " is " + (isFrozen ? "frozen" : "open") + " in " + ENUM_RESOURCE
                        + " but its JavaDoc says it is " + (closed ? "closed" : "open"));
            }
        }
        for (final Map.Entry<String, Boolean> entry : new TreeMap<>(statements).entrySet()) {
            if (entry.getValue() && !frozen.contains(entry.getKey())) {
                violations.add(entry.getKey() + " is closed in its JavaDoc but has no frozen line in "
                        + ENUM_RESOURCE);
            }
        }
        return List.copyOf(violations);
    }

    /**
     * Reads the classification file of a repository.
     *
     * @param repository repository to read
     * @return its lines
     */
    @NotNull
    private static List<String> readLines(@NotNull final Repository repository) {
        try {
            return Files.readAllLines(repository.root().resolve(ENUM_RESOURCE), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + ENUM_RESOURCE, exception);
        }
    }

    /**
     * Selects production sources of published modules outside internal packages.
     *
     * @param file candidate source
     * @return whether the source can declare published API
     */
    private static boolean published(@NotNull final SourceFile file) {
        if (file.set() != SourceSet.MAIN || file.relativePath().contains("/internal/")) {
            return false;
        }
        final ModuleMap.ModuleSpec specification = ModuleMap.find(file.module());
        return specification != null && specification.published();
    }

    /**
     * Reports the enums of one source that need a statement and records the statement of the others.
     *
     * @param source parsed source
     * @param findings findings to extend
     * @param statements whether each enum is closed, by binary name, to extend
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings findings,
                                   @NotNull final Map<String, Boolean> statements) {
        new TreePathScanner<Void, Void>() {
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree type, @Nullable final Void unused) {
                if (!visible(type, this.getCurrentPath()) || internal(type)) {
                    return null;
                }
                if (type.getKind() == Tree.Kind.ENUM) {
                    final TreePath path = this.getCurrentPath();
                    final DocCommentTree comment = source.docComment(path);
                    final String text = comment == null ? "" : normalized(comment.toString());
                    final boolean open = text.contains(OPEN);
                    final boolean closed = text.contains(CLOSED);
                    if (!open && !closed) {
                        findings.add(source, type, "enum " + type.getSimpleName()
                                + " states neither that it is open nor that it is closed");
                    } else if (open && closed) {
                        findings.add(source, type, "enum " + type.getSimpleName()
                                + " states both that it is open and that it is closed");
                    } else if (open && FROZEN.matcher(text).find()) {
                        findings.add(source, type, "enum " + type.getSimpleName()
                                + " states that it is open but also calls its constants frozen");
                    } else {
                        statements.put(binaryName(source, path), closed);
                    }
                }
                return super.visitClass(type, unused);
            }
        }.scan(source.unit(), null);
    }

    /**
     * Returns the binary name of a type declaration, with {@code $} between nested type names.
     *
     * @param source parsed source
     * @param path path of the declaration
     * @return the binary name
     */
    @NotNull
    private static String binaryName(@NotNull final ParsedSource source, @NotNull final TreePath path) {
        final StringBuilder name = new StringBuilder();
        for (TreePath current = path; current != null; current = current.getParentPath()) {
            if (current.getLeaf() instanceof final ClassTree type) {
                name.insert(0, name.isEmpty() ? type.getSimpleName() : type.getSimpleName() + "$");
            }
        }
        return source.packageName().isEmpty() ? name.toString() : source.packageName() + "." + name;
    }

    /**
     * Tells whether a type is public, explicitly or as a member of an interface.
     *
     * @param type declaration to inspect
     * @param path path of the declaration
     * @return whether the type is public
     */
    private static boolean visible(@NotNull final ClassTree type, @NotNull final TreePath path) {
        if (type.getModifiers().getFlags().contains(Modifier.PUBLIC)) {
            return true;
        }
        final TreePath parent = path.getParentPath();
        return parent != null && (parent.getLeaf().getKind() == Tree.Kind.INTERFACE
                || parent.getLeaf().getKind() == Tree.Kind.ANNOTATION_TYPE);
    }

    /**
     * Tells whether a type is marked as internal API.
     *
     * @param type declaration to inspect
     * @return whether the type carries the internal annotation
     */
    private static boolean internal(@NotNull final ClassTree type) {
        for (final AnnotationTree annotation : type.getModifiers().getAnnotations()) {
            if (INTERNAL_ANNOTATIONS.contains(annotation.getAnnotationType().toString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collapses the line breaks and leading asterisks of a comment into single spaces.
     *
     * @param comment comment text
     * @return the text with every run of white space replaced by one space
     */
    @NotNull
    private static String normalized(@NotNull final String comment) {
        return comment.replaceAll("\\s+", " ");
    }

    /**
     * Holds the result of one scan.
     *
     * @param findings enums without one clear statement, in source order
     * @param statements whether each enum with one clear statement is closed, by binary name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Scan(@NotNull @Unmodifiable List<String> findings, @NotNull @Unmodifiable Map<String, Boolean> statements) {
    }

    /**
     * Proves the sweep on synthetic sources.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @Nested
    class Sweep {

        /**
         * Temporary repository root.
         */
        @TempDir
        @Nullable
        Path directory;

        @Test
        @DisplayName("reports a public enum without a statement, also when nested in a class or an interface")
        void reportsEnumsWithoutStatement() {
            final Repository repository = repository("""
                    /**
                     * Outer.
                     */
                    public final class Outer {
                        /**
                         * Kinds.
                         */
                        public enum Kind { A }

                        /**
                         * Shape.
                         */
                        public interface Shape {
                            /**
                             * Forms.
                             */
                            enum Form { B }
                        }
                    }
                    """);

            assertThat(scan(repository).findings()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Outer.java:9: "
                            + "enum Kind states neither that it is open nor that it is closed",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Outer.java:18: "
                            + "enum Form states neither that it is open nor that it is closed");
        }

        @Test
        @DisplayName("accepts the open and the closed statement, also across line breaks")
        void acceptsBothStatements() {
            final Repository repository = repository("""
                    /**
                     * Outer.
                     */
                    public final class Outer {
                        /**
                         * Kinds.
                         *
                         * <p>Constants may be added in later minor versions. A {@code switch} over the constants
                         * keeps a {@code default} branch.
                         */
                        public enum Kind { A }

                        /**
                         * Levels.
                         *
                         * <p>The constants are closed: they are the complete set, and adding one is a major change.
                         */
                        public enum Level { B }
                    }
                    """);

            assertThat(scan(repository).findings()).isEmpty();
        }

        @Test
        @DisplayName("ignores enums that are not public or are marked internal")
        void ignoresHiddenEnums() {
            final Repository repository = repository("""
                    /**
                     * Outer.
                     */
                    public final class Outer {
                        /**
                         * Hidden.
                         */
                        enum Hidden { A }

                        /**
                         * Internal.
                         */
                        @ApiStatus.Internal
                        public enum Internal { B }
                    }
                    """);

            assertThat(scan(repository).findings()).isEmpty();
        }

        @Test
        @DisplayName("reports an enum that states both, or states open and calls its constants frozen")
        void reportsContradictions() {
            final Repository repository = repository("""
                    /**
                     * Outer.
                     */
                    public final class Outer {
                        /**
                         * Kinds.
                         *
                         * <p>Constants may be added in later minor versions. A {@code switch} over the constants
                         * keeps a {@code default} branch.
                         *
                         * <p>The constants are closed: they are the complete set, and adding one is a major change.
                         */
                        public enum Kind { A }

                        /**
                         * Levels. The constant set is frozen.
                         *
                         * <p>Constants may be added in later minor versions. A {@code switch} over the constants
                         * keeps a {@code default} branch.
                         */
                        public enum Level { B }
                    }
                    """);

            assertThat(scan(repository).findings()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Outer.java:14: "
                            + "enum Kind states both that it is open and that it is closed",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Outer.java:22: "
                            + "enum Level states that it is open but also calls its constants frozen");
        }

        @Test
        @DisplayName("records nested enums with their statement; a frozen profile is no contradiction")
        void recordsStatements() {
            final Repository repository = repository("""
                    /**
                     * Outer.
                     */
                    public final class Outer {
                        /**
                         * Kinds of the frozen reference profile.
                         *
                         * <p>Constants may be added in later minor versions. A {@code switch} over the constants
                         * keeps a {@code default} branch.
                         */
                        public enum Kind { A }

                        /**
                         * Levels.
                         *
                         * <p>The constants are closed: they are the complete set, and adding one is a major change.
                         */
                        public enum Level { B }
                    }
                    """);

            assertThat(scan(repository).statements()).containsExactlyInAnyOrderEntriesOf(Map.of(
                    "de.splatgames.aether.xini.syntax.Outer$Kind", false,
                    "de.splatgames.aether.xini.syntax.Outer$Level", true));
        }

        @Test
        @DisplayName("reports frozen lines of open enums, open lines of closed enums and closed enums without a line")
        void reportsClassificationMismatches() {
            final Map<String, Boolean> statements = Map.of("p.Open", false, "p.Closed", true, "p.Lost", true,
                    "p.Fine", true);

            assertThat(classificationViolations(statements, List.of("# comment", "open p.Closed",
                    "frozen p.Fine = A", "frozen p.Open = A, B", "open p.Unknown")))
                    .containsExactly(
                            "p.Closed is open in " + ENUM_RESOURCE + " but its JavaDoc says it is closed",
                            "p.Open is frozen in " + ENUM_RESOURCE + " but its JavaDoc says it is open",
                            "p.Closed is closed in its JavaDoc but has no frozen line in " + ENUM_RESOURCE,
                            "p.Lost is closed in its JavaDoc but has no frozen line in " + ENUM_RESOURCE);
        }

        /**
         * Builds a repository whose syntax module holds one source.
         *
         * @param body declarations after the package clause
         * @return the synthetic repository
         */
        @NotNull
        private Repository repository(@NotNull final String body) {
            assertThat(this.directory).isNotNull();
            return SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/Outer.java",
                            "package de.splatgames.aether.xini.syntax;\n" + body)
                    .build();
        }
    }
}
