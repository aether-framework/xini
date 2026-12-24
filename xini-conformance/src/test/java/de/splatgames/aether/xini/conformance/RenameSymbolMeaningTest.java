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
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renames every symbol of generated files in the language server, loads the changed files under every combination of
 * the symbols that an application may set, and expects the same keys with the same values.
 *
 * <p>The names come from a small stock, so that symbols, keys, parameters, fields and texts often share one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RenameKeyMeaningTest
 */
final class RenameSymbolMeaningTest {

    /**
     * Number of generated files of each kind.
     */
    private static final int SETS = 60;

    /**
     * Most files to generate for this number.
     */
    private static final int ATTEMPTS = 6_000;

    /**
     * Names of symbols and of everything else.
     */
    private static final List<String> NAMES = List.of("ab", "cd", "ef", "ab.cd", "cd.ef");

    /**
     * A place for a name in a template: in angle brackets it is a symbol, between percent signs it is something that
     * no rename of a symbol may change.
     */
    private static final Pattern SLOT = Pattern.compile("<([a-c])>|%([a-c])%");

    /**
     * Openings of a condition.
     */
    private static final List<String> CONDITIONS = List.of("#ifdef P\n", "#ifndef P\n", "#ifdef Q\n", "#ifndef Q\n");

    /**
     * Ways to define the two symbols that every file has.
     */
    private static final List<String> HEADERS = List.of("#define <a> 3\n#define <b> 4\n",
            "#define <a> 3\n#undef <a>\n#define <a> 5\n#define <b> 4\n",
            "#define <a> 3\n#ifdef <a>\n#define <b> 6\n#else\n#define <b> 7\n#endif\n");

    /**
     * Ways to define them that depend on the application.
     */
    private static final List<String> CONDITIONAL_HEADERS = List.of(
            "#ifdef P\n#define <a> 3\n#else\n#define <a> 8\n#endif\n#define <b> 4\n",
            "#define <a> 3\n#ifdef Q\n#define <b> 4\n#endif\n",
            "#ifndef P\n#define <a> 3\n#endif\n#ifdef Q\n#define <b> 9\n#else\n#define <b> 2\n#endif\n");

    /**
     * Files whose only read of the symbol is a whole value that means something else under another condition.
     */
    private static final List<String> TWO_MEANINGS = List.of(
            "#ifdef P\n#define S 3\n#else\nscript { const S: int = 5; }\n#endif\nk = ${S}\n",
            "#ifdef P\n#define S 3\n#endif\n#ifndef P\nscript { const S: int = 5; }\n#endif\nk = ${S}\n",
            "#define S 3\n#ifdef Q\n#undef S\nscript { const S: int = 5; }\n#endif\nk = ${S}\n",
            "#define S 3\n#undef S\nscript { const S: int = 5; }\nj = 1\n#ifdef Q\nk = ${S}\n#endif\n",
            "#ifdef P\n#define None 3\n#endif\nk: int? = ${None}\n");

    /**
     * Parts of the rest of a file.
     */
    private static final List<String> PARTS = List.of(
            "p1 = ${<a>}\n",
            "p2 = ${ <a> + <b> * 10 }\n",
            "p3 = %a%\nq3 = \"${%b%}\" ; %a%\n",
            "#if defined(<a>) && !defined(<b>)\np4 = 1\n#elif <b> > 3\np4 = 2\n#else\np4 = 3\n#endif\n",
            "%a%: int = 70\n",
            "script { fn f(%a%: int) -> int = %a% * 2; }\np6 = ${ f(<b>) }\n",
            "script { struct C { %a%: int } fn g() -> C { C { <a> } } }\np7 = ${ g().%a% }\n",
            "script { fn h() -> string = \"%a% \\{<a>}\"; }\np8 = ${ h() }\n",
            "script { const %c%: int = 5; }\np9 = ${ %c% + <b> }\n",
            "script { fn k() -> int { let %b% = 6; %b% + <a> } }\np10 = ${ k() }\n",
            "script { fn %c%() -> int = 8; }\np11 = ${ %c%() + <a> }\n",
            "[%a%]\n%b%: int = 9\np12 = ${ self.%b% + <b> }\n",
            "[s]\nfn %a%() -> int = 11\np13 = ${ self.%a%() + <a> }\n",
            "[t]\np14 = ${ (|%a%: int| %a% + <b>)(2) }\n",
            "[u]\np15 = ${ if <a> > 3 { <b> } else { 1 } }\n");

