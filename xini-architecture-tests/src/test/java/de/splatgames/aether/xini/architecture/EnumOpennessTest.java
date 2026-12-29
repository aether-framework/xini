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

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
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

    @Test
    @DisplayName("every published public enum declares itself open or closed")
    void everyPublishedEnumStatesItsOpenness() {
        assertThat(scan(Repository.current()))
                .as("public enums without a statement; add to the JavaDoc of each either \"%s\" or \"%s\"",
                        OPEN, CLOSED)
                .isEmpty();
    }

    /**
     * Lists the published public enums whose JavaDoc carries neither statement.
     *
     * @param repository repository to scan
     * @return findings in source order
     */
    @NotNull
    static @Unmodifiable List<String> scan(@NotNull final Repository repository) {
        final Findings findings = Findings.create();
        JavaSources.forEach(repository, EnumOpennessTest::published,
                (@NotNull final ParsedSource source) -> scanSource(source, findings));
        return findings.list();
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
     * Reports the enums of one source that need a statement.
     *
     * @param source parsed source
     * @param findings findings to extend
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Findings findings) {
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
                    if (!text.contains(OPEN) && !text.contains(CLOSED)) {
                        findings.add(source, type, "enum " + type.getSimpleName()
                                + " states neither that it is open nor that it is closed");
                    }
                }
                return super.visitClass(type, unused);
            }
        }.scan(source.unit(), null);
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

            assertThat(scan(repository)).containsExactly(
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

            assertThat(scan(repository)).isEmpty();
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

            assertThat(scan(repository)).isEmpty();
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
