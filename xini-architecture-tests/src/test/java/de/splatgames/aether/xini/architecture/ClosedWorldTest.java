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

import de.splatgames.aether.xini.architecture.support.ApiConfinement;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.ListingFile.Entry;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import de.splatgames.aether.xini.runtime.builtin.BuiltinTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Confines the interpreter to reviewed APIs and a complete built-in function inventory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClosedWorldTest {

    /**
     * Reviewed built-in function list.
     */
    static final String ALLOW_LIST =
            "xini-architecture-tests/src/test/resources/closed-world/builtins.txt";

    /**
     * Text between the name and the cost of a built-in function in the list.
     */
    private static final String COST_SEPARATOR = " | ";

    /**
     * Interpreter packages subject to closed-world confinement.
     */
    private static final List<String> CLOSED_PACKAGES = List.of(
            ModuleMap.ROOT_PACKAGE + ".runtime.compile",
            ModuleMap.ROOT_PACKAGE + ".runtime.value",
            ModuleMap.ROOT_PACKAGE + ".runtime.builtin",
            ModuleMap.ROOT_PACKAGE + ".runtime.eval");

    /**
     * Platform packages unavailable to interpreter code.
     */
    private static final Set<String> FORBIDDEN_PACKAGES = Set.of(
            "java.lang.reflect", "java.lang.invoke", "java.io", "java.nio.file", "java.net");

    /**
     * Platform type names unavailable to interpreter code.
     */
    private static final Set<String> FORBIDDEN_NAMES = Set.of(
            "ProcessBuilder", "Runtime", "ClassLoader", "Thread");

    @Test
    @DisplayName("the interpreter packages reference no reflection, file, network or process API and name no thread")
    void interpreterIsConfined() {
        assertThat(scan(Repository.current()).confinement()).as("interpreter confinement").isEmpty();
    }

    @Test
    @DisplayName("the registered built-in functions equal the reviewed list and each has a cost row")
    void builtinsEqualTheReviewedList() {
        assertThat(builtinFindings(Repository.current(), registeredBuiltins())).as("built-in inventory").isEmpty();
    }

    /**
     * Scans production sources in the four interpreter packages.
     *
     * @param repository repository to inspect
     * @return immutable confinement report
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        JavaSources.forEach(repository,
                (@NotNull final SourceFile file) -> file.set() == SourceSet.MAIN
                        && "xini-runtime".equals(file.module()),
                source -> {
                    for (final String closed : CLOSED_PACKAGES) {
                        if (JavaNames.isWithin(source.packageName(), closed)) {
                            ApiConfinement.check(source, FORBIDDEN_PACKAGES, FORBIDDEN_NAMES,
                                    "the interpreter package " + closed, findings);
                            break;
                        }
                    }
                });
        return new Report(findings.list());
    }

    /**
     * Returns the built-in functions the runtime registers, each with the text of its cost row.
     *
     * @return registered functions in deterministic name order
     */
    @NotNull
    static List<Builtin> registeredBuiltins() {
        return BuiltinTable.standard().functions().stream()
                .map(function -> new Builtin(function.name(), function.cost().text()))
                .toList();
    }

    /**
     * Compares the reviewed list with the runtime registration seam.
     *
     * @param repository repository containing the list and runtime sources
     * @param registered registered functions, or {@code null} before the runtime table exists
     * @return sorted immutable findings
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> builtinFindings(@NotNull final Repository repository,
                                        @Nullable final List<Builtin> registered) {
        Objects.requireNonNull(repository, "repository");
        final Findings findings = Findings.create();
        final ListingFile listing = ListingFile.read(repository, ALLOW_LIST);
        if (listing == null) {
            findings.add(ALLOW_LIST, 0, "the list of built-in functions is missing");
            return findings.list();
        }
        final Map<String, Entry> listed = new LinkedHashMap<>();
        String previous = null;
        for (final Entry entry : listing.entries()) {
            final int separator = entry.text().indexOf(COST_SEPARATOR);
            if (separator < 0) {
                findings.add(ALLOW_LIST, entry.line(), "a line is a name, a bar and a cost: " + entry.text());
                continue;
            }
            final String name = entry.text().substring(0, separator);
            if (containsWhitespace(name)) {
                findings.add(ALLOW_LIST, entry.line(), "a built-in name is one word: " + name);
                continue;
            }
            if (listed.containsKey(name)) {
                findings.add(ALLOW_LIST, entry.line(), name + " is listed twice");
            }
            if (previous != null && name.compareTo(previous) < 0) {
                findings.add(ALLOW_LIST, entry.line(), name + " is out of order; the list is sorted");
            }
            listed.putIfAbsent(name, entry);
            previous = name;
            if (registered == null) {
                findings.add(ALLOW_LIST, entry.line(), name + " is listed, but no built-in table is registered");
            }
        }
        if (registered == null) {
            final String prefix = "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin/";
            for (final SourceFile source : JavaSources.list(repository)) {
                if (source.set() == SourceSet.MAIN && source.relativePath().startsWith(prefix)
                        && !source.relativePath().endsWith("/package-info.java")) {
                    findings.add(prefix.substring(0, prefix.length() - 1), 0,
                            "the built-in package has sources, but ClosedWorldTest.registeredBuiltins() reads no "
                                    + "table");
                    break;
                }
            }
            return findings.list();
        }
        final Map<String, Integer> counts = new LinkedHashMap<>();
        final Set<String> registeredNames = new LinkedHashSet<>();
        for (final Builtin builtin : registered) {
            counts.merge(builtin.name(), 1, Integer::sum);
            registeredNames.add(builtin.name());
            if (!listed.containsKey(builtin.name())) {
                findings.add(ALLOW_LIST, 0, "built-in " + builtin.name()
                        + " is registered but not on the reviewed list");
            }
            if (builtin.cost() == null || builtin.cost().isBlank()) {
                findings.add(ALLOW_LIST, 0, "built-in " + builtin.name() + " has no cost row");
                continue;
            }
            final Entry entry = listed.get(builtin.name());
            if (entry != null) {
                final String reviewed = entry.text().substring(builtin.name().length() + COST_SEPARATOR.length());
                if (!reviewed.equals(builtin.cost())) {
                    findings.add(ALLOW_LIST, entry.line(), builtin.name() + " costs \"" + builtin.cost()
                            + "\" and was reviewed as \"" + reviewed + "\"");
                }
            }
        }
        for (final Map.Entry<String, Integer> count : counts.entrySet()) {
            if (count.getValue() > 1) {
                findings.add(ALLOW_LIST, 0, "built-in " + count.getKey() + " is registered twice");
            }
        }
        for (final Map.Entry<String, Entry> listedEntry : listed.entrySet()) {
            if (!registeredNames.contains(listedEntry.getKey())) {
                findings.add(ALLOW_LIST, listedEntry.getValue().line(), listedEntry.getKey()
                        + " is listed but not registered");
            }
        }
        return findings.list();
    }

    /**
     * Reports whether a name contains a character classified as whitespace.
     *
     * @param text candidate name
     * @return {@code true} when any UTF-16 code unit is whitespace
     */
    private static boolean containsWhitespace(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Groups interpreter confinement findings.
     *
     * @param confinement forbidden references from interpreter packages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> confinement) {
    }

    /**
     * Describes one registered built-in and its reviewed cost expression.
     *
     * @param name built-in name
     * @param cost cost-row text, or {@code null} when missing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Builtin(@NotNull String name, @Nullable String cost) {

        /**
         * Rejects a null built-in name.
         *
         * @param name built-in name
         * @param cost cost-row text or {@code null}
         * @throws NullPointerException if {@code name} is {@code null}
         */
        Builtin {
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Verifies confinement and inventory checks on synthetic repositories.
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
        @DisplayName("rejects file API in a nested evaluator package")
        void rejectsFileApiInEvaluator() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/internal/E.java", """
                            package de.splatgames.aether.xini.runtime.eval.internal;
                            import java.io.IOException;
                            public class E { IOException failure; }
                            """)
                    .build();

            assertThat(scan(repository).confinement()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/internal/E.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.eval may not reference "
                            + "java.io");
        }

        @Test
        @DisplayName("all closed packages are checked while runtime root and test sources remain outside")
        void checksEveryClosedPackageOnlyInMainSources() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/compile/C.java", """
                            package de.splatgames.aether.xini.runtime.compile;
                            import java.lang.reflect.Method;
                            public class C { Method method; }
                            """)
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/value/V.java", """
                            package de.splatgames.aether.xini.runtime.value;
                            import java.io.File;
                            public class V { File file; }
                            """)
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin/B.java", """
                            package de.splatgames.aether.xini.runtime.builtin;
                            import java.net.URI;
                            public class B { URI uri; }
                            """)
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/internal/I.java", """
                            package de.splatgames.aether.xini.runtime.internal;
                            import java.io.File;
                            public class I { File file; }
                            """)
                    .file("xini-runtime/src/test/java/de/splatgames/aether/xini/runtime/eval/T.java", """
                            package de.splatgames.aether.xini.runtime.eval;
                            import java.io.File;
                            public class T { File file; }
                            """)
                    .build();

            assertThat(scan(repository).confinement()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin/B.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.builtin may not reference "
                            + "java.net",
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/compile/C.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.compile may not reference "
                            + "java.lang.reflect",
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/value/V.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.value may not reference "
                            + "java.io");
        }

        @Test
        @DisplayName("runtime packages outside the four interpreter packages are exempt")
        void acceptsRuntimeHostPackage() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/host/H.java", """
                            package de.splatgames.aether.xini.runtime.host;
                            import java.io.IOException;
                            public class H { IOException failure; }
                            """)
                    .build();

            assertThat(scan(repository).confinement()).isEmpty();
        }

        @Test
        @DisplayName("a missing reviewed list is reported alone")
        void reportsMissingList() {
            final Repository repository = SyntheticRepository.in(this.directory).module("xini-syntax").build();

            assertThat(builtinFindings(repository, null)).containsExactly(
                    ALLOW_LIST + ": the list of built-in functions is missing");
        }

        @Test
        @DisplayName("an empty reviewed list matches an empty table")
        void acceptsHeaderOnlyList() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(ALLOW_LIST, "# built-ins\n")
                    .build();

            assertThat(builtinFindings(repository, null)).isEmpty();
            assertThat(builtinFindings(repository, List.of())).isEmpty();
        }

        @Test
        @DisplayName("compares registered names, duplicates and cost rows")
        void comparesRegistrationTable() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(ALLOW_LIST, "a | 1\nb | n + 1\n")
                    .build();

            assertThat(builtinFindings(repository, List.of(
                    new Builtin("a", null), new Builtin("a", "1"), new Builtin("c", "  "))))
                    .containsExactly(
                            ALLOW_LIST + ": built-in a has no cost row",
                            ALLOW_LIST + ": built-in a is registered twice",
                            ALLOW_LIST + ": built-in c has no cost row",
                            ALLOW_LIST + ": built-in c is registered but not on the reviewed list",
                            ALLOW_LIST + ":2: b is listed but not registered");
        }

        @Test
        @DisplayName("a runtime built-in source trips the unwired registration seam")
        void rejectsUnwiredBuiltinSource() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .module("xini-runtime")
                    .file(ALLOW_LIST, "# built-ins\n")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin/Table.java", """
                            package de.splatgames.aether.xini.runtime.builtin;
                            public class Table { }
                            """)
                    .build();

            assertThat(builtinFindings(repository, null)).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin: "
                            + "the built-in package has sources, but ClosedWorldTest.registeredBuiltins() reads no "
                            + "table");
        }

        @Test
        @DisplayName("matching registered built-ins and a package header alone produce no finding")
        void acceptsMatchingBuiltinsAndPackageHeader() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .module("xini-runtime")
                    .file(ALLOW_LIST, "a | 1\nb | n + 1\n")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/builtin/package-info.java", """
                            package de.splatgames.aether.xini.runtime.builtin;
                            """)
                    .build();

            assertThat(builtinFindings(repository, List.of(new Builtin("a", "1"), new Builtin("b", "n + 1"))))
                    .isEmpty();
        }

        @Test
        @DisplayName("listed names require a registration table")
        void rejectsListedNamesWithoutTable() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(ALLOW_LIST, "a | 1\nb | n + 1\n")
                    .build();

            assertThat(builtinFindings(repository, null)).containsExactly(
                    ALLOW_LIST + ":1: a is listed, but no built-in table is registered",
                    ALLOW_LIST + ":2: b is listed, but no built-in table is registered");
        }

        @Test
        @DisplayName("reviewed names are one word, unique and sorted")
        void validatesReviewedNames() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(ALLOW_LIST, "b | 1\na | 1\na | 1\na b | 1\n")
                    .build();

            assertThat(builtinFindings(repository, List.of(
                    new Builtin("a", "1"), new Builtin("b", "1")))).containsExactly(
                    ALLOW_LIST + ":2: a is out of order; the list is sorted",
                    ALLOW_LIST + ":3: a is listed twice",
                    ALLOW_LIST + ":4: a built-in name is one word: a b");
        }

        @Test
        @DisplayName("a line without a cost and a cost that changed since the review are reported")
        void comparesReviewedCosts() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-architecture-tests")
                    .file(ALLOW_LIST, "a | 1\nb\nc | 1\n")
                    .build();

            assertThat(builtinFindings(repository, List.of(new Builtin("a", "n + 1"), new Builtin("c", "1"))))
                    .containsExactly(
                            ALLOW_LIST + ":1: a costs \"n + 1\" and was reviewed as \"1\"",
                            ALLOW_LIST + ":2: a line is a name, a bar and a cost: b");
        }

        @Test
        @DisplayName("all forbidden interpreter platform names are rejected without prefix matches")
        void rejectsInterpreterPlatformNames() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-runtime")
                    .file("xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java", """
                            package de.splatgames.aether.xini.runtime.eval;
                            public class E { void f() { ProcessBuilder p = null; Runtime r = null;
                                ClassLoader c = null; Thread t = null; ThreadLocal<String> local = null;
                                RuntimeException failure = null; }
                            }
                            """)
                    .build();

            assertThat(scan(repository).confinement()).containsExactly(
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.eval may not name "
                            + "ProcessBuilder",
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java:2: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.eval may not name Runtime",
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java:3: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.eval may not name "
                            + "ClassLoader",
                    "xini-runtime/src/main/java/de/splatgames/aether/xini/runtime/eval/E.java:3: "
                            + "the interpreter package de.splatgames.aether.xini.runtime.eval may not name Thread");
        }

        @Test
        @DisplayName("the repository is required by both checks")
        void rejectsNullRepository() {
            assertThatThrownBy(() -> scan(null)).isInstanceOf(NullPointerException.class).hasMessage("repository");
            assertThatThrownBy(() -> builtinFindings(null, null)).isInstanceOf(NullPointerException.class)
                    .hasMessage("repository");
        }
    }
}
