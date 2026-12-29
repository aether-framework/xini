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

import de.splatgames.aether.xini.architecture.support.ApiListing;
import de.splatgames.aether.xini.architecture.support.ApiSurface;
import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Repository;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that API the last release called stable is retired by a mark and never by deletion.
 *
 * <p>A stable type or member that turned out to be no API is marked internal and deprecated, and stays where it is
 * until the next major release: programs compiled against the last release still link. The compatibility check of the
 * build leaves marked elements out, so it cannot see one of them disappear. This test can: every stable type of a
 * baseline listing is still a type of the listing of the current build, and every stable member of it is still listed
 * with the same signature, whatever internal or deprecated mark it gained.
 *
 * <p>The second rule keeps the mark honest. A package outside the packages named {@code internal} that carries the
 * internal mark as a whole takes every type in it out of the compatibility check at once. Only the modules of
 * {@link #MODULES_WITH_MARKED_PACKAGES} have such packages; a mark in any other module is a decision to make there
 * and to record here.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RetiredApiTest {

    /**
     * Repository-relative directory of the listings of the current build.
     */
    private static final String SURFACE_DIRECTORY = "xini-architecture-tests/src/test/resources/api/surface";

    /**
     * Repository-relative directory of the listings of the baseline release.
     */
    private static final String BASELINE_DIRECTORY = "xini-architecture-tests/src/test/resources/api/baseline";

    /**
     * Modules that may mark a whole package outside {@code internal} as internal. The language server is a program;
     * its Java types serve its own jar.
     */
    private static final Set<String> MODULES_WITH_MARKED_PACKAGES = Set.of("xini-lsp");

    /**
     * Type name within a declaration line of a listing.
     */
    private static final Pattern TYPE_NAME = Pattern.compile("\\b(?:class|interface|record|enum|@interface) (\\S+)");

    /**
     * Marks an element may gain when it is retired.
     */
    private static final Pattern RETIRING_MARK = Pattern.compile(" @(?:ApiStatus\\.Internal|Deprecated)(?= |$)");

    /**
     * Marks of an element that was no stable API in the release that listed it.
     */
    private static final Pattern UNSTABLE_MARK = Pattern.compile(" @ApiStatus\\.(?:Experimental|Internal)(?= |$)");

    /**
     * Line of a listing that stands for a package marked internal as a whole.
     */
    private static final Pattern MARKED_PACKAGE = Pattern.compile("^internal package (\\S+)$");

    @Test
    @DisplayName("every stable type and member of the baseline release is still listed")
    void releasedStableApiIsStillPresent() {
        final Repository repository = Repository.current();
        final List<String> findings = new ArrayList<>();
        for (final Path baseline : listings(repository.root().resolve(BASELINE_DIRECTORY))) {
            final Path listing = repository.root().resolve(SURFACE_DIRECTORY).resolve(baseline.getFileName());
            if (!Files.isRegularFile(listing)) {
                findings.add(baseline.getFileName() + " has no listing of the current build");
                continue;
            }
            findings.addAll(removed(read(baseline), read(listing)));
        }
        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("only the named modules mark a whole package outside internal as internal")
    void onlyNamedModulesMarkWholePackages() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);
        final List<String> findings = new ArrayList<>();
        final Set<String> marking = new HashSet<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final String listing = ApiListing.render(surface, module);
            findings.addAll(markedPackages(module, listing, MODULES_WITH_MARKED_PACKAGES));
            if (!markedPackages(module, listing, Set.of()).isEmpty()) {
                marking.add(module);
            }
        }
        assertThat(findings).isEmpty();
        assertThat(marking).as("modules that mark a whole package; a module that stopped leaves the list")
                .isEqualTo(MODULES_WITH_MARKED_PACKAGES);
    }

    /**
     * Returns a finding for every stable type or member of a baseline listing that the current listing lacks.
     *
     * @param baseline listing of the baseline release
     * @param current listing of the current build
     * @return findings in baseline order, empty when nothing released as stable is gone
     */
    @NotNull
    static List<String> removed(@NotNull final String baseline, @NotNull final String current) {
        final Map<String, List<String>> present = blocks(current, false);
        final List<String> findings = new ArrayList<>();
        for (final Map.Entry<String, List<String>> released : blocks(baseline, true).entrySet()) {
            final List<String> members = present.get(released.getKey());
            if (members == null) {
                findings.add(released.getKey() + " was released as stable and is gone; keep it, marked internal and"
                        + " deprecated, until the next major release");
                continue;
            }
            final Set<String> kept = new HashSet<>();
            members.forEach(member -> kept.add(unretired(member)));
            for (final String member : released.getValue()) {
                if (!UNSTABLE_MARK.matcher(member).find() && !kept.contains(unretired(member))) {
                    findings.add(released.getKey() + " lost a member it was released with: " + member.strip()
                            + "; keep it, marked internal and deprecated, until the next major release");
                }
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Returns a finding for every package of a listing that is marked internal as a whole, unless its module may.
     *
     * @param module module of the listing
     * @param listing text of the listing
     * @param allowed modules that may mark a whole package
     * @return findings in listing order, empty when the module is allowed or marks no package
     */
    @NotNull
    static List<String> markedPackages(@NotNull final String module, @NotNull final String listing,
                                       @NotNull final Set<String> allowed) {
        if (allowed.contains(module)) {
            return List.of();
        }
        return listing.lines()
                .map(MARKED_PACKAGE::matcher)
                .filter(Matcher::matches)
                .map(line -> module + " marks the whole package " + line.group(1) + " as internal, which takes it out"
                        + " of the compatibility check; move it below a package named internal, or name the module"
                        + " in this test and on the page of the stability levels")
                .toList();
    }

    /**
     * Splits a listing into its types, keyed by binary type name, each with its member lines.
     *
     * @param listing text of a listing
     * @param stableOnly whether only types the listing calls stable are returned
     * @return types in listing order
     */
    @NotNull
    private static Map<String, List<String>> blocks(@NotNull final String listing, final boolean stableOnly) {
        final Map<String, List<String>> result = new LinkedHashMap<>();
        List<String> open = null;
        for (final String line : listing.split("\n", -1)) {
            if (line.isBlank() || line.startsWith("#")) {
                open = null;
            } else if (line.startsWith(" ")) {
                if (open != null) {
                    open.add(line);
                }
            } else {
                final Matcher name = TYPE_NAME.matcher(line);
                open = name.find() && (!stableOnly || line.startsWith("stable ")) ? new ArrayList<>() : null;
                if (open != null) {
                    result.put(name.group(1), open);
                }
            }
        }
        return result;
    }

    /**
     * Removes the marks an element gains when it is retired.
     *
     * @param line listing line
     * @return the line without the internal and the deprecated mark
     */
    @NotNull
    private static String unretired(@NotNull final String line) {
        return RETIRING_MARK.matcher(line).replaceAll("");
    }

    /**
     * Returns the listing files of a directory in name order.
     *
     * @param directory listing directory
     * @return listing files
     */
    @NotNull
    private static List<Path> listings(@NotNull final Path directory) {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().endsWith(".txt")).sorted().toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + directory, exception);
        }
    }

    /**
     * Reads a listing with its line ends normalized.
     *
     * @param file listing file
     * @return text with LF line ends
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Cases that prove both rules on made-up listings.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @Nested
    @DisplayName("the rules on made-up listings")
    class Cases {

        /**
         * A baseline listing with a stable type, an experimental type and members of every stability.
         */
        private static final String RELEASED = """
                stable public final class a.Path
                    public method child(java.lang.String): a.Path
                    public method last(): java.lang.String @ApiStatus.Experimental
                    public method raw(): java.lang.Object @ApiStatus.Internal
                    public static field ROOT: a.Path

                stable public enum a.Path$Kind
                    public static field FILE: a.Path$Kind

                experimental public final class a.Format @ApiStatus.Experimental
                    public method format(java.lang.String): java.lang.String
                """;

        @Test
        @DisplayName("allows a member and a type that are marked internal and deprecated")
        void allowsRetirementByMark() {
            assertThat(removed(RELEASED, """
                    stable public final class a.Path
                        public method child(java.lang.String): a.Path @ApiStatus.Internal @Deprecated
                        public static field ROOT: a.Path @Deprecated
                        public method parent(): a.Path

                    internal public enum a.Path$Kind @ApiStatus.Internal @Deprecated
                        public static field FILE: a.Path$Kind
                    """)).isEmpty();
        }

        @Test
        @DisplayName("reports a retired member that was deleted")
        void reportsADeletedMember() {
            assertThat(removed(RELEASED, """
                    stable public final class a.Path
                        public static field ROOT: a.Path

                    internal public enum a.Path$Kind @ApiStatus.Internal @Deprecated
                        public static field FILE: a.Path$Kind
                    """)).containsExactly("a.Path lost a member it was released with: "
                    + "public method child(java.lang.String): a.Path"
                    + "; keep it, marked internal and deprecated, until the next major release");
        }

        @Test
        @DisplayName("reports a retired member whose signature changed")
        void reportsAChangedMember() {
            assertThat(removed(RELEASED, """
                    stable public final class a.Path
                        public method child(java.lang.CharSequence): a.Path @ApiStatus.Internal @Deprecated
                        public static field ROOT: a.Path

                    stable public enum a.Path$Kind
                        public static field FILE: a.Path$Kind
                    """)).singleElement().asString().startsWith("a.Path lost a member it was released with: "
                    + "public method child(java.lang.String): a.Path;");
        }

        @Test
        @DisplayName("reports a retired type that was deleted, or folded into a marked package")
        void reportsADeletedType() {
            assertThat(removed(RELEASED, """
                    stable public final class a.Path
                        public method child(java.lang.String): a.Path
                        public static field ROOT: a.Path

                    internal package b
                    """)).containsExactly("a.Path$Kind was released as stable and is gone; keep it, marked internal"
                    + " and deprecated, until the next major release");
        }

        @Test
        @DisplayName("lets experimental and internal API of the baseline go")
        void allowsRemovalOfUnstableApi() {
            assertThat(removed(RELEASED, """
                    stable public final class a.Path
                        public method child(java.lang.String): a.Path
                        public static field ROOT: a.Path

                    stable public enum a.Path$Kind
                        public static field FILE: a.Path$Kind
                    """)).isEmpty();
        }

        @Test
        @DisplayName("reports a marked package in a module that is not named, and none in one that is")
        void reportsAMarkedPackage() {
            final String listing = """
                    stable public final class a.Path
                        public method child(java.lang.String): a.Path

                    internal public final class a.Raw @ApiStatus.Internal
                        public method value(): java.lang.Object

                    internal package a.wire
                    """;

            assertThat(markedPackages("xini-model", listing, Set.of("xini-lsp"))).singleElement().asString()
                    .startsWith("xini-model marks the whole package a.wire as internal");
            assertThat(markedPackages("xini-lsp", listing, Set.of("xini-lsp"))).isEmpty();
        }
    }
}
