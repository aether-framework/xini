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

package de.splatgames.aether.xini.benchmarks.fixture;

import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Generates the deterministic XINI texts that several benchmark packages share.
 * Every text is built by concatenation from loop indices only: no clock, no random source, no locale. The same
 * arguments yield the same characters on every machine. All texts start with the format marker {@code #xini 1}, use
 * line feeds only and are ASCII.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BenchmarkTexts {

    /**
     * A file whose computed key {@code calc.answer} doubles {@code calc.base} and yields 42. The header requests
     * scripts, so a loader must grant them for the read to succeed.
     */
    @NotNull
    public static final String ANSWER_TEXT =
            "#xini 1\n#scripts allow\n[calc]\nbase = 21\nanswer = ${ self.base * 2 }\n";

    /**
     * Name of the root file of {@link #includeGraph(int)}.
     */
    @NotNull
    public static final String ROOT_NAME = "root.xini";

    /**
     * Largest file count of {@link #includeGraph(int)}: the default ceiling on the files of one load.
     */
    public static final int MAX_FILES = 256;

    /**
     * Largest key count of {@link #computed(int)}.
     */
    public static final int MAX_COMPUTED_KEYS = 10_000;

    /**
     * Number of sections in the typed and the scripted text; each holds four keys.
     */
    private static final int TYPED_SECTIONS = 250;

    /**
     * Number of keys in each included part of the include graph.
     */
    private static final int KEYS_PER_PART = 10;

    /**
     * Prevents instances.
     */
    private BenchmarkTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the typed text: the format marker, then 250 sections {@code service_N} with the keys {@code port}
     * ({@code 8000 + N}), {@code name} (a quoted string), {@code enabled} (alternating, {@code true} first) and
     * {@code timeout} ({@code N + 1} seconds). The text holds 1,000 keys in 19,055 bytes.
     *
     * @return the file text
     */
    @NotNull
    public static String typed() {
        final StringBuilder text = new StringBuilder(20_000);
        text.append("#xini 1\n");
        for (int s = 0; s < TYPED_SECTIONS; s++) {
            text.append("[service_").append(s).append("]\n")
                    .append("port = ").append(8000 + s).append('\n')
                    .append("name = \"service-").append(s).append("\"\n")
                    .append("enabled = ").append(s % 2 == 0).append('\n')
                    .append("timeout = ").append(s + 1).append("s\n");
        }
        return text.toString();
    }

    /**
     * Builds a flat include graph. The root {@code root.xini} holds the marker, one {@code #include 'part_N.xini'}
     * line for each N from 1 to {@code files - 1}, then a section {@code [root]} with {@code name = root}. Each
     * {@code part_N.xini} holds the marker, a section {@code [part_N]} and the keys {@code key_0} to {@code key_9}
     * with the values 0 to 9. A load of the graph therefore yields {@code 1 + 10 * (files - 1)} keys.
     *
     * @param files number of files, root included, between 1 and {@link #MAX_FILES}
     * @return a new mutable map from file name to text in include order, the root first
     * @throws IllegalArgumentException if {@code files} is outside the range
     */
    @NotNull
    public static Map<String, String> includeGraph(final int files) {
        if (files < 1 || files > MAX_FILES) {
            throw new IllegalArgumentException("files must be between 1 and " + MAX_FILES + ": " + files);
        }
        final StringBuilder root = new StringBuilder(32 + files * 26);
        root.append("#xini 1\n");
        for (int n = 1; n < files; n++) {
            root.append("#include 'part_").append(n).append(".xini'\n");
        }
        root.append("[root]\nname = root\n");
        final Map<String, String> graph = new LinkedHashMap<>();
        graph.put(ROOT_NAME, root.toString());
        for (int n = 1; n < files; n++) {
            final StringBuilder part = new StringBuilder(128);
            part.append("#xini 1\n[part_").append(n).append("]\n");
            for (int k = 0; k < KEYS_PER_PART; k++) {
                part.append("key_").append(k).append(" = ").append(k).append('\n');
            }
            graph.put("part_" + n + ".xini", part.toString());
        }
        return graph;
    }

    /**
     * Builds a file of computed keys. After the marker, {@code #scripts allow} and {@code [calc]}, it holds
     * {@code base_i = i} and {@code value_i = ${ self.base_i * 2 }} for every i from 0 to {@code keys - 1}. The
     * computed values therefore sum to {@code keys * (keys - 1)}.
     *
     * @param keys number of computed keys, between 1 and {@link #MAX_COMPUTED_KEYS}
     * @return the file text
     * @throws IllegalArgumentException if {@code keys} is outside the range
     */
    @NotNull
    public static String computed(final int keys) {
        if (keys < 1 || keys > MAX_COMPUTED_KEYS) {
            throw new IllegalArgumentException("keys must be between 1 and " + MAX_COMPUTED_KEYS + ": " + keys);
        }
        final StringBuilder text = new StringBuilder(32 + keys * 48);
        text.append("#xini 1\n#scripts allow\n[calc]\n");
        for (int i = 0; i < keys; i++) {
            text.append("base_").append(i).append(" = ").append(i).append('\n')
                    .append("value_").append(i).append(" = ${ self.base_").append(i).append(" * 2 }\n");
        }
        return text.toString();
    }

    /**
     * Builds the scripted text: the marker, {@code #scripts allow}, then 250 sections {@code service_N}. Each holds
     * {@code port:int=<8000 + N>}, the computed {@code next = ${self.port+1}}, the check
     * {@code check valid = self.port>0&&self.port<65536} and the computed {@code label = ${ "s-\{self.port}" }}. The
     * mixed spacing gives a formatter work on every line.
     *
     * @return the file text
     */
    @NotNull
    public static String scripted() {
        final StringBuilder text = new StringBuilder(32_000);
        text.append("#xini 1\n#scripts allow\n");
        for (int s = 0; s < TYPED_SECTIONS; s++) {
            text.append("[service_").append(s).append("]\n")
                    .append("port:int=").append(8000 + s).append('\n')
                    .append("next = ${self.port+1}\n")
                    .append("check valid = self.port>0&&self.port<65536\n")
                    .append("label = ${ \"s-\\{self.port}\" }\n");
        }
        return text.toString();
    }

    /**
     * Removes the spaces around the first {@code =} of every key line, which yields an unformatted text of the same
     * content. A key line is a line that starts with neither {@code #} nor {@code [} and contains {@code " = "}; only
     * that first occurrence changes, so an equals sign inside a later string or script stays as it is. Lines are
     * separated by line feeds.
     *
     * @param formatted text whose key lines put one space on each side of {@code =}
     * @return the compacted text
     * @throws NullPointerException if {@code formatted} is {@code null}
     */
    @NotNull
    public static String compact(@NotNull final String formatted) {
        final StringBuilder text = new StringBuilder(formatted.length());
        int start = 0;
        while (start < formatted.length()) {
            final int feed = formatted.indexOf('\n', start);
            final int end = feed < 0 ? formatted.length() : feed + 1;
            final String line = formatted.substring(start, end);
            final int equals = line.indexOf(" = ");
            if (equals > 0 && line.charAt(0) != '#' && line.charAt(0) != '[') {
                text.append(line, 0, equals).append('=').append(line, equals + 3, line.length());
            } else {
                text.append(line);
            }
            start = end;
        }
        return text.toString();
    }
}
