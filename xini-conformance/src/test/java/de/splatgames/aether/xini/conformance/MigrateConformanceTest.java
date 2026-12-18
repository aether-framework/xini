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

import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the {@code migrate} group: {@code xini migrate} keeps the INI-level meaning of every INI input.
 *
 * <p>The oracle migrates every {@code .ini} input of the INI groups under its profile, and each input of
 * {@code profile-matrix} under every profile: an input that loads at INI level migrates with exit status 0 to a file
 * that loads at XINI level to the same section paths and the same string view of every entry, and that holds no
 * directive line but the marker. An input with an error at INI level exits with status 1 and {@code XINI7151} and
 * writes nothing. The golden directories below {@code migrate/text/<profile>/} pair a whole {@code .ini} file with
 * its migrated {@code .xini} text, and the directory cases below {@code migrate/bytes/} pin the exact bytes written,
 * line terminators, byte order mark and end-of-file character included. Both also run the oracle's checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MigrateConformanceTest {

    /**
     * Root of the conformance corpus.
     */
    @NotNull
    private static final Path ROOT = ConformanceLayout.resolved();

    /**
     * Root of the migrate group.
     */
    @NotNull
    private static final Path MIGRATE = ROOT.resolve("migrate");

    /**
     * Label prefixes of the inputs that must load at INI level and therefore migrate.
     */
    @NotNull
    @Unmodifiable
    private static final List<String> LOADING = List.of("ini-1/ok/", "ini-1/edit/", "ini-1/bytes/ok/",
            "profile-windows/ok/", "profile-windows/bytes/ok/", "profile-configparser/ok/");

    /**
     * Label prefixes of the inputs migrated under their own profile whatever their INI-level load reports.
     *
     * <p>The inert inputs show that INI lines resembling XINI syntax stay inert, and one of them is an error.
     */
    @NotNull
    @Unmodifiable
    private static final List<String> EITHER = List.of("ini-1/inert/");

    /**
     * Label prefixes of the inputs that have an error at INI level and therefore are refused.
     */
    @NotNull
    @Unmodifiable
    private static final List<String> FAILING = List.of("ini-1/err/", "ini-1/bytes/err/", "profile-windows/err/",
            "profile-configparser/err/");

    /**
     * Label prefix of the inputs migrated under every profile.
     */
    @NotNull
    private static final String MATRIX = "profile-matrix/";

    /**
     * Committed lower bound of migrated inputs, so a moved or emptied group cannot pass.
     */
    private static final int MINIMUM_MIGRATED = 181;

    /**
     * Committed lower bound of refused inputs.
     */
    private static final int MINIMUM_REFUSED = 47;

    /**
     * Cases whose committed expectation states the rule while the migration still deviates, by {@code <case>/<kind>},
     * with the deviation and the exact bytes it writes.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, Deviation> KNOWN_DEFECTS = Map.of();

    /**
     * Longest run of one dynamic test.
     */
    private static final Duration LIMIT = Duration.ofSeconds(60);

    /**
     * Directory receiving the working directory of every run.
     */
    @TempDir
    Path work;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("every INI input migrates to the same model, and every input with an INI error is refused")
    void oracle() {
        final List<String> problems = new ArrayList<>();
        int migrated = 0;
        int refused = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ROOT)) {
            if (!input.rootName().endsWith(".ini")) {
                continue;
            }
            final List<XiniProfile> profiles;
            if (input.label().startsWith(MATRIX)) {
                profiles = List.of(XiniProfile.values());
            } else if (startsWithAny(input.label(), EITHER)) {
                profiles = List.of(input.profile());
            } else if (startsWithAny(input.label(), LOADING) || startsWithAny(input.label(), FAILING)) {
                profiles = List.of(input.profile());
                final boolean loads = !MigrateRun.iniLoad(input.root(), input.profile()).hasErrors();
                if (loads != startsWithAny(input.label(), LOADING)) {
                    problems.add(input.label() + ": loads at INI level is " + loads + ", against its group");
                }
            } else {
                continue;
            }
            for (final XiniProfile profile : profiles) {
                final String expected = MigrateRun.iniModel(input.root(), profile);
                final String problem = problem(input.label() + " [" + profile.id() + ']', input.root(), expected,
                        profile, this.work);
                if (problem != null) {
                    problems.add(problem);
                } else if (expected == null) {
                    refused++;
                } else {
                    migrated++;
                }
            }
        }
        assertThat(problems).as("migration oracle").isEmpty();
        assertThat(migrated).as("migrated inputs").isGreaterThanOrEqualTo(MINIMUM_MIGRATED);
        assertThat(refused).as("refused inputs").isGreaterThanOrEqualTo(MINIMUM_REFUSED);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every whole INI file migrates to its expected XINI text")
    @NotNull
    Stream<DynamicNode> text() {
        return BoundedNodes.bound(Stream.of(XiniProfile.values()).flatMap(profile -> AetherDynamicTests.toDynamicNodes(
                GoldenDirectory.of(MIGRATE.resolve("text").resolve(profile.id()), ".ini")
                        .snapshot("xini", input -> {
                            final byte[] written = MigrateRun.of(input.getBytes(StandardCharsets.UTF_8), profile,
                                    this.work).written();
                            return written == null ? "nothing written\n" : MigrateRun.shown(written);
                        })
                        .check((name, input) -> {
                            final String problem = problem(name, input.getBytes(StandardCharsets.UTF_8), profile,
                                    this.work);
                            assertThat(problem).as(name).isNull();
                        })
                        .toTests())), LIMIT);
    }

    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every byte case writes its expected bytes and keeps the model")
    @NotNull
    Stream<DynamicNode> bytes() {
        return BoundedNodes.bound(AetherDynamicTests.toDynamicNodes(CaseDirectories.of(MIGRATE.resolve("bytes"),
                new MigrateSubject(this.work))), LIMIT);
    }

    @Test
    @DisplayName("every known defect names a case that snapshots the listed kind")
    void knownDefectsNameCases() {
        for (final String defect : KNOWN_DEFECTS.keySet()) {
            final int kind = defect.lastIndexOf('/');
            final String name = defect.substring(0, kind);
            final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(
                    MIGRATE.resolve("bytes").resolve(name).resolve(ConformanceLayout.MANIFEST), name), name);
            assertThat(manifest.snapshots()).as(defect).contains(defect.substring(kind + 1));
        }
    }

    /**
     * Migrates one input and states what it fails to keep.
     *
     * <p>An input that loads at INI level under the profile must exit with status 0 and write a file whose XINI model
     * equals the INI model and which holds no directive line but the marker, behind a first line {@code #!} at most.
     * Any other input must exit with status 1, print {@code XINI7151} last and write nothing.
     *
     * @param label label of the input in a message
     * @param input exact input bytes
     * @param profile profile of the migration
     * @param work directory receiving the working directory of the run
     * @return the problem, or {@code null} when the migration keeps everything
     */
    @Nullable
    private static String problem(@NotNull final String label,
                                  @NotNull final byte[] input,
                                  @NotNull final XiniProfile profile,
                                  @NotNull final Path work) {
        return problem(label, input, MigrateRun.iniModel(input, profile), profile, work);
    }

    /**
     * Migrates one input whose INI model is known and states what the migration fails to keep.
     *
     * @param label label of the input in a message
     * @param input exact input bytes
     * @param expected INI model of the input, or {@code null} when it has an error at INI level
     * @param profile profile of the migration
     * @param work directory receiving the working directory of the run
     * @return the problem, or {@code null} when the migration keeps everything
     */
    @Nullable
    private static String problem(@NotNull final String label,
                                  @NotNull final byte[] input,
                                  @Nullable final String expected,
                                  @NotNull final XiniProfile profile,
                                  @NotNull final Path work) {
        final MigrateRun run = MigrateRun.of(input, profile, work);
        final byte[] written = run.written();
        if (expected == null) {
            final List<String> codes = run.codes();
            if (run.status() != 1 || written != null || codes.isEmpty() || !codes.getLast().equals("XINI7151")
                    || codes.indexOf("XINI7151") != codes.size() - 1) {
                return label + ": a refusal with XINI7151 expected, got status " + run.status() + ", codes " + codes
                        + (written == null ? ", nothing written" : ", a written file");
            }
            return null;
        }
        if (run.status() != 0 || written == null) {
            return label + ": a migration expected, got status " + run.status() + ", codes " + run.codes();
        }
        final String actual = MigrateRun.xiniModel(written);
        if (!actual.equals(expected)) {
            return label + ": the migrated model differs\n--- INI level\n" + expected + "--- migrated\n" + actual;
        }
        final String directive = directiveLine(written);
        return directive == null ? null : label + ": the migrated file holds the directive line " + directive;
    }

    /**
     * Finds a line of migrated text that XINI reads as a directive, other than the marker.
     *
     * <p>A directive line starts with {@code #} followed by a character that is not a blank, after optional blanks.
     * The marker {@code #xini 1} is allowed as the first line, or as the second behind a first line {@code #!}, which
     * is allowed too.
     *
     * @param written bytes the migration wrote
     * @return the one-based number and the text of the first such line, or {@code null}
     */
    @Nullable
    private static String directiveLine(@NotNull final byte[] written) {
        final String text = MigrateRun.shown(written).replaceFirst("^\uFEFF", "");
        final List<String> lines = Arrays.asList(text.split("\r\n|\r|\n", -1));
        final boolean shebang = lines.getFirst().startsWith("#!");
        for (int index = 0; index < lines.size(); index++) {
            final String line = lines.get(index);
            final String stripped = line.stripLeading();
            if (stripped.length() < 2 || stripped.charAt(0) != '#' || stripped.charAt(1) == ' '
                    || stripped.charAt(1) == '\t') {
                continue;
            }
            final boolean marker = line.equals("#xini 1") && index == (shebang ? 1 : 0);
            if (!marker && !(shebang && index == 0)) {
                return (index + 1) + ": " + ModelSnapshots.escape(line);
            }
        }
        return null;
    }

    /**
     * Tells whether a label starts with one of the prefixes.
     *
     * @param label input label
     * @param prefixes label prefixes
     * @return whether one prefix matches
     */
    private static boolean startsWithAny(@NotNull final String label, @NotNull final List<String> prefixes) {
        for (final String prefix : prefixes) {
            if (label.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A deviation of the migration that a committed expectation states against.
     *
     * @param description what the migration does wrongly
     * @param recorded the exact bytes the migration writes while the deviation exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Deviation(@NotNull String description, byte @NotNull [] recorded) {
    }

    /**
     * Migrates the root of a {@code migrate/bytes} case and gives its written bytes as kind {@code migrated}.
     *
     * <p>A listed known defect passes only while the written bytes equal the bytes recorded for it. Every case also
     * runs the oracle's checks and must be an INI-level case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MigrateSubject implements CaseSubject {

        /**
         * Directory receiving the working directory of every run.
         */
        @NotNull
        private final Path work;

        /**
         * Creates the subject.
         *
         * @param work directory receiving the working directory of every run
         */
        MigrateSubject(@NotNull final Path work) {
            this.work = Objects.requireNonNull(work, "work");
        }

        /**
         * Rejects every text kind: migrate cases have byte kinds only.
         *
         * @param subject case and parsed manifest
         * @param kind requested snapshot kind
         * @return never
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            throw new AssertionError(subject.name() + ": migrate cases do not produce kind '" + kind + "'");
        }

        /**
         * Migrates the case root under the manifest profile.
         *
         * @param subject case and parsed manifest
         * @param kind requested byte kind
         * @return the written bytes, or the expectation of a known defect that still deviates; {@code null} for
         *         another kind
         * @throws AssertionError if nothing was written, or a known defect no longer deviates
         */
        @Override
        public byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            if (!kind.equals("migrated")) {
                return null;
            }
            final MigrateRun run = MigrateRun.of(subject.bytes(subject.manifest().root()),
                    subject.manifest().profile(), this.work);
            final byte[] written = run.written();
            if (written == null) {
                throw new AssertionError(subject.name() + ": nothing written, status " + run.status() + ", codes "
                        + run.codes());
            }
            final Deviation deviation = KNOWN_DEFECTS.get(subject.name() + '/' + kind);
            if (deviation == null) {
                return written;
            }
            final byte[] expected = subject.bytes(ConformanceLayout.EXPECTED_PREFIX + kind);
            if (Arrays.equals(expected, written)) {
                throw new AssertionError(subject.name() + '/' + kind + " is listed as a known defect ("
                        + deviation.description() + ") but now matches its expectation; remove it from the list");
            }
            if (!Arrays.equals(deviation.recorded(), written)) {
                throw new AssertionError(subject.name() + '/' + kind + " is listed as a known defect ("
                        + deviation.description() + ") but deviates in another way than recorded:\n"
                        + MigrateRun.shown(written));
            }
            return expected;
        }

        /**
         * Reports whether the case root has an error at INI level.
         *
         * @param subject case and parsed manifest
         * @return whether the INI-level load has an error
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) {
            return MigrateRun.iniLoad(subject.bytes(subject.manifest().root()), subject.manifest().profile())
                    .hasErrors();
        }

        /**
         * Requires an INI-level case and runs the oracle's checks on its root.
         *
         * @param subject case and parsed manifest
         * @throws AssertionError if the case is not INI-level or the migration does not keep the model
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) {
            if (subject.manifest().level() != XiniLevel.INI) {
                throw new AssertionError(subject.name() + ": a migrate case is an INI-level case");
            }
            final String problem = problem(subject.name(), subject.bytes(subject.manifest().root()),
                    subject.manifest().profile(), this.work);
            if (problem != null) {
                throw new AssertionError(problem);
            }
        }
    }
}
