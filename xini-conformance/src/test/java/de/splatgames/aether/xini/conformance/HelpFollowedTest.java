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
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Follows every help for a value, a type or an override to the letter and loads the file again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
final class HelpFollowedTest {

    /**
     * A help in a rendered report.
     */
    private static final Pattern HELP = Pattern.compile("= help: (.*)");

    /**
     * A piece of a help that is written as code.
     */
    private static final Pattern CODE = Pattern.compile("`([^`]*)`");

    /**
     * The beginnings of a file: both versions, and types of the file that have the name of a built-in one.
     */
    private static final List<String> HEADERS = List.of("#xini 1\n", "#xini 1.1\n",
            "#xini 1.1\nscript {\n    struct List { width: int }\n}\n",
            "#xini 1.1\nscript {\n    struct Map { width: int }\n}\n",
            "#xini 1.1\nscript {\n    struct Pt { width: int }\n}\n",
            "#xini 1.1\n#scripts allow\nscript {\n    struct Pt { width: int }\n}\n",
            "#xini 1.1\n#scripts allow\nscript {\n    struct List { width: int }\n}\n");

    /**
     * Loads one file with scripts allowed.
     *
     * @param text text of the file
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.text("input.xini", text));
    }

    /**
     * Returns the helps of a report.
     *
     * @param result result of a load
     * @return texts of the helps in the order of the report
     */
    @NotNull
    private static List<String> helps(@NotNull final XiniLoadResult result) {
        final List<String> helps = new ArrayList<>();
        final Matcher matcher = HELP.matcher(result.render());
        while (matcher.find()) {
            helps.add(matcher.group(1));
        }
        return helps;
    }

    /**
     * Returns what a help writes as code.
     *
     * @param help text of the help
     * @return the pieces in their order
     */
    @NotNull
    private static List<String> code(@NotNull final String help) {
        final List<String> pieces = new ArrayList<>();
        final Matcher matcher = CODE.matcher(help);
        while (matcher.find()) {
            pieces.add(matcher.group(1));
        }
        return pieces;
    }

    /**
     * Checks that a corrected text has none of the errors that had the help, and none that the first text did not have.
     *
     * @param problems list that receives what is wrong
     * @param code code of the error that had the help
     * @param before text with the error
     * @param help help that was followed
     * @param after corrected text
     */
    private static void compare(@NotNull final List<String> problems, @NotNull final String code,
                                @NotNull final String before, @NotNull final String help,
                                @NotNull final String after) {
        final Set<String> codes = new HashSet<>(load(after).codes());
        final boolean gone = !codes.contains(code);
        codes.removeAll(load(before).codes());
        if (!gone || !codes.isEmpty()) {
            problems.add(before + " -> " + help + " -> " + load(after).codes());
        }
    }

