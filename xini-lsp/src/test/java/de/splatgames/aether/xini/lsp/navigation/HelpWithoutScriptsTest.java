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
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares every answer of the editor in a file that runs its scripts with the answer in the same file without that
 * request. The editor runs no script, so what a file says about running them decides about no help.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
class HelpWithoutScriptsTest {

    /**
     * The request that the variants take away. Each replacement keeps its length, so every offset stays.
     */
    private static final String ALLOW = "#scripts allow";

    /**
     * The URI of the document.
     */
    private static final String URI = "file:///w/a.xini";

    /**
     * The words at which the editor is asked.
     */
    private static final Pattern WORD = Pattern.compile("\\b[A-Za-z_]\\w*|\\(");

    /**
     * The number of files of the corpora that are compared.
     */
    private static final int SAMPLE = 60;

    /**
     * What may differ, with the reason: a file that has no request is offered the directive that it lacks. Besides
     * that, only the tokens of the directive's own line and the fold that ends on it are not compared, because that
     * line is what the variants change: a header is folded only from a length that the directive can decide.
     */
    private static final String OFFERED = "#scripts";

    /**
     * How the quick fixes for unused names start. The others belong to a message of the library, and the library says
     * less about scripts that do not run.
     */
    private static final Pattern UNUSED = Pattern.compile("Remove (?!'|last (?:'|argument$|\\d+ arguments$))");

    /**
     * A file with what the corpora rarely have: names that nothing reads and calls between functions.
     */
    private static final String NAMES = """
            #xini 1
            #scripts allow
            script {
                struct Box { width: int }
                enum Mode { Fast, Slow }
                const LIMIT: int = 3;
                fn size(box: Box) -> int { let idle = 1; box.width + LIMIT }
                fn twice(n: int) -> int { let xs = [n]; xs.push(n); size(Box { width: n }) * 2 }
            }
            [s]
            mode: Mode = Fast
            a = ${ twice(1) }
            """;

    /**
     * A file whose script has an error that leaves open which unit it uses.
     */
    private static final String UNCLEAR = """
            #xini 1
            #scripts allow
            unit Ticks: long { t = 1, sec = 20t }
            unit Frames: long { fr = 1, sec = 24fr }
            unit Health: int { hp = 1, heart = 2hp }
            [t]
            r = ${ 3sec < 4sec }
            """;

    /**
     * A file with mistakes that are reported whether scripts run or not.
     */
    private static final String MISTAKES = """
            #xini 1
            #scripts allow
            script {
                fn f() -> int { 1 }
            }
            port = 1
            port = 2
            count: int = "many"
            name: string
            a = ${ f() }
            """;

    @Test
    @DisplayName("the editor helps the same whether a file asks to run its scripts or not")
    void answersAlike() {
        final List<String> texts = new ArrayList<>(List.of(NAMES, UNCLEAR));
        texts.addAll(corpus());
        final List<String> different = new ArrayList<>();
        for (final String text : texts) {
            final Map<String, String> allowed = answers(text, text.indexOf(ALLOW));
            for (final String instead : List.of("#             ", "#scripts deny ")) {
                final Map<String, String> other = answers(text.replace(ALLOW, instead), text.indexOf(ALLOW));
                allowed.forEach((asked, answer) -> {
                    if (!answer.equals(other.get(asked))) {
                        different.add(asked + " [" + instead.strip() + "] in\n" + text + "\nallow: " + answer
                                + "\nother: " + other.get(asked));
                    }
                });
            }
        }

        assertThat(different.stream().map(line -> line.split(" ")[0]).distinct().toList()).as(() -> String.join(
                "\n----\n", different.stream().collect(java.util.stream.Collectors.toMap(
                        line -> line.split(" ")[0], line -> line, (first, _) -> first)).values())).isEmpty();
    }

