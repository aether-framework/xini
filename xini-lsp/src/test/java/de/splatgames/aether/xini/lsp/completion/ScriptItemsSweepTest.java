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
            "XINI2209", "XINI2210", "XINI2211", "XINI2212", "XINI2311", "XINI2312", "XINI2317", "XINI2501", "XINI2502",
            "XINI2503", "XINI2504", "XINI2505", "XINI2513", "XINI2601", "XINI2602", "XINI2603", "XINI2604", "XINI2605",
            "XINI2609", "XINI2616", "XINI2618", "XINI2619");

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
                sweep(folder.getKey().getFileName() + "/" + name, name, folder.getValue(), applied, failures);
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
     */
    private static void sweep(@NotNull final String label, @NotNull final String name,
                              @NotNull final Map<String, String> files, @NotNull final AtomicInteger applied,
                              @NotNull final List<String> failures) {
        final String text = files.get(name);
        final MapFileLoader disk = new MapFileLoader();
        files.forEach((other, content) -> disk.put(FOLDER + other, content));
        try (XiniAnalysis fixture = XiniAnalysis.open(FOLDER + name, text, XiniLanguageFeatures.create(), disk)) {
            if (!text.contains("#scripts allow") || !nameErrors(fixture, 0, text.length()).isEmpty()) {
                return;
            }
            final Random random = new Random(label.hashCode());
            final List<Integer> carets = new ArrayList<>();
            final Matcher names = NAME.matcher(text);
            while (names.find()) {
                if (!KEYWORDS.contains(names.group())) {
                    carets.add(names.end());
                }
            }
            Collections.shuffle(carets, random);
            for (final int caret : carets.subList(0, Math.min(CARETS, carets.size()))) {
                final CompletionList list = XiniCompletionTest.complete(fixture, caret);
                final List<CompletionItem> items = new ArrayList<>(list.items());
                // these go on behind the caret, so they mean nothing on their own yet
                items.removeIf(item -> item.kind() == CompletionKind.KEYWORD || item.kind() == CompletionKind.MODULE
                        || item.insertText() != null && item.insertText().endsWith("<"));
                Collections.shuffle(items, random);
                for (final CompletionItem item : items.subList(0, Math.min(ITEMS, items.size()))) {
                    final Set<String> errors = errorsAfter(FOLDER + name, text, list, item, disk);
                    applied.incrementAndGet();
                    if (!errors.isEmpty()) {
                        failures.add(label + " at " + caret + " `"
                                + text.substring(Math.max(0, caret - 30), caret).replace("\n", "|") + "` with "
                                + item.label() + ": " + errors);
                    }
                }
            }
        }
    }

    /**
     * Applies an item and lists the errors on the text that it wrote. What stands behind the replaced name was written
     * for that name, so an error there says nothing about the item. Type arguments that the user still has to write are
     * filled in.
     *
     * @param uri the address of the file
     * @param text its text
     * @param list the offered list
     * @param item the item
     * @param disk the other files
     * @return the codes and messages of the errors about a name
     */
    @NotNull
    static @Unmodifiable Set<String> errorsAfter(@NotNull final String uri, @NotNull final String text,
                                                 @NotNull final CompletionList list, @NotNull final CompletionItem item,
                                                 @NotNull final MapFileLoader disk) {
        final String changed = ScriptCompletionTest.apply(text, list, item);
        final int end = changed.length() - (text.length() - list.range().end());
        final int start = end - Objects.requireNonNullElse(item.insertText(), item.label()).length();
        final String filled = changed.substring(0, end).replace("<>()", "<int>()") + changed.substring(end);
        try (XiniAnalysis fixture = XiniAnalysis.open(uri, filled, XiniLanguageFeatures.create(), disk)) {
            return nameErrors(fixture, start, end);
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
                .filter(error -> error.severity() == Severity.ERROR && NAME_ERRORS.contains(error.code().id()))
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
