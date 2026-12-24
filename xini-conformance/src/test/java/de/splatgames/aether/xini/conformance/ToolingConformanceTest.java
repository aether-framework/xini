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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the {@code tooling} group: inactive ranges under editor symbol sets, folding ranges and outline, hovers and
 * definitions, overrides between files, renames, inlay hints, and formatter output.
 *
 * <p>Directory cases run through {@link ToolingCaseSubject}. The {@code formatted} corpora below {@code tooling/format}
 * map one input to its formatted text under the default options and run the formatting invariants on every input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolingConformanceTest {

    /**
     * Root of the tooling group.
     */
    @NotNull
    private static final Path TOOLING = ConformanceLayout.resolved().resolve("tooling");

    /**
     * Committed lower bound of directory cases per subgroup, so an empty or moved directory cannot pass.
     */
    private static final Map<String, Long> MINIMUM_CASES = Map.of("inactive", 4L, "outline", 8L, "format", 19L,
            "hover-sites", 3L, "definition-sites", 3L, "overrides", 7L, "rename", 13L,
            "completion", 7L, "quick-fix", 6L, "inlay", 6L);

    /**
     * Longest run of one dynamic test.
     */
    private static final Duration LIMIT = Duration.ofSeconds(60);

    /**
     * Cases whose committed expectation states the rule while the implementation still deviates, by
     * {@code <subgroup>/<case>/<kind>}, with the deviation and the exact output it gives.
     */
    private static final Map<String, ToolingCaseSubject.Deviation> KNOWN_DEFECTS = Map.of();

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every inactive-range case greys exactly its expected ranges under each symbol set")
    @NotNull
    Stream<DynamicNode> inactive() {
        return BoundedNodes.bound(cases("inactive"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every outline case shows its expected folding ranges and outline")
    @NotNull
    Stream<DynamicNode> outline() {
        return BoundedNodes.bound(cases("outline"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every hover case shows its expected text on its expected ranges")
    @NotNull
    Stream<DynamicNode> hoverSites() {
        return BoundedNodes.bound(cases("hover-sites"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every definition case leads to its expected names")
    @NotNull
    Stream<DynamicNode> definitionSites() {
        return BoundedNodes.bound(cases("definition-sites"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every completion case offers its expected items")
    @NotNull
    Stream<DynamicNode> completion() {
        return BoundedNodes.bound(cases("completion"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every quick-fix case offers its expected changes at the caret and for the whole file")
    @NotNull
    Stream<DynamicNode> quickFix() {
        return BoundedNodes.bound(cases("quick-fix"), LIMIT);
    }

    @ParameterizedTest(name = "{0}")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every quick-fix case offers the same changes behind a line for the system or a byte order mark")
    @ValueSource(strings = {"#!/usr/bin/env xini\n", "\uFEFF", "\uFEFF#!/usr/bin/env xini\n"})
    void quickFixBehind(@NotNull final String front) throws IOException {
        assertThat(offers(front, false)).hasSizeGreaterThan(6).containsExactlyEntriesOf(offers("", false));
    }

    @ParameterizedTest(name = "{0}")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every quick-fix case offers the same changes with the line ends of Windows")
    @ValueSource(strings = {"", "#!/usr/bin/env xini\r\n", "\uFEFF"})
    void quickFixWindows(@NotNull final String front) throws IOException {
        final Map<String, Map<String, String>> actual = offers(front, text -> text.replaceAll("\\R", "\r\n"));
        actual.values().forEach(offers -> offers.replaceAll((_, changed) -> {
            // the first line is the kind of the action
            assertThat(changed.substring(changed.indexOf('\n') + 1)).doesNotContainPattern("(?<!\r)\n");
            return changed.replace("\r\n", "\n");
        }));
        assertThat(actual).hasSizeGreaterThan(6).containsExactlyEntriesOf(offers("", false));
    }

    @ParameterizedTest(name = "{0}")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every quick-fix case without a version line offers the same changes behind a comment or a blank line")
    @ValueSource(strings = {"; a comment\n", "; one\n; two\n\n", "\n", "#!/usr/bin/env xini\n", "\uFEFF",
            "\uFEFF; a comment\n"})
    void quickFixBehindComment(@NotNull final String front) throws IOException {
        assertThat(offers(front, true)).hasSizeGreaterThan(6).containsExactlyEntriesOf(offers("", true));
    }

    @ParameterizedTest(name = "{0}")
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every quick-fix case has no other changes when its version line is not the first line, an error")
    @ValueSource(strings = {"; a comment\n", "\n", "\uFEFF; a comment\n"})
    void quickFixMisplaced(@NotNull final String front) throws IOException {
        final Map<String, Map<String, String>> expected = offers("", false);
        final Map<String, Map<String, String>> actual = offers(front, false);

        assertThat(actual).hasSameSizeAs(expected);
        actual.forEach((name, offers) -> assertThat(expected.get(name)).as(name).containsAllEntriesOf(offers));
        assertThat(actual.values().stream().filter(offers -> !offers.isEmpty())).hasSizeGreaterThan(30);
    }

    /**
     * Collects what every quick-fix case offers behind another text.
     *
     * @param front the text in front of the file
     * @param isUnmarked whether to leave out the version line
     * @return the actions by the name of the case
     * @throws IOException if a case cannot be read
     */
    @NotNull
    private static Map<String, Map<String, String>> offers(@NotNull final String front, final boolean isUnmarked)
            throws IOException {
        return offers(front, text -> isUnmarked ? text.replaceFirst("\\A#xini [^\n]*\n", "") : text);
    }

    /**
     * Collects what every quick-fix case offers behind another text and with a change of its own text.
     *
     * @param front the text in front of the file
     * @param change changes the text of the file
     * @return the actions by the name of the case
     * @throws IOException if a case cannot be read
     */
    @NotNull
    private static Map<String, Map<String, String>> offers(@NotNull final String front,
                                                           @NotNull final UnaryOperator<String> change)
            throws IOException {
        final Map<String, Map<String, String>> offers = new TreeMap<>();
        try (Stream<Path> files = Files.walk(TOOLING.resolve("quick-fix"))) {
            for (final Path file : files.filter(one -> one.endsWith(ConformanceLayout.MANIFEST)).sorted().toList()) {
                final Path directory = file.getParent();
                final String name = directory.getFileName().toString();
                final ConformanceCase subject = new ConformanceCase(name, directory,
                        CaseManifest.parse(CaseDirectories.readManifest(file, name), name));
                final String root = subject.manifest().root();
                offers.put(name, ToolingCaseSubject.offers(root, front, change.apply(subject.text(root))));
            }
        }
        return offers;
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every overrides case names the related occurrences of its keys, seen from each of its files")
    @NotNull
    Stream<DynamicNode> overrides() {
        return BoundedNodes.bound(cases("overrides"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every rename case changes its expected places in every file, or names the place in the way")
    @NotNull
    Stream<DynamicNode> rename() {
        return BoundedNodes.bound(cases("rename"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every inlay case shows its expected hints and no other")
    @NotNull
    Stream<DynamicNode> inlay() {
        return BoundedNodes.bound(cases("inlay"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every format case writes its expected bytes and keeps the formatting invariants")
    @NotNull
    Stream<DynamicNode> format() {
        return BoundedNodes.bound(cases("format"), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every formatted corpus input formats to its expected text and keeps the formatting invariants")
    @NotNull
    Stream<DynamicNode> formattedCorpora() {
        final CaseCheck invariants = (name, input) -> {
            final List<String> violations = formatted(input).violations();
            assertThat(violations).as("%s keeps the formatting invariants", name).isEmpty();
        };
        return BoundedNodes.bound(AetherDynamicTests.toDynamicNodes(CorpusGroups.of(TOOLING.resolve("format"),
                Map.of("formatted", input -> formatted(input).result().text()),
                ToolingConformanceTest::parseHasErrors,
                List.of(invariants))), LIMIT);
    }

    @Test
    @DisplayName("every tooling subgroup keeps its committed number of cases")
    void caseCounts() throws IOException {
        for (final Map.Entry<String, Long> minimum : MINIMUM_CASES.entrySet()) {
            try (Stream<Path> files = Files.walk(TOOLING.resolve(minimum.getKey()))) {
                assertThat(files.filter(file -> file.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                        .count()).as(minimum.getKey()).isGreaterThanOrEqualTo(minimum.getValue());
            }
        }
    }

    @Test
    @DisplayName("every known defect names a case that snapshots the listed kind")
    void knownDefectsNameCases() {
        for (final String defect : KNOWN_DEFECTS.keySet()) {
            final int kind = defect.lastIndexOf('/');
            final Path directory = TOOLING.resolve(defect.substring(0, kind));
            final String name = defect.substring(defect.indexOf('/') + 1, kind);
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(
                    directory.resolve(ConformanceLayout.MANIFEST), name), name);
            assertThat(manifest.snapshots()).as(defect).contains(defect.substring(kind + 1));
        }
    }

    /**
     * Builds the directory cases of one subgroup with the known defects of that subgroup.
     *
     * @param subgroup subgroup directory below {@code tooling}
     * @return dynamic tests
     */
    @NotNull
    private static Stream<DynamicNode> cases(@NotNull final String subgroup) {
        final String prefix = subgroup + '/';
        final Map<String, ToolingCaseSubject.Deviation> defects = new TreeMap<>();
        for (final Map.Entry<String, ToolingCaseSubject.Deviation> defect : KNOWN_DEFECTS.entrySet()) {
            if (defect.getKey().startsWith(prefix)) {
                defects.put(defect.getKey().substring(prefix.length()), defect.getValue());
            }
        }
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(TOOLING.resolve(subgroup),
                ToolingCaseSubject.create(defects)));
    }

    /**
     * Tells whether the input itself parses with an error, as {@code input.xini} when it opens with the marker.
     *
     * @param input corpus input
     * @return whether the parse of the input, before any formatting, reports an error
     */
    private static boolean parseHasErrors(@NotNull final String input) {
        final boolean xini = input.startsWith("#xini");
        return XiniLanguage.of(xini ? XiniLevel.XINI : XiniLevel.INI,
                XiniSyntax.versioned(XiniFormatOptions.defaults().parseOptions().withProfile(XiniProfile.INI_1),
                        input))
                .parse(SourceUnit.standalone(SourceText.of(xini ? "input.xini" : "input.ini", input))).hasErrors();
    }

    /**
     * Formats one corpus input with the default options, as {@code input.xini} when it opens with the marker.
     *
     * @param input corpus input
     * @return the run
     */
    @NotNull
    private static FormatRun formatted(@NotNull final String input) {
        final String name = input.startsWith("#xini") ? "input.xini" : "input.ini";
        return FormatRun.of(input.getBytes(StandardCharsets.UTF_8), name, XiniProfile.INI_1, null,
                XiniFormatOptions.defaults());
    }
}