    @Test
    @DisplayName("a mistake that is reported either way has the same fixes either way")
    void fixesAlike() {
        final List<String> texts = new ArrayList<>(List.of(MISTAKES));
        texts.addAll(files().stream().filter(text -> text.contains(ALLOW)).toList());
        final List<String> different = new ArrayList<>();
        final Set<String> kinds = new TreeSet<>();
        for (final String text : texts) {
            final Map<String, Set<String>> allowed = fixes(text);
            for (final String instead : List.of("#             ", "#scripts deny ")) {
                final Map<String, Set<String>> other = fixes(text.replace(ALLOW, instead));
                allowed.forEach((mistake, titles) -> {
                    final Set<String> others = other.get(mistake);
                    if (others != null && !others.equals(titles)) {
                        different.add(mistake + " [" + instead.strip() + "] in\n" + text + "\nallow: " + titles
                                + "\nother: " + others);
                    } else if (others != null) {
                        titles.forEach(title -> kinds.add(title.replaceAll(" *[`'].*", "")));
                    }
                });
            }
        }

        assertThat(different).as(() -> String.join("\n----\n", different)).isEmpty();
        assertThat(kinds).contains("Remove second", "Change type to", "Create enum", "Allow no value with");
    }

    @Test
    @DisplayName("an unused name is grey and removable and a name is renamed where no script runs")
    void helpsWithoutTheRequest() {
        final String text = NAMES.replace(ALLOW + "\n", "");
        final Map<String, String> answers = answers(text, -1);

        final int idle = text.indexOf("idle");
        final int call = text.indexOf("size(Box {");
        assertThat(answers.get("grey")).contains("XINI2801", "start=" + idle);
        assertThat(answers.get("actions")).contains("idle");
        assertThat(answers.get("rename " + call + " size")).startsWith("Edits");
        assertThat(answers.get("references " + call + " size")).contains("[" + call);
    }

    @Test
    @DisplayName("the errors of a script body that does not run stay unreported")
    void reportsNoMoreErrors() {
        final String text = "#xini 1\n#scripts allow\nscript {\n    fn f() -> int { let idle = 1; \"text\" }\n}\n";

        final List<String> running = codes(text);
        final List<String> silent = codes(text.replace(ALLOW + "\n", ""));

        // the run request is missing, the script does not run, and the name is unused; the body stays unchecked
        assertThat(silent).containsExactlyInAnyOrder("XINI2015", "XINI7202", "XINI2801");
        assertThat(running).contains("XINI2801").hasSizeGreaterThan(1).doesNotContain("XINI2015");
    }

