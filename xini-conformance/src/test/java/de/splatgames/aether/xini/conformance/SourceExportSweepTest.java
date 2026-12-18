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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exports every conformance case that loads with the computed keys as source and holds the result to its contract: an
 * export that is written loads again with the same host and gives the same values; every other export is refused.
 *
 * <p>The refusals are pinned by case and reason, so that a refusal that the rule does not need shows as a change of
 * the pin.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SourceExportSweepTest {

    /**
     * Name of the file that holds the exported text when it is loaded again.
     */
    private static final String FLAT_NAME = "flat.xini";

    /**
     * The options of the sweep: source for computed keys, secrets revealed so that they can be compared.
     */
    @NotNull
    private static final XiniExport OPTIONS = XiniExport.flatXini().withComputed(XiniExport.Computed.SOURCE)
            .withSecrets(XiniExport.Secrets.REVEAL);

    /**
     * The difference of an export that a limit of the case turns away: the file is larger than the limit, or has more
     * tokens or deeper nesting.
     */
    @NotNull
    private static final java.util.regex.Pattern LIMIT = java.util.regex.Pattern
            .compile("the export does not load again: \\[(XINI1409|XINI0040)\\]");

    /**
     * A plain key whose unit type comes back under the name with a number, because two types share a name.
     */
    @NotNull
    private static final java.util.regex.Pattern RENAMED = java.util.regex.Pattern
            .compile("key \\S+ is (\\w+) (.*) and becomes \\1\\d+ \\2");

    /**
     * The words before the reason in the message of a script that cannot be written as source.
     */
    @NotNull
    private static final String SOURCE_MARKER = "cannot be written as source: ";

    /**
     * The resource that pins what the sweep does not write.
     */
    @NotNull
    private static final String PINS = "source-export-sweep.pins";

    /**
     * What one sweep found.
     *
     * @param written the cases whose export was written and loads again to the same values
     * @param refused the refused cases, each with the diagnostics of the refusal
     * @param skipped the number of cases that are not swept, by the reason
     * @param broken the cases whose written export does not load again to the same values
     * @param undecided the cases whose export is larger than a limit of the case, which the rule cannot know
     * @param renamed the cases with a plain key whose unit type is written under another name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Sweep(@NotNull List<String> written, @NotNull Map<String, String> refused,
                         @NotNull Map<String, Integer> skipped,
                         @NotNull List<String> broken, @NotNull List<String> undecided,
                         @NotNull List<String> renamed) {

        /**
         * Spells what the sweep found besides the written exports, one line per case, sorted.
         *
         * @return the lines of the pin file
         */
        @NotNull
        List<String> pins() {
            final List<String> lines = new ArrayList<>();
            lines.add("written " + this.written.size());
            this.skipped.forEach((reason, count) -> lines.add("skipped " + reason + " " + count));
            this.refused.forEach((name, kinds) -> lines.add("refused " + name + "\t" + kinds));
            this.undecided.forEach(name -> lines.add("undecided " + name));
            this.renamed.forEach(name -> lines.add("renamed " + name));
            java.util.Collections.sort(lines);
            return lines;
        }
    }

    @Test
    @Timeout(120)
    @DisplayName("every export of the cases as source loads again to the same values or is refused")
    void writtenExportsLoadAgain() throws IOException {
        final Sweep sweep = sweep();

        System.out.println("source export sweep: written=" + sweep.written().size() + " refused="
                + sweep.refused().size() + " skipped=" + sweep.skipped());
        assertThat(sweep.broken()).isEmpty();
        assertThat(sweep.written()).isNotEmpty();
        assertThat(sweep.pins()).as("the refusals, pinned by case and reason (%s)", PINS).isEqualTo(pinned());
    }

    /**
     * Reads the pinned refusals.
     *
     * @return the lines of the pin file
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static List<String> pinned() throws IOException {
        try (java.io.InputStream in = SourceExportSweepTest.class.getResourceAsStream("/" + PINS)) {
            if (in == null) {
                throw new IOException("missing resource " + PINS);
            }
            final List<String> lines = new ArrayList<>(
                    List.of(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")));
            lines.removeIf(String::isEmpty);
            return lines;
        }
    }

    /**
     * Runs the sweep over every case directory of the conformance tree.
     *
     * @return what it found
     * @throws IOException if the tree cannot be read
     */
    @NotNull
    private static Sweep sweep() throws IOException {
        final Path root = ConformanceLayout.resolved();
        final List<Path> manifests;
        try (Stream<Path> walk = Files.walk(root)) {
            manifests = walk.filter(file -> file.getFileName().toString().equals(ConformanceLayout.MANIFEST))
                    .sorted().toList();
        }
        final List<String> written = new ArrayList<>();
        final Map<String, String> refused = new LinkedHashMap<>();
        final List<String> broken = new ArrayList<>();
        final List<String> undecided = new ArrayList<>();
        final List<String> renamed = new ArrayList<>();
        final Map<String, Integer> skipped = new java.util.TreeMap<>();
        for (final Path manifest : manifests) {
            final Path directory = manifest.getParent();
            final String name = root.relativize(directory).toString().replace('\\', '/');
            final ConformanceCase subject;
            final XiniLoadResult result;
            try {
                subject = new ConformanceCase(name, directory,
                        CaseManifest.parse(CaseDirectories.readManifest(manifest, name), name));
                if (!subject.manifest().host().platform().equals(CaseHost.NONE.platform())
                        || subject.manifest().host().forcedLevel() != null) {
                    skipped.merge("platform-or-forced-level", 1, Integer::sum);
                    continue;
                }
                result = capableLoad(subject);
            } catch (final RuntimeException | AssertionError exception) {
                skipped.merge("not-loadable-by-the-facade", 1, Integer::sum);
                continue;
            }
            final XiniConfig config = result.configOrNull();
            if (result.hasErrors() || config == null) {
                skipped.merge("load-errors", 1, Integer::sum);
                continue;
            }
            final String flat;
            try {
                flat = config.snapshot().export(OPTIONS);
            } catch (final XiniExportException exception) {
                refused.put(name, kinds(exception));
                continue;
            }
            final String difference = difference(subject, config, flat);
            if (difference == null) {
                written.add(name);
            } else if (LIMIT.matcher(difference).matches()) {
                undecided.add(name);
            } else if (RENAMED.matcher(difference).matches()) {
                renamed.add(name);
            } else {
                broken.add(name + ": " + difference);
            }
        }
        return new Sweep(written, refused, skipped, broken, undecided, renamed);
    }

    /**
     * Names the kinds of the diagnostics of a refusal: the code and, for a script that cannot be written, the reason
     * without the names in it.
     *
     * @param exception the refusal
     * @return the kinds, one per distinct diagnostic kind, sorted
     */
    @NotNull
    private static String kinds(@NotNull final XiniExportException exception) {
        final java.util.TreeSet<String> kinds = new java.util.TreeSet<>();
        for (final XiniDiagnostic diagnostic : exception.diagnostics()) {
            final String message = diagnostic.message();
            final int marker = message.indexOf(SOURCE_MARKER);
            kinds.add(marker < 0 ? diagnostic.code().toString()
                    : diagnostic.code() + " " + message.substring(marker + SOURCE_MARKER.length())
                    .replaceAll("`[^`]*`", "_"));
        }
        return String.join(" | ", kinds);
    }

    /**
     * Loads an export again with the host of the case and compares the values of all keys.
     *
     * @param subject the case
     * @param before the configuration of the case
     * @param flat the exported text
     * @return the first difference, or {@code null} when the export loads again to the same values
     */
    @Nullable
    private static String difference(@NotNull final ConformanceCase subject, @NotNull final XiniConfig before,
                                     @NotNull final String flat) {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .putBytes(FLAT_NAME, flat.getBytes(StandardCharsets.UTF_8));
        final XiniLoadResult loaded = capableLoader(subject).build()
                .tryLoad(XiniSource.memory(files, FLAT_NAME));
        final XiniConfig after = loaded.configOrNull();
        if (loaded.hasErrors() || after == null) {
            return "the export does not load again: " + loaded.codes();
        }
        final Map<String, XiniEntry> reloaded = new LinkedHashMap<>();
        for (final XiniEntry entry : after.entries()) {
            reloaded.put(entry.path().toString(), entry);
        }
        for (final XiniEntry entry : before.entries()) {
            final String path = entry.path().toString();
            final String left = shown(entry);
            final XiniEntry other = reloaded.get(path);
            if (other == null) {
                return "the key " + path + " is missing after loading again";
            }
            final String right = shown(other);
            if (!left.equals(right)) {
                return "key " + path + " is " + left + " and becomes " + right;
            }
        }
        if (reloaded.size() != before.entries().size()) {
            return "the export holds " + reloaded.size() + " keys, the configuration " + before.entries().size();
        }
        return null;
    }

    /**
     * Builds the loader of a case, and grants the clock, the random source and the variable {@code HOME} to a case
     * that runs scripts without grants of its own, so that the capability calls of the cases are swept as well.
     *
     * @param subject the case
     * @return the loader builder
     */
    @NotNull
    private static XiniLoader.Builder capableLoader(@NotNull final ConformanceCase subject) {
        final XiniLoader.Builder loader = DiagnosticCaseSubject.loader(subject);
        final CaseHost host = subject.manifest().host();
        if (host.grants().equals(HostGrants.NONE) && host.ceiling().fallback() == ScriptMode.ALLOW) {
            final Clock clock = Clock.fixed(Instant.ofEpochMilli(1_000_000L), ZoneOffset.UTC);
            return loader.scripts(ScriptPolicy.allow().clock(clock).random(7L)
                    .environment(Map.of("HOME", "/home/sweep")).build());
        }
        return loader;
    }

    /**
     * Loads a case with {@link #capableLoader(ConformanceCase)}.
     *
     * @param subject the case
     * @return the load result
     */
    @NotNull
    private static XiniLoadResult capableLoad(@NotNull final ConformanceCase subject) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final String file : subject.files()) {
            files.putBytes(file, subject.bytes(file));
        }
        return capableLoader(subject).build().tryLoad(XiniSource.memory(files, subject.manifest().root()));
    }

    /**
     * Spells the value of an entry, or the error that reading it raises.
     *
     * @param entry the entry
     * @return the type and the value, or {@code throws} and the code
     */
    @NotNull
    private static String shown(@NotNull final XiniEntry entry) {
        try {
            final XiniValue value = SecretPayloads.unmask(entry.isComputed() ? entry.value() : entry.fileValue());
            if (value == null) {
                return "none";
            }
            return value.type() + " " + (value instanceof final XiniValue.Script script
                    ? "script `" + script.script().source() + "`" : value.toJava());
        } catch (final XiniException exception) {
            return "throws " + exception.code();
        }
    }
}
