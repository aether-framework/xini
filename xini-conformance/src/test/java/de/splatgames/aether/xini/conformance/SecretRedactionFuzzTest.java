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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes generated secret values through every masked facade view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SecretRedactionFuzzTest {

    /**
     * Maximum consumed fuzzer bytes.
     */
    private static final int MAX_INPUT_BYTES = 4_096;

    /**
     * Number of source templates available to the generator.
     */
    private static final int TEMPLATE_COUNT = 12;

    /**
     * Maximum selected source lines per generated file.
     */
    private static final int MAX_LINES_PER_FILE = 16;

    /**
     * Printable characters that cannot begin comments, strings, scripts, collections or marker fragments.
     */
    @NotNull
    private static final String NOISE_ALPHABET = noiseAlphabet();

    @FuzzTest
    @DisplayName("generated secret values occur in no masked view of a load or an audit")
    void markerNeverLeaks(@NotNull final byte[] data) {
        final GeneratedCase generated = generate(data);
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .putBytes("input.xini", generated.input().getBytes(StandardCharsets.UTF_8))
                .putBytes("base.xini", generated.base().getBytes(StandardCharsets.UTF_8));
        final XiniSource source = XiniSource.memory(files, "input.xini");
        final XiniLoadResult result = Xini.tryLoad(source);
        final List<String> leaks = new ArrayList<>(SecretViews.leaks(generated.marker(), result));
        leaks.addAll(SecretViews.leaksOfLoad(generated.marker(), source));
        leaks.addAll(SecretViews.leaksOfAudit(generated.marker(), Xini.audit(source)));
        leaks.addAll(SecretViews.leaksOfAudit(generated.marker(),
                Xini.loader().scripts(ScriptMode.ALLOW).build().audit(source)));
        if (SecretViews.containsWindow(files.toString(), generated.marker())) {
            leaks.add("memoryFiles.toString: " + files);
        }
        if (!leaks.isEmpty()) {
            throw new AssertionError("generated marker leaked through\n" + String.join("\n", leaks));
        }
        if (!result.hasErrors()) {
            assertRevealingKeys(generated.marker(), result.config(), generated.revealingKeys());
        }
        assertReportTellsNothing(generated);
    }

    @Test
    @DisplayName("the report of a failed load is the same for a longer secret and for one that somebody guessed")
    void reportDoesNotDependOnTheSecret() {
        final java.util.Random random = new java.util.Random(17L);
        for (int index = 0; index < 300; index++) {
            final byte[] data = new byte[64];
            random.nextBytes(data);
            assertReportTellsNothing(generate(data));
        }
    }

    @Test
    @DisplayName("a fair share of generated cases is forced to analysis by the audit")
    void generatorReachesForcedAnalysis() {
        final java.util.Random random = new java.util.Random(13L);
        final int total = 200;
        int forced = 0;
        for (int index = 0; index < total; index++) {
            final byte[] data = new byte[64];
            random.nextBytes(data);
            final GeneratedCase generated = generate(data);
            final XiniMemoryFiles files = XiniMemoryFiles.create()
                    .putBytes("input.xini", generated.input().getBytes(StandardCharsets.UTF_8))
                    .putBytes("base.xini", generated.base().getBytes(StandardCharsets.UTF_8));
            final boolean analysed = Xini.audit(XiniSource.memory(files, "input.xini")).scripts().stream()
                    .anyMatch(row -> row.analysed() && row.mode() == ScriptMode.DENY);
            if (analysed) {
                forced++;
            }
        }
        assertThat(forced).as("cases with a forced analysis of %s", total).isGreaterThanOrEqualTo(total / 5);
    }

    @Test
    @DisplayName("committed fuzz seeds reach their named structures")
    void seedsReachNamedStructures() throws IOException {
        final GeneratedCase empty = generate(seed("empty"));
        assertThat(empty.input()).isEqualTo("#xini 1\n#include 'base.xini'\n");
        assertThat(empty.base()).isEqualTo("#xini 1\n");

        final GeneratedCase residues = generate(seed("residues"));
        assertThat(residues.input()).contains(
                "secret k0 \"" + residues.marker() + '"',
                "SECRET k1 = \"" + residues.marker() + '"',
                "secret k2 = \"" + residues.marker() + "\\q\"",
                "secret k3 = \"a\r" + residues.marker() + '"',
                "secret raed-only k4 = \"" + residues.marker() + '"');

        final GeneratedCase section = generate(seed("include-section"));
        assertThat(section.input()).contains("#include 'base.xini'", "[s0]", "k1 = \"" + section.marker() + '"');
        assertThat(section.base()).contains("secret [s0]");
        assertThat(section.revealingKeys()).contains("s0.k1");

        final GeneratedCase inactive = generate(seed("inactive"));
        assertThat(inactive.input()).contains("#if false", "SECRET k0 = \"" + inactive.marker() + '"', "#endif");
        assertThat(inactive.revealingKeys()).isEmpty();

        final GeneratedCase script = generate(seed("script"));
        assertThat(script.input()).contains("secret k0 = ${ \"" + script.marker() + "\" }");

        final GeneratedCase noise = generate(seed("noise"));
        assertThat(noise.input()).contains("n0 =  !%");
    }

    /**
     * Generates a complete two-file case through the adapter shared by fuzzing and seed controls.
     *
     * @param data arbitrary input bytes
     * @return bounded deterministic generated case
     */
    @NotNull
    private static GeneratedCase generate(@NotNull final byte[] data) {
        final byte[] bounded = Arrays.copyOf(data, Math.min(data.length, MAX_INPUT_BYTES));
        final Cursor cursor = new Cursor(bounded);
        final String marker = marker(cursor);
        final boolean includeBase = cursor.next() % 2 == 0;
        final Set<String> secretSections = new LinkedHashSet<>();
        final List<String> revealingKeys = new ArrayList<>();
        final int[] nextKey = {0};
        final FilePlan input = generateFile(cursor, marker, true, secretSections, revealingKeys, nextKey);
        final FilePlan base = generateFile(cursor, marker, includeBase, secretSections, revealingKeys, nextKey);
        final boolean scripted = cursor.next() % 2 == 1;
        final String inputText = "#xini 1\n"
                + (scripted ? "#scripts allow\n#define SM \"" + marker + "\"\n" : "")
                + (includeBase ? "#include 'base.xini'\n" : "")
                + input.render(marker, secretSections, revealingKeys)
                + (scripted ? "secret sk = ${ SM + \"x\" }\nsr = ${ SM }\n" : "");
        final String baseText = "#xini 1\n" + base.render(marker, secretSections, revealingKeys);
        return new GeneratedCase(marker, inputText, baseText, revealingKeys);
    }

    /**
     * Reads one committed regression seed without invoking Jazzer's driver.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the packaged seed cannot be read
     * @throws AssertionError if the named seed is absent
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "SecretRedactionFuzzTestInputs/markerNeverLeaks/" + name;
        try (InputStream input = SecretRedactionFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new AssertionError("missing fuzz seed " + name);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Generates one bounded source file while recording its section and getter model.
     *
     * @param cursor deterministic byte cursor
     * @param marker generated marker
     * @param loaded whether this file participates in the load
     * @param secretSections loaded sections declared secret
     * @param revealingKeys active explicit secret keys
     * @param nextKey mutable global unique-key counter
     * @return generated file plan pending section-secret patching
     */
    @NotNull
    private static FilePlan generateFile(@NotNull final Cursor cursor,
                                         @NotNull final String marker,
                                         final boolean loaded,
                                         @NotNull final Set<String> secretSections,
                                         @NotNull final List<String> revealingKeys,
                                         @NotNull final int[] nextKey) {
        final FilePlan plan = new FilePlan(loaded);
        String section = "";
        final int lines = cursor.next() % (MAX_LINES_PER_FILE + 1);
        for (int index = 0; index < lines; index++) {
            final int template = cursor.next() % TEMPLATE_COUNT;
            final int number = nextKey[0]++;
            final String key = "k" + number;
            switch (template) {
                case 0 -> {
                    plan.add(GeneratedLine.plain("secret " + key + " = \"" + marker + "\""));
                    if (loaded) {
                        revealingKeys.add(path(section, key));
                    }
                }
                case 1 -> plan.add(GeneratedLine.plain("secret " + key + " = " + marker));
                case 2 -> {
                    section = "s" + cursor.next() % 4;
                    plan.add(GeneratedLine.plain("secret [" + section + ']'));
                    if (loaded) {
                        secretSections.add(section);
                    }
                }
                case 3 -> {
                    section = "s" + cursor.next() % 4;
                    plan.add(GeneratedLine.plain("[" + section + ']'));
                }
                case 4 -> plan.add(GeneratedLine.candidate(key, section, path(section, key)));
                case 5 -> plan.add(GeneratedLine.plain("p" + number + " = 1"));
                case 6 -> plan.add(GeneratedLine.plain("; note"));
                case 7 -> plan.add(GeneratedLine.plain("#warning \"w\""));
                case 8 -> addConditional(plan, cursor, marker, loaded, section, key, revealingKeys);
                case 9 -> plan.add(GeneratedLine.plain(residue(cursor.next() % 5, key, marker)));
                case 10 -> plan.add(GeneratedLine.plain("secret " + key + " = ${ \"" + marker + "\" }"));
                case 11 -> plan.add(GeneratedLine.plain(
                        "n" + number + " = " + noise(cursor, cursor.next() % 24)));
                default -> throw new AssertionError("unreachable template " + template);
            }
        }
        return plan;
    }

    /**
     * Adds one balanced conditional containing an entry-only nested template.
     *
     * @param plan destination file plan
     * @param cursor deterministic byte cursor
     * @param marker generated marker
     * @param loaded whether the file participates in the load
     * @param section current section
     * @param key globally unique key
     * @param revealingKeys active explicit secret keys
     */
    private static void addConditional(@NotNull final FilePlan plan,
                                       @NotNull final Cursor cursor,
                                       @NotNull final String marker,
                                       final boolean loaded,
                                       @NotNull final String section,
                                       @NotNull final String key,
                                       @NotNull final List<String> revealingKeys) {
        final boolean active = cursor.next() % 2 == 0;
        final int nested = cursor.next() % 4;
        final String entry = switch (nested) {
            case 0 -> "secret " + key + " = \"" + marker + "\"";
            case 1 -> "secret " + key + " = " + marker;
            case 2 -> "p" + key.substring(1) + " = 1";
            case 3 -> "SECRET " + key + " = \"" + marker + "\"";
            default -> throw new AssertionError("unreachable nested template " + nested);
        };
        plan.add(GeneratedLine.plain("#if " + active + '\n' + entry + "\n#endif"));
        if (loaded && active && nested == 0) {
            revealingKeys.add(path(section, key));
        }
    }

    /**
     * Creates one malformed secret-bearing residue variant.
     *
     * @param variant variant selector
     * @param key globally unique key
     * @param marker generated marker
     * @return source text, possibly containing a carriage return
     */
    @NotNull
    private static String residue(final int variant,
                                  @NotNull final String key,
                                  @NotNull final String marker) {
        return switch (variant) {
            case 0 -> "secret " + key + " \"" + marker + '"';
            case 1 -> "SECRET " + key + " = \"" + marker + '"';
            case 2 -> "secret " + key + " = \"" + marker + "\\q\"";
            case 3 -> "secret " + key + " = \"a\r" + marker + '"';
            case 4 -> "secret raed-only " + key + " = \"" + marker + '"';
            default -> throw new AssertionError("unreachable residue " + variant);
        };
    }

    /**
     * Generates bounded inert noise from the safe printable alphabet.
     *
     * @param cursor deterministic byte cursor
     * @param length requested character count
     * @return generated noise
     */
    @NotNull
    private static String noise(@NotNull final Cursor cursor, final int length) {
        final StringBuilder noise = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            noise.append(NOISE_ALPHABET.charAt(cursor.next() % NOISE_ALPHABET.length()));
        }
        return noise.toString();
    }

    /**
     * Builds the safe printable alphabet once from its explicit exclusions.
     *
     * @return non-empty printable ASCII alphabet
     */
    @NotNull
    private static String noiseAlphabet() {
        final String excluded = "\"'$\u007B\u007D[]\\#;" + SecretViews.ALPHABET;
        final StringBuilder alphabet = new StringBuilder();
        for (char candidate = 0x20; candidate <= 0x7E; candidate++) {
            if (excluded.indexOf(candidate) < 0) {
                alphabet.append(candidate);
            }
        }
        return alphabet.toString();
    }

    /**
     * Generates one twelve-character marker from the reserved alphabet.
     *
     * @param cursor deterministic byte cursor
     * @return generated marker
     */
    @NotNull
    private static String marker(@NotNull final Cursor cursor) {
        final StringBuilder marker = new StringBuilder(12);
        for (int index = 0; index < 12; index++) {
            marker.append(SecretViews.ALPHABET.charAt(cursor.next() % SecretViews.ALPHABET.length()));
        }
        return marker.toString();
    }

    /**
     * Qualifies a key with its current generated section.
     *
     * @param section current section, or empty for the root
     * @param key relative key
     * @return root-relative lookup path
     */
    @NotNull
    private static String path(@NotNull final String section, @NotNull final String key) {
        return section.isEmpty() ? key : section + '.' + key;
    }

    /**
     * Compares what is shown of a failed load when only its secret changes.
     *
     * <p>A guess is written as a key into another section, where a report could treat it as a known word.
     *
     * @param generated generated case
     * @throws AssertionError if a report differs
     */
    private static void assertReportTellsNothing(@NotNull final GeneratedCase generated) {
        final String marker = generated.marker();
        final String shown = failed(generated.input(), generated.base(), "other");
        final String longer = failed(generated.input().replace(marker, marker + marker),
                generated.base().replace(marker, marker + marker), "other");
        if (!longer.equals(shown)) {
            throw new AssertionError("the report tells how long the secret is\n" + shown + "\n<>\n" + longer);
        }
        final String guessed = failed(generated.input(), generated.base(), marker);
        if (!guessed.equals(shown)) {
            throw new AssertionError("the report confirms a guess\n" + shown + "\n<>\n" + guessed);
        }
    }

    /**
     * Lets a generated load fail and shows it with the library and the editor.
     *
     * @param input text of the root file
     * @param base text of the other file
     * @param name key in a section of its own
     * @return the report, every diagnostic and what the editor publishes
     */
    @NotNull
    private static String failed(@NotNull final String input, @NotNull final String base, @NotNull final String name) {
        final String text = input + "\n[free]\n" + name + " = 1\n[open]\nport: Portt = 5\n";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.create()
                .putBytes("input.xini", text.getBytes(StandardCharsets.UTF_8))
                .putBytes("base.xini", base.getBytes(StandardCharsets.UTF_8)), "input.xini"));
        assertThat(result.hasErrors()).isTrue();
        final StringBuilder shown = new StringBuilder(result.render());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            shown.append('\n').append(String.join(" ", diagnostic.code(), String.valueOf(diagnostic.file()),
                    diagnostic.line() + ":" + diagnostic.column(),
                    diagnostic.endLine() + ":" + diagnostic.endColumn(), diagnostic.message(),
                    String.valueOf(diagnostic.help()), String.valueOf(diagnostic.sourceLine())));
        }
        return shown.append('\n').append(ToolViews.editor("input.xini", text)).toString();
    }

    /**
     * Confirms every active explicit revealing route after a successful load.
     *
     * @param marker generated marker
     * @param config loaded configuration
     * @param keys root-relative revealing keys
     * @throws AssertionError if a typed getter does not return the complete marker
     */
    private static void assertRevealingKeys(@NotNull final String marker,
                                            @NotNull final XiniConfig config,
                                            @NotNull final List<String> keys) {
        for (final String key : keys) {
            final String revealed = config.getString(key);
            if (!revealed.contains(marker)) {
                throw new AssertionError("typed getter did not reveal generated secret key " + key);
            }
        }
    }

    /**
     * Holds complete generated sources and their revealing getter controls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GeneratedCase {

        /**
         * Generated secret marker.
         */
        @NotNull
        private final String marker;

        /**
         * Complete root source.
         */
        @NotNull
        private final String input;

        /**
         * Complete optional include source.
         */
        @NotNull
        private final String base;

        /**
         * Active keys expected to reveal the marker through typed access.
         */
        @NotNull
        private final List<String> revealingKeys;

        /**
         * Stores immutable generated output.
         *
         * @param marker generated marker
         * @param input complete root source
         * @param base complete optional include source
         * @param revealingKeys active revealing keys
         */
        private GeneratedCase(@NotNull final String marker,
                              @NotNull final String input,
                              @NotNull final String base,
                              @NotNull final List<String> revealingKeys) {
            this.marker = marker;
            this.input = input;
            this.base = base;
            this.revealingKeys = List.copyOf(revealingKeys);
        }

        /**
         * Returns the generated marker.
         *
         * @return marker text
         */
        @NotNull
        private String marker() {
            return this.marker;
        }

        /**
         * Returns the complete root source.
         *
         * @return input source
         */
        @NotNull
        private String input() {
            return this.input;
        }

        /**
         * Returns the complete optional include source.
         *
         * @return base source
         */
        @NotNull
        private String base() {
            return this.base;
        }

        /**
         * Returns active typed-getter controls.
         *
         * @return immutable root-relative keys
         */
        @NotNull
        private List<String> revealingKeys() {
            return this.revealingKeys;
        }
    }

    /**
     * Holds one generated file until all loaded section modifiers are known.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FilePlan {

        /**
         * Whether this file participates in the generated include graph.
         */
        private final boolean loaded;

        /**
         * Generated logical lines in source order.
         */
        @NotNull
        private final List<GeneratedLine> lines;

        /**
         * Creates an empty file plan.
         *
         * @param loaded whether this file participates in the load
         */
        private FilePlan(final boolean loaded) {
            this.loaded = loaded;
            this.lines = new ArrayList<>();
        }

        /**
         * Appends one generated logical line.
         *
         * @param line generated line
         */
        private void add(@NotNull final GeneratedLine line) {
            this.lines.add(line);
        }

        /**
         * Renders lines after applying global section secrecy and records patched getter controls.
         *
         * @param marker generated marker
         * @param secretSections loaded sections declared secret
         * @param revealingKeys active patched secret keys
         * @return complete body, with one line feed after each logical line
         */
        @NotNull
        private String render(@NotNull final String marker,
                              @NotNull final Set<String> secretSections,
                              @NotNull final List<String> revealingKeys) {
            final StringBuilder source = new StringBuilder();
            for (final GeneratedLine line : this.lines) {
                final boolean patch = this.loaded && line.candidateSection() != null
                        && !line.candidateSection().isEmpty()
                        && secretSections.contains(line.candidateSection());
                source.append(line.render(marker, patch)).append('\n');
                if (patch) {
                    revealingKeys.add(line.candidatePath());
                }
            }
            return source.toString();
        }
    }

    /**
     * Stores either literal source text or an entry patched after section-secret analysis.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GeneratedLine {

        /**
         * Literal source text or candidate key name.
         */
        @NotNull
        private final String text;

        /**
         * Candidate section, or {@code null} for a literal line.
         */
        @Nullable
        private final String candidateSection;

        /**
         * Candidate root-relative path, or {@code null} for a literal line.
         */
        @Nullable
        private final String candidatePath;

        /**
         * Stores one literal or patchable logical line.
         *
         * @param text literal source text or candidate key name
         * @param candidateSection candidate section, or {@code null}
         * @param candidatePath candidate root-relative path, or {@code null}
         */
        private GeneratedLine(@NotNull final String text,
                              @Nullable final String candidateSection,
                              @Nullable final String candidatePath) {
            this.text = text;
            this.candidateSection = candidateSection;
            this.candidatePath = candidatePath;
        }

        /**
         * Creates a literal logical line.
         *
         * @param text source text
         * @return literal line
         */
        @NotNull
        private static GeneratedLine plain(@NotNull final String text) {
            return new GeneratedLine(text, null, null);
        }

        /**
         * Creates an ordinary string entry eligible for section-secret patching.
         *
         * @param key relative key
         * @param section current section
         * @param path root-relative key path
         * @return patchable line
         */
        @NotNull
        private static GeneratedLine candidate(@NotNull final String key,
                                               @NotNull final String section,
                                               @NotNull final String path) {
            return new GeneratedLine(key, section, path);
        }

        /**
         * Returns the candidate section.
         *
         * @return section, or {@code null} for a literal line
         */
        @Nullable
        private String candidateSection() {
            return this.candidateSection;
        }

        /**
         * Returns the candidate path.
         *
         * @return path, or {@code null} for a literal line
         */
        @Nullable
        private String candidatePath() {
            return this.candidatePath;
        }

        /**
         * Renders this logical line with an optional complete-marker patch.
         *
         * @param marker generated marker
         * @param patch whether to replace the ordinary candidate value
         * @return rendered source line
         */
        @NotNull
        private String render(@NotNull final String marker, final boolean patch) {
            if (this.candidateSection == null) {
                return this.text;
            }
            return this.text + " = \"" + (patch ? marker : "x") + '"';
        }
    }

    /**
     * Reads unsigned bytes deterministically and yields zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Bounded fuzz bytes.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread offset.
         */
        private int position;

        /**
         * Stores bounded bytes without exposing them.
         *
         * @param data bounded fuzz bytes
         */
        private Cursor(@NotNull final byte[] data) {
            this.data = data;
        }

        /**
         * Reads one unsigned byte or the deterministic zero extension.
         *
         * @return value from zero through 255
         */
        private int next() {
            if (this.position >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.position++]);
        }
    }
}
