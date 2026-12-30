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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renames every name of generated files in the language server, loads the changed files and expects the same values.
 *
 * <p>The names come from a small stock, so that locals, parameters, fields and functions often share or hide a name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameMeaningTest {

    /**
     * Number of generated file pairs that load without a message.
     */
    private static final int PAIRS = 6;

    /**
     * Most pairs to generate for that number.
     */
    private static final int ATTEMPTS = 400;

    /**
     * Names of values, functions, fields and units.
     */
    private static final List<String> SMALL = List.of("ab", "cd", "ef", "gh", "kl", "mn", "op", "qr");

    /**
     * Names of types, variants and constants.
     */
    private static final List<String> LARGE = List.of("Ab", "Cd", "Ef", "Gh", "Kl", "Mn");

    /**
     * A place for a name in a template.
     */
    private static final Pattern SLOT = Pattern.compile("<([a-z]|[A-Z])>");

    /**
     * Slots that need different names for the files to load; every other pair may share one.
     */
    private static final List<String> APART = List.of("uv", "fkr", "ghcij", "aebc", "lm", "CG", "AB", "DEF");

    /**
     * The included file; capital letters stand for types, variants and constants.
     */
    private static final String BASE = """
            #xini 1
            #scripts allow
            #module base
            pub unit <A> { <u> = 1, <v> = 20<u> }
            script {
                pub const <B>: int = 3;
                pub fn <a>(<b>: int, <c>: int) -> int { let <d> = <b> * 7; <d> - <c> * <B> }
                pub fn <e>(<b>: int) -> int { <a>(<b>, 1) + <a>(1, <b>) }
            }
            low = ${ 3<v> + 4.<u> == 64<u> }
            """;

    /**
     * The including file.
     */
    private static final String ROOT = """
            #xini 1
            #scripts allow
            #include 'base.xini'
            script {
                use base::<e> as <f>;
                enum <C> { <D>, <E>(int), <F> { <g>: int } }
                struct <G> { <g>: int, <h>: int }
                impl <G> {
                    fn <i>(<g>: int, <c>: int) -> <G> { <G> { <g>, <h>: <c> * 2 } }
                    fn <j>(self) -> int { self.<g> * 5 + self.<h> }
                }
                fn <k>(<l>: int, <m>: int) -> int {
                    let <n> = <l> * 11 + <m>;
                    let <o> = { let <n> = <n> + <m>; <n> * 13 };
                    let <p> = [1, 2].map(|<q>| <q> * <n> + <l>).sum();
                    <n> * 17 + <o> * 3 + <p>
                }
                fn <r>(<s>: <C>) -> int {
                    match <s> { <C>::<E>(<n>) => <n> * 2, <C>::<F> { <g> } => <g> + 1, <C>::<D> => 9 }
                }
            }
            one = ${ <k>(2, 3) + <f>(4) }
            two = ${ <r>(<C>::<E>(5)) * 100 + <r>(<C>::<F> { <g>: 6 }) + <r>(<C>::<D>) }
            three = ${ <G>::<i>(7, 8).<j>() + base::<a>(1, 2) + base::<B> }
            four: base::<A> = 3<v>4<u>
            same = ${ base::<A>::<v>(3) + base::<A>::<u>(4) == base::<A>::<u>(64) }
            five = ${ "\\{<k>(1, 1)}" }
            """;

    /**
     * Number of generated file sets with conditions.
     */
    private static final int CONDITIONAL = 100;

    /**
     * Most such sets to generate for that number.
     */
    private static final int CONDITIONAL_ATTEMPTS = 4_000;

    /**
     * The symbols that an application may define, as every combination of them.
     */
    private static final List<Set<String>> SYMBOLS = List.of(Set.of(), Set.of("P"), Set.of("Q"), Set.of("P", "Q"));

    /**
     * Openings of a condition; the empty one stands for none.
     */
    private static final List<String> CONDITIONS = List.of("", "", "", "#ifdef P\n", "#ifndef P\n", "#ifdef Q\n",
            "#ifndef Q\n");

    /**
     * Names of the generated files with conditions, few enough that they often meet.
     */
    private static final List<String> FEW = List.of("ab", "cd", "ef", "gh");

    /**
     * What an included file with conditions holds, one part per condition.
     */
    private static final List<String> INCLUDED = List.of("script { pub fn <a>() -> int { 1 } }\n",
            "script { pub fn <b>() -> int { 2 } }\n", "own = ${ <f>() }\n");

    /**
     * Ways to include one of the two files, which declare the same module.
     */
    private static final List<String> INCLUDES = List.of("#include 'one.xini'\n",
            "#ifdef P\n#include 'one.xini'\n#else\n#include 'two.xini'\n#endif\n",
            "#ifndef Q\n#include 'two.xini'\n#endif\n#ifdef Q\n#include 'one.xini'\n#endif\n",
            "#ifdef P\n#include 'two.xini'\n#endif\n");

    /**
     * What the including file with conditions holds, one part per condition.
     */
    private static final List<String> INCLUDING = List.of("script { use base::<a>; }\n",
            "script { fn <c>() -> int { 3 } }\n", "script { fn <d>() -> int { 4 } }\n", "one = ${ <e>() }\n",
            "two = ${ base::<f>() }\n", "three = ${ <g>() * 2 }\n");

    /**
     * The workspaces.
     */
    @TempDir
    private Path folder;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a rename keeps every value, or it is refused")
    void keepsEveryValue() throws IOException {
        final List<String> wrong = new ArrayList<>();
        final List<String> refusals = new ArrayList<>();
        int pairs = 0;
        int renamed = 0;
        int inTheWay = 0;
        String unusable = "";
        for (int seed = 0; seed < ATTEMPTS && pairs < PAIRS; seed++) {
            final Random random = new Random(seed);
            final Map<String, String> names = names(random);
            final Map<String, List<Integer>> places = new TreeMap<>();
            final Map<String, String> texts = Map.of("base.xini", fill(BASE, names, "base.xini", places),
                    "root.xini", fill(ROOT, names, "root.xini", places));
            final String values = values(texts);
            if (!values.startsWith("[]")) {
                unusable = "seed " + seed + ' ' + load(texts).diagnostics() + '\n' + texts;
                continue;
            }
            pairs++;
            final Path workspace = Files.createDirectory(this.folder.resolve("pair" + seed));
            for (final Map.Entry<String, String> text : texts.entrySet()) {
                Files.writeString(workspace.resolve(text.getKey()), text.getValue());
            }
            try (EditorServer server = EditorServer.open(workspace)) {
                for (final Map.Entry<String, List<Integer>> file : places.entrySet()) {
                    final String text = texts.get(file.getKey());
                    server.show(file.getKey(), text);
                    for (final int place : file.getValue()) {
                        final List<String> stock = Character.isUpperCase(text.charAt(place)) ? LARGE : SMALL;
                        for (final String name : List.of(stock == LARGE ? "Fresh" : "fresh",
                                stock.get(random.nextInt(stock.size())))) {
                            final EditorServer.Renaming answer = server.rename(file.getKey(), text, place, name);
                            final String label = "seed " + seed + ' ' + file.getKey() + ' '
                                    + text.substring(place, place + 2) + '@' + place + " -> " + name;
                            if (answer.refusal() != null) {
                                inTheWay++;
                                if (name.equalsIgnoreCase("fresh")) {
                                    refusals.add(label + ": " + answer.refusal());
                                }
                                continue;
                            }
                            renamed++;
                            final String after = values(answer.applied(texts));
                            if (!after.equals(values)) {
                                wrong.add(label + ": " + values + " became " + after);
                            }
                        }
                    }
                }
            }
        }
        assertThat(wrong).as("renames that change a value").isEmpty();
        assertThat(refusals).as("refused new names that nothing else has").isEmpty();
        assertThat(pairs).as("generated pairs, the last one that does not load is %s", unusable).isEqualTo(PAIRS);
        assertThat(renamed).as("renames").isGreaterThan(1_000);
        assertThat(inTheWay).as("names in the way").isGreaterThan(100);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("with conditions a rename keeps every value under every combination of symbols, or it is refused")
    void keepsEveryValueUnderConditions() throws IOException {
        final List<String> wrong = new ArrayList<>();
        int sets = 0;
        int renamed = 0;
        int inTheWay = 0;
        for (int seed = 0; seed < CONDITIONAL_ATTEMPTS && sets < CONDITIONAL; seed++) {
            final Random random = new Random(seed);
            final Map<String, List<Integer>> places = new TreeMap<>();
            final Map<String, String> texts = new TreeMap<>();
            final Map<String, String> names = few(random);
            for (final String file : List.of("one.xini", "two.xini", "root.xini")) {
                final boolean root = file.equals("root.xini");
                texts.put(file, fill("#xini 1\n#scripts allow\n" + (root
                        ? INCLUDES.get(random.nextInt(INCLUDES.size())) + conditional(INCLUDING, random)
                        + "always = 0\n"
                        : "#module base\n" + conditional(INCLUDED, random)), names, file, places));
            }
            final List<String> values = everyValue(texts);
            // the editor defines no symbol, and a set that loads in one way only shows nothing
            if (!values.getFirst().contains("=") || values.stream().filter(value -> value.contains("="))
                    .distinct().count() < 2) {
                continue;
            }
            sets++;
            final Path workspace = Files.createDirectory(this.folder.resolve("set" + seed));
            for (final Map.Entry<String, String> text : texts.entrySet()) {
                Files.writeString(workspace.resolve(text.getKey()), text.getValue());
            }
            try (EditorServer server = EditorServer.open(workspace)) {
                for (final Map.Entry<String, List<Integer>> file : places.entrySet()) {
                    final String text = texts.get(file.getKey());
                    server.show(file.getKey(), text);
                    for (final int place : file.getValue()) {
                        for (final String name : List.of("fresh", FEW.get(random.nextInt(FEW.size())))) {
                            final EditorServer.Renaming answer = server.rename(file.getKey(), text, place, name);
                            if (answer.refusal() != null) {
                                inTheWay++;
                                continue;
                            }
                            renamed++;
                            final List<String> after = everyValue(answer.applied(texts));
                            for (int symbols = 0; symbols < SYMBOLS.size(); symbols++) {
                                if (values.get(symbols).contains("=")
                                        && !values.get(symbols).equals(after.get(symbols))) {
                                    wrong.add("seed " + seed + ' ' + file.getKey() + ' '
                                            + text.substring(place, place + 2) + '@' + place + " -> " + name + " with "
                                            + SYMBOLS.get(symbols) + ": " + values.get(symbols) + " became "
                                            + after.get(symbols) + '\n' + texts);
                                }
                            }
                        }
                    }
                }
            }
        }
        assertThat(wrong).as("renames that change a value").isEmpty();
        assertThat(sets).as("generated sets").isEqualTo(CONDITIONAL);
        assertThat(renamed).as("renames").isGreaterThan(50);
        assertThat(inTheWay).as("refused renames").isGreaterThan(50);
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
     * Draws a name for every slot of a set with conditions. A called name is one that some part declares.
     *
     * @param random the source of the choice
     * @return the names by slot
     */
    @NotNull
    private static Map<String, String> few(@NotNull final Random random) {
        final List<String> module = new ArrayList<>(FEW);
        Collections.shuffle(module, random);
        final List<String> own = new ArrayList<>(FEW);
        Collections.shuffle(own, random);
        final List<String> known = List.of(module.get(0), own.get(0), own.get(1));
        return Map.of("a", module.get(0), "b", module.get(1), "c", own.get(0), "d", own.get(1),
                "e", known.get(random.nextInt(known.size())), "f", module.get(random.nextInt(2)),
                "g", known.get(random.nextInt(known.size())));
    }

    /**
     * Loads the files with conditions once for every combination of symbols.
     *
     * @param texts the texts by file
     * @return what {@link #describe(XiniLoadResult)} says, in the order of the combinations
     */
    @NotNull
    private static List<String> everyValue(@NotNull final Map<String, String> texts) {
        final List<String> values = new ArrayList<>();
        for (final Set<String> symbols : SYMBOLS) {
            final XiniMemoryFiles files = XiniMemoryFiles.create().put("one.xini", texts.get("one.xini"))
                    .put("two.xini", texts.get("two.xini"));
            XiniLoader.Builder loader = Xini.loader().files(files).scripts(ScriptMode.ALLOW);
            for (final String symbol : symbols) {
                loader = loader.define(symbol);
            }
            values.add(describe(loader.build().tryLoad(XiniSource.text("root.xini", texts.get("root.xini")))));
        }
        return values;
    }

    /**
     * Draws a name for every slot.
     *
     * @param random the source of the choice
     * @return the names by slot
     */
    @NotNull
    private static Map<String, String> names(@NotNull final Random random) {
        final Map<String, String> names = new TreeMap<>();
        for (char slot = 'a'; slot <= 'z'; slot++) {
            names.put(String.valueOf(slot), SMALL.get(random.nextInt(SMALL.size())));
        }
        for (char slot = 'A'; slot <= 'Z'; slot++) {
            names.put(String.valueOf(slot), LARGE.get(random.nextInt(LARGE.size())));
        }
        for (final String apart : APART) {
            final List<String> stock = new ArrayList<>(Character.isUpperCase(apart.charAt(0)) ? LARGE : SMALL);
            Collections.shuffle(stock, random);
            for (int index = 0; index < apart.length(); index++) {
                names.put(apart.substring(index, index + 1), stock.get(index));
            }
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
            offsets.add(text.length());
            text.append(names.get(slot.group(1)));
        }
        slot.appendTail(text);
        places.put(file, offsets);
        return text.toString();
    }

    /**
     * Loads the files and runs their scripts.
     *
     * @param texts the texts by file
     * @return the codes of the messages, then the keys with their values
     */
    @NotNull
    private static String values(@NotNull final Map<String, String> texts) {
        return describe(load(texts));
    }

    /**
     * Describes a result by what an application gets.
     *
     * @param result the result
     * @return the codes of the messages, then the keys with their values
     */
    @NotNull
    private static String describe(@NotNull final XiniLoadResult result) {
        final XiniConfig config = result.configOrNull();
        final StringBuilder text = new StringBuilder().append(result.codes());
        if (config != null) {
            for (final String key : config.keys()) {
                text.append(' ').append(key).append('=').append(key.equals("four")
                        // a quantity is given back as it is written, with the names of its units
                        ? config.getString(key).replaceAll("[a-z]+", "_") : config.getString(key));
            }
        }
        return text.toString();
    }

    /**
     * Loads the files.
     *
     * @param texts the texts by file
     * @return the result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final Map<String, String> texts) {
        return Xini.loader()
                .files(XiniMemoryFiles.create().put("base.xini", texts.get("base.xini")))
                .scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("root.xini", texts.get("root.xini")));
    }
}
