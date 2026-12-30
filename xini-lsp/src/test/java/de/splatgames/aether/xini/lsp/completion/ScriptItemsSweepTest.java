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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replaces names in the scripts of the conformance cases by what completion offers there, and expects that no error
 * about a name follows.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ScriptItemsSweepTest {

    /**
     * Folder of the documents in the analysed workspace.
     */
    private static final String FOLDER = "file:///w/";

    /**
     * Errors that say that a name is unknown or that it cannot be used at its place.
     */
    private static final Set<String> NAME_ERRORS = Set.of("XINI2201", "XINI2202", "XINI2204", "XINI2206", "XINI2208",
            "XINI2203", "XINI2209", "XINI2210", "XINI2211", "XINI2212", "XINI2311", "XINI2312", "XINI2317",
            "XINI2501", "XINI2502",
            "XINI2503", "XINI2504", "XINI2505", "XINI2513", "XINI2601", "XINI2602", "XINI2603", "XINI2604", "XINI2605",
            "XINI2609", "XINI2616", "XINI2618", "XINI2619");

    /**
     * The error of a wrong number of arguments. A function that was just written has none yet, so it says something
     * only about the name that stood at the place before.
     */
    private static final String ARGUMENTS = "XINI2305";

    /**
     * A name in a script.
     */
    private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");

    /**
     * Words of the grammar, whose place holds no name.
     */
    private static final Set<String> KEYWORDS = Set.of("let", "if", "else", "match", "for", "while", "loop", "in", "fn",
            "mut", "pub", "use", "struct", "enum", "impl", "const", "type", "extern", "return", "break", "continue",
            "as", "is");

    /**
     * Carets that each file is asked at.
     */
    private static final int CARETS = 10;

    /**
     * Items that are applied for each caret.
     */
    private static final int ITEMS = 5;

    /**
     * Places that the conformance cases hold too rarely: assigned values, patterns, functions as arguments, functions
     * in sections and a renamed function of the language beside a module that has its new name.
     */
    private static final Map<String, String> PLACES = Map.of(
            "places.xini", """
                    #xini 1.1
                    #include "cap.xini"
                    #scripts allow
                    script {
                        use xini.prelude::max as biggest;
                        struct Point { y: int, x: int }
                        enum Color { Red, Rgb(int, int, int) }
                        fn half(n: int) -> int { n / 2 }
                        fn same(n: int) -> bool { n == 0 }
                        fn add(a: int, b: int) -> int { a + b }
                        fn set() -> int {
                            let mut open = Point { x: 1, y: 2 };
                            let fixed = Point { x: 1, y: 2 };
                            let list = [fixed];
                            open.x = fixed.y;
                            let a = list[0].x;
                            let b = [1, 2].map(half).filter(same).len();
                            let c = [1, 2].fold(0, add);
                            biggest(a, b) + c
                        }
                        fn given(p: Point) -> int { let v = p.x; v }
                        fn kinds(c: Color?, o: int?) -> int {
                            if let Some(n) = o { return n; }
                            match c { Some(Color::Rgb(r, g, b)) => r, Some(Color::Red) => 0, None => 1 }
                        }
                    }
                    port: int = 1
                    [s]
                    x: int = 2
                    fn k(n: int) -> int = n + self.x + root.port
                    check positive = self.x > 0
                    """,
            "cap.xini", """
                    #xini 1.1
                    #module cap
                    #scripts allow
                    script {
                        pub fn biggest(a: int, b: int) -> int { a }
                    }
                    """);

    /**
     * Assignments into values that cannot change, which have no error of their own name until a field is chosen.
     */
    private static final List<String> ASSIGNED = List.of("fixed.<|> = 2;", "list[0].<|> = 2;", "p.<|> = 2;");

    @Test
    @DisplayName("every item at a place that cases hold rarely leaves no error about its name")
    void rarePlacesCheck() {
        final AtomicInteger applied = new AtomicInteger();
        final List<String> failures = Collections.synchronizedList(new ArrayList<>());
        sweep("places", "places.xini", PLACES, applied, failures, Integer.MAX_VALUE, Integer.MAX_VALUE);
        final String text = PLACES.get("places.xini");
        final MapFileLoader disk = new MapFileLoader().put(FOLDER + "cap.xini", PLACES.get("cap.xini"));
        for (final String assigned : ASSIGNED) {
            final String marked = text.replace("let v = p.x; v", "let fixed = p; let list = [p]; " + assigned + " 1");
            final String opened = marked.replace("<|>", "");
            try (XiniAnalysis fixture = XiniAnalysis.open(FOLDER + "places.xini", opened,
                    XiniLanguageFeatures.create(), disk)) {
                final CompletionList list = XiniCompletionTest.complete(fixture, marked.indexOf("<|>"));
                for (final CompletionItem item : list.items()) {
                    applied.incrementAndGet();
                    final Set<String> errors = errorsAfter(FOLDER + "places.xini", opened, list, item, disk, false);
                    if (!errors.isEmpty()) {
                        failures.add(assigned + " with " + item.label() + ": " + errors);
                    }
                }
            }
        }
        assertThat(failures).isEmpty();
        assertThat(applied.get()).as("applied items").isGreaterThan(200);
    }

    @Test
    @DisplayName("an accepted item never leads to an error about its name")
    void acceptedItemsCheck() throws IOException {
        final Map<Path, Map<String, String>> folders = new HashMap<>();
        try (Stream<Path> files = Files.walk(cases())) {
            for (final Path file : files.filter(path -> path.toString().endsWith(".xini")).sorted().toList()) {
                folders.computeIfAbsent(file.getParent(), _ -> new HashMap<>()).put(file.getFileName().toString(),
                        new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            }
        }
        final AtomicInteger applied = new AtomicInteger();
        final List<String> failures = Collections.synchronizedList(new ArrayList<>());
        // each document has an analysis of its own, so the documents do not wait for each other
        folders.entrySet().parallelStream().forEach(folder -> {
            for (final String name : folder.getValue().keySet()) {
                sweep(folder.getKey().getFileName() + "/" + name, name, folder.getValue(), applied, failures, CARETS,
                        ITEMS);
            }
        });
        assertThat(failures).isEmpty();
        assertThat(applied.get()).as("applied items").isGreaterThan(2_000);
    }

    /**
     * Applies items at some carets of one file.
     *
     * @param label the file as a failure names it
     * @param name the name of the file
     * @param files the files of its folder
     * @param applied counts the applied items
     * @param failures receives the items that led to an error
     * @param most the number of carets that are asked
     * @param each the number of items that are applied for each
     */
    private static void sweep(@NotNull final String label, @NotNull final String name,
                              @NotNull final Map<String, String> files, @NotNull final AtomicInteger applied,
                              @NotNull final List<String> failures, final int most, final int each) {
        final String text = files.get(name);
        final MapFileLoader disk = new MapFileLoader();
        files.forEach((other, content) -> disk.put(FOLDER + other, content));
        try (XiniAnalysis fixture = XiniAnalysis.open(FOLDER + name, text, XiniLanguageFeatures.create(), disk)) {
            if (!text.contains("#scripts allow") || !nameErrors(fixture, 0, text.length()).isEmpty()) {
                return;
            }
            final Random random = new Random(label.hashCode());
            final List<Integer> carets = new ArrayList<>();
            final Map<Integer, String> written = new HashMap<>();
            final Matcher names = NAME.matcher(text);
            while (names.find()) {
                if (!KEYWORDS.contains(names.group())) {
                    carets.add(names.end());
                    written.put(names.end(), names.group());
                }
            }
            Collections.shuffle(carets, random);
            for (final int caret : carets.subList(0, Math.min(most, carets.size()))) {
                final CompletionList list = XiniCompletionTest.complete(fixture, caret);
                final List<CompletionItem> items = new ArrayList<>(list.items());
                // these go on behind the caret, so they mean nothing on their own yet
                items.removeIf(item -> item.kind() == CompletionKind.KEYWORD || item.kind() == CompletionKind.MODULE
                        || item.insertText() != null && item.insertText().endsWith("<"));
                Collections.shuffle(items, random);
                final List<CompletionItem> asked = new ArrayList<>(items.subList(0, Math.min(each, items.size())));
                // the name that stood here is right here, so writing it again must be right too
                final List<CompletionItem> same = items.stream()
                        .filter(item -> item.label().equals(written.get(caret))).toList();
                same.stream().filter(item -> !asked.contains(item)).forEach(asked::add);
                for (final CompletionItem item : asked) {
                    final Set<String> errors = errorsAfter(FOLDER + name, text, list, item, disk, same.contains(item));
                    applied.incrementAndGet();
                    if (!errors.isEmpty()) {
                        failures.add(label + " at " + caret + " `" + context(text, caret) + "` with "
                                + item.label() + ": " + errors);
                    }
                }
                retype(label, FOLDER + name, text, caret, written.get(caret), disk, applied, failures);
            }
        }
    }

    /**
     * Cuts the name at a caret down to its start, as if it were being typed, and expects that the item of the whole
     * name writes it back without an error.
     *
     * @param label the file as a failure names it
     * @param uri the address of the file
     * @param text its text
     * @param caret the end of the name
     * @param name the name
     * @param disk the other files
     * @param applied counts the applied items
     * @param failures receives the items that led to an error
     */
    private static void retype(@NotNull final String label, @NotNull final String uri, @NotNull final String text,
                               final int caret, @NotNull final String name, @NotNull final MapFileLoader disk,
                               @NotNull final AtomicInteger applied, @NotNull final List<String> failures) {
        final int typed = caret - name.length() + Math.min(2, name.length());
        final String cut = text.substring(0, typed) + text.substring(caret);
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, cut, XiniLanguageFeatures.create(), disk)) {
            final CompletionList list = XiniCompletionTest.complete(fixture, typed);
            for (final CompletionItem item : list.items()) {
                if (!item.label().equals(name) || item.kind() == CompletionKind.KEYWORD
                        || item.kind() == CompletionKind.MODULE) {
                    continue;
                }
                applied.incrementAndGet();
                final Set<String> errors = errorsAfter(uri, cut, list, item, disk, true);
                if (!errors.isEmpty()) {
                    failures.add(label + " retyped at " + caret + " `" + context(text, caret) + "`: " + errors);
                }
            }
        }
    }

    /**
     * Writes what stands in front of a caret on one line.
     *
     * @param text the text
     * @param caret the caret
     * @return the last characters in front of it
     */
    @NotNull
    private static String context(@NotNull final String text, final int caret) {
        return text.substring(Math.max(0, caret - 30), caret).replace("\n", "|");
    }

    /**
     * Applies an item and lists the errors on the text that it wrote, additional edits included. What stands behind
     * the replaced name was written for that name, so an error there says nothing about the item. Type arguments that
     * the user still has to write are filled in.
     *
     * @param uri the address of the file
     * @param text its text
     * @param list the offered list
     * @param item the item
     * @param disk the other files
     * @param arguments whether a wrong number of arguments counts too
     * @return the codes and messages of the errors about a name
     */
    @NotNull
    static @Unmodifiable Set<String> errorsAfter(@NotNull final String uri, @NotNull final String text,
                                                 @NotNull final CompletionList list, @NotNull final CompletionItem item,
                                                 @NotNull final MapFileLoader disk, final boolean arguments) {
        final String changed = ScriptCompletionTest.apply(text, list, item);
        final int end = changed.length() - (text.length() - list.range().end());
        final int start = end - Objects.requireNonNullElse(item.insertText(), item.label()).length();
        final String filled = changed.substring(0, end).replace("<>()", "<int>()") + changed.substring(end);
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, filled, XiniLanguageFeatures.create(), disk)) {
            final Set<String> errors = new TreeSet<>(nameErrors(fixture, start, end));
            int moved = 0;
            for (final TextReplacement edit : item.additionalEdits().stream()
                    .sorted(Comparator.comparingInt((TextReplacement edit) -> edit.range().start())).toList()) {
                final int at = edit.range().start() + moved;
                errors.addAll(nameErrors(fixture, at, at + edit.newText().length()));
                moved += edit.newText().length() - edit.range().length();
            }
            if (!arguments) {
                errors.removeIf(error -> error.startsWith(ARGUMENTS));
            }
            return errors;
        }
    }

    /**
     * Lists the errors about a name that touch a part of a file.
     *
     * @param fixture the open file
     * @param start the start of the part
     * @param end the end of the part
     * @return their codes and messages
     */
    @NotNull
    private static @Unmodifiable Set<String> nameErrors(@NotNull final XiniAnalysis fixture, final int start,
                                                        final int end) {
        final Set<String> errors = new TreeSet<>();
        fixture.analysis().diagnostics(fixture.file(), Cancellation.none()).stream()
                .map(item -> item.diagnostic())
                .filter(error -> error.severity() == Severity.ERROR
                        && (NAME_ERRORS.contains(error.code().id()) || ARGUMENTS.equals(error.code().id())))
                .filter(error -> error.anchorSpan() == null
                        || error.anchorSpan().start() < end && error.anchorSpan().end() > start)
                .forEach(error -> errors.add(error.code().id() + " " + error.message().toPlainString()));
        return errors;
    }

    /**
     * Finds the folder of the conformance cases for scripts.
     *
     * @return the folder
     */
    @NotNull
    private static Path cases() {
        Path directory = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(directory.resolve("xini-conformance"))) {
            directory = directory.getParent();
            assertThat(directory).as("directory above the modules").isNotNull();
        }
        return directory.resolve("xini-conformance/src/test/resources/conformance/script");
    }
}
