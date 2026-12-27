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

import de.splatgames.aether.xini.architecture.support.Repository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the promotion rule of experimental API against the listings of the last release.
 *
 * <p>An experimental type becomes stable only when it was released unchanged: its declaration and every member that
 * is stable now stand in the listing of the baseline release, apart from the experimental mark. The baseline listings
 * are rendered from the released jars of the version that the root POM names in {@code aether.api.baseline.version},
 * the same version the compatibility check of the build compares with. A new stable type and a new member of a type
 * that was already stable are additions, which the rule allows.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class PromotionRuleTest {

    /**
     * Repository-relative directory of the listings of the current build.
     */
    private static final String SURFACE_DIRECTORY = "xini-architecture-tests/src/test/resources/api/surface";

    /**
     * Repository-relative directory of the listings of the baseline release.
     */
    private static final String BASELINE_DIRECTORY = "xini-architecture-tests/src/test/resources/api/baseline";

    /**
     * Root POM property that names the baseline release.
     */
    private static final String BASELINE_PROPERTY = "aether.api.baseline.version";

    /**
     * First line of a baseline listing, which names its release.
     */
    private static final Pattern BASELINE_HEADER =
            Pattern.compile("^# Public and protected API of \\S+ in release (\\S+),");

    /**
     * Type name within a declaration line of a listing.
     */
    private static final Pattern TYPE_NAME = Pattern.compile("\\b(?:class|interface|record|enum|@interface) (\\S+)");

    /**
     * Mark of experimental API at the end of a listing line.
     */
    private static final String EXPERIMENTAL_MARK = " @ApiStatus.Experimental";

    /**
     * Mark of internal API at the end of a listing line.
     */
    private static final String INTERNAL_MARK = "@ApiStatus.Internal";

    @Test
    @DisplayName("every listing has a baseline listing of the configured baseline release")
    void baselineListingsNameTheConfiguredRelease() {
        final Repository repository = Repository.current();
        final String version = repository.rootPom().property(BASELINE_PROPERTY);
        assertThat(version).as(BASELINE_PROPERTY).isNotNull();
        final List<String> findings = new ArrayList<>();
        for (final Path listing : listings(repository.root().resolve(SURFACE_DIRECTORY))) {
            final Path baseline = repository.root().resolve(BASELINE_DIRECTORY).resolve(listing.getFileName());
            if (!Files.isRegularFile(baseline)) {
                findings.add(listing.getFileName() + " has no baseline listing");
                continue;
            }
            final Matcher header = BASELINE_HEADER.matcher(read(baseline));
            final String release = header.find() ? header.group(1) : null;
            if (!Objects.equals(release, version)) {
                findings.add(baseline.getFileName() + " lists release " + release + ", the build compares with "
                        + version + "; render the listings of " + version + " from its released jars");
            }
        }
        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("every promoted type was released unchanged in the baseline")
    void promotedTypesWereReleasedUnchanged() {
        final Repository repository = Repository.current();
        final List<String> findings = new ArrayList<>();
        for (final Path listing : listings(repository.root().resolve(SURFACE_DIRECTORY))) {
            final Path baseline = repository.root().resolve(BASELINE_DIRECTORY).resolve(listing.getFileName());
            if (Files.isRegularFile(baseline)) {
                findings.addAll(violations(read(baseline), read(listing)));
            }
        }
        assertThat(findings).isEmpty();
    }

    /**
     * Returns a finding for every type that is stable now, was experimental in the baseline and changed since.
     *
     * @param baseline listing of the baseline release
     * @param current listing of the current build
     * @return findings in listing order, empty when the rule holds
     */
    @NotNull
    static List<String> violations(@NotNull final String baseline, @NotNull final String current) {
        final Map<String, Block> released = blocks(baseline);
        final List<String> findings = new ArrayList<>();
        for (final Block block : blocks(current).values()) {
            final Block before = released.get(block.name());
            if (!block.stable() || before == null || before.stable()) {
                continue;
            }
            if (!unmarked(before.declaration()).equals(block.declaration())) {
                findings.add(block.name() + " is promoted with a declaration it was not released with");
            }
            final List<String> releasedMembers = before.members().stream().map(PromotionRuleTest::unmarked).toList();
            for (final String member : block.members()) {
                if (stableMember(member) && !releasedMembers.contains(member)) {
                    findings.add(block.name() + " is promoted with a member it was not released with: "
                            + member.strip());
                }
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Splits a listing into its type blocks, keyed by binary type name.
     *
     * @param listing text of a listing
     * @return blocks in listing order
     */
    @NotNull
    private static Map<String, Block> blocks(@NotNull final String listing) {
        final Map<String, Block> result = new LinkedHashMap<>();
        Block open = null;
        for (final String line : listing.split("\n", -1)) {
            if (line.isBlank() || line.startsWith("#")) {
                open = null;
            } else if (line.startsWith(" ")) {
                if (open != null) {
                    open.members().add(line);
                }
            } else {
                open = block(line);
                if (open != null) {
                    result.put(open.name(), open);
                }
            }
        }
        return result;
    }

    /**
     * Reads the declaration line of a type block.
     *
     * @param line declaration line, starting with the stability of the type
     * @return the block without members, or {@code null} when the line names no type
     */
    @Nullable
    private static Block block(@NotNull final String line) {
        final int space = line.indexOf(' ');
        final Matcher name = TYPE_NAME.matcher(line);
        if (space < 0 || !name.find()) {
            return null;
        }
        return new Block(name.group(1), "stable".equals(line.substring(0, space)), line.substring(space + 1),
                new ArrayList<>());
    }

    /**
     * Reports whether a member line of a stable type is stable itself.
     *
     * @param member member line
     * @return whether the line carries neither the experimental nor the internal mark
     */
    private static boolean stableMember(@NotNull final String member) {
        return !member.endsWith(EXPERIMENTAL_MARK) && !member.contains(INTERNAL_MARK);
    }

    /**
     * Removes the experimental mark from the end of a listing line, as promotion removes it from the element.
     *
     * @param line listing line
     * @return the line without a trailing experimental mark
     */
    @NotNull
    private static String unmarked(@NotNull final String line) {
        return line.endsWith(EXPERIMENTAL_MARK) ? line.substring(0, line.length() - EXPERIMENTAL_MARK.length()) : line;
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
     * One type of a listing.
     *
     * @param name binary type name
     * @param stable whether the type is stable
     * @param declaration declaration line without the stability word
     * @param members member lines as listed, indented
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Block(@NotNull String name, boolean stable, @NotNull String declaration,
                         @NotNull List<String> members) {
    }

    /**
     * Cases that prove the rule on made-up listings.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @Nested
    @DisplayName("the rule on made-up listings")
    class Cases {

        /**
         * An experimental type of a baseline listing, with one member.
         */
        private static final String RELEASED = """
                experimental public final class a.Format @ApiStatus.Experimental
                    public method format(java.lang.String): java.lang.String
                    public method width(): int @ApiStatus.Experimental

                stable public final class a.Path
                    public method child(java.lang.String): a.Path
                    public method last(): java.lang.String @ApiStatus.Experimental
                """;

        @Test
        @DisplayName("allows a type promoted unchanged, its marked member included")
        void allowsUnchangedPromotion() {
            assertThat(violations(RELEASED, """
                    stable public final class a.Format
                        public method format(java.lang.String): java.lang.String
                        public method width(): int
                    """)).isEmpty();
        }

        @Test
        @DisplayName("allows a promoted type that keeps a member experimental")
        void allowsMemberLeftExperimental() {
            assertThat(violations(RELEASED, """
                    stable public final class a.Format
                        public method format(java.lang.String): java.lang.String
                        public method width(): int @ApiStatus.Experimental
                        public method indent(): int @ApiStatus.Experimental
                    """)).isEmpty();
        }

        @Test
        @DisplayName("reports a promoted type with a member it was not released with")
        void reportsNewMemberOfPromotedType() {
            assertThat(violations(RELEASED, """
                    stable public final class a.Format
                        public method format(java.lang.String): java.lang.String
                        public method indent(): int
                    """)).containsExactly("a.Format is promoted with a member it was not released with: "
                    + "public method indent(): int");
        }

        @Test
        @DisplayName("reports a promoted type whose declaration changed")
        void reportsChangedDeclaration() {
            assertThat(violations(RELEASED, """
                    stable public class a.Format
                        public method format(java.lang.String): java.lang.String
                    """)).containsExactly("a.Format is promoted with a declaration it was not released with");
        }

        @Test
        @DisplayName("allows a new stable type, a promoted member and an addition to a stable type")
        void allowsAdditions() {
            assertThat(violations(RELEASED, """
                    experimental public final class a.Format @ApiStatus.Experimental
                        public method format(java.lang.String): java.lang.String

                    stable public final class a.Path
                        public method child(java.lang.String): a.Path
                        public method last(): java.lang.String
                        public method parent(): a.Path

                    stable public final class a.Query
                        public method run(): void
                    """)).isEmpty();
        }
    }
}