    /**
     * Asks for the codes of what is reported about a text.
     *
     * @param text the text
     * @return the codes
     */
    @NotNull
    private static List<String> codes(@NotNull final String text) {
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            return fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE).stream()
                    .map(item -> item.diagnostic().code().toString()).toList();
        }
    }

    /**
     * Asks for the fixes of every mistake of a text.
     *
     * @param text the text
     * @return the titles by the code and the place of the mistake; an empty set for a mistake without a fix
     */
    @NotNull
    private static Map<String, Set<String>> fixes(@NotNull final String text) {
        final Map<String, Set<String>> fixes = new LinkedHashMap<>();
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            for (final FileDiagnostic mistake : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                final Set<String> titles = fixes.computeIfAbsent(
                        mistake.diagnostic().code() + " " + mistake.range(), _ -> new TreeSet<>());
                fixture.analysis().codeActions(CodeActionRequest.of(fixture.file(), mistake.range()),
                                Cancellation.NONE).stream()
                        .filter(action -> action.solved().contains(mistake))
                        .forEach(action -> titles.add(action.title()));
            }
        }
        return fixes;
    }

    /**
     * Reads the files of the conformance cases about quick fixes.
     *
     * @return their texts
     */
    @NotNull
    private static List<String> files() {
        try (Stream<Path> files = Files.walk(Path.of("..", "xini-conformance", "src", "test", "resources",
                "conformance", "tooling", "quick-fix"))) {
            return files.filter(file -> file.toString().endsWith(".xini") && Files.isRegularFile(file)).sorted()
                    .map(file -> read(file).replace("<|>", "")).toList();
        } catch (final IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /**
     * Reads a spread of the files of the corpora that ask for scripts and stand alone.
     *
     * @return their texts
     */
    @NotNull
    private static List<String> corpus() {
        final List<String> found;
        try (Stream<Path> files = Files.walk(Path.of("..", "xini-conformance", "src", "test", "resources"))) {
            found = files.filter(file -> file.toString().endsWith(".xini") && Files.isRegularFile(file)).sorted()
                    .map(HelpWithoutScriptsTest::read)
                    .filter(text -> text.contains(ALLOW) && !text.contains("#include") && text.length() < 1_500)
                    // a line in a branch that is switched off requests nothing, and is shown as switched off itself
                    .filter(text -> !text.contains("#if false\n" + ALLOW))
                    .toList();
        } catch (final IOException failed) {
            throw new UncheckedIOException(failed);
        }
        assertThat(found).hasSizeGreaterThan(SAMPLE);
        final List<String> spread = new ArrayList<>(SAMPLE);
        for (int index = 0; index < SAMPLE; index++) {
            spread.add(found.get(index * found.size() / SAMPLE));
        }
        return spread;
    }

    /**
     * Reads a file.
     *
     * @param file the file
     * @return its text
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
        } catch (final IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /**
     * Asks everything about a text.
     *
     * @param text the text
     * @param head where the request stands, or stood
     * @return the answers by what was asked
     */
    @NotNull
    private static Map<String, String> answers(@NotNull final String text, final int head) {
        final Map<String, String> answers = new LinkedHashMap<>();
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text)) {
            final var analysis = fixture.analysis();
            final var file = fixture.file();
            final int headEnd = head < 0 ? head + ALLOW.length() : text.indexOf('\n', head);
            put(answers, "tokens", () -> analysis.highlights(file, null, Cancellation.NONE).stream()
                    .filter(token -> token.range().start() < head || token.range().start() >= headEnd).toList());
            put(answers, "hints", () -> analysis.inlayHints(file, TextRange.of(0, text.length()), Cancellation.NONE));
            put(answers, "symbols", () -> analysis.symbols(file, Cancellation.NONE));
            put(answers, "links", () -> analysis.links(file, Cancellation.NONE));
            put(answers, "folding", () -> analysis.folding(file, Cancellation.NONE).stream()
                    .filter(fold -> fold.range().end() <= head || fold.range().end() > headEnd).toList());
            put(answers, "grey", () -> analysis.diagnostics(file, Cancellation.NONE).stream()
                    .filter(item -> item.diagnostic().tags().toString().contains("UNNECESSARY"))
                    .map(item -> item.diagnostic().code() + " " + item.range()).sorted().toList());
            put(answers, "actions", () -> analysis
                    .codeActions(CodeActionRequest.of(file, TextRange.of(0, text.length())), Cancellation.NONE)
                    .stream().map(action -> action.title()).filter(title -> UNUSED.matcher(title).lookingAt()).sorted()
                    .toList());
            final List<MatchResult> words = WORD.matcher(text).results()
                    .filter(word -> word.start() < head || word.start() >= headEnd).limit(60).toList();
            for (final MatchResult word : words) {
                final FilePosition at = new FilePosition(file, word.start());
                final FilePosition behind = new FilePosition(file, word.end());
                final String where = " " + word.start() + " " + word.group();
                put(answers, "hover" + where, () -> analysis.hover(at, Cancellation.NONE));
                put(answers, "definition" + where, () -> analysis.definition(at, Cancellation.NONE));
                put(answers, "references" + where, () -> analysis.references(at, true, Cancellation.NONE));
                put(answers, "occurrences" + where, () -> analysis.documentHighlights(at, Cancellation.NONE));
                put(answers, "prepare" + where, () -> analysis.prepareRename(at, Cancellation.NONE));
                put(answers, "rename" + where, () -> analysis.rename(at, "zz9", Cancellation.NONE));
                put(answers, "completion" + where, () -> analysis
                        .completion(behind, CompletionTrigger.invoked(), Cancellation.NONE).items().stream()
                        .filter(item -> !OFFERED.equals(item.label()))
                        .map(item -> item.label() + "=" + item.insertText()).toList());
                put(answers, "signature" + where,
                        () -> analysis.signatureHelp(behind, SignatureHelpTrigger.invoked(), Cancellation.NONE));
            }
        }
        return answers;
    }

    /**
     * Keeps one answer.
     *
     * @param answers receives the answer
     * @param asked what was asked
     * @param answer asks
     */
    private static void put(@NotNull final Map<String, String> answers, @NotNull final String asked,
                            @NotNull final Supplier<?> answer) {
        answers.put(asked, Objects.toString(answer.get()));
    }
}