    @Test
    @DisplayName("the spelling that a help gives for a list or map type is accepted in its place")
    void theSpellingOfATypeIsAccepted() {
        final List<String> problems = new ArrayList<>();
        int followed = 0;
        for (final String header : HEADERS) {
            for (final String around : List.of("@", "@?", "@??", "List<@>", "List<@?>", "Map<string, @>", "Map<@, int>",
                    "List<List<@>>", "Map<strng, @>", "strng<@>", "List<@, int>", "Map<string, List<@>>")) {
                for (final String type : List.of("[int]", "[string]", "[Pt]", "[List]", "[list]", "[strng]", "[i32]",
                        "list<int>", "list<Pt>", "array<strng>", "list<list>", "list<List>", "list<list<int>>",
                        "list<int?>", "list<int??>", "list<int<int>>", "list<map<int>>", "map<string, int>",
                        "map<int, string>", "map<string?, int>", "map<string, map<int, int>>", "map<Pt, int>",
                        "map<string, list<strng>>", "map<string, List<int>>", "list<[int]>", "list<prelude::int>")) {
                    final String value = around.contains("List<@") && !around.startsWith("Map") || !around.contains("<")
                            && !type.startsWith("map") ? "[]" : "{}";
                    final String before = header + "k: " + around.replace("@", type) + " = " + value + "\n";
                    for (final String help : helps(load(before))) {
                        if (help.contains(" type is written ")) {
                            followed++;
                            compare(problems, "XINI1101", before, help, header + "k: "
                                    + around.replace("@", code(help).getFirst()) + " = " + value + "\n");
                        }
                    }
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(followed).isGreaterThan(80);
    }

    @Test
    @DisplayName("each value that a help names is accepted in place of the wrong one")
    void theNamedValueIsAccepted() {
        final List<String> problems = new ArrayList<>();
        int followed = 0;
        for (final String type : List.of("duration", "size", "boolean", "bool", "int", "float")) {
            for (final List<String> place : List.of(List.of("@", "#"), List.of("@?", "#"), List.of("List<@>", "[#]"),
                    List.of("List<@>", "[ # ]"), List.of("Map<string, @>", "{ a: # }"))) {
                for (final String value : List.of("5", "-5", "0", "1.5", "-1.5", "1_000", "0x5", "1e3", "5m", "5minn",
                        "-5minn", "1h5imn", "5mis", "5MBB", "1.5MBB", "5kbb", "yes", "no", "on", "off", "1",
                        "\"yes\"", "'5'", "99999999999999999999", "9999999999999999", "1.23456789012", "TRUE",
                        "False", "0X1F", "nan", "+Infinity", "5MIN", "5kB", "2MIB")) {
                    final String before = "#xini 1\nk: " + place.getFirst().replace("@", type) + " = ";
                    final String wrong = before + place.getLast().replace("#", value) + "\n";
                    for (final String help : helps(load(wrong))) {
                        for (final String named : code(help)) {
                            followed++;
                            compare(problems, "XINI1102", wrong, help,
                                    before + place.getLast().replace("#", named) + "\n");
                        }
                    }
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(followed).isGreaterThan(80);
    }

    /**
     * Loads a file over an included one.
     *
     * @param file name of the included file
     * @param upper lines of the file after the include
     * @param lower lines of the included file
     * @return the result
     */
    @NotNull
    private static XiniLoadResult loadOver(@NotNull final String file, @NotNull final String upper,
                                           @NotNull final String lower) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include '" + file + "'\n" + upper + "\n",
                file, (file.endsWith(".ini") ? "" : "#xini 1\n#scripts allow\n") + lower + "\n")), "app.xini"));
    }

    @Test
    @DisplayName("the files load once the words that a help names stand before the key in both files")
    void theNamedWordsOpenTheKey() {
        final List<String> problems = new ArrayList<>();
        int followed = 0;
        for (final String file : List.of("lib.xini", "leaf.ini")) {
            for (final String upper : List.of("f = 2", "override f = 2", "f = ${ 2 }", "override f = ${ 2 }",
                    "read-only f = 2", "read-only override f = ${ 2 }", "f: int = ${ 2 }", "required f: int",
                    "fn f() -> int = 2", "override fn f() -> int = 2")) {
                for (final String lower : List.of("f = 1", "f: int = 1", "f = ${ 1 }", "read-only f = ${ 1 }",
                        "local f = ${ 1 }", "required f: int", "fn f() -> int = 1")) {
                    if (file.endsWith(".ini") && !lower.equals("f = 1")) {
                        continue;
                    }
                    for (final String section : List.of("", "[s]\n")) {
                        final XiniLoadResult broken = loadOver(file, section + upper, section + lower);
                        for (final String help : helps(broken)) {
                            if (!help.contains("`open`")) {
                                continue;
                            }
                            followed++;
                            final XiniLoadResult after = loadOver(file,
                                    section + (help.contains("`override`") ? "override " : "") + upper,
                                    section + "open " + lower);
                            final Set<String> codes = new HashSet<>(after.codes());
                            final boolean gone = !codes.contains("XINI1600");
                            codes.removeAll(broken.codes());
                            if (!gone || !codes.isEmpty()) {
                                problems.add(file + ": " + section + upper + " over " + lower + " -> " + help + " -> "
                                        + after.codes());
                            }
                        }
                    }
                }
            }
        }

        assertThat(problems).isEmpty();
        assertThat(followed).isGreaterThan(20);
    }
}
