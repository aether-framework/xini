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

package de.splatgames.aether.xini.runtime.eval;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no static initialiser of the script runtime is left for a script on the thread of a caller.
 *
 * <p>An initialiser that runs out of stack makes its class unusable for the rest of the JVM, so a deep script must not
 * be the first to need one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallerThreadStackTest {

    @Test
    @DisplayName("after the warm-up a script with every kind of value starts no static initialiser")
    void startsNoInitialiser(@TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final List<String> lines = run(directory.resolve("out.txt"));

        final int warm = lines.indexOf(WarmupProbe.WARM);
        final int result = lines.indexOf(WarmupProbe.RESULT);
        assertThat(warm).as("%s", lines).isPositive();
        assertThat(result).as("%s", lines).isGreaterThan(warm);
        assertThat(lines.subList(result, lines.size()))
                .contains("{ a = [\"19\", \"10\", \"3.5\", \"true\"], b = [\"4\", \"7\", \"true\", \"8\"] }",
                        "XINI3002");
        // The log names classes of the runtime before the script, so it would name them after it as well.
        assertThat(initialised(lines.subList(0, warm))).anyMatch(line -> line.contains("value/XiniList"));
        assertThat(initialised(lines.subList(warm, result))).isEmpty();
    }

    /**
     * Runs the probe in a JVM of its own.
     *
     * @param output file for its output
     * @return lines of the output
     * @throws IOException if the JVM cannot be started or its output not be read
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    private static List<String> run(@NotNull final Path output) throws IOException, InterruptedException {
        final Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+init=info:stdout:none", "-Xmx256m", "-cp", System.getProperty("java.class.path"),
                WarmupProbe.class.getName())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile())
                .start();
        try {
            assertThat(process.waitFor(90L, TimeUnit.SECONDS)).as("the JVM ends").isTrue();
            final List<String> lines = Files.readAllLines(output);
            assertThat(process.exitValue()).as("%s", lines.subList(Math.max(0, lines.size() - 20), lines.size()))
                    .isZero();
            return lines;
        } finally {
            process.destroyForcibly().waitFor(60L, TimeUnit.SECONDS);
        }
    }

    /**
     * Returns the log lines about classes of the runtime whose static initialiser ran.
     *
     * @param lines lines of the log
     * @return the lines without those of classes without an initialiser
     */
    @NotNull
    private static List<String> initialised(@NotNull final List<String> lines) {
        return lines.stream()
                .filter(line -> line.contains("Initializing 'de/splatgames/aether/xini/runtime/"))
                .filter(line -> !line.contains("(no method)"))
                .toList();
    }
}