    /**
     * The symbols that an application sets, one set for every combination of them.
     */
    private static final List<Set<String>> APPLICATIONS = List.of(Set.of(), Set.of("P"), Set.of("Q"),
            Set.of("P", "Q"));

    /**
     * The workspaces.
     */
    @TempDir
    private Path folder;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a renamed symbol keeps every value, and a name that nothing else has is accepted")
    void keepsEveryValue() throws IOException {
        final Outcome outcome = this.sweep(false);
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.refusals).as("refused new names that nothing else has").isEmpty();
        assertThat(outcome.used).as("parts of a file").hasSameSizeAs(PARTS);
        assertThat(outcome.sets).as("generated files").isEqualTo(SETS);
        assertThat(outcome.renamed).as("renames").isGreaterThan(400);
        assertThat(outcome.inTheWay).as("names in the way").isGreaterThan(50);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("with conditions a renamed symbol keeps every value whatever the application sets, or is refused")
    void keepsEveryValueUnderConditions() throws IOException {
        final Outcome outcome = this.sweep(true);
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.used).as("parts of a file").hasSameSizeAs(PARTS);
        assertThat(outcome.sets).as("generated files").isEqualTo(SETS);
        assertThat(outcome.renamed).as("renames").isGreaterThan(200);
        assertThat(outcome.inTheWay).as("refused renames").isGreaterThan(100);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a value that is a symbol or a constant, as the application decides, keeps its value or is refused")
    void keepsValuesWithTwoMeanings() throws IOException {
        final Outcome outcome = new Outcome();
        for (int index = 0; index < TWO_MEANINGS.size(); index++) {
            final List<Integer> places = new ArrayList<>();
            final String text = "#xini 1\n#scripts allow\n" + TWO_MEANINGS.get(index);
            final Matcher symbol = Pattern.compile("(?:#define |#undef |\\$\\{)(\\w)").matcher(text);
            while (symbol.find()) {
                places.add(symbol.start(1));
            }
            final List<Map<String, String>> values = APPLICATIONS.stream().map(symbols -> values(text, symbols))
                    .toList();
            assertThat(values).as(text).doesNotContain(Map.of());
            assertThat(values.stream().distinct().count()).as(text).isEqualTo(2);
            this.renameAll("two" + index, text, places, values, new Random(index), outcome);
        }
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.inTheWay).as("refused renames").isGreaterThan(20);
    }

    /**
     * Generates files and renames every symbol in them.
     *
     * @param conditional whether the application decides about parts of the files
     * @return what happened
     * @throws IOException if a workspace cannot be written
     */
    @NotNull
    private Outcome sweep(final boolean conditional) throws IOException {
        final Outcome outcome = new Outcome();
        for (int seed = 0; seed < ATTEMPTS && outcome.sets < SETS; seed++) {
            final Random random = new Random(seed);
            final Set<Integer> parts = new TreeSet<>();
            while (parts.size() < 3) {
                parts.add(random.nextInt(PARTS.size()));
            }
            final StringBuilder template = new StringBuilder("#xini 1\n#scripts allow\n")
                    .append(pick(conditional ? CONDITIONAL_HEADERS : HEADERS, random));
            for (final int part : parts) {
                final boolean guarded = conditional && random.nextBoolean();
                template.append(guarded ? pick(CONDITIONS, random) : "").append(PARTS.get(part))
                        .append(guarded ? "#endif\n" : "");
            }
            final List<Integer> places = new ArrayList<>();
            final String text = fill(template.toString(), random, places);
            final List<Map<String, String>> values = APPLICATIONS.stream().map(symbols -> values(text, symbols))
                    .toList();
            // the editor sets no symbol, so a file has to load without one
            if (values.getFirst().isEmpty() || conditional && values.stream().distinct().count() < 2) {
                continue;
            }
            outcome.sets++;
            outcome.used.addAll(parts);
            this.renameAll("set" + seed, text, places, values, random, outcome);
        }
        return outcome;
    }

    /**
     * Renames the symbol at every place of a file, to a name that nothing has and to one of the stock.
     *
     * @param label the name of the workspace
     * @param text the file
     * @param places the offsets of the symbols
     * @param values the values for each application
     * @param random the source of the choice
     * @param outcome receives what happened
     * @throws IOException if the workspace cannot be written
     */
    private void renameAll(@NotNull final String label, @NotNull final String text,
                           @NotNull final List<Integer> places, @NotNull final List<Map<String, String>> values,
                           @NotNull final Random random, @NotNull final Outcome outcome) throws IOException {
        final Path workspace = Files.createDirectory(this.folder.resolve(label));
        Files.writeString(workspace.resolve("root.xini"), text);
        try (EditorServer server = EditorServer.open(workspace)) {
            server.show("root.xini", text);
            for (final int place : places) {
                for (final String name : List.of("fresh", "fresh.er", pick(NAMES, random))) {
                    final EditorServer.Renaming answer = server.rename("root.xini", text, place, name);
                    final String rename = label + " '" + text.substring(place).lines().findFirst().orElse("") + "' -> "
                            + name;
                    if (answer.refusal() != null) {
                        outcome.inTheWay++;
                        if (name.startsWith("fresh")) {
                            outcome.refusals.add(rename + ": " + answer.refusal() + '\n' + text);
                        }
                        continue;
                    }
                    outcome.renamed++;
                    final String after = answer.applied(Map.of("root.xini", text)).get("root.xini");
                    for (int index = 0; index < APPLICATIONS.size(); index++) {
                        final Map<String, String> loaded = values(after, APPLICATIONS.get(index));
                        if (!values.get(index).isEmpty() && !values.get(index).equals(loaded)) {
                            outcome.wrong.add(rename + " with " + APPLICATIONS.get(index) + ": " + values.get(index)
                                    + " became " + loaded + '\n' + text);
                        }
                    }
                }
            }
        }
    }

    /**
     * Loads a file and runs its scripts.
     *
     * @param text the file
     * @param symbols the symbols that the application sets
     * @return the values by key, none when the file does not load
     */
    @NotNull
    private static Map<String, String> values(@NotNull final String text, @NotNull final Set<String> symbols) {
        XiniLoader.Builder loader = Xini.loader().scripts(ScriptMode.ALLOW);
        for (final String symbol : symbols) {
            loader = loader.define(symbol);
        }
        final XiniConfig config = loader.build().tryLoad(XiniSource.text("root.xini", text)).configOrNull();
        final Map<String, String> values = new TreeMap<>();
        if (config != null) {
            for (final String key : config.keys()) {
                values.put(key, String.valueOf(config.findString(key)));
            }
        }
        return values;
    }

    /**
     * Fills the slots of a template with names of the stock.
     *
     * @param template the template
     * @param random the source of the choice
     * @param places receives the offsets of the symbols
     * @return the text
     */
    @NotNull
    private static String fill(@NotNull final String template, @NotNull final Random random,
                               @NotNull final List<Integer> places) {
        final Map<String, String> names = Map.of("a", pick(NAMES, random), "b", pick(NAMES, random),
                "c", pick(NAMES, random));
        final StringBuilder text = new StringBuilder();
        final Matcher slot = SLOT.matcher(template);
        while (slot.find()) {
            slot.appendReplacement(text, "");
            if (slot.group(1) != null) {
                places.add(text.length());
                text.append(names.get(slot.group(1)));
            } else {
                text.append(names.get(slot.group(2)));
            }
        }
        slot.appendTail(text);
        return text.toString();
    }

    /**
     * Draws one of some texts.
     *
     * @param texts the texts
     * @param random the source of the choice
     * @return the drawn text
     */
    @NotNull
    private static String pick(@NotNull final List<String> texts, @NotNull final Random random) {
        return texts.get(random.nextInt(texts.size()));
    }

    /**
     * What happened in a sweep.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Outcome {

        /**
         * Renames that changed a value.
         */
        @NotNull
        private final List<String> wrong = new ArrayList<>();

        /**
         * Refused renames to a name that nothing has.
         */
        @NotNull
        private final List<String> refusals = new ArrayList<>();

        /**
         * The parts that the files hold.
         */
        @NotNull
        private final Set<Integer> used = new TreeSet<>();

        /**
         * The files that were tried.
         */
        private int sets;

        /**
         * The renames that were made.
         */
        private int renamed;

        /**
         * The renames that were refused.
         */
        private int inTheWay;
    }
}
