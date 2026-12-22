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

import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.cli.XiniMain;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sweeps broken files in which something left open before a {@code secret} modifier swallows it.
 *
 * <p>Each file is one combination of an opener, a modifier, a value holding the marker and a closer. The marker must
 * not appear in any view of the diagnostics: the library, the command line and the editor analysis.
 *
 * @author Erik Pförtner
 * @since 0.1.1
 */
class SwallowedSecretSweepTest {

    /**
     * Name of the root in every load.
     */
    private static final String ROOT = "input.xini";

    /**
     * Name of the included file in the include sweep.
     */
    private static final String INCLUDED = "part";

    /**
     * Text placed before the modifier, by name. The first one opens nothing and is the comparison.
     */
    private static final Map<String, String> OPENERS = openers();

    /**
     * Modifier runs a reader takes for {@code secret}: written, misspelled, behind another word or modifier, behind
     * {@code @}, and in full-width letters.
     */
    private static final List<String> MODIFIERS =
            List.of("secret", "secert", "SECRET", "Sercet", "required secret", "requierd secert", "ecert",
                    "secrt", "@secrt", "deprecated(\"don't\") secrt", "deprecated(\"a \\\"b\") secrt",
                    "\uFF53\uFF45\uFF43\uFF52\uFF45\uFF54");

    /**
     * Files with a misspelled {@code secret} away from the start of a line, behind {@code @} or behind an argument,
     * swallowed by a block left open or written as they are; {@code @} stands for the marker.
     */
    private static final List<String> SHAPES = List.of(
            "@secrt key = \"@\"\n",
            "@sensitive password = \"@\"\n",
            "#if NOPE\n@secrt key = \"@\"\n#endif\n",
            "#if NOPE\n@sensitive password = \"@\"\n#endif\n",
            "note = \"\"\"\nhello\n@secrt key = \"\"\"\n@\n\"\"\"\n",
            "note = \"\"\"\ndeprecated(\"don't\") secrt key = \"\"\"\n@\n\"\"\"\n",
            "note = \"\"\"\ndeprecated(\"a \\\"b\") secrt key = \"\"\"\n@\n\"\"\"\n",
            "n = \"\"\" secrt key = \"\"\"\n@\n\"\"\"\n",
            "note = \"\"\"\nhello\u2028secrt key = \"\"\"\n@\n\"\"\"\n",
            "note = \"\"\"\n[secrt db]\npw = \"\"\"\n@\n\"\"\"\n",
            "key: secrt = \"@\"\n",
            "socket key: imt = \"@\"\n",
            "m = { a = 1, secrt k: imt = \"@\" }\n");

    /**
     * Files that fail to load and in which the letters of a written {@code secret}, or of a misspelled one, are glued
     * to what follows or cut apart by characters a reader does not see; {@code @} stands for the marker.
     */
    private static final List<String> CUTS = List.of(
            utf16("secret=\"@\"\n", StandardCharsets.UTF_16LE),
            utf16("secret=\"@\"\n", StandardCharsets.UTF_16BE),
            utf16("secret password = \"@\"\n", StandardCharsets.UTF_16LE),
            utf16("secret password = \"@\"\n", StandardCharsets.UTF_16BE),
            utf16("#xini 1\nsecret password = \"@\"\n", StandardCharsets.UTF_16LE),
            utf16("#xini 1\nsecret password = \"@\"\n", StandardCharsets.UTF_16BE),
            "#xini 1\nsecret\u200Bpassword = \"@\"\n",
            "#xini 1\nsecrt\u200Bpassword = \"@\"\n",
            "#xini 1\nsecret\u00ADpassword = \"@\"\n",
            "#xini 1\nsecret\u0001password = \"@\"\n",
            "#xini 1\nsecret\u007Fpassword = \"@\"\n",
            "#xini 1\nsec\u0000ret password = \"@\"\n",
            "#xini 1\nsecret\u0301password = \"@\n",
            "#xini 1\ns\u0301e\u0301c\u0301ret password = \"@\"\n",
            "#xini 1\nsecret\u3164password = \"@\n",
            "#xini 1\nsecret\uFFFDpassword = \"@\"\n",
            "#xini 1\nsec\uFFFDret password = \"@\"\n",
            "#xini 1\ns\uFFFDc\uFFFDe\uFFFDret password = \"@\"\n",
            "#xini 1\n\u24E2\u24D4\u24D2\u24E1\u24D4\u24E3 password = \"@\"\n");

