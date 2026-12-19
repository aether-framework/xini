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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Walks every identifier in the scripts of the conformance cases, of the examples and of a fixture with all forms of
 * a member name, and expects a token, a hover and, unless the name is a declaration itself, a definition.
 *
 * <p>Only documents without an error take part, because in them the checker resolves every name.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class ScriptNameSweepTest {

    /**
     * Folder of the documents in the analysed workspace.
     */
    private static final String FOLDER = "file:///w/";

    /**
     * Header of a case in a corpus file.
     */
    private static final Pattern CASE = Pattern.compile("(?m)^===\\n([^\\n]+)\\n(?::[^\\n]*\\n)*===\\n");

    /**
     * Units of the built-in quantities.
     */
    private static final Set<String> BUILT_IN_UNITS = Set.of("h", "min", "s", "ms", "us", "ns", "B", "KB", "MB", "GB",
            "TB", "PB", "KiB", "MiB", "GiB", "TiB", "PiB");

    /**
     * Modules in front of the functions of the application.
     */
    private static final Set<String> HOST_MODULES = Set.of("host", "clock", "random", "env");

    /**
     * Parts of the symbols that no document of the corpus defines itself.
     */
    private static final Set<String> SYMBOLS = Set.of("xini", "version", "os", "name", "family", "TOKEN", "OPEN",
            "ENV");

    /**
     * Every form in which a script writes the name of a field, a method or an associated function.
     */
    private static final String FORMS = """
            #xini 1.1
            #scripts allow
            script {
                enum Danger { Safe, Contested { hearts: int }, Deadly(string) }
                struct Point { x: int, y: int }
                struct Zone { name: string, at: Point, next: Point?, marks: List<Point>, size: (int, int) }
                impl Point {
                    fn of(x: int, y: int) -> Point { Point { x, y } }
                    fn plus(self, other: Point) -> Point { Point { x: self.x + other.x, y: self.y + other.y } }
                }
                impl Danger {
                    fn hearts(self) -> int { match self { Danger::Contested { hearts } => hearts, _ => 0 } }
                    fn renamed(self) -> int { match self { Danger::Contested { hearts: h } => h, _ => 0 } }
                }
                fn zone() -> Zone {
                    let mut zone = Zone { name: "a", at: Point::of(1, 2), next: None, marks: [], size: (1, 2) };
                    zone.at.x = 3;
                    zone.at.y += 4;
                    zone.marks.push(Point { x: 5, ..zone.at });
                    zone.marks[0].y = zone.size.0;
                    zone
                }
                fn read(z: Zone) -> string {
                    let Point { x, y: high } = z.at;
                    let next = (z.next ?? z.marks[0]).plus(z.at).x;
                    let all = z.marks.map(|p| p.x).sum() + next + x + high;
                    let danger = Danger::Contested { hearts: all };
                    let hearts = danger.hearts() + danger.renamed();
                    let other = Danger::Contested { hearts };
                    let sort = match other { Danger::Deadly(why) => why, _ => "" };
                    "\\{z.name} \\{z.at.x} \\{sort}"
                }
            }
            text: string = ${ read(zone()) }
            """;

    @Test
    @DisplayName("every name in the scripts of the corpus has a token, a hover and a definition")
    void everyNameAnswers() throws IOException {
        final Map<String, List<String>> missing = Collections.synchronizedMap(new TreeMap<>());
        final AtomicInteger asked = new AtomicInteger();
        final Path root = root();
        walk("forms", "forms.xini", Map.of("forms.xini", FORMS), missing, asked);
        assertThat(asked.get()).as("names of the fixture").isGreaterThan(100);
        final List<Runnable> walks = new ArrayList<>();
        for (final Path corpus : below(root.resolve("xini-conformance/src/test/resources/conformance/script"),
                ".corpus")) {
            if (corpus.toString().endsWith(".tokens.corpus") || corpus.toString().endsWith(".tree.corpus")) {
                continue;
            }
            final String text = read(corpus);
            final Matcher header = CASE.matcher(text);
            while (header.find()) {
                final int end = text.indexOf("\n---\n", header.end());
                if (end > 0 && text.substring(header.end(), end).contains("#scripts allow")) {
                    final String input = text.substring(header.end(), end) + "\n";
                    final String label = corpus.getFileName() + "#" + header.group(1);
                    walks.add(() -> walk(label, "a.xini", Map.of("a.xini", input), missing, asked));
                }
            }
        }
        for (final String folder : List.of("xini-conformance/src/test/resources/conformance/script",
                "xini-examples/src/test/resources/examples", "xini-examples/src/main/resources")) {
            final Map<Path, Map<String, String>> siblings = new HashMap<>();
            for (final Path file : below(root.resolve(folder), ".xini")) {
                siblings.computeIfAbsent(file.getParent(), _ -> new TreeMap<>())
                        .put(file.getFileName().toString(), read(file));
            }
            for (final Map.Entry<Path, Map<String, String>> files : siblings.entrySet()) {
                for (final String name : files.getValue().keySet()) {
                    walks.add(() -> walk(files.getKey().getFileName() + "/" + name, name, files.getValue(), missing,
                            asked));
                }
            }
        }
        // each document has an analysis of its own, so the documents do not wait for each other
        walks.parallelStream().forEach(Runnable::run);
        assertThat(asked.get()).as("names of all documents").isGreaterThan(2_000);
        final List<String> report = new ArrayList<>();
        missing.forEach((lacks, places) -> report.add("\n" + lacks + " " + places.size() + " times, such as "
                + String.join("\n    ", places.subList(0, Math.min(places.size(), 40)))));
        assertThat(report).isEmpty();
    }

    /**
     * Asks for every identifier that a script of one document writes.
     *
     * @param label name of the document in the report
     * @param open name of the document
     * @param files texts of the workspace by name
     * @param missing places without an answer, by what is missing
     * @param asked counter of the identifiers
     */
    private static void walk(@NotNull final String label, @NotNull final String open,
                             @NotNull final Map<String, String> files,
                             @NotNull final Map<String, List<String>> missing, @NotNull final AtomicInteger asked) {
        final MapFileLoader loader = new MapFileLoader();
        files.forEach((name, text) -> loader.put(FOLDER + name, text));
        final String text = files.get(open);
        if (!text.contains("#scripts allow")) {
            return;
        }
        try (XiniAnalysis fixture = XiniAnalysis.open(FOLDER + open, text, XiniLanguageFeatures.create(),
                LibraryDocuments.over(loader))) {
            final Analysis analysis = fixture.analysis();
            final FileId file = fixture.file();
            final List<String> errors = analysis.diagnostics(file, Cancellation.none()).stream()
                    .filter(one -> one.diagnostic().severity() == Severity.ERROR)
                    .map(one -> one.range() + " " + one.diagnostic())
                    .toList();
            if (!errors.isEmpty()) {
                assertThat(label.equals("forms") ? errors : List.of()).as("errors of the fixture").isEmpty();
                return;
            }
            final Map<Integer, HighlightToken> tokens = new HashMap<>();
            for (final HighlightToken token : analysis.highlights(file, null, Cancellation.none())) {
                tokens.put(token.start(), token);
            }
            for (final SyntaxToken token : analysis.parse(file, Cancellation.none()).tree().root()
                    .descendantTokens()) {
                if (!token.kind().equals(XiniKind.IDENT.kind()) || !ScriptSites.inScript(token.parent())) {
                    continue;
                }
                asked.incrementAndGet();
                final int start = token.range().start();
                final HighlightToken colour = tokens.get(start);
                final FilePosition position = new FilePosition(file, start);
                final Hover hover = analysis.hover(position, Cancellation.none());
                final List<String> lacks = new ArrayList<>();
                if (colour == null) {
                    lacks.add("token");
                }
                // the hover of a key covers the whole path in front of its name, never the script around it
                if (hover == null || hover.range().start() > start || hover.range().end() < token.range().end()
                        || text.startsWith("${", hover.range().start())) {
                    lacks.add("hover");
                }
                if ((colour == null || !colour.has(HighlightModifier.DECLARATION))
                        && analysis.definition(position, Cancellation.none()).isEmpty()) {
                    lacks.add("definition");
                }
                if (!lacks.isEmpty() && reason(lacks, token.text(), text, start) == null) {
                    final int line = text.lastIndexOf('\n', start) + 1;
                    missing.computeIfAbsent(lacks + " " + token.parent().kind().name(),
                            _ -> Collections.synchronizedList(new ArrayList<>()))
                            .add(label + ": " + token.text() + " in "
                                    + text.substring(line, text.indexOf('\n', start)).strip());
                }
            }
        }
    }

    /**
     * Returns why a name may stay without an answer.
     *
     * @param lacks what the name has no answer for
     * @param name the written name
     * @param text the document
     * @param start the offset of the name
     * @return the reason, or {@code null} when the name has to answer
     */
    @Nullable
    private static String reason(@NotNull final List<String> lacks, @NotNull final String name,
                                 @NotNull final String text, final int start) {
        final String before = text.substring(0, start);
        final String line = text.substring(before.lastIndexOf('\n') + 1, text.indexOf('\n', start));
        final String after = text.substring(start + name.length());
        if (before.endsWith("@") || line.startsWith("    @allow(") || line.startsWith("@allow(")) {
            return "an attribute is no name of the script; its token covers the whole attribute";
        }
        if (lacks.equals(List.of("definition"))) {
            if (BUILT_IN_UNITS.contains(name) && before.endsWith(".")) {
                return "no file declares the units of the built-in quantities";
            }
            if (HOST_MODULES.contains(name) && (after.startsWith("::") || before.endsWith("extern "))) {
                return "the application provides these functions, so no file declares the module";
            }
            return (after.startsWith(".") || before.endsWith("root.")) && !text.contains("[" + name + "]")
                    ? "a section that is only written as part of a longer path has no header" : null;
        }
        if (lacks.size() < 3) {
            return null;
        }
        final int body = Math.max(before.lastIndexOf("secret fn"), before.lastIndexOf("secret mut fn"));
        final Matcher write = Pattern.compile("self\\.(\\w+) = ").matcher(line);
        if (line.contains("secret ") || body >= 0 && !before.substring(body).contains("\n}")
                || write.find() && text.contains("secret " + write.group(1) + " ")) {
            return "nothing in a secret script or in a value for a secret key answers";
        }
        if (before.lastIndexOf("#if false") > before.lastIndexOf("#endif")) {
            return "the diagnostics grey an inactive branch";
        }
        if (name.equals("NaN") || name.equals("Infinity")) {
            return "a number, which is written like a name";
        }
        return SYMBOLS.contains(name) || Pattern.compile("(?m)^#define [\\w.]*\\b" + name + "\\b").matcher(text).find()
                ? "a symbol of the conditional directives, which a script only reads" : null;
    }

    /**
     * Lists the files below a directory whose name ends with a suffix.
     *
     * @param directory the directory
     * @param suffix the suffix
     * @return the files in a stable order
     * @throws IOException if the directory cannot be read
     */
    @NotNull
    private static List<Path> below(@NotNull final Path directory, @NotNull final String suffix) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(file -> file.getFileName().toString().endsWith(suffix)).sorted().toList();
        }
    }

    /**
     * Reads a text file with malformed bytes replaced, because some cases hold them on purpose.
     *
     * @param file the file
     * @return its text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    /**
     * Finds the directory that holds the modules of the project.
     *
     * @return the project directory
     */
    @NotNull
    private static Path root() {
        Path directory = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(directory.resolve("xini-conformance"))) {
            directory = directory.getParent();
            assertThat(directory).as("directory above the modules").isNotNull();
        }
        return directory;
    }
}
