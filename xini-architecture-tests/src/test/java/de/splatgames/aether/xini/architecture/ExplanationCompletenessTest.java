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

import de.splatgames.aether.xini.architecture.support.CompiledClasses;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies completeness and content floors for XINI diagnostic explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplanationCompletenessTest {

    /**
     * File name accepted below a XINI explanation directory.
     */
    private static final Pattern EXPLANATION_FILE = Pattern.compile("(XINI\\d{4})\\.md");

    /**
     * Words counted in explanation prose.
     */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’-][\\p{L}\\p{N}]+)*");

    /**
     * Sentence-ending punctuation followed by a boundary.
     */
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s|$)");

    /**
     * ASCII words eligible for a summary-to-first-paragraph match.
     */
    private static final Pattern CONTENT_WORD = Pattern.compile("[a-z]+");

    /**
     * Placeholder text forbidden in every explanation.
     */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\b(?:TODO|TBD|FIXME|placeholder|lorem|XXX)\\b|to\\s+be\\s+written|coming\\s+soon|"
                    + "not\\s+available\\s+yet|(?m)^\\.\\.\\.$",
            Pattern.CASE_INSENSITIVE);

    /**
     * Whitespace collapsed before comparing explanation bodies.
     */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /**
     * Repository-relative path of the ratcheting content baseline.
     */
    private static final String BASELINE_PATH =
            "xini-architecture-tests/src/test/resources/explanations/below-standard.txt";

    /**
     * Largest permitted number of baseline entries.
     */
    private static final int MAXIMUM_BASELINE_IDS = 0;

    /**
     * Ids present when the ratcheting content baseline was introduced.
     */
    private static final Set<String> FROZEN_BASELINE_IDS = Set.of();

    @Test
    @DisplayName("XINI explanations match their severities and meet the content floor")
    void explanationsAreCompleteAndWellFormed() throws IOException {
        final Repository repository = Repository.current();
        final Findings findings = Findings.create();
        final Map<String, DiagnosticCode> codes = declaredCodes();
        final Map<String, Path> resources = explanationFiles(repository, findings);
        final ListingFile baselineFile = ListingFile.read(repository, BASELINE_PATH);
        final List<String> baseline;
        if (baselineFile == null) {
            findings.add(BASELINE_PATH, 0, "the baseline file is missing");
            baseline = List.of();
        } else {
            baseline = baselineFile.entries().stream().map(ListingFile.Entry::text).toList();
        }
        final Set<String> baselineIds = new LinkedHashSet<>(baseline);
        final Map<String, Severity> severities = new TreeMap<>();
        final List<CodeState> states = new ArrayList<>();
        for (final Map.Entry<String, DiagnosticCode> entry : codes.entrySet()) {
            final DiagnosticCode code = entry.getValue();
            severities.put(entry.getKey(), code.defaultSeverity());
            states.add(new CodeState(entry.getKey(), code.defaultSeverity(), code.retired()));
        }
        for (final String violation : baselineViolations(
                baseline, codes.keySet(), resources.keySet(), severities)) {
            findings.add(BASELINE_PATH, 0, violation);
        }
        for (final String violation : coverageViolations(states, resources.keySet())) {
            final String id = violation.startsWith("no XINI code declares ")
                    ? violation.substring("no XINI code declares ".length())
                    : violation.substring(0, violation.indexOf(' '));
            final Path resource = resources.get(id);
            findings.add(resource == null ? resourcePath(id) : repository.relative(resource), 0, violation);
        }

        final Map<String, String> texts = new TreeMap<>();
        for (final Map.Entry<String, DiagnosticCode> entry : codes.entrySet()) {
            final String id = entry.getKey();
            final DiagnosticCode code = entry.getValue();
            final Path resource = resources.get(id);
            if (resource == null) {
                continue;
            }
            final String text = Files.readString(resource, StandardCharsets.UTF_8);
            texts.put(id, text);
            for (final String violation : contentViolations(id, code.summary(), text, baselineIds.contains(id))) {
                findings.add(repository.relative(resource), 0, violation);
            }
        }
        for (final String violation : duplicateBodyViolations(texts)) {
            final String id = violation.substring(0, violation.indexOf(' '));
            findings.add(resourcePath(id), 0, violation);
        }

        assertThat(findings.list()).as("XINI diagnostic explanations").isEmpty();
    }

    /**
     * Returns every discovered XINI code keyed by id.
     *
     * @return immutable id-to-code map in id order
     */
    @NotNull
    private static @Unmodifiable Map<String, DiagnosticCode> declaredCodes() {
        final Map<String, DiagnosticCode> result = new TreeMap<>();
        for (final DiagnosticCode code : DiagnosticCodeRegistryTest.liveXiniCodes()) {
            result.putIfAbsent(code.id(), code);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Finds every explanation file in published module resources.
     *
     * @param repository repository to inspect
     * @param findings destination for malformed names and duplicate ids
     * @return immutable id-to-file map
     */
    @NotNull
    private static @Unmodifiable Map<String, Path> explanationFiles(@NotNull final Repository repository,
            @NotNull final Findings findings) {
        final Map<String, Path> result = new LinkedHashMap<>();
        for (final String module : CompiledClasses.scannedModules(repository)) {
            final Path root = repository.moduleDirectory(module)
                    .resolve("src/main/resources/META-INF/aether-nodes/explain/XINI");
            for (final Path file : repository.walk(root, (final Path candidate) -> true)) {
                final Matcher matcher = EXPLANATION_FILE.matcher(file.getFileName().toString());
                if (!matcher.matches()) {
                    findings.add(repository.relative(file), 0,
                            "a XINI explanation file is named XINInnnn.md");
                    continue;
                }
                final String id = matcher.group(1);
                final Path previous = result.putIfAbsent(id, file);
                if (previous != null) {
                    findings.add(repository.relative(file), 0,
                            id + " already has an explanation at " + repository.relative(previous));
                }
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Finds missing required explanations, explained bugs and orphan resources.
     *
     * @param codes declared code states
     * @param explained ids that have an explanation resource
     * @return immutable findings in id order
     * @throws NullPointerException if an argument or element is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> coverageViolations(@NotNull final List<CodeState> codes,
                                                         @NotNull final Set<String> explained) {
        final List<CodeState> copiedCodes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        final Set<String> copiedExplained = Set.copyOf(Objects.requireNonNull(explained, "explained"));
        final Map<String, CodeState> declared = new TreeMap<>();
        for (final CodeState code : copiedCodes) {
            declared.putIfAbsent(code.id(), code);
        }
        final List<String> findings = new ArrayList<>();
        for (final CodeState code : declared.values()) {
            final boolean required = code.severity() == Severity.ERROR || code.severity() == Severity.WARNING;
            if (!code.retired() && required && !copiedExplained.contains(code.id())) {
                findings.add(code.id() + " is an active " + code.severity() + " code without an explanation");
            }
            if (code.severity() == Severity.BUG && copiedExplained.contains(code.id())) {
                findings.add(code.id() + " is a BUG code and must not have an explanation");
            }
        }
        for (final String id : copiedExplained.stream().sorted().toList()) {
            if (!declared.containsKey(id)) {
                findings.add("no XINI code declares " + id);
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Returns content findings for one explanation.
     *
     * <p>Baseline entries retain the universal floor but suppress the stricter prose checks until improved. An entry
     * that reaches the stricter standard becomes a finding so the baseline can only shrink.
     *
     * @param id diagnostic id expected in the heading
     * @param summary diagnostic summary matched against the first paragraph
     * @param text complete UTF-8 resource text
     * @param onBaseline whether the id is on the ratcheting baseline
     * @return immutable findings without file locations
     */
    @NotNull
    static @Unmodifiable List<String> contentViolations(@NotNull final String id,
                                                        @NotNull final String summary,
                                                        @NotNull final String text,
                                                        final boolean onBaseline) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(text, "text");
        final List<String> findings = new ArrayList<>();
        final String[] lines = text.split("\\n", -1);
        if (text.isEmpty()) {
            findings.add("the explanation is empty");
            return List.copyOf(findings);
        }
        if (text.charAt(0) == 0xFEFF) {
            findings.add("the explanation starts with a byte-order mark");
        }
        if (!lines[0].equals("# " + id)) {
            findings.add("the first line must be # " + id);
        }
        if (lines.length < 2 || !lines[1].isEmpty()) {
            findings.add("the heading must be followed by a blank line");
        }
        if (!text.endsWith("\n") || text.endsWith("\n\n")) {
            findings.add("the explanation must end with exactly one line feed");
        }
        if (text.indexOf('\r') >= 0) {
            findings.add("the explanation contains a carriage return");
        }
        if (text.indexOf('\t') >= 0) {
            findings.add("the explanation contains a tab");
        }
        for (int index = 0; index < lines.length; index++) {
            if (lines[index].endsWith(" ")) {
                findings.add("line " + (index + 1) + " has trailing spaces");
            }
        }
        final String body = body(text);
        if (body.isEmpty()) {
            findings.add("the explanation body is empty");
        }
        if (PLACEHOLDER.matcher(text).find()) {
            findings.add("the explanation contains placeholder text");
        }

        final Prose prose = prose(text);
        final int words = count(WORD, prose.text());
        final int sentences = count(SENTENCE_END, prose.text());
        if (words < 15) {
            findings.add("the prose must contain at least 15 words (found " + words + ")");
        }
        if (sentences < 1) {
            findings.add("the prose must contain a complete sentence");
        }

        final List<String> strict = new ArrayList<>();
        if (words < 40 || words > 300) {
            strict.add("the prose must contain 40 to 300 words (found " + words + ")");
        }
        if (sentences < 3) {
            strict.add("the prose must contain at least three sentences (found " + sentences + ")");
        }
        if (prose.paragraphs() < 2) {
            strict.add("the prose must contain at least two paragraphs (found " + prose.paragraphs() + ")");
        }
        final int firstWords = count(WORD, prose.firstParagraph());
        if (firstWords < 8) {
            strict.add("the first paragraph must contain at least eight words (found " + firstWords + ")");
        }
        if (!sharesContentWord(summary, prose.firstParagraph())) {
            strict.add("the first paragraph must share a content word with the diagnostic summary");
        }
        for (final String line : lines) {
            if (line.startsWith("## ")) {
                strict.add("the explanation must use the plain shape without level-two headings");
                break;
            }
        }
        if (onBaseline) {
            if (strict.isEmpty()) {
                findings.add(id + " meets the current standard; remove it from the baseline");
            }
        } else {
            findings.addAll(strict);
        }
        return List.copyOf(findings);
    }

    /**
     * Extracts prose outside headings and fenced blocks while retaining paragraph boundaries.
     *
     * @param text complete explanation text
     * @return extracted prose and paragraph facts
     */
    @NotNull
    private static Prose prose(@NotNull final String text) {
        final List<String> paragraphs = new ArrayList<>();
        final StringBuilder paragraph = new StringBuilder();
        boolean fenced = false;
        final String[] lines = text.split("\\n", -1);
        for (int index = 0; index < lines.length; index++) {
            final String line = lines[index];
            if (line.startsWith("```")) {
                finishParagraph(paragraphs, paragraph);
                fenced = !fenced;
            } else if (!fenced && isHeading(line, index == 0)) {
                finishParagraph(paragraphs, paragraph);
            } else if (!fenced && line.isBlank()) {
                finishParagraph(paragraphs, paragraph);
            } else if (!fenced) {
                if (!paragraph.isEmpty()) {
                    paragraph.append(' ');
                }
                paragraph.append(line);
            }
        }
        finishParagraph(paragraphs, paragraph);
        final String first = paragraphs.isEmpty() ? "" : paragraphs.getFirst();
        return new Prose(String.join("\n\n", paragraphs), paragraphs.size(), first);
    }

    /**
     * Reports whether a line has the Markdown heading shape excluded from prose.
     *
     * @param line source line to classify
     * @param firstLine whether the line begins the explanation
     * @return {@code true} for one-to-six number signs followed by a blank, or a first-line heading
     */
    private static boolean isHeading(@NotNull final String line, final boolean firstLine) {
        int numberSigns = 0;
        while (numberSigns < line.length() && line.charAt(numberSigns) == '#') {
            numberSigns++;
        }
        return numberSigns >= 1 && numberSigns <= 6
                && (firstLine || (numberSigns < line.length() && Character.isWhitespace(line.charAt(numberSigns))));
    }

    /**
     * Moves a completed prose paragraph into the destination.
     *
     * @param paragraphs collected paragraph texts
     * @param paragraph current mutable paragraph
     */
    private static void finishParagraph(@NotNull final List<String> paragraphs,
                                        @NotNull final StringBuilder paragraph) {
        if (!paragraph.isEmpty()) {
            paragraphs.add(paragraph.toString());
            paragraph.setLength(0);
        }
    }

    /**
     * Counts matches of one pattern in text.
     *
     * @param pattern pattern to count
     * @param text text to inspect
     * @return number of non-overlapping matches
     */
    private static int count(@NotNull final Pattern pattern, @NotNull final String text) {
        int result = 0;
        final Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            result++;
        }
        return result;
    }

    /**
     * Tests whether the first paragraph reflects at least one substantive summary word.
     *
     * @param summary diagnostic summary
     * @param paragraph first prose paragraph
     * @return {@code true} when a word of at least four letters shares its first five letters
     */
    private static boolean sharesContentWord(@NotNull final String summary, @NotNull final String paragraph) {
        final Set<String> summaryWords = contentWords(summary);
        summaryWords.retainAll(contentWords(paragraph));
        return !summaryWords.isEmpty();
    }

    /**
     * Extracts lower-case ASCII content-word prefixes.
     *
     * @param text text to inspect
     * @return mutable set of four-or-more-letter words shortened to five letters
     */
    @NotNull
    private static Set<String> contentWords(@NotNull final String text) {
        final Set<String> words = new HashSet<>();
        final Matcher matcher = CONTENT_WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            final String word = matcher.group();
            if (word.length() >= 4) {
                words.add(word.substring(0, Math.min(5, word.length())));
            }
        }
        return words;
    }

    /**
     * Returns the resource body without its first heading line or surrounding white space.
     *
     * @param text complete explanation text
     * @return normalized body used for empty and duplicate checks
     */
    @NotNull
    private static String body(@NotNull final String text) {
        final int newline = text.indexOf('\n');
        return newline < 0 ? "" : text.substring(newline + 1).strip();
    }

    /**
     * Finds resources whose bodies differ only by insignificant whitespace or letter case.
     *
     * @param texts explanation text keyed by id
     * @return immutable duplicate-body findings in id order
     */
    @NotNull
    static @Unmodifiable List<String> duplicateBodyViolations(@NotNull final Map<String, String> texts) {
        final Map<String, String> copiedTexts = Map.copyOf(Objects.requireNonNull(texts, "texts"));
        final Map<String, String> firstByBody = new LinkedHashMap<>();
        final List<String> findings = new ArrayList<>();
        for (final Map.Entry<String, String> entry : new TreeMap<>(copiedTexts).entrySet()) {
            final String first = firstByBody.putIfAbsent(normalizedBody(entry.getValue()), entry.getKey());
            if (first != null) {
                findings.add(entry.getKey() + " has a near-duplicate explanation body as " + first);
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Normalizes a body for duplicate detection without changing its substantive text.
     *
     * @param text complete explanation text
     * @return whitespace-collapsed, case-insensitive body
     */
    @NotNull
    private static String normalizedBody(@NotNull final String text) {
        return WHITESPACE.matcher(body(text).toLowerCase(Locale.ROOT)).replaceAll(" ");
    }

    /**
     * Finds malformed or stale entries in the ratcheting baseline.
     *
     * @param baseline ids in file order
     * @param declared declared XINI ids
     * @param resources ids with an explanation resource
     * @param severities default severities keyed by id
     * @return immutable baseline findings
     */
    @NotNull
    static @Unmodifiable List<String> baselineViolations(@NotNull final List<String> baseline,
                                                         @NotNull final Set<String> declared,
                                                         @NotNull final Set<String> resources,
                                                         @NotNull final Map<String, Severity> severities) {
        final List<String> copiedBaseline = List.copyOf(Objects.requireNonNull(baseline, "baseline"));
        final Set<String> copiedDeclared = Set.copyOf(Objects.requireNonNull(declared, "declared"));
        final Set<String> copiedResources = Set.copyOf(Objects.requireNonNull(resources, "resources"));
        final Map<String, Severity> copiedSeverities = Map.copyOf(Objects.requireNonNull(severities, "severities"));
        final List<String> findings = new ArrayList<>();
        if (copiedBaseline.size() > MAXIMUM_BASELINE_IDS) {
            findings.add("the baseline may contain at most " + MAXIMUM_BASELINE_IDS + " ids (found "
                    + copiedBaseline.size() + ")");
        }
        final List<String> normalized = copiedBaseline.stream().distinct().sorted().toList();
        if (!copiedBaseline.equals(normalized)) {
            findings.add("baseline ids must be unique and sorted");
        }
        for (final String id : copiedBaseline) {
            if (!EXPLANATION_FILE.matcher(id + ".md").matches()) {
                findings.add("invalid baseline id " + id);
            } else if (!copiedDeclared.contains(id)) {
                findings.add(id + " is not a declared XINI code; remove it from the baseline");
            } else if (!copiedResources.contains(id)) {
                findings.add(id + " has no explanation resource; remove it from the baseline");
            } else if (copiedSeverities.get(id) == Severity.BUG || copiedSeverities.get(id) == Severity.INFO) {
                findings.add(id + " is a " + copiedSeverities.get(id) + " code and may not be on the baseline");
            }
            if (!FROZEN_BASELINE_IDS.contains(id)) {
                findings.add(id + " was not in the frozen baseline");
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Renders the conventional class-path resource location for an id.
     *
     * @param id XINI diagnostic id
     * @return stable resource location for an unlocated finding
     */
    @NotNull
    private static String resourcePath(@NotNull final String id) {
        return "META-INF/aether-nodes/explain/XINI/" + id + ".md";
    }

    /**
     * Supplies one strict explanation used by checker self-tests.
     *
     * @return complete well-formed explanation text
     */
    @NotNull
    private static String acceptedText() {
        return """
                # XINI0001

                A source failed because its configured location could not be read. The failure prevents the requested
                source text from entering the compilation.

                The diagnostic identifies the unavailable source and preserves the reported reason. Check the source
                location and permissions, then run the operation again.
                """;
    }

    /**
     * Describes the coverage-relevant state of one declared code.
     *
     * @param id XINI diagnostic id
     * @param severity default severity
     * @param retired whether the code is retired
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CodeState(@NotNull String id, @NotNull Severity severity, boolean retired) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if {@code id} or {@code severity} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CodeState {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(severity, "severity");
        }
    }

    /**
     * Carries extracted prose facts.
     *
     * @param text prose joined with blank lines between paragraphs
     * @param paragraphs number of prose paragraphs
     * @param firstParagraph first prose paragraph, or the empty string
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Prose(@NotNull String text, int paragraphs, @NotNull String firstParagraph) {
    }

    /**
     * Verifies the pure explanation-content checkers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        @Test
        @DisplayName("rejects a heading-only explanation")
        void rejectsHeadingOnlyExplanation() {
            assertThat(contentViolations("XINI0001", "source failed", "# XINI0001\n", false))
                    .contains("the explanation body is empty");
        }

        @Test
        @DisplayName("rejects a body containing only the diagnostic summary")
        void rejectsSummaryOnlyBody() {
            final String text = "# XINI0001\n\nA source failed.\n";

            assertThat(contentViolations("XINI0001", "source failed", text, false))
                    .contains("the prose must contain at least 15 words (found 3)");
        }

        @Test
        @DisplayName("rejects placeholder text")
        void rejectsPlaceholderText() {
            final String text = acceptedText().replace("Check the source", "TODO: check the source");

            assertThat(contentViolations("XINI0001", "source failed", text, false))
                    .contains("the explanation contains placeholder text");
        }

        @Test
        @DisplayName("rejects expanded placeholder phrases")
        void rejectsExpandedPlaceholderPhrases() {
            for (final String placeholder : List.of("to be written", "coming soon", "not available yet", "XXX")) {
                final String text = acceptedText().replace("Check the source", placeholder + "; check the source");

                assertThat(contentViolations("XINI0001", "source failed", text, false))
                        .contains("the explanation contains placeholder text");
            }
            final String ellipsis = acceptedText().replace("\n\nThe diagnostic", "\n\n...\n\nThe diagnostic");

            assertThat(contentViolations("XINI0001", "source failed", ellipsis, false))
                    .contains("the explanation contains placeholder text");
        }

        @Test
        @DisplayName("accepts a complete plain explanation")
        void acceptsCompleteExplanation() {
            assertThat(contentViolations("XINI0001", "source failed", acceptedText(), false)).isEmpty();
        }

        @Test
        @DisplayName("reports every universal content-floor violation")
        void reportsUniversalContentFloorViolations() {
            assertAll(
                    () -> assertThat(contentViolations("XINI0001", "source failed", "﻿" + acceptedText(), false))
                            .contains("the explanation starts with a byte-order mark"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText().replace("# XINI0001", "# XINI9999"), false))
                            .contains("the first line must be # XINI0001"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText().replaceFirst("\\n\\n", "\\n"), false))
                            .contains("the heading must be followed by a blank line"),
                    () -> assertThat(contentViolations("XINI0001", "source failed", acceptedText().stripTrailing(),
                            false)).contains("the explanation must end with exactly one line feed"),
                    () -> assertThat(contentViolations("XINI0001", "source failed", acceptedText() + "\n", false))
                            .contains("the explanation must end with exactly one line feed"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText().replace("\n", "\r\n"), false))
                            .contains("the explanation contains a carriage return"),
                    () -> assertThat(contentViolations("XINI0001", "source failed", acceptedText() + "\t", false))
                            .contains("the explanation contains a tab"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText().replace("again.\n", "again. \n"), false))
                            .contains("line 7 has trailing spaces"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText().replace(".", ""), false))
                            .contains("the prose must contain a complete sentence"));
        }

        @Test
        @DisplayName("reports every strict content-floor violation")
        void reportsStrictContentFloorViolations() {
            final String twoSentences = floorText(40, 8).replaceFirst("\\.\\n\\n", "\\n\\n");

            assertAll(
                    () -> assertThat(contentViolations("XINI0001", "source failed", twoSentences, false))
                            .contains("the prose must contain at least three sentences (found 2)"),
                    () -> assertThat(contentViolations("XINI0001", "source failed", """
                            # XINI0001

                            A source failed after processing the configuration. The loader reports details.
                            #if line stays open and remains prose. It does not introduce a new paragraph.
                            The repair keeps the explanation readable for its users.
                            """, false)).contains("the prose must contain at least two paragraphs (found 1)"),
                    () -> assertThat(contentViolations("XINI0001", "source failed",
                            acceptedText() + "## Details\n", false))
                            .contains("the explanation must use the plain shape without level-two headings"));
        }

        @Test
        @DisplayName("counts a wrapped number-sign line as prose")
        void wrappedNumberSignLineStaysInItsParagraph() {
            final String text = """
                    # XINI0001

                    A source failed after processing the configuration. The loader reports details.
                    #if line stays open and remains prose. It does not introduce a new paragraph.
                    The repair keeps the explanation readable for its users.
                    """;

            assertThat(contentViolations("XINI0001", "source failed", text, false))
                    .contains("the prose must contain at least two paragraphs (found 1)");
        }

        @Test
        @DisplayName("requires a passing id to leave the baseline")
        void passingBaselineEntryMustBeRemoved() {
            assertThat(contentViolations("XINI0001", "source failed", acceptedText(), true))
                    .containsExactly("XINI0001 meets the current standard; remove it from the baseline");
        }

        @Test
        @DisplayName("allows a short explanation only through the baseline contract")
        void baselineRetainsShortExistingExplanation() {
            final String text = """
                    # XINI0001

                    A source failed because its location was unavailable, so no source text entered the requested
                    compilation operation.
                    """;

            assertThat(contentViolations("XINI0001", "source failed", text, true)).isEmpty();
            assertThat(contentViolations("XINI0001", "source failed", text, false))
                    .contains("the prose must contain 40 to 300 words (found 17)");
        }

        @Test
        @DisplayName("requires the first paragraph to reflect the diagnostic summary")
        void firstParagraphSharesSummaryContent() {
            assertThat(contentViolations("XINI0001", "network unavailable", acceptedText(), false))
                    .contains("the first paragraph must share a content word with the diagnostic summary");
        }

        @Test
        @DisplayName("rejects identical explanation bodies")
        void rejectsDuplicateBodies() {
            assertThat(duplicateBodyViolations(Map.of(
                    "XINI0001", acceptedText(),
                    "XINI0002", acceptedText().replace("# XINI0001", "# XINI0002"))))
                    .containsExactly("XINI0002 has a near-duplicate explanation body as XINI0001");
        }

        @Test
        @DisplayName("rejects explanation bodies differing only by case and whitespace")
        void rejectsNearDuplicateBodies() {
            final String variant = acceptedText()
                    .replace("# XINI0001", "# XINI0002")
                    .toUpperCase(Locale.ROOT);

            assertThat(duplicateBodyViolations(Map.of("XINI0001", acceptedText(), "XINI0002", variant)))
                    .containsExactly("XINI0002 has a near-duplicate explanation body as XINI0001");
        }

        @Test
        @DisplayName("a duplicate finding starts with the complete XINI id")
        void duplicateFindingStartsWithTheWholeId() {
            assertThat(duplicateBodyViolations(Map.of(
                    "XINI0001", acceptedText(),
                    "XINI0002", acceptedText().replace("# XINI0001", "# XINI0002"))))
                    .singleElement().asString().startsWith("XINI0002 ");
        }

        @Test
        @DisplayName("reports required explanations that are missing")
        void coverageReportsMissingExplanation() {
            final List<CodeState> codes = List.of(
                    new CodeState("XINI0001", Severity.ERROR, false),
                    new CodeState("XINI0002", Severity.WARNING, false));

            assertThat(coverageViolations(codes, Set.of())).containsExactly(
                    "XINI0001 is an active ERROR code without an explanation",
                    "XINI0002 is an active WARNING code without an explanation");
        }

        @Test
        @DisplayName("coverage skips information, hints and retired codes")
        void coverageSkipsInfoHintAndRetired() {
            final List<CodeState> codes = List.of(
                    new CodeState("XINI0001", Severity.INFO, false),
                    new CodeState("XINI0002", Severity.HINT, false),
                    new CodeState("XINI0003", Severity.ERROR, true));

            assertThat(coverageViolations(codes, Set.of("XINI0001"))).isEmpty();
        }

        @Test
        @DisplayName("coverage reports explained bug codes and orphan resources")
        void coverageReportsBugExplanationAndOrphan() {
            final List<CodeState> codes = List.of(new CodeState("XINI0001", Severity.BUG, false));

            assertThat(coverageViolations(codes, Set.of("XINI0001", "XINI0999"))).containsExactly(
                    "XINI0001 is a BUG code and must not have an explanation",
                    "no XINI code declares XINI0999");
        }

        @Test
        @DisplayName("reports every baseline-entry contract violation")
        void reportsBaselineEntryContractViolations() {
            assertAll(
                    () -> assertThat(baselineViolations(
                            List.of("invalid"), Set.of(), Set.of(), Map.of()))
                            .contains("invalid baseline id invalid"),
                    () -> assertThat(baselineViolations(
                            List.of("XINI0001"), Set.of("XINI0001"), Set.of(),
                            Map.of("XINI0001", Severity.ERROR)))
                            .contains("XINI0001 has no explanation resource; remove it from the baseline"),
                    () -> assertThat(baselineViolations(
                            List.of("XINI0001"), Set.of("XINI0001"), Set.of("XINI0001"),
                            Map.of("XINI0001", Severity.BUG)))
                            .contains("XINI0001 is a BUG code and may not be on the baseline"),
                    () -> assertThat(baselineViolations(
                            List.of("XINI0001"), Set.of("XINI0001"), Set.of("XINI0001"),
                            Map.of("XINI0001", Severity.INFO)))
                            .contains("XINI0001 is a INFO code and may not be on the baseline"),
                    () -> assertThat(baselineViolations(
                            List.of("XINI0002", "XINI0001"), Set.of("XINI0001", "XINI0002"),
                            Set.of("XINI0001", "XINI0002"),
                            Map.of("XINI0001", Severity.ERROR, "XINI0002", Severity.ERROR)))
                            .contains("baseline ids must be unique and sorted"));
        }

        @Test
        @DisplayName("rejects a baseline id that is not declared")
        void rejectsUndeclaredBaselineId() {
            assertThat(baselineViolations(
                    List.of("XINI0002"), Set.of("XINI0001"), Set.of("XINI0001"),
                    Map.of("XINI0001", Severity.ERROR)))
                    .containsExactly(
                            "the baseline may contain at most 0 ids (found 1)",
                            "XINI0002 is not a declared XINI code; remove it from the baseline",
                            "XINI0002 was not in the frozen baseline");
        }

        @Test
        @DisplayName("rejects an id added after the baseline was frozen")
        void rejectsNewFrozenBaselineId() {
            assertThat(baselineViolations(
                    List.of("XINI0999"), Set.of("XINI0999"), Set.of("XINI0999"),
                    Map.of("XINI0999", Severity.ERROR)))
                    .containsExactly(
                            "the baseline may contain at most 0 ids (found 1)",
                            "XINI0999 was not in the frozen baseline");
        }

        @Test
        @DisplayName("rejects every baseline entry because the frozen baseline is empty")
        void rejectsAnyBaselineEntry() {
            assertThat(baselineViolations(
                    List.of("XINI0001"), Set.of("XINI0001"), Set.of("XINI0001"),
                    Map.of("XINI0001", Severity.ERROR)))
                    .containsExactly(
                            "the baseline may contain at most 0 ids (found 1)",
                            "XINI0001 was not in the frozen baseline");
        }

        @Test
        @DisplayName("accepts exact content floors and rejects one step outside them")
        void acceptsOneLineOverTheFloorAndRejectsOneUnder() {
            assertThat(contentViolations("XINI0001", "source failed", floorText(40, 8), false)).isEmpty();
            assertThat(contentViolations("XINI0001", "source failed", floorText(39, 8), false))
                    .contains("the prose must contain 40 to 300 words (found 39)");
            assertThat(contentViolations("XINI0001", "source failed", floorText(300, 8), false)).isEmpty();
            assertThat(contentViolations("XINI0001", "source failed", floorText(301, 8), false))
                    .contains("the prose must contain 40 to 300 words (found 301)");
            assertThat(contentViolations("XINI0001", "source failed", floorText(40, 7), false))
                    .contains("the first paragraph must contain at least eight words (found 7)");
        }

        @Test
        @DisplayName("checker functions reject null arguments")
        void rejectsNullArguments() {
            assertThatThrownBy(() -> coverageViolations(null, Set.of()))
                    .isInstanceOf(NullPointerException.class).hasMessage("codes");
            assertThatThrownBy(() -> contentViolations(null, "source failed", acceptedText(), false))
                    .isInstanceOf(NullPointerException.class).hasMessage("id");
            assertThatThrownBy(() -> duplicateBodyViolations(null))
                    .isInstanceOf(NullPointerException.class).hasMessage("texts");
            assertThatThrownBy(() -> baselineViolations(null, Set.of(), Set.of(), Map.of()))
                    .isInstanceOf(NullPointerException.class).hasMessage("baseline");
        }

        /**
         * Builds an explanation with exact prose and first-paragraph word counts.
         *
         * @param totalWords total prose words
         * @param firstWords words in the first paragraph, either seven or eight
         * @return complete well-formed explanation text
         */
        @NotNull
        private static String floorText(final int totalWords, final int firstWords) {
            final List<String> openingWords = List.of(
                    "Source", "failed", "because", "input", "text", "remains", "invalid", "today");
            final String first = String.join(" ", openingWords.subList(0, firstWords)) + ".";
            final int remaining = totalWords - firstWords;
            final int firstSentenceWords = remaining / 2;
            final StringBuilder second = new StringBuilder();
            for (int index = 0; index < remaining; index++) {
                if (!second.isEmpty()) {
                    second.append(' ');
                }
                second.append("detail");
                if (index + 1 == firstSentenceWords || index + 1 == remaining) {
                    second.append('.');
                }
            }
            return "# XINI0001\n\n" + first + "\n\n" + second + "\n";
        }
    }
}