    /**
     * What a view may put between the letters of a text without changing what a reader makes of it: escapes of the
     * JSON form, names of characters in angle brackets and characters that show nothing.
     */
    private static final Pattern UNSEEN =
            Pattern.compile("\\\\u[0-9a-fA-F]{4}|<U\\+[0-9A-F]{4,6}>|["
                    + "\\x00-\\x1F\\x7F-\\x9F\\p{Cf}\\p{M}\\x{FFFD}\\x{2400}-\\x{243F}]");

    /**
     * Rest of the entry after its key.
     */
    private static final List<String> VALUES = List.of(
            " = @",
            " = \"@\"",
            " = \"@",
            " = '@'",
            " = '@",
            " = \"\"\"\n@\n\"\"\"",
            " = '''\n@\n'''",
            " = \"\"\"\n@",
            ": int = \"@\"",
            " = ${ \"@\" + }",
            " = ${ @",
            " = {@ = @",
            " = [@, @",
            " = \"\\q@\"",
            " = \"\"\"\n@ @ = @\n@: @ = \"@\n\"\"\"",
            " = \"\"\"\nport: @ = 5 # abc\"\"\"",
            ": imt = \"@\"",
            " @ @",
            "\n@ @");

    /**
     * Text placed after the entry.
     */
    private static final List<String> CLOSERS = List.of(
            "", "\"\"\"\n", "'''\n", "*/\n}\n", "}\n", "]\n", "\"\n", "x = \"\"\"\n\"\"\"\n[broken\n",
            "x: int = \"\"\"\n");

