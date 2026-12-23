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
        final XiniLoadResult result = load(texts);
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
