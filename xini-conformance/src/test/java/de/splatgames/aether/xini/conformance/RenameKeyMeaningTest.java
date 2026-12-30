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
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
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
 * Renames every key, section and function of a section of generated files in the language server, loads the changed
 * files and expects the same values below paths that differ in the renamed segment only.
 *
 * <p>The names come from a small stock, so that keys, sections, keys of maps and texts often share one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameKeyMeaningTest {

    /**
     * Number of generated file sets without conditions.
     */
    private static final int PLAIN = 8;

    /**
     * Number of generated file sets with conditions.
     */
    private static final int CONDITIONAL = 30;

    /**
     * Number of generated file sets whose scripts hold sections and that include an INI file.
     */
    private static final int HOLDING = 30;

    /**
     * Most sets to generate for one of these numbers.
     */
    private static final int ATTEMPTS = 4_000;

    /**
     * Names of keys and sections; some need quotes in a script and one needs them everywhere.
     */
    private static final List<String> NAMES = List.of("ab", "cd", "ef", "gh", "kl", "x-y", "b c", "match");

    /**
     * Names of functions.
     */
    private static final List<String> FUNCTIONS = List.of("ab", "cd", "ef", "gh", "kl");

    /**
     * Names of the sets with conditions, few enough that they often meet.
     */
    private static final List<String> FEW = List.of("ab", "cd", "ef");

    /**
     * A name that only needs quotes in a script or nowhere.
     */
    private static final Pattern BARE = Pattern.compile("[a-z-]+");

    /**
     * A place for a name in a template: in angle brackets as an entry writes it, in braces as a script writes it, and
     * between percent signs as data that no rename may change. A capital letter stands for a function.
     */
    private static final Pattern SLOT = Pattern.compile("<([a-zA-Z])>|\\{([a-zA-Z])}|%([a-zA-Z])%");

    /**
     * One segment of a path.
     */
    private static final Pattern SEGMENT = Pattern.compile("\"[^\"]*\"|[^.\"]+");

    /**
     * The included file.
     */
    private static final String BASE = """
            #xini 1
            #scripts allow
            #module base
            <a>: int = 3
            local <b>: int = 5
            own = ${ self.{a} * 100 + self.{b} }
            [<c>]
            <d>: int = 7
            secret <e> = hush
            secret copy = ${ self.{e} + "%e%" }
            check high = self.{d} > 0
            fn <F>(n: int) -> int = n * self.{d}
            call = ${ self.{F}(2) + super.{a} }
            [<c>.<g>]
            <d>: int = 11
            <h>.<d>: int = 13
            up = ${ super.{d} * 100 + self.{h}.{d} }
            ["x.y".<g>]
            <d>: int = 17
            """;

    /**
     * The including file.
     */
    private static final String ROOT = """
            #xini 1
            #scripts allow
            #include 'base.xini'
            [<c>]
            override <d>: int = 19
            <i>: int = 23
            m: Map<string, int> = { "%d%" = 29 }
            at = ${ self.m.get("%d%") ?? 0 }
            text = "%d% and %c%" ; %d%
            [other.<c>]
            <d>: int = 37
            sum = ${ root.{c}.{d} + root.{c}.{g}.{d} * 100 + self.{d} + root."x.y".{g}.{d} }
            more = ${ base::{c}.{d} + root.other.{c}.{d} * 1000 }
            say = ${ "%d% \\{root.{c}.{F}(3)}" }
            [<c>.<g>]
            override <h>.<d>: int = 41
            """;

    /**
     * The applications that define symbols, one for every combination of them.
     */
    private static final List<Application> DEFINING = List.of(new Application(Set.of(), false),
            new Application(Set.of("P"), false), new Application(Set.of("Q"), false),
            new Application(Set.of("P", "Q"), false));

    /**
     * An application that reads the section of an INI file as one name and one that splits it at dots.
     */
    private static final List<Application> SPLITTING = List.of(new Application(Set.of(), false),
            new Application(Set.of(), true));

    /**
     * The included file whose sections scripts hold.
     */
    private static final String HELD = """
            #xini 1
            [<a>]
            <b>: int = 1
            [<a>.<c>]
            <b>: int = 2
            [<d>]
            <e>: int = 3
            """;

    /**
     * Sections of the INI file beside it.
     */
    private static final List<String> PLAIN_SECTIONS = List.of("[%a%.%c%]\n%b% = 9\n", "[%d%.%c%]\n%b% = 8\n",
            "[%d%]\n%e% = 7\n", "[%c%.%a%.%d%]\n%e% = 6\n", "[%a%]\n%b% = 5\n");

    /**
     * Ways in which a script holds a section or a text for it.
     */
    private static final List<String> HOLDERS = List.of(
            "[o]\nz = ${ let q = root.{a}; q.has(\"%b%\") }\n",
            "[p]\nscript { fn asks(x: Section) -> bool { x.has(\"%e%\") } }\nz = ${ asks(root.{d}) }\n",
            "[q]\nz = ${ (if true { root.{a} } else { root.{d} }).has(\"%b%\") }\n",
            "[r]\nz = ${ let r = root; r.has(\"%a%.%c%\") }\n",
            "[s]\nscript { const K: string = \"%b%\"; }\nz = ${ root.{a}.{c}.has(K) }\n",
            "[t]\nz = ${ [root.{d}, root.{a}][1].has(\"%c%\") }\n",
            "[u]\nz = ${ match root.{d} { q => q.has(\"%e%\") } }\n",
            "[v]\nz = ${ let f = |x: Section| x.has(\"%b%\"); f(root.{a}) }\n",
            "[w]\nz = ${ let q = root.{a}; let p = q; p.has(\"%c%.%b%\") }\n",
            "[y]\nfn pick() -> Section = root.{a}\nz = ${ self.pick().has(\"%b%\") }\n",
            "[x]\nz = ${ root.{a}.{b} * 10 + root.{a}.{c}.{b} }\n");

    /**
     * Openings of a condition; the empty one stands for none.
     */
    private static final List<String> CONDITIONS = List.of("", "", "", "#ifdef P\n", "#ifndef P\n", "#ifdef Q\n",
            "#ifndef Q\n");

    /**
     * What an included file with conditions holds, one part per condition.
     */
    private static final List<String> INCLUDED = List.of("[<a>]\n<b>: int = 1\n", "[<a>.<c>]\n<b>: int = 2\n",
            "[<d>]\n<b>: int = 3\nq = ${ self.{b} }\n");

    /**
     * Ways to include one of the two files.
     */
    private static final List<String> INCLUDES = List.of("#include 'one.xini'\n",
            "#ifdef P\n#include 'one.xini'\n#else\n#include 'two.xini'\n#endif\n",
            "#ifndef Q\n#include 'two.xini'\n#endif\n#ifdef Q\n#include 'one.xini'\n#endif\n",
            "#ifdef P\n#include 'two.xini'\n#endif\n");

    /**
     * What the including file with conditions holds, one part per condition.
     */
    private static final List<String> INCLUDING = List.of("[<a>]\n<c>: int = 4\n",
            "[<d>]\n<c>: int = 5\nz = ${ root.{a}.{b} }\n", "[o]\none = ${ root.{a}.{c}.{b} }\n",
            "[p]\nfn <E>() -> int = 6\nuse = ${ self.{E}() }\n", "[r]\nh = ${ root.{d}.has(\"%c%\") }\n",
            "[s]\n<a>.<b>: int = 7\nk = ${ self.{a}.{b} + super.{d}.{c} }\n");

    /**
     * The workspaces.
     */
    @TempDir
    private Path folder;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a renamed key keeps every value, and a name that nothing else has is accepted")
    void keepsEveryValue() throws IOException {
        final Outcome outcome = new Outcome();
        for (int seed = 0; seed < ATTEMPTS && outcome.sets < PLAIN; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> names = names(random, NAMES, FUNCTIONS);
            final Map<String, List<Integer>> places = new TreeMap<>();
            final Map<String, String> texts = Map.of("base.xini", fill(BASE, names, "base.xini", places),
                    "root.xini", fill(ROOT, names, "root.xini", places));
            final XiniLoadResult result = load(texts, DEFINING.getFirst());
            if (result.configOrNull() == null || !result.codes().isEmpty()) {
                outcome.unusable = "seed " + seed + ' ' + result.diagnostics() + '\n' + texts;
                continue;
            }
            this.renameAll("plain" + seed, texts, places, NAMES, DEFINING, random, outcome);
        }
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.refusals).as("refused new names that nothing else has").isEmpty();
        assertThat(outcome.sets).as("generated sets, the last one that does not load is %s", outcome.unusable)
                .isEqualTo(PLAIN);
        assertThat(outcome.renamed).as("renames").isGreaterThan(200);
        assertThat(outcome.inTheWay).as("names in the way").isGreaterThan(30);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("with conditions a renamed key keeps every value under every combination of symbols, or is refused")
    void keepsEveryValueUnderConditions() throws IOException {
        final Outcome outcome = new Outcome();
        for (int seed = 0; seed < ATTEMPTS && outcome.sets < CONDITIONAL; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> names = names(random, FEW, FEW);
            final Map<String, List<Integer>> places = new TreeMap<>();
            final Map<String, String> texts = new TreeMap<>();
            for (final String file : List.of("one.xini", "two.xini", "root.xini")) {
                texts.put(file, fill("#xini 1\n#scripts allow\n" + (file.equals("root.xini")
                        ? INCLUDES.get(random.nextInt(INCLUDES.size())) + "always = 0\n"
                        + conditional(INCLUDING, random) : conditional(INCLUDED, random)), names, file, places));
            }
            // the editor defines no symbol, and a set that loads in one way only shows nothing
            if (values(texts, DEFINING.getFirst()).isEmpty()
                    || DEFINING.stream().map(application -> values(texts, application)).distinct().count() < 2) {
                continue;
            }
            this.renameAll("conditional" + seed, texts, places, FEW, DEFINING, random, outcome);
        }
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.sets).as("generated sets").isEqualTo(CONDITIONAL);
        assertThat(outcome.renamed).as("renames").isGreaterThan(100);
        assertThat(outcome.inTheWay).as("refused renames").isGreaterThan(100);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a script that holds a section and an INI file with dotted sections keep every value, or refuse")
    void keepsEveryValueOfHeldSections() throws IOException {
        final Outcome outcome = new Outcome();
        final Set<String> holders = new TreeSet<>();
        int split = 0;
        for (int seed = 0; seed < ATTEMPTS && outcome.sets < HOLDING; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> names = names(random, FEW, FEW);
            final Map<String, List<Integer>> places = new TreeMap<>();
            final Map<String, String> texts = new TreeMap<>();
            texts.put("base.xini", fill(HELD, names, "base.xini", places));
            final String holder = HOLDERS.get(random.nextInt(HOLDERS.size()));
            final boolean ini = random.nextInt(3) == 0;
            if (ini) {
                texts.put("local.ini", fill(PLAIN_SECTIONS.get(random.nextInt(PLAIN_SECTIONS.size())), names,
                        "local.ini", places));
            }
            texts.put("root.xini", fill("#xini 1\n#scripts allow\n#include 'base.xini'\n"
                    + (ini ? "#include 'local.ini'\n" : "") + holder, names, "root.xini", places));
            if (SPLITTING.stream().anyMatch(application -> values(texts, application).isEmpty())) {
                outcome.unusable = "seed " + seed + ' ' + load(texts, SPLITTING.getFirst()).diagnostics() + texts;
                continue;
            }
            holders.add(holder);
            split += values(texts, SPLITTING.getFirst()).equals(values(texts, SPLITTING.getLast())) ? 0 : 1;
            this.renameAll("holding" + seed, texts, places, FEW, SPLITTING, random, outcome);
        }
        assertThat(outcome.wrong).as("renames that change a value").isEmpty();
        assertThat(outcome.sets).as("generated sets, the last one that does not load is %s", outcome.unusable)
                .isEqualTo(HOLDING);
        assertThat(holders).as("ways to hold a section").hasSameSizeAs(HOLDERS);
        assertThat(split).as("sets that a separator changes").isGreaterThan(2);
        assertThat(outcome.renamed).as("renames").isGreaterThan(100);
        assertThat(outcome.inTheWay).as("refused renames").isGreaterThan(100);
    }

    /**
     * Renames every name of a set, to a name that nothing has and to one of the stock.
     *
     * @param label the name of the set
     * @param texts the texts by file
     * @param places the offsets of the names by file
     * @param stock the names of the set
     * @param applications the applications that load the files
     * @param random the source of the choice
     * @param outcome receives what happened
     * @throws IOException if the workspace cannot be written
     */
    private void renameAll(@NotNull final String label, @NotNull final Map<String, String> texts,
                           @NotNull final Map<String, List<Integer>> places, @NotNull final List<String> stock,
                           @NotNull final List<Application> applications, @NotNull final Random random,
                           @NotNull final Outcome outcome) throws IOException {
        outcome.sets++;
        final List<List<Entry>> values = applications.stream()
                .map(application -> values(texts, application)).toList();
        final Path workspace = Files.createDirectory(this.folder.resolve(label));
        for (final Map.Entry<String, String> text : texts.entrySet()) {
            Files.writeString(workspace.resolve(text.getKey()), text.getValue());
        }
        try (EditorServer server = EditorServer.open(workspace)) {
            for (final Map.Entry<String, List<Integer>> file : places.entrySet()) {
                final String text = texts.get(file.getKey());
                server.show(file.getKey(), text);
                for (final int place : file.getValue()) {
                    for (final String name : List.of("fresh", stock.get(random.nextInt(stock.size())))) {
                        final EditorServer.Renaming answer = server.rename(file.getKey(), text, place, written(name));
                        final String rename = label + ' ' + file.getKey() + " '"
                                + text.substring(place).lines().findFirst().orElse("") + "' -> " + name;
                        if (answer.refusal() != null) {
                            outcome.inTheWay++;
                            if (name.equals("fresh")) {
                                outcome.refusals.add(rename + ": " + answer.refusal());
                            }
                            continue;
                        }
                        outcome.renamed++;
                        final Map<String, String> after = answer.applied(texts);
                        for (int index = 0; index < applications.size(); index++) {
                            final List<Entry> loaded = values(after, applications.get(index));
                            if (!values.get(index).isEmpty() && !same(values.get(index), loaded, name)) {
                                outcome.wrong.add(rename + " with " + applications.get(index) + ": "
                                        + values.get(index) + " became " + loaded + '\n' + texts);
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Compares the values of two loads.
     *
     * @param before the entries before the rename
     * @param after the entries after it
     * @param name the new name
     * @return whether the values are the same and every path differs in at most one segment, which has the new name
     */
    private static boolean same(@NotNull final List<Entry> before, @NotNull final List<Entry> after,
                                @NotNull final String name) {
        if (before.size() != after.size()) {
            return false;
        }
        for (int index = 0; index < before.size(); index++) {
            final List<String> old = before.get(index).path();
            final List<String> fresh = after.get(index).path();
            if (!before.get(index).value().equals(after.get(index).value()) || old.size() != fresh.size()) {
                return false;
            }
            int changed = 0;
            for (int segment = 0; segment < old.size(); segment++) {
                if (!old.get(segment).equals(fresh.get(segment))) {
                    changed++;
                    if (!fresh.get(segment).equals(name)) {
                        return false;
                    }
                }
            }
            if (changed > 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Loads the files and runs their scripts.
     *
     * @param texts the texts by file
     * @param application the application that loads them
     * @return the keys with their values, none when the files do not load
     */
    @NotNull
    private static List<Entry> values(@NotNull final Map<String, String> texts,
                                      @NotNull final Application application) {
        final XiniConfig config = load(texts, application).configOrNull();
        final List<Entry> entries = new ArrayList<>();
        if (config != null) {
            for (final String key : config.keys()) {
                entries.add(new Entry(SEGMENT.matcher(key).results()
                        .map(segment -> segment.group().replace("\"", "")).toList(), key.endsWith(".m")
                        ? config.getMap(key, Integer.class).toString() : config.getString(key)));
            }
        }
        return entries;
    }

    /**
     * Loads the files.
     *
     * @param texts the texts by file
     * @param application the application that loads them
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final Map<String, String> texts,
                                       @NotNull final Application application) {
        XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final Map.Entry<String, String> text : texts.entrySet()) {
            if (!text.getKey().equals("root.xini")) {
                files = files.put(text.getKey(), text.getValue());
            }
        }
        XiniLoader.Builder loader = Xini.loader().files(files).scripts(ScriptMode.ALLOW);
        for (final String symbol : application.symbols()) {
            loader = loader.define(symbol);
        }
        if (application.split()) {
            loader = loader.iniSectionSeparator('.');
        }
        return loader.build().tryLoad(XiniSource.text("root.xini", texts.get("root.xini")));
    }

    /**
     * What an application chooses for a load.
     *
     * @param symbols the symbols that it defines
     * @param split whether it splits the sections of INI files at dots
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Application(@NotNull Set<String> symbols, boolean split) {
    }

    /**
     * Puts parts of a file under conditions, some with another branch that holds the next part.
     *
     * @param parts the parts
     * @param random the source of the choice
     * @return the text, with its slots
     */
    @NotNull
    private static String conditional(@NotNull final List<String> parts, @NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        for (int part = 0; part < parts.size(); part++) {
            final String condition = CONDITIONS.get(random.nextInt(CONDITIONS.size()));
            text.append(condition).append(parts.get(part));
            if (!condition.isEmpty()) {
                if (part + 1 < parts.size() && random.nextInt(3) == 0) {
                    part++;
                    text.append("#else\n").append(parts.get(part));
                }
                text.append("#endif\n");
            }
        }
        return text.toString();
    }

    /**
     * Draws a name for every slot.
     *
     * @param random the source of the choice
     * @param stock the names of keys and sections
     * @param functions the names of functions
     * @return the names by slot
     */
    @NotNull
    private static Map<String, String> names(@NotNull final Random random, @NotNull final List<String> stock,
                                             @NotNull final List<String> functions) {
        final Map<String, String> names = new TreeMap<>();
        for (char slot = 'a'; slot <= 'z'; slot++) {
            names.put(String.valueOf(slot), stock.get(random.nextInt(stock.size())));
            names.put(String.valueOf(Character.toUpperCase(slot)),
                    functions.get(random.nextInt(functions.size())));
        }
        return names;
    }

    /**
     * Fills the slots of a template.
     *
     * @param template the template
     * @param names the names by slot
     * @param file the file
     * @param places receives the offsets of the names of the file
     * @return the text
     */
    @NotNull
    private static String fill(@NotNull final String template, @NotNull final Map<String, String> names,
                               @NotNull final String file, @NotNull final Map<String, List<Integer>> places) {
        final StringBuilder text = new StringBuilder();
        final List<Integer> offsets = new ArrayList<>();
        final Matcher slot = SLOT.matcher(template);
        while (slot.find()) {
            slot.appendReplacement(text, "");
            if (slot.group(3) != null) {
                text.append(names.get(slot.group(3)));
                continue;
            }
            offsets.add(text.length());
            if (slot.group(1) != null) {
                text.append(written(names.get(slot.group(1))));
            } else {
                final String name = names.get(slot.group(2));
                text.append(name.equals("x-y") || name.equals("b c") || name.equals("match")
                        ? '"' + name + '"' : name);
            }
        }
        slot.appendTail(text);
        places.put(file, offsets);
        return text.toString();
    }

    /**
     * Writes a name as a key.
     *
     * @param name the name
     * @return the name, in quotes if it needs them
     */
    @NotNull
    private static String written(@NotNull final String name) {
        return BARE.matcher(name).matches() ? name : '"' + name + '"';
    }

    /**
     * A key with its value.
     *
     * @param path the names of the path
     * @param value the value as text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Entry(@NotNull List<String> path, @NotNull String value) {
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
         * The sets that were tried.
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

        /**
         * The last set that did not load.
         */
        @NotNull
        private String unusable = "";
    }
}
