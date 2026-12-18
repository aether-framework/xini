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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards that the analysis of an audit tells the truth: for every conformance case whose host grants {@code allow},
 * the findings of the analysis equal the findings of the real load, apart from the codes that need a run and from the
 * host-grant codes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("sweep")
final class AnalysisTruthSweepTest {

    /**
     * Root of the committed conformance inputs.
     */
    private static final Path CASES = Path.of("src", "test", "resources", "conformance");

    /**
     * The key of the root file in a case description.
     */
    private static final Pattern ROOT = Pattern.compile("\"root\"\\s*:\\s*\"([^\"]+)\"");

    /**
     * The codes the analysis does not share with a real load, each for a reason. The grant codes XINI2610 to XINI2613
     * need the host's functions and grants, which the analysis does not know. XINI3022 and XINI3024 are a check that
     * fails and a constant that cannot be evaluated, which only a run finds. XINI0241 is the note of the loader of the
     * audit, which grants {@code deny}, on a file that requests {@code text}; the real load of the case grants more.
     */
    private static final Set<String> EXCEPTIONS = Set.of("XINI0241", "XINI2610", "XINI2611", "XINI2612", "XINI2613",
            "XINI3022", "XINI3024");

    @Test
    @Timeout(value = 180, unit = TimeUnit.SECONDS)
    @DisplayName("the analysis of a case that grants allow finds what the real load finds, except what needs a run")
    void analysisEqualsTheRealLoad() throws IOException {
        final List<Path> cases = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(CASES)) {
            walk.filter(path -> path.getFileName().toString().equals("case.json")).forEach(cases::add);
        }
        final TreeMap<String, List<String>> differences = new TreeMap<>();
        int compared = 0;
        for (final Path description : cases) {
            final String json = Files.readString(description);
            if (!json.contains("\"level\": \"xini\"") || !json.matches("(?s).*\"ceiling\"\\s*:\\s*\"allow\".*")) {
                continue;
            }
            final Matcher matcher = ROOT.matcher(json);
            final String root = matcher.find() ? matcher.group(1) : "input.xini";
            final Path directory = description.getParent();
            final Path file = directory.resolve(root);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            final Set<String> real = new TreeSet<>(findings(Xini.loader().root(directory).scripts(ScriptMode.ALLOW)
                    .tryLoad(file).diagnostics()));
            final XiniAudit audit = Xini.loader().root(directory).audit(file);
            final Set<String> analysed = new TreeSet<>(findings(audit.analysisDiagnostics()));
            compared++;
            final Set<String> missing = new TreeSet<>(real);
            missing.removeAll(analysed);
            final Set<String> extra = new TreeSet<>(analysed);
            extra.removeAll(real);
            for (final String line : missing) {
                add(differences, "load only " + code(line), CASES.relativize(directory) + " " + line);
            }
            for (final String line : extra) {
                add(differences, "analysis only " + code(line), CASES.relativize(directory) + " " + line);
            }
        }
        assertThat(compared).isGreaterThan(300);
        final StringBuilder report = new StringBuilder();
        differences.forEach((key, list) -> report.append(key).append(" x").append(list.size()).append(' ')
                .append(list.subList(0, Math.min(3, list.size()))).append('\n'));
        assertThat(report.toString()).as("differences between analysis and load").isEmpty();
    }

    /**
     * Records one difference.
     *
     * @param differences the differences by kind
     * @param key the kind
     * @param line the case and finding
     */
    private static void add(@NotNull final TreeMap<String, List<String>> differences, @NotNull final String key,
                            @NotNull final String line) {
        differences.computeIfAbsent(key, ignored -> new ArrayList<>()).add(line);
    }

    /**
     * The code of a finding line.
     *
     * @param line the line
     * @return its code
     */
    @NotNull
    private static String code(@NotNull final String line) {
        return line.substring(0, line.indexOf(' '));
    }

    /**
     * Names findings by code, file and position.
     *
     * @param diagnostics the diagnostics
     * @return one line each
     */
    @NotNull
    private static List<String> findings(@NotNull final List<XiniDiagnostic> diagnostics) {
        return diagnostics.stream().filter(d -> !EXCEPTIONS.contains(d.code()))
                .map(d -> d.code() + " " + d.file() + " " + d.line() + ":" + d.column()).toList();
    }
}
