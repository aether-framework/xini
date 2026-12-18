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


package de.splatgames.aether.xini.cli;

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs the command line in process and keeps what it wrote.
 *
 * @param status exit status
 * @param out text written to the output stream
 * @param err text written to the error stream
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CliRun(int status, @NotNull String out, @NotNull String err) {

    /**
     * Matches the line and column of one JSON Lines diagnostic.
     */
    private static final Pattern POSITION = Pattern.compile(
            "\"type\":\"diagnostic\".*?\"code\":\"([A-Z0-9]+)\".*?\"path\":\"([^\"]*)\""
                    + ".*?\"line\":(\\d+),\"column\":(\\d+)");

    /**
     * Runs the command line with the given arguments.
     *
     * @param directory working directory
     * @param args command-line arguments
     * @return the outcome
     */
    @NotNull
    static CliRun run(@NotNull final Path directory, @NotNull final String... args) {
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int status = XiniMain.run(List.of(args), out, err, directory);
        return new CliRun(status, out.toString(), err.toString());
    }

    /**
     * Returns the diagnostics of a JSON Lines report as {@code CODE path line:column}, in report order.
     *
     * @param report JSON Lines report
     * @return one entry per diagnostic
     */
    @NotNull
    static List<String> positions(@NotNull final String report) {
        return report.lines().map(POSITION::matcher).filter(Matcher::find)
                .map(match -> match.group(1) + " " + match.group(2).replace("\\\\", "\\")
                        + " " + match.group(3) + ":" + match.group(4))
                .toList();
    }
}
