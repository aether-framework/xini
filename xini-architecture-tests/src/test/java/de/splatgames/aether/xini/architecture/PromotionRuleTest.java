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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the promotion rule of experimental API against the listings of the last release.
 *
 * <p>An element, a type or a member, loses its experimental mark only when it was released unchanged in the baseline.
 * A promoted type has the declaration it was released with, each of its stable members was released with the same
 * signature, and no released member of it is gone. In a type that was stable already, a stable member that takes the
 * place of a released experimental member of the same name is a promotion with a changed signature. A rename cannot
 * be told from a removal and an addition, and neither can a type that moves to another name or module.
 *
 * <p>The baseline listings are rendered from the released jars of the version that the root POM names in
 * {@code aether.api.baseline.version}, the same version the compatibility check of the build compares with. A new
 * stable type and a new member of a type that was already stable are additions, which the rule allows. A patch
 * release changes no API at all, and its listings equal those of the baseline.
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
     * Mark of experimental API in a listing line, wherever it stands among the marks.
     */
    private static final Pattern EXPERIMENTAL_MARK = Pattern.compile(" @ApiStatus\\.Experimental(?= |$)");

    /**
     * Kind and name of a member line, without its signature.
     */
    private static final Pattern MEMBER_NAME = Pattern.compile("\\b(method [^<(]+|field [^:]+|constructor(?=\\())");

    /**
     * System property that names the directory of the released jars to render the baseline listings from.
     */
    private static final String JARS_PROPERTY = "aether.api.baseline.jars";

    /**
     * Version whose third number is not zero.
     */
    private static final Pattern PATCH_VERSION = Pattern.compile("\\d+\\.\\d+\\.[1-9]\\d*(-.*)?");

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
        final Set<String> newModules = ExperimentalApiTest.newModules(repository).modules();
        for (final Path listing : listings(repository.root().resolve(SURFACE_DIRECTORY))) {
            final Path baseline = repository.root().resolve(BASELINE_DIRECTORY).resolve(listing.getFileName());
            if (newModules.contains(listing.getFileName().toString().replace(".txt", ""))) {
                continue;
            }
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

    @Test
    @DisplayName("a patch release changes no API")
    void patchReleasesChangeNoApi() {
        final Repository repository = Repository.current();
        final String version = Objects.requireNonNull(repository.rootPom().version(), "version");
        final List<String> findings = new ArrayList<>();
        for (final Path listing : listings(repository.root().resolve(SURFACE_DIRECTORY))) {
            final Path baseline = repository.root().resolve(BASELINE_DIRECTORY).resolve(listing.getFileName());
            if (isPatchRelease(version) && Files.isRegularFile(baseline)
                    && !apiLines(read(baseline)).equals(apiLines(read(listing)))) {
                findings.add(listing.getFileName() + " differs from the baseline in patch release " + version);
            }
        }
        assertThat(findings).isEmpty();
    }

    /**
     * Writes the baseline listings anew from the released jars, when a directory of those jars is named. The script
     * {@code build-config/release/render-api-baseline.py} runs it after a release.
     *
     * @param work empty directory that receives the unpacked jars
     * @throws IOException if a POM or a jar cannot be read, or a listing cannot be written
     */
    @Test
    @EnabledIfSystemProperty(named = JARS_PROPERTY, matches = ".+")
    void writesBaselineListings(@TempDir @NotNull final Path work) throws IOException {
        final Repository repository = Repository.current();
        final String version = Objects.requireNonNull(repository.rootPom().property(BASELINE_PROPERTY),
                BASELINE_PROPERTY);
        final Set<String> newModules = ExperimentalApiTest.newModules(repository).modules();
        final List<String> modules = CompiledClasses.scannedModules(repository).stream()
                .filter(module -> !newModules.contains(module))
                .toList();
        Files.copy(repository.rootPom().file(), work.resolve("pom.xml"));
        for (final String module : repository.existingModules()) {
            Files.createDirectories(work.resolve(module));
            Files.copy(repository.moduleDirectory(module).resolve("pom.xml"), work.resolve(module).resolve("pom.xml"));
        }
        final Repository released = Repository.at(work);
        final Path jars = Path.of(System.getProperty(JARS_PROPERTY));
        for (final String module : modules) {
            unpackClasses(jars.resolve(module + "-" + version + ".jar"),
                    CompiledClasses.outputDirectory(released, module));
        }
        final ApiSurface surface = ApiSurface.scan(released);
        for (final String module : modules) {
            final String header = "# Public and protected API of " + module + " in release " + version
                    + ", the baseline of the API check. Generated from the released jar, never edited.\n"
                    + "# After each release, run: python3 build-config/release/render-api-baseline.py\n";
            final String rendered = ApiListing.render(surface, module);
            final String body = rendered.substring(rendered.indexOf('\n', rendered.indexOf('\n') + 1) + 1);
            Files.writeString(repository.root().resolve(BASELINE_DIRECTORY).resolve(module + ".txt"),
                    header + body, StandardCharsets.UTF_8);
        }
    }

    /**
     * Unpacks the class files of a jar.
     *
     * @param jar released jar
     * @param target directory that receives the class files
     * @throws IOException if the jar cannot be read or a class file cannot be written
     */
    private static void unpackClasses(@NotNull final Path jar, @NotNull final Path target) throws IOException {
        try (ZipFile archive = new ZipFile(jar.toFile())) {
            for (final ZipEntry entry : Collections.list(archive.entries())) {
                if (entry.isDirectory() || !entry.getName().endsWith(".class")
                        || entry.getName().startsWith("META-INF/")) {
                    continue;
                }
                final Path file = target.resolve(entry.getName()).normalize();
                if (!file.startsWith(target)) {
                    throw new IOException(jar + " names a file outside itself: " + entry.getName());
                }
                Files.createDirectories(file.getParent());
                try (InputStream content = archive.getInputStream(entry)) {
                    Files.copy(content, file);
                }
            }
        }
    }

    /**
     * Reports whether a version is a patch release, whose third number is not zero.
     *
     * @param version version, with or without a snapshot suffix
     * @return whether the version may not change the API
     */
    static boolean isPatchRelease(@NotNull final String version) {
        return PATCH_VERSION.matcher(version).matches();
    }

    /**
     * Returns the lines of a listing that are API, without its header and internal members.
     *
     * @param listing text of a listing
     * @return lines in listing order
     */
    @NotNull
    static List<String> apiLines(@NotNull final String listing) {
        return listing.lines()
                .filter(line -> !line.startsWith("#") && !line.contains(INTERNAL_MARK))
                .toList();
    }

    /**
     * Returns a finding for every element that lost its experimental mark without having been released unchanged.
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
            if (!block.stable() || before == null) {
                continue;
            }
            if (before.stable()) {
                findings.addAll(promotedMembers(before, block));
            } else {
                findings.addAll(promotedType(before, block));
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Checks a type that was experimental in the baseline and is stable now.
     *
     * @param before block of the baseline
     * @param block block of the current build
     * @return findings, empty when the type was released as it stands
     */
    @NotNull
    private static List<String> promotedType(@NotNull final Block before, @NotNull final Block block) {
        final List<String> findings = new ArrayList<>();
        if (!unmarked(before.declaration()).equals(unmarked(block.declaration()))) {
            findings.add(block.name() + " is promoted with a declaration it was not released with");
        }
        final List<String> released = before.members().stream().map(PromotionRuleTest::unmarked).toList();
        for (final String member : block.members()) {
            if (stableMember(member) && !released.contains(unmarked(member))) {
                findings.add(block.name() + " is promoted with a member it was not released with: " + member.strip());
            }
        }
        final List<String> present = block.members().stream().map(PromotionRuleTest::unmarked).toList();
        for (final String member : before.members()) {
            if (!member.contains(INTERNAL_MARK) && !present.contains(unmarked(member))) {
                findings.add(block.name() + " is promoted without a member it was released with: "
                        + unmarked(member).strip());
            }
        }
        return findings;
    }

    /**
     * Checks the members of a type that was stable in the baseline already.
     *
     * @param before block of the baseline
     * @param block block of the current build
     * @return findings, empty when no released experimental member became stable under another signature
     */
    @NotNull
    private static List<String> promotedMembers(@NotNull final Block before, @NotNull final Block block) {
        final List<String> released = before.members().stream().map(PromotionRuleTest::unmarked).toList();
        final List<String> present = block.members().stream().map(PromotionRuleTest::unmarked).toList();
        final List<String> replaced = before.members().stream()
                .filter(member -> !stableMember(member) && !member.contains(INTERNAL_MARK))
                .filter(member -> !present.contains(unmarked(member)))
                .map(PromotionRuleTest::memberName)
                .toList();
        return block.members().stream()
                .filter(member -> stableMember(member) && !released.contains(unmarked(member)))
                .filter(member -> replaced.contains(memberName(member)))
                .map(member -> block.name() + " promotes a member it was not released with: " + member.strip())
                .toList();
    }

    /**
     * Returns the kind and name of a member, which overloads share.
     *
     * @param member member line
     * @return kind and name, or the whole line for a constant or a record component
     */
    @NotNull
    private static String memberName(@NotNull final String member) {
        final Matcher name = MEMBER_NAME.matcher(member);
        return name.find() ? name.group(1) : member.strip();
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
        return !EXPERIMENTAL_MARK.matcher(member).find() && !member.contains(INTERNAL_MARK);
    }

    /**
     * Removes the experimental mark from a listing line, as promotion removes it from the element.
     *
     * @param line listing line
     * @return the line without the experimental mark
     */
    @NotNull
    private static String unmarked(@NotNull final String line) {
        return EXPERIMENTAL_MARK.matcher(line).replaceAll("");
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
        @DisplayName("takes only a third number above zero for a patch release, and compares API lines")
        void recognizesPatchReleases() {
            assertThat(isPatchRelease("0.2.1-SNAPSHOT")).isTrue();
            assertThat(isPatchRelease("0.2.0-SNAPSHOT")).isFalse();
            assertThat(apiLines(RELEASED)).isEqualTo(apiLines("# other header\n" + RELEASED
                    + "    static void note() @ApiStatus.Internal\n"));
            assertThat(apiLines(RELEASED)).isNotEqualTo(apiLines(RELEASED + "    public method more(): void\n"));
        }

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
                        public method width(): int
                    """)).containsExactly("a.Format is promoted with a member it was not released with: "
                    + "public method indent(): int");
        }

        @Test
        @DisplayName("reports a promoted type whose declaration changed")
        void reportsChangedDeclaration() {
            assertThat(violations(RELEASED, """
                    stable public class a.Format
                        public method format(java.lang.String): java.lang.String
                        public method width(): int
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

        @Test
        @DisplayName("reports a member of a stable type promoted with another signature")
        void reportsChangedSignatureOfPromotedMember() {
            assertThat(violations(RELEASED, """
                    stable public final class a.Path
                        public method child(java.lang.String): a.Path
                        public method last(): java.lang.Object
                    """)).containsExactly("a.Path promotes a member it was not released with: "
                    + "public method last(): java.lang.Object");
        }

        @Test
        @DisplayName("allows a promotion where the mark stands before other marks")
        void allowsPromotionWithFurtherMarks() {
            assertThat(violations("""
                    stable public final class a.Path
                        public method function(): a.Fn @ApiStatus.Experimental @ApiStatus.NonExtendable

                    experimental public interface a.Fn @ApiStatus.Experimental @ApiStatus.NonExtendable
                        public method name(): java.lang.String @ApiStatus.Experimental @Deprecated
                    """, """
                    stable public final class a.Path
                        public method function(): a.Fn @ApiStatus.NonExtendable

                    stable public interface a.Fn @ApiStatus.NonExtendable
                        public method name(): java.lang.String @Deprecated
                    """)).isEmpty();
        }

        @Test
        @DisplayName("reports a promoted type that lost a released member")
        void reportsRemovedMemberOfPromotedType() {
            assertThat(violations(RELEASED, """
                    stable public final class a.Format
                        public method format(java.lang.String): java.lang.String
                    """)).containsExactly("a.Format is promoted without a member it was released with: "
                    + "public method width(): int");
        }
    }
}
