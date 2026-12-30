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
package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Walks the directive words, the symbol names and the {@code override} words of the conformance files and requires a
 * hover on each, or a reason why it has none.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 240, unit = TimeUnit.SECONDS)
final class DirectiveWordSweepTest {

    /**
     * Words without a hover, by the kind of the node and the word, with the reason.
     */
    private static final Map<String, String> REASONS = Map.of(
            "REGION_DIRECTIVE keyword", "a region only groups lines for an editor to fold",
            "ENDREGION_DIRECTIVE keyword", "a region only groups lines for an editor to fold",
            "ERROR_DIRECTIVE keyword", "the diagnostic of the line shows what the directive says",
            "WARNING_DIRECTIVE keyword", "the diagnostic of the line shows what the directive says",
            "RESERVED_DIRECTIVE keyword",
            "the diagnostic of the line says that the name is reserved, or that XINI has no such directive");

    /**
     * Cases whose file is refused as a whole, so that no word of it is answered: a language version this build does
     * not read, and a value nested past the limit.
     */
    private static final List<String> REFUSED = List.of("xini0001/", "xini0040/", "version-1-4/", "version-1-9/",
            "version-2-cr/", "version-2-crlf/", "version-2/", "version-9999/");

    /**
     * Case whose symbols have names that are not allowed. The diagnostic of the line says so in place of a hover; the
     * directives around them are answered.
     */
    private static final String INVALID_NAMES = "invalid-symbol-name/";

    @Test
    @DisplayName("every directive word, symbol and override word of the corpus has a hover or a reason")
    void everyWordAnswers() throws IOException {
        final Map<String, List<String>> missing = new TreeMap<>();
        int asked = 0;
        Path project = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(project.resolve("xini-conformance"))) {
            project = project.getParent();
            assertThat(project).as("directory above the modules").isNotNull();
        }
        final List<Path> files;
        try (Stream<Path> walked = Files.walk(project.resolve("xini-conformance/src/test/resources/conformance"))) {
            files = walked.filter(file -> file.toString().endsWith(".xini") && Files.isRegularFile(file))
                    .sorted().toList();
        }
        for (final Path file : files) {
            final String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            if (!text.startsWith("#xini") || text.length() > 4_000) {
                continue;
            }
            asked += this.walk(file, text, missing);
        }
        assertThat(asked).as("words asked").isGreaterThan(500);
        missing.keySet().removeAll(REASONS.keySet());
        missing.values().forEach(places -> places.removeIf(place -> REFUSED.stream().anyMatch(place::startsWith)));
        missing.getOrDefault("SYMBOL_REF name", List.of()).removeIf(place -> place.startsWith(INVALID_NAMES));
        missing.values().removeIf(List::isEmpty);
        assertThat(missing).isEmpty();
    }

    /**
     * Asks for the hover of every word of interest of one file.
     *
     * @param file the file
     * @param text its text
     * @param missing receives the places without an answer by kind
     * @return the number of words asked
     * @throws IOException if a sibling cannot be read
     */
    private int walk(@NotNull final Path file, @NotNull final String text,
                     @NotNull final Map<String, List<String>> missing) throws IOException {
        final MapFileLoader loader = new MapFileLoader();
        try (Stream<Path> siblings = Files.list(file.getParent())) {
            for (final Path sibling : siblings.filter(Files::isRegularFile).toList()) {
                if (!sibling.equals(file) && Files.size(sibling) < 100_000) {
                    loader.put("file:///w/" + sibling.getFileName(),
                            new String(Files.readAllBytes(sibling), StandardCharsets.UTF_8));
                }
            }
        }
        final Map<Integer, String> words = new TreeMap<>();
        final LanguageFeatures probing = XiniLanguageFeatures.builder(XiniParseOptions.defaults())
                .documentHighlights((context, _) -> {
                    try (NavigationLoad load = NavigationLoad.open(context)) {
                        final XiniDocument document =
                                load == null ? null : load.load().graph().find(load.document());
                        if (document != null) {
                            words(document.syntax().root(), words);
                        }
                    }
                    return List.of();
                })
                .build();
        final String root = "file:///w/" + file.getFileName();
        try (XiniAnalysis probe = XiniAnalysis.open(root, text, probing, LibraryDocuments.over(loader))) {
            probe.analysis().documentHighlights(new FilePosition(probe.file(), 0), Cancellation.none());
        }
        try (XiniAnalysis fixture = XiniAnalysis.open(root, text, XiniLanguageFeatures.create(),
                LibraryDocuments.over(loader))) {
            words.forEach((offset, kind) -> {
                if (fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none()) == null) {
                    missing.computeIfAbsent(kind, _ -> new ArrayList<>())
                            .add(file.getParent().getFileName() + "/" + file.getFileName() + " at " + offset + " "
                                    + text.substring(offset, Math.min(text.length(), offset + 20)).replace('\n', ' '));
                }
            });
        }
        return words.size();
    }

    /**
     * Collects the words of interest of a tree.
     *
     * @param root the root of the syntax
     * @param words receives the kind of each word by its start
     */
    private static void words(@NotNull final SyntaxNode root, @NotNull final Map<Integer, String> words) {
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>(List.of(root));
        while (!open.isEmpty()) {
            final SyntaxNode node = open.pop();
            final String kind = XiniKind.of(node.kind()).name();
            final boolean directive = kind.endsWith("_DIRECTIVE");
            boolean first = true;
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    open.push(child);
                    continue;
                }
                final SyntaxToken token = (SyntaxToken) element;
                final XiniKind type = XiniKind.of(token.kind());
                final String text = token.text();
                if (text.isBlank()) {
                    continue;
                }
                if (directive && first) {
                    words.put(token.range().start(), kind + " keyword");
                } else if ((directive || kind.equals("SYMBOL_REF")) && type == XiniKind.IDENT) {
                    words.put(token.range().start(), kind + " name");
                } else if (kind.equals("MODIFIER") && text.equals("override")) {
                    words.put(token.range().start(), "override");
                }
                first = false;
            }
        }
    }
}
