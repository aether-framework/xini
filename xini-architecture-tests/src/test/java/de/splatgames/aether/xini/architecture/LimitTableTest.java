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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.ListingFile.Entry;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.lang.model.element.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Keeps one dedicated at-limit and one-over test class for every facade limit accessor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LimitTableTest {

    /**
     * Committed mapping from limit accessors to test classes.
     */
    static final String TABLE = "xini-architecture-tests/src/test/resources/limits/limit-tests.txt";

    /**
     * Facade limit source file.
     */
    static final String LIMITS = "xini/src/main/java/de/splatgames/aether/xini/load/XiniLimits.java";

    /**
     * Syntax of one significant table row.
     */
    private static final Pattern ROW = Pattern.compile(
            "([a-z][A-Za-z0-9]*) = ([A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+)");

    /**
     * Aggregate accessors that do not each represent one enforced limit.
     */
    private static final Set<String> AGGREGATES = Set.of("SyntaxLimits", "LoadLimits", "ScriptLimits");

    @Test
    @DisplayName("every limit accessor of XiniLimits has exactly one limit test class in the table")
    void everyLimitHasItsTest() {
        assertThat(violations(Repository.current())).as("limit test table").isEmpty();
    }

    /**
     * Compares the table with limit accessors and existing test sources.
     *
     * @param repository repository to inspect
     * @return sorted immutable violations
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> violations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        final ListingFile listing = ListingFile.read(repository, TABLE);
        if (listing == null) {
            findings.add(TABLE, 0, "the table of limit tests is missing");
            return findings.list();
        }
        final Map<String, Long> accessors = accessors(repository, findings);
        final Set<String> tests = new LinkedHashSet<>();
        for (final SourceFile source : JavaSources.list(repository)) {
            if (source.set() == SourceSet.TEST) {
                tests.add(source.relativePath());
            }
        }
        final Map<String, Entry> rows = new LinkedHashMap<>();
        final Set<String> classes = new LinkedHashSet<>();
        String previous = null;
        for (final Entry entry : listing.entries()) {
            final Matcher matcher = ROW.matcher(entry.text());
            if (!matcher.matches()) {
                findings.add(TABLE, entry.line(), "expected \"<accessor> = <test class>\": " + entry.text());
                continue;
            }
            final String accessor = matcher.group(1);
            final String testClass = matcher.group(2);
            if (rows.containsKey(accessor)) {
                findings.add(TABLE, entry.line(), accessor + " is listed twice");
            }
            if (!classes.add(testClass)) {
                findings.add(TABLE, entry.line(), testClass
                        + " tests two limits; every limit has a test class of its own");
            }
            if (previous != null && accessor.compareTo(previous) < 0) {
                findings.add(TABLE, entry.line(), accessor
                        + " is out of order; the table is sorted by accessor");
            }
            rows.putIfAbsent(accessor, entry);
            previous = accessor;
            if (!accessors.containsKey(accessor)) {
                findings.add(TABLE, entry.line(), accessor + " is not a limit accessor of XiniLimits");
            }
            final String suffix = "/src/test/java/" + testClass.replace('.', '/') + ".java";
            if (tests.stream().noneMatch(path -> path.endsWith(suffix))) {
                findings.add(TABLE, entry.line(), "test class " + testClass + " does not exist");
            }
        }
        for (final Map.Entry<String, Long> accessor : accessors.entrySet()) {
            if (!rows.containsKey(accessor.getKey())) {
                findings.add(LIMITS, accessor.getValue(), "limit accessor " + accessor.getKey()
                        + "() has no limit test; add it to " + TABLE);
            }
        }
        return findings.list();
    }

    /**
     * Extracts countable facade limit accessors and their source lines.
     *
     * @param repository repository to inspect
     * @param findings destination for a malformed limit source
     * @return insertion-ordered accessor map
     */
    @NotNull
    private static Map<String, Long> accessors(@NotNull final Repository repository,
                                               @NotNull final Findings findings) {
        final Map<String, Long> result = new LinkedHashMap<>();
        if (!Files.isRegularFile(repository.root().resolve(LIMITS))) {
            return result;
        }
        final boolean[] declared = {false};
        JavaSources.forEach(repository, file -> file.relativePath().equals(LIMITS), source -> {
            for (final Tree declaration : source.unit().getTypeDecls()) {
                if (!(declaration instanceof final ClassTree type)
                        || !type.getSimpleName().contentEquals("XiniLimits")) {
                    continue;
                }
                declared[0] = true;
                for (final Tree member : type.getMembers()) {
                    if (member instanceof final MethodTree method && isLimitAccessor(method)) {
                        result.put(method.getName().toString(), source.line(method));
                    }
                }
            }
        });
        if (!declared[0]) {
            findings.add(LIMITS, 0, "XiniLimits is not declared in this file");
        }
        return result;
    }

    /**
     * Classifies a method as one scalar limit accessor.
     *
     * @param method method declaration
     * @return {@code true} for a public instance no-argument scalar accessor
     */
    private static boolean isLimitAccessor(@NotNull final MethodTree method) {
        if (!method.getModifiers().getFlags().contains(Modifier.PUBLIC)
                || method.getModifiers().getFlags().contains(Modifier.STATIC)
                || !method.getParameters().isEmpty() || method.getReturnType() == null
                || "void".equals(method.getReturnType().toString())
                || method.getName().contentEquals("hashCode") || method.getName().contentEquals("toString")) {
            return false;
        }
        final String qualified = JavaNames.qualifiedName(method.getReturnType());
        final String simple = qualified == null ? method.getReturnType().toString() : JavaNames.simpleName(qualified);
        return !AGGREGATES.contains(simple);
    }

    /**
     * Verifies table parsing and accessor selection on synthetic repositories.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned synthetic repository directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("a missing table is reported alone")
        void reportsMissingTable() {
            final Repository repository = SyntheticRepository.in(this.directory).module("xini-syntax").build();

            assertThat(violations(repository)).containsExactly(TABLE + ": the table of limit tests is missing");
        }

        @Test
        @DisplayName("an empty table is valid before the facade limit type exists")
        void acceptsEmptyTableWithoutFacade() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(TABLE, "# limits\n")
                    .build();

            assertThat(violations(repository)).isEmpty();
        }

        @Test
        @DisplayName("scalar accessors without rows are reported while aggregate and copy methods are omitted")
        void reportsMissingScalarRows() {
            final Repository repository = limitsRepository("# limits\n", false);

            assertThat(violations(repository)).containsExactly(
                    LIMITS + ":3: limit accessor maxFiles() has no limit test; add it to " + TABLE,
                    LIMITS + ":4: limit accessor maxTotalBytes() has no limit test; add it to " + TABLE);
        }

        @Test
        @DisplayName("valid rows may name test classes in different test modules")
        void acceptsExistingDedicatedTests() {
            final String table = "maxFiles = a.b.FilesLimitTest\nmaxTotalBytes = c.d.TotalLimitTest\n";
            final Repository repository = limitsRepository(table, true);

            assertThat(violations(repository)).isEmpty();
        }

        @Test
        @DisplayName("invalid, duplicate and unknown rows are reported literally")
        void reportsMalformedRows() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(TABLE, "syntax = a.b.C\nmaxFiles a.b.C\nmaxFiles = C\n")
                    .build();

            assertThat(violations(repository)).containsExactly(
                    TABLE + ":1: syntax is not a limit accessor of XiniLimits",
                    TABLE + ":1: test class a.b.C does not exist",
                    TABLE + ":2: expected \"<accessor> = <test class>\": maxFiles a.b.C",
                    TABLE + ":3: expected \"<accessor> = <test class>\": maxFiles = C");
        }

        @Test
        @DisplayName("duplicate accessors, shared classes, order and main-source classes are rejected")
        void reportsDuplicateAndMisplacedRows() {
            final Repository repository = limitsRepository("""
                    maxTotalBytes = a.b.SharedLimitTest
                    maxFiles = a.b.SharedLimitTest
                    maxFiles = a.b.MainLimitTest
                    """, true);

            assertThat(violations(repository)).containsExactly(
                    TABLE + ":2: a.b.SharedLimitTest tests two limits; every limit has a test class of its own",
                    TABLE + ":2: maxFiles is out of order; the table is sorted by accessor",
                    TABLE + ":3: maxFiles is listed twice",
                    TABLE + ":3: test class a.b.MainLimitTest does not exist");
        }

        @Test
        @DisplayName("a limit source declaring another top-level type is rejected")
        void reportsMissingLimitsDeclaration() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .module("xini")
                    .file(TABLE, "# limits\n")
                    .file(LIMITS, "package de.splatgames.aether.xini; class Other { }\n")
                    .build();

            assertThat(violations(repository)).containsExactly(
                    LIMITS + ": XiniLimits is not declared in this file");
        }

        @Test
        @DisplayName("the repository is required")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> violations(null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
        }

        /**
         * Creates the standard limit accessor fixture with optional test classes.
         *
         * @param table table content
         * @param tests whether matching test sources are written
         * @return synthetic repository
         */
        @NotNull
        private Repository limitsRepository(@NotNull final String table, final boolean tests) {
            final SyntheticRepository.Builder builder = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .module("xini")
                    .module("xini-conformance")
                    .file(TABLE, table)
                    .file(LIMITS, """
                            package de.splatgames.aether.xini;
                            public class XiniLimits {
                                public int maxFiles() { return 1; }
                                public long maxTotalBytes() { return 1; }
                                public SyntaxLimits syntax() { return null; }
                                public static XiniLimits defaults() { return null; }
                                public XiniLimits withMaxFiles(int n) { return this; }
                                public int hashCode() { return 1; }
                                public String toString() { return ""; }
                                int hidden() { return 1; }
                            }
                            """);
            final SyntheticRepository.Builder completed;
            if (tests) {
                completed = builder.file("xini/src/test/java/a/b/FilesLimitTest.java",
                                "package a.b; class FilesLimitTest { }\n")
                        .file("xini/src/test/java/a/b/SharedLimitTest.java",
                                "package a.b; class SharedLimitTest { }\n")
                        .file("xini/src/main/java/a/b/MainLimitTest.java",
                                "package a.b; class MainLimitTest { }\n")
                        .file("xini-conformance/src/test/java/c/d/TotalLimitTest.java",
                                "package c.d; class TotalLimitTest { }\n");
            } else {
                completed = builder;
            }
            return completed.build();
        }
    }
}