    /**
     * Builds the openers in their reported order.
     *
     * @return openers by name
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> openers() {
        final Map<String, String> openers = new LinkedHashMap<>();
        openers.put("nothing", "");
        openers.put("text block", "note = \"\"\"\nhello\n\n[db]\n");
        openers.put("typed text block", "note: int = \"\"\"\nhello\n");
        openers.put("text block on the line", "note = \"\"\" ");
        openers.put("raw block", "note = '''\nhello\n\n[db]\n");
        openers.put("typed raw block", "note: int = '''\nhello\n");
        openers.put("quoted", "note = \"hello ");
        openers.put("raw", "note = 'hello ");
        openers.put("bare value", "note: int = hello ");
        openers.put("template", "note = \"a ${ ");
        openers.put("expression", "note = ${ 1 +\n");
        openers.put("expression text", "note = ${ \"\n");
        openers.put("map", "note = {\n");
        openers.put("list", "note = [\n");
        openers.put("list text", "note = [\"\"\"\n");
        openers.put("header", "[db ");
        openers.put("header line", "[db\n");
        openers.put("quoted header", "[\"db ");
        openers.put("quoted key", "\"note ");
        openers.put("script", "script {\n");
        openers.put("script comment", "script {\n/* open\n");
        openers.put("script doc comment", "script {\n/** open\n");
        openers.put("script text", "script {\nlet a = \"\"\"\n");
        openers.put("script raw", "script {\nlet a = r#\"\n");
        openers.put("comment", "# ");
        openers.put("semicolon comment", "; ");
        openers.put("condition", "#if (A\n");
        openers.put("condition text", "#if A == \"");
        openers.put("inactive", "#if NOPE\n");
        openers.put("inactive text block", "#if NOPE\nnote = \"\"\"\n");
        openers.put("include", "#include 'a ");
        openers.put("define", "#define A \"");
        openers.put("warning", "#warning ");
        openers.put("error", "#error ");
        openers.put("joined word", "x.");
        openers.put("joined quote", "'x'");
        openers.put("control", "\u0001");
        openers.put("mark", "\uFEFF");
        return openers;
    }

    @Test
    @DisplayName("a failed load of a broken file shows no value of a swallowed secret in the library")
    void libraryShowsNoSwallowedSecret() {
        final Map<String, String> leaks = new TreeMap<>();
        int shown = 0;
        for (final Case item : cases()) {
            final XiniLoadResult result = load(item.text());
            shown += fails(result) ? 1 : 0;
            if (fails(result) && diagnosticsLeak(result)) {
                leaks.putIfAbsent(item.group(), item.name() + " " + result.codes());
            }
        }
        assertThat(shown).as("failed loads").isGreaterThan(5_000);
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("every view of a failed load hides the value of a swallowed secret")
    void everyLibraryViewHidesASwallowedSecret() {
        final Map<String, String> leaks = new TreeMap<>();
        int failed = 0;
        for (final Case item : cases()) {
            if (!item.modifier().equals("secret") && !item.modifier().equals("requierd secert")) {
                continue;
            }
            final XiniSource source = XiniSource.memory(XiniMemoryFiles.create().put(ROOT, item.text()), ROOT);
            final XiniLoadResult result = Xini.tryLoad(source);
            if (result.hasErrors()) {
                failed++;
                final List<String> views = new ArrayList<>(SecretViews.leaks(SecretViews.MARKER, result));
                views.addAll(SecretViews.leaksOfLoad(SecretViews.MARKER, source));
                if (!views.isEmpty()) {
                    leaks.putIfAbsent(item.group(), item.name() + " " + views.getFirst());
                }
            }
        }
        assertThat(failed).as("failed loads").isGreaterThan(1_000);
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("an included XINI or INI file shows no value of a swallowed secret")
    void includedFileShowsNoSwallowedSecret() {
        final Map<String, String> leaks = new TreeMap<>();
        for (final String extension : List.of(".xini", ".ini")) {
            final String root = "#xini 1\n#include '" + INCLUDED + extension + "'\n";
            for (final Case item : cases()) {
                final String text = extension.equals(".ini") ? item.text().substring("#xini 1\n".length())
                        : item.text();
                final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(
                        XiniMemoryFiles.create().put(ROOT, root).put(INCLUDED + extension, text), ROOT));
                if (fails(result) && diagnosticsLeak(result)) {
                    leaks.putIfAbsent(extension + " " + item.group(), item.name() + " " + result.codes());
                }
            }
        }
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("the command line prints no value of a swallowed secret as text or as JSON")
    void commandLinePrintsNoSwallowedSecret(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, String> leaks = new TreeMap<>();
        int checked = 0;
        for (final Case item : cases()) {
            if (!item.modifier().equals("secret") || !fails(load(item.text()))) {
                continue;
            }
            checked++;
            Files.writeString(directory.resolve(ROOT), item.text());
            for (final String form : List.of("human", "json")) {
                final StringBuilder out = new StringBuilder();
                final StringBuilder err = new StringBuilder();
                XiniMain.run(List.of("check", "--diagnostic-format", form, ROOT), out, err, directory);
                final String text = out + "\n" + err;
                assertThat(text).as(form + " " + item.name()).contains("XINI");
                if (SecretViews.containsWindow(text, SecretViews.MARKER)) {
                    leaks.putIfAbsent(form + " " + item.group(), item.name());
                }
            }
        }
        assertThat(checked).as("checked files").isGreaterThan(1_000);
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("the editor analysis publishes no value of a swallowed secret")
    void editorPublishesNoSwallowedSecret() {
        final Map<String, String> leaks = new TreeMap<>();
        for (final Case item : cases()) {
            if (!fails(load(item.text()))) {
                continue;
            }
            try (EditorHost host = EditorHost.open("file:///" + ROOT, item.text())) {
                for (final FileDiagnostic diagnostic : host.diagnostics()) {
                    if (SecretViews.containsWindow(texts(diagnostic), SecretViews.MARKER)) {
                        leaks.putIfAbsent(item.group(), item.name() + " " + diagnostic.diagnostic().code());
                    }
                }
            }
        }
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("a near miss anywhere in a failed load hides the value in every view")
    void nearMissAnywhereShowsSummaries(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> leaks = new ArrayList<>();
        for (final String shape : SHAPES) {
            final String text = "#xini 1\n" + shape.replaceAll("(?<![\\w])@(?![\\w])", SecretViews.MARKER);
            final XiniLoadResult result = load(text);
            assertThat(fails(result)).as(shape).isTrue();
            if (diagnosticsLeak(result)) {
                leaks.add("library " + escape(shape));
            }
            Files.writeString(directory.resolve(ROOT), text);
            for (final String form : List.of("human", "json")) {
                final StringBuilder out = new StringBuilder();
                final StringBuilder err = new StringBuilder();
                XiniMain.run(List.of("check", "--diagnostic-format", form, ROOT), out, err, directory);
                if (SecretViews.containsWindow(out + "\n" + err, SecretViews.MARKER)) {
                    leaks.add(form + " " + escape(shape));
                }
            }
            try (EditorHost host = EditorHost.open("file:///" + ROOT, text)) {
                if (host.diagnostics().stream()
                        .anyMatch(item -> SecretViews.containsWindow(texts(item), SecretViews.MARKER))) {
                    leaks.add("editor " + escape(shape));
                }
            }
        }
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("letters glued or cut apart by characters a reader does not see hide the value in every view")
    void cutWordsShowSummaries(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> leaks = new ArrayList<>();
        for (final String shape : CUTS) {
            final String spread = SecretViews.MARKER.replaceAll("(?<=.)(?=.)", "\u0000");
            final String text = shape.replace("\u0000@", "\u0000" + spread)
                    .replace("@", SecretViews.MARKER);
            final XiniLoadResult result = load(text);
            if (!fails(result)) {
                leaks.add("loads " + escape(shape));
            }
            if (diagnosticsLeak(result) || shows(result.render())) {
                leaks.add("library " + escape(shape));
            }
            Files.write(directory.resolve(ROOT), bytes(text));
            for (final String form : List.of("human", "json")) {
                final StringBuilder out = new StringBuilder();
                final StringBuilder err = new StringBuilder();
                XiniMain.run(List.of("check", "--diagnostic-format", form, ROOT), out, err, directory);
                if (shows(out + "\n" + err)) {
                    leaks.add(form + " " + escape(shape));
                }
            }
            try (EditorHost host = EditorHost.open("file:///" + ROOT, text)) {
                if (host.diagnostics().stream().anyMatch(item -> shows(texts(item)))) {
                    leaks.add("editor " + escape(shape));
                }
            }
        }
        assertThat(leaks).isEmpty();
    }

    /**
     * Reads the UTF-16 bytes of an ASCII text as UTF-8, as a load does with such a file without a byte order mark.
     * The marker stays a placeholder.
     *
     * @param text ASCII text
     * @param charset UTF-16 in one byte order
     * @return the text a load sees
     */
    @NotNull
    private static String utf16(@NotNull final String text, @NotNull final Charset charset) {
        return new String(text.getBytes(charset), StandardCharsets.UTF_8);
    }

