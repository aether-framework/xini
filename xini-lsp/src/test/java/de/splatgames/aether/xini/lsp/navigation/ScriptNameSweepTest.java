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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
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
import java.util.HashSet;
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
     * The name that a directive of the header gives.
     */
    private static final Pattern HEADER_NAME = Pattern.compile("(?m)^#(?:module|define)[ \\t]+'?([A-Za-z_][\\w.]*)");

    /**
     * Units of the built-in quantities.
     */
    private static final Set<String> BUILT_IN_UNITS = Set.of("h", "min", "s", "ms", "us", "ns", "B", "KB", "MB", "GB",
            "TB", "PB", "KiB", "MiB", "GiB", "TiB", "PiB");

    /**
     * The end of a path that starts at the root of the configuration.
     */
    private static final Pattern ROOT_PATH = Pattern.compile("(?:\\b|::)(?:root|self|super)(?:\\.\\w+)*\\.$");

    /**
     * A field pattern or literal that names a field and binds or reads the local of the same name.
     */
    private static final Pattern SHORTHAND = Pattern.compile("[{,]\\s*\\w+\\s*[,}]");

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
     * The name of the file in the place of an expected diagnostic.
     */
    private static final Pattern ERROR_FILE = Pattern.compile("([^/: ]+):[0-9]+:[0-9]+$");

    /**
     * Documents with an error that the walk left out although no case expects an error there, in the run under test.
     */
    private static final List<String> SKIPPED = Collections.synchronizedList(new ArrayList<>());

    /**
     * Number of documents with an error that nothing marks as faulty, such as scripts that need a host; a rise means
     * that a document the walk used to ask has dropped out. Cases marked {@code :error} and cases whose expected
     * diagnostics have an error in them or in a file they name do not count.
     */
    private static final int MAX_SKIPPED = 4;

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
        SKIPPED.clear();
        final Path root = root();
        walk("forms", "forms.xini", Map.of("forms.xini", FORMS), false, missing, asked);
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
                    final boolean faulty = header.group().contains("\n:error\n");
                    walks.add(() -> walk(label, "a.xini", Map.of("a.xini", input), faulty, missing, asked));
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
                final Set<String> wrong = filesWithErrors(files.getKey());
                for (final String name : files.getValue().keySet()) {
                    final boolean faulty = loadsOneOf(name, files.getValue(), wrong);
                    walks.add(() -> walk(files.getKey().getFileName() + "/" + name, name, files.getValue(), faulty,
                            missing, asked));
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
        assertThat(SKIPPED).as("documents with an unexpected error, left out").hasSizeLessThanOrEqualTo(MAX_SKIPPED);

    }

    @Test
    @DisplayName("every name of a #module or #define in a 1.1 file has a hover, and no request fails on it")
    void everyHeaderNameAnswers() throws IOException {
        final Map<String, String> documents = new TreeMap<>();
        final Path conformance = root().resolve("xini-conformance/src/test/resources/conformance");
        for (final Path file : below(conformance, ".xini")) {
            if (Files.isRegularFile(file)) {
                documents.put(file.toString(), read(file));
            }
        }
        for (final Path corpus : below(conformance.resolve("core/docs"), ".corpus")) {
            final String text = read(corpus);
            final Matcher header = CASE.matcher(text);
            while (header.find()) {
                final int end = text.indexOf("\n---\n", header.end());
                if (end > 0) {
                    documents.put(corpus.getFileName() + "#" + header.group(1),
                            text.substring(header.end(), end) + "\n");
                }
            }
        }
        final List<String> missing = new ArrayList<>();
        int asked = 0;
        for (final Map.Entry<String, String> document : documents.entrySet()) {
            final String text = document.getValue();
            final Matcher name = HEADER_NAME.matcher(text);
            if (!text.startsWith("#xini 1.1\n") || !name.find()) {
                continue;
            }
            try (XiniAnalysis fixture = XiniAnalysis.open(FOLDER + "a.xini", text)) {
                do {
                    asked++;
                    final FilePosition position = new FilePosition(fixture.file(), name.start(1));
                    final Hover hover = fixture.analysis().hover(position, Cancellation.none());
                    if (hover == null || !hover.contents().value().contains(name.group(1))) {
                        missing.add(document.getKey() + ": " + name.group(1));
                    }
                    assertThat(fixture.analysis().hover(position, Cancellation.none())).isEqualTo(hover);
                    assertThat(fixture.analysis().definition(position, Cancellation.none())).isEmpty();
                    assertThat(fixture.analysis().references(position, true, Cancellation.none())).isEmpty();
                } while (name.find());
            }
        }
        assertThat(missing).isEmpty();
        assertThat(asked).as("names of all documents").isGreaterThan(10);
    }

    /**
     * Reports whether loading a file of a case loads one of the faulty files, because it is one or names one.
     *
     * @param name the file that is loaded
     * @param texts texts of the files of the case by name
     * @param wrong the faulty files
     * @return {@code true} if a faulty file is part of the load
     */
    private static boolean loadsOneOf(@NotNull final String name, @NotNull final Map<String, String> texts,
                                      @NotNull final Set<String> wrong) {
        final Set<String> loaded = new HashSet<>();
        final List<String> open = new ArrayList<>(List.of(name));
        while (!open.isEmpty()) {
            final String file = open.removeLast();
            if (wrong.contains(file)) {
                return true;
            }
            final String text = texts.get(file);
            if (text != null && loaded.add(file)) {
                texts.keySet().stream().filter(other -> text.contains("'" + other + "'")
                        || text.contains("\"" + other + "\"")).forEach(open::add);
            }
        }
        return false;
    }

    /**
     * Lists the files of a case in which its expected diagnostics have an error.
     *
     * @param folder folder of the case
     * @return the names of the files; a line that names no file means the input of the case
     * @throws IOException if the expectation cannot be read
     */
    @NotNull
    private static Set<String> filesWithErrors(@NotNull final Path folder) throws IOException {
        final Path expected = folder.resolve("expected.diagnostics");
        if (!Files.exists(expected)) {
            return Set.of();
        }
        final Set<String> wrong = new HashSet<>();
        read(expected).lines().filter(line -> line.startsWith("error ")).forEach(line -> {
            final Matcher place = ERROR_FILE.matcher(line);
            wrong.add(place.find() ? place.group(1) : "input.xini");
        });
        return wrong;
    }

    /**
     * Asks for every identifier that a script of one document writes.
     *
     * @param label name of the document in the report
     * @param open name of the document
     * @param files texts of the workspace by name
     * @param faulty whether the case expects an error
     * @param missing places without an answer, by what is missing
     * @param asked counter of the identifiers
     */
    private static void walk(@NotNull final String label, @NotNull final String open,
                             @NotNull final Map<String, String> files, final boolean faulty,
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
                if (!faulty) {
                    SKIPPED.add(label);
                }
                return;
            }
            final List<TextRange> secrets = secretRanges(analysis, file);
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
                final boolean declaration = colour != null && colour.has(HighlightModifier.DECLARATION);
                final List<NavigationTarget> targets = analysis.definition(position, Cancellation.none());
                if (!declaration && targets.isEmpty()) {
                    lacks.add("definition");
                }
                final boolean secret = secrets.stream().anyMatch(range -> range.start() <= start
                        && start < range.end());
                if (lacks.isEmpty() && !secret) {
                    final String wrong = check(analysis, file, text, token.text(), position, declaration, targets);
                    if (wrong != null) {
                        lacks.add(wrong);
                    }
                }
                if (!lacks.isEmpty() && (secret && lacks.size() >= 3 ? "secret" : reason(lacks, token.text(), text,
                        start)) == null) {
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
            return ROOT_PATH.matcher(before).find() && !text.contains("[" + name + "]")
                    ? "a section that is only written as part of a longer path from root has no header" : null;
        }
        if (lacks.size() < 3) {
            return null;
        }
        final Matcher write = Pattern.compile("self\\.(\\w+) = ").matcher(line);
        if (write.find() && text.contains("secret " + write.group(1) + " ")) {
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
     * Finds the ranges of the elements that carry the modifier {@code secret}, by the syntax.
     *
     * @param analysis the analysis
     * @param file the document
     * @return the ranges
     */
    @NotNull
    private static List<TextRange> secretRanges(@NotNull final Analysis analysis, @NotNull final FileId file) {
        final List<TextRange> ranges = new ArrayList<>();
        for (final SyntaxNode node : analysis.parse(file, Cancellation.none()).tree().root().descendants()) {
            for (final SyntaxToken token : node.tokens()) {
                if (token.text().equals("secret")) {
                    SyntaxNode owner = node;
                    while (owner.parent() != null && owner.kind().name().contains("MODIFIER")) {
                        owner = owner.parent();
                    }
                    ranges.add(owner.range());
                    break;
                }
            }
        }
        return ranges;
    }

    /**
     * Checks that the definition of a name leads to the name and that every place of the name finds the same
     * references.
     *
     * @param analysis the analysis
     * @param file the document
     * @param text the text of the document
     * @param name the written name
     * @param position the place of the name
     * @param declaration whether the name declares itself
     * @param targets the definitions
     * @return what is wrong, or {@code null}
     */
    @Nullable
    private static String check(@NotNull final Analysis analysis, @NotNull final FileId file,
                                @NotNull final String text, @NotNull final String name,
                                @NotNull final FilePosition position, final boolean declaration,
                                @NotNull final List<NavigationTarget> targets) {
        final int start = position.offset();
        final String line = text.substring(text.lastIndexOf('\n', start) + 1, text.indexOf('\n', start));
        final boolean exempt = name.equals("self") || line.contains(" as ") || line.contains("use ")
                || SHORTHAND.matcher(line).find();
        FilePosition home = position;
        if (!declaration && !targets.isEmpty()) {
            final NavigationTarget target = targets.getFirst();
            if (!target.file().equals(file)) {
                return null;
            }
            final TextRange focus = target.focusRange();
            final String written = text.substring(focus.start(), focus.end());
            if (written.isEmpty()) {
                // a module leads to the start of its file
                return null;
            }
            if (!written.equals(name) && !exempt && !Set.of(written.split("[.:]+")).contains(name)) {
                return "target " + written;
            }
            home = new FilePosition(file, focus.start());
        }
        if (exempt) {
            return null;
        }
        final Set<TextRange> own = analysis.references(position, true, Cancellation.none()).stream()
                .map(FileRange::range).collect(java.util.stream.Collectors.toSet());
        final Set<TextRange> declared = analysis.references(home, true, Cancellation.none()).stream()
                .map(FileRange::range).collect(java.util.stream.Collectors.toSet());
        return own.equals(declared) ? null : "references differ";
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