    /**
     * Encodes a text as UTF-8, with one invalid byte for every replacement character.
     *
     * @param text file text
     * @return bytes of the file
     */
    private static byte @NotNull [] bytes(@NotNull final String text) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final String[] parts = text.split("\uFFFD", -1);
        for (int index = 0; index < parts.length; index++) {
            if (index > 0) {
                out.write(0xFF);
            }
            out.writeBytes(parts[index].getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    /**
     * Searches a view for the marker as a reader sees it.
     *
     * @param view text of a view
     * @return whether a window of the marker appears
     */
    private static boolean shows(@NotNull final String view) {
        return SecretViews.containsWindow(UNSEEN.matcher(view).replaceAll(""), SecretViews.MARKER);
    }

    @Test
    @DisplayName("a broken file with a word that is only similar keeps its full messages in every view")
    void similarWordsKeepFullMessages(@TempDir @NotNull final Path directory) throws IOException {
        for (final String line : List.of(
                "secure = true",
                "secure: bool = true",
                "secured = true",
                "socket = 1",
                "[socket]",
                "# secure connections only",
                "mode = \"secure connections\"",
                "client_secret = 1")) {
            final String text = "#xini 1\n" + line + "\nport: hunter2 = 5\n";
            final XiniLoadResult result = load(text);
            assertThat(result.codes()).as(line).containsExactly("XINI1100");
            assertThat(result.render()).as(line).contains("unknown type `hunter2`", "port: hunter2 = 5");

            Files.writeString(directory.resolve(ROOT), text);
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            XiniMain.run(List.of("check", "--diagnostic-format", "human", ROOT), out, err, directory);
            assertThat(out + "\n" + err).as(line).contains("unknown type `hunter2`", "port: hunter2 = 5");

            try (EditorHost host = EditorHost.open("file:///" + ROOT, text)) {
                assertThat(host.diagnostics()).as(line)
                        .anyMatch(item -> texts(item).contains("unknown type `hunter2`"));
            }
        }
    }

    @Test
    @DisplayName("positive control: the same files without a secret do show the marker")
    void filesWithoutASecretShowTheMarker() {
        int shown = 0;
        for (final Case item : cases()) {
            if (item.modifier().equals("secret")) {
                shown += diagnosticsLeak(load(item.text().replace("secret ", ""))) ? 1 : 0;
            }
        }
        assertThat(shown).isGreaterThan(1_000);
    }

    /**
     * Builds every combination.
     *
     * @return named files in a fixed order
     */
    @NotNull
    @Unmodifiable
    private static List<Case> cases() {
        final List<Case> cases = new ArrayList<>();
        for (final Map.Entry<String, String> opener : OPENERS.entrySet()) {
            for (final String modifier : MODIFIERS) {
                for (final String value : VALUES) {
                    for (final String closer : CLOSERS) {
                        final String text = "#xini 1\n" + opener.getValue() + modifier + " key"
                                + value.replace("@", SecretViews.MARKER) + "\n" + closer;
                        cases.add(new Case(opener.getKey(), modifier, escape(value) + " | " + escape(closer), text));
                    }
                }
            }
        }
        return List.copyOf(cases);
    }

    /**
     * Loads one text as the root, with scripts denied.
     *
     * @param text file text
     * @return result of the load
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.DENY)
                .tryLoad(XiniSource.memory(XiniMemoryFiles.create().put(ROOT, text), ROOT));
    }

    /**
     * Returns whether a load failed, or reports the copy of a problem in a branch not taken, which counts the same.
     *
     * @param result load result
     * @return whether its diagnostics must hide every value
     */
    private static boolean fails(@NotNull final XiniLoadResult result) {
        return result.hasErrors() || result.codes().contains("XINI1716");
    }

    /**
     * Writes a fragment on one line.
     *
     * @param fragment fragment of a generated file
     * @return fragment with visible line breaks
     */
    @NotNull
    private static String escape(@NotNull final String fragment) {
        return fragment.replace("\n", "\\n");
    }

    /**
     * Searches the rendering and the messages of a result, whether it failed or not.
     *
     * @param result load result
     * @return whether a window of the marker appears
     */
    private static boolean diagnosticsLeak(@NotNull final XiniLoadResult result) {
        if (SecretViews.containsWindow(result.render(), SecretViews.MARKER)) {
            return true;
        }
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            if (SecretViews.containsWindow(diagnostic.message() + "\n" + diagnostic.render(), SecretViews.MARKER)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Joins every text of one editor diagnostic.
     *
     * @param item editor diagnostic
     * @return message, label messages, notes and suggestions
     */
    @NotNull
    private static String texts(@NotNull final FileDiagnostic item) {
        final StringBuilder text = new StringBuilder(item.diagnostic().message().toPlainString());
        for (final Label label : item.diagnostic().labels()) {
            text.append('\n').append(label.message() == null ? "" : label.message().toPlainString());
        }
        for (final Note note : item.diagnostic().notes()) {
            text.append('\n').append(note.message().toPlainString());
        }
        return text.append('\n').append(item.diagnostic().suggestions()).toString();
    }

    /**
     * One generated file.
     *
     * @param opener name of the opener
     * @param modifier written modifiers
     * @param rest value and closer
     * @param text file text
     * @author Erik Pförtner
     * @since 0.1.1
     */
    private record Case(@NotNull String opener, @NotNull String modifier, @NotNull String rest,
                        @NotNull String text) {

        /**
         * Returns the group a leak is reported under.
         *
         * @return opener and modifier
         */
        @NotNull
        private String group() {
            return this.opener + " | " + this.modifier;
        }

        /**
         * Returns the full name of the combination.
         *
         * @return opener, modifier, value and closer
         */
        @NotNull
        private String name() {
            return this.group() + " | " + this.rest;
        }
    }
}
