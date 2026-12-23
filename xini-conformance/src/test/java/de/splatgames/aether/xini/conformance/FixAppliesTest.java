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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.testkit.diagnostic.FixApplier;
import de.splatgames.aether.nodes.testkit.diagnostic.FixResult;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the change that a diagnostic carries and loads the changed files again.
 *
 * <p>A case below {@code tooling/fixes} is a directory with {@code input.xini}, the files that it includes, the changes
 * in {@code expected.fixes}, the changed files below {@code expected} and the values of the repaired file in
 * {@code expected.values}. Every case also runs with CRLF line ends, with a byte order mark and inside an included
 * file.
 *
 * <p>That a file loads without an error proves no change: it could mean something else now. So the values are compared
 * too.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FixAppliesTest {

    /**
     * Directory of the cases.
     */
    private static final Path FIXES = ConformanceLayout.resolved().resolve("tooling").resolve("fixes");
    /**
     * Fewest cases that the directory has to hold.
     */
    private static final int MINIMUM_CASES = 53;
    /**
     * Most rounds that a case needs until nothing is offered.
     */
    private static final int MAX_ROUNDS = 10;
    /**
     * Longest run of one variant of a case.
     */
    private static final Duration LIMIT = Duration.ofSeconds(60);
    /**
     * Name of the file that includes the case in one of the variants.
     */
    private static final String INCLUDER = "outer.xini";
    /**
     * Text of a byte order mark.
     */
    private static final String MARK = "\uFEFF";
    /**
     * File whose names the sweep and the traps use.
     */
    private static final String LIBRARY = """
            #xini 1
            #module app.lib
            #scripts allow
            script {
                pub fn helper(x: int) -> int = x * 2;
                pub const limit: int = 77;
                pub enum Mode { Fast, Slow }
            }
            pub unit Beats: long { b = 1, bar = 4b }
            """;
    /**
     * Number of files that the sweep writes.
     */
    private static final int SWEPT = 1_000;
    /**
     * Fewest certain changes that the sweep has to apply.
     */
    private static final int SWEPT_CHANGES = 350;
    /**
     * Header lines behind the include, with everything that a condition may hold beside them.
     */
    private static final List<String> HEADERS = List.of("", "#define Z 4\n", "//! About this file.\n",
            "#if 1 == 1\n#define Z 4\n#endif\n", "#if 1 == 1\n#include 'c.xini'\n#endif\n",
            "#if 1 == 1\n#include 'c.xini'\nk = 5\n#endif\n", "#if 1 == 1\n#define Z 4\nk = 5\n#endif\n",
            "#if 1 == 1\n#define Z 4\n[s]\nk = 5\n#endif\n",
            "#if 1 == 1\n#define Z 4\nscript {\n    fn own() -> int = 3;\n}\n#endif\n",
            "#if 1 == 2\n#define Z 4\nk = 5\n#else\n#define Z 5\nk = 6\n#endif\n",
            "#if 1 == 1\n#if 2 == 2\n#define Z 4\nk = 5\n#endif\n#endif\n",
            "#if 1 == 1\n#define Z 4\n#endif\n\n#if 1 == 1\n#define Y 4\nk = 5\n#endif\n",
            "#if 1 == 1\nk = 5\n#endif\n", "#if 1 == 1 // #define\n// #include\nk = 5\n#endif\n",
            "#if 1 == 2\n#include 'c.xini'\nk = 5\n#endif\n");
    /**
     * Script blocks, whole and broken.
     */
    private static final List<String> BLOCKS = List.of("", "script { }\n", "script {\n}\n",
            "script {\n    fn other() -> int = 3;\n}\n", "script { fn other() -> int = 3; }\n",
            "script {\n    use app.lib::Mode;\n\n    fn other() -> int = 3;\n}\n",
            "script {\n  use app.lib::Mode; use app.lib::Mode as M;\n  fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::{Mode, limit};\n    fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::*;\n    fn other() -> int = 3;\n}\n",
            "script {\n    use\n    fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::\n    fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::Mode\n    fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::Mode;\n    use app.lib::\n    fn other() -> int = 3;\n}\n",
            "script {\n    use app.lib::Mode;\n    use ;\n    use app.lib::{a};\n}\n",
            "script { use app.lib::{Mode}; fn other() -> int = 3; }\n",
            "script {\n    use app.lib::Mode as ;\n    /// About it.\n    fn other() -> int = 3;\n}\n",
            "script {\n    fn other( -> int = 3;\n}\n",
            "#if 1 == 1\nscript {\n    use app.lib::Mode;\n}\n#endif\n",
            "script {\n    const None: int = 5;\n}\n", "script {\n    const limits: int = 5;\n}\n",
            "script {\n    enum helper { A }\n}\n", "unit Ticks: long { t = 1 }\n");
    /**
     * Values with a mistake, the text that each of them was meant to give, or {@code ?} when nobody can know, and how
     * the values that have a text of their own type only then are written without the mistake.
     */
    private static final List<List<String>> VALUES = List.of(List.of("a = ${ helper(1) }", "2"),
            List.of("a: int = ${ helper(2) + 1 }", "5"), List.of("a = ${ let x = helper(3); x }", "6"),
            List.of("a = ${ limit * 2 }", "154"), List.of("a = ${ let limits = 3; limit * 2 }", "?"),
            List.of("a = ${ let f = |limlt: int| limit * 2; f(3) }", "?"),
            List.of("a = ${ let helpers = 3; helper(1) }", "?"),
            List.of("a = ${ let e: int? = null; e.is_none() }", "true"), List.of("a: int = ${ null }", "?"),
            List.of("a = ${ let None = 4; null }", "?"), List.of("a = ${ let e: int? = nil; e.unwrap_or(7) }", "7"),
            List.of("a = ${ if null { 1 } else { 2 } }", "?"), List.of("a = ${ let e: int = null; e }", "?"),
            List.of("a = ${ let b = 4; if b = 4 { 1 } else { 2 } }", "?"),
            List.of("a = ${ let b = true; if b = 1 == 1 { 1 } else { 2 } }", "?"),
            List.of("a = ${ let o: int? = None; if o = 4 { 1 } else { 2 } }", "?"),
            List.of("a = ${ let o: int? = None; if Some(z) = o { 1 } else { 2 } }", "?"),
            List.of("a = ${ if helper(1) = 2 { 1 } else { 2 } }", "?"),
            List.of("secret secret a = x", "x"),
            List.of("a: Beats = 5b", "5b", "a: app.lib::Beats = 5b"),
            List.of("a: Beats = 2bar", "2bar", "a: app.lib::Beats = 2bar"),
            List.of("unit Beat: long { b = 2 }\na: Beats = 5b", "?"),
            List.of("a: boolean = True", "true", "a: boolean = true"),
            List.of("a: string = x\nd: list<int> = [1, 2]\ne: List<Beats> = [1b]", "x",
                    "a: string = x\nd: List<int> = [1, 2]\ne: List<app.lib::Beats> = [1b]"),
            List.of("a: string = x\nd: app.lib::Mode = Fast\ne: Mode = Slow", "x",
                    "a: string = x\nd: app.lib::Mode = Fast\ne: app.lib::Mode = Slow"),
            List.of("a: string = x\nd: int = ${ helper(1) }", "x"),
            List.of("a = ${ 1; }", "?"), List.of("a = ${ (); }", "?"), List.of("a: string = ${ 1; }", "?"),
            List.of("a = ${ helper(1); }", "?"), List.of("a = ${ match helper(1) { 2 => 3, _ => 4 } }", "3"),
            List.of("a = ${ fnord(1) }", "?"), List.of("a = ${ let m: Mode? = None; 3 }", "3"));
    /**
     * What follows the value.
     */
    private static final List<String> TAILS = List.of("", "z = 1", "\n[t]\nz = 1\n", "// end\n\nz = 1\n",
            "[t]\nz = ${ 1 + 1 }\n#if 1 == 1\ny = 2\n#endif\n");

    @NotNull
    @TestFactory
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every change repairs its mistake, changes nothing else and gives the expected file")
    Stream<DynamicNode> changes() throws IOException {
        final List<Path> cases;
        try (Stream<Path> found = Files.list(FIXES)) {
            cases = found.filter(Files::isDirectory).sorted(Comparator.comparing(Path::getFileName)).toList();
        }
        assertThat(cases).hasSizeGreaterThanOrEqualTo(MINIMUM_CASES);
        return BoundedNodes.bound(cases.stream().map(directory -> DynamicContainer.dynamicContainer(
                directory.getFileName().toString(), directory.toUri(), Arrays.stream(Variant.values())
                        .map(variant -> DynamicTest.dynamicTest(variant.name(), directory.toUri(),
                                () -> check(directory, variant))))), LIMIT);
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("every change of the corpus lies in its file, splits no character and shows no secret")
    void corpus() throws IOException {
        final List<Path> cases;
        try (Stream<Path> found = Files.walk(ConformanceLayout.resolved())) {
            cases = found.filter(file -> file.getFileName().toString().matches("input\\.(xini|ini)")).sorted().toList();
        }
        int changes = 0;
        for (final Path input : cases) {
            final Map<String, byte[]> files = new TreeMap<>();
            try (Stream<Path> found = Files.walk(input.getParent())) {
                for (final Path file : found.filter(Files::isRegularFile).toList()) {
                    files.put(input.getParent().relativize(file).toString().replace('\\', '/'),
                            Files.readAllBytes(file));
                }
            }
            final ScriptLoad load = ScriptLoad.of(files, input.getFileName().toString(), XiniProfile.INI_1,
                    ScriptLoad.CORPUS_HOST);
            final boolean plain = input.toString().contains("ini-1");
            for (final Diagnostic diagnostic : load.diagnostics()) {
                for (final Suggestion change : diagnostic.suggestions()) {
                    changes++;
                    assertThat(plain).as("%s offers %s", input, change).isFalse();
                    requireSound(input.toString(), load, change);
                }
            }
        }
        assertThat(changes).isGreaterThan(MINIMUM_CASES);
    }

    @Test
    @DisplayName("a script beside a secret offers no change where its message names nothing")
    void secretScript() {
        final String text = "#xini 1\n#scripts allow\n%sv = ${ let code = 1; codex }\n";
        final ScriptLoad open = load(Map.of(ScriptLoad.CORPUS_FILE, text.replace("%s", "")), ScriptLoad.CORPUS_FILE);
        final ScriptLoad secret = load(Map.of(ScriptLoad.CORPUS_FILE, text.replace("%s", "secret ")),
                ScriptLoad.CORPUS_FILE);

        assertThat(open.diagnostics()).flatExtracting(Diagnostic::suggestions).hasSize(1);
        assertThat(secret.diagnostics()).isNotEmpty();
        assertThat(secret.diagnostics()).flatExtracting(Diagnostic::suggestions).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that is not finished gets no change")
    @ValueSource(strings = {"::x", "self.", "app::", "", "1.", "match", "if", "use", "Mode::"})
    void unfinished(@NotNull final String script) {
        final String text = "#xini 1\n#scripts allow\na = ${ " + script + " }\n";
        final ScriptLoad load = load(Map.of(ScriptLoad.CORPUS_FILE, text), ScriptLoad.CORPUS_FILE);

        assertThat(load.diagnostics()).isNotEmpty();
        assertThat(load.diagnostics()).flatExtracting(Diagnostic::suggestions).isEmpty();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("over many small files a certain change removes its mistake, adds none and keeps every value")
    void sweep() {
        final Random random = new Random(20_261_223L);
        final Set<String> failures = new TreeSet<>();
        int applied = 0;
        for (int index = 0; index < SWEPT; index++) {
            final List<String> value = pick(random, VALUES);
            final String text = "#xini 1\n#scripts allow\n#include 'lib.xini'\n" + pick(random, HEADERS)
                    + (random.nextBoolean() ? "\n" : "") + pick(random, BLOCKS) + value.getFirst() + "\n"
                    + pick(random, TAILS);
            final Variant variant = pick(random, List.of(Variant.values()));
            final Map<String, String> files = variant.of(Map.of(ScriptLoad.CORPUS_FILE, text, "lib.xini", LIBRARY,
                    "c.xini", "#xini 1\nc = 3\n"));
            try {
                applied += applyCertain(files, variant, value.get(1), value.size() < 3 ? files : variant.of(
                        Map.of(ScriptLoad.CORPUS_FILE, text.replace(value.getFirst(), value.getLast()),
                                "lib.xini", LIBRARY, "c.xini", "#xini 1\nc = 3\n")));
            } catch (final AssertionError failure) {
                failures.add(value.getFirst() + "\n" + variant + "\n" + text + "\n"
                        + failure.getMessage().lines().limit(12).collect(Collectors.joining("\n")));
            }
        }
        assertThat(failures.stream().limit(5)).as("%s failures", failures.size()).isEmpty();
        assertThat(applied).isGreaterThan(SWEPT_CHANGES);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a change that could give the wrong value or another mistake is not certain")
    @ValueSource(strings = {"a = ${ let None = 4; null }",
            "script {\n    const None: int = 5;\n}\na: int? = ${ null }",
            "a: int = ${ null }", "a = ${ if null { 1 } else { 2 } }",
            "a = ${ let b = true; if b = 1 == 1 { 1 } else { 2 } }",
            "a = ${ let o: int? = 4; if o = 4 { 1 } else { 2 } }",
            "a = ${ let o: int? = 4; if Some(z) = o { 1 } else { 2 } }", "a = ${ let limits = 3; limit * 2 }",
            "a = ${ let f = |limlt: int| limit * 2; f(3) }", "script {\n    const limits: int = 3;\n}\na = ${ limit }",
            "script {\n    enum helper { A }\n}\na = ${ helper(1) }", "unit Beat: long { b = 2 }\na: Beats = 5b",
            "script {\n    enum List { A }\n}\na: list<int> = [1]"})
    void uncertain(@NotNull final String body) {
        final ScriptLoad load = load(Map.of(ScriptLoad.CORPUS_FILE,
                "#xini 1.1\n#scripts allow\n#include 'lib.xini'\n" + body + "\n", "lib.xini", LIBRARY),
                ScriptLoad.CORPUS_FILE);

        assertThat(load.diagnostics()).isNotEmpty();
        assertThat(load.diagnostics().stream().flatMap(FixAppliesTest::certain)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("scripts are not requested beside a line that asks for another mode, and a remark is kept")
    @CsvSource({"#script deny, 0, 0", "#script text, 0, 0", "#script for servers, 1, 0", "#script allow, 1, 1"})
    void misspeltRequest(@NotNull final String line, final int changes, final int replaced) {
        final ScriptLoad load = load(Map.of(ScriptLoad.CORPUS_FILE, "#xini 1\n" + line + "\na = ${ 1 }\n"),
                ScriptLoad.CORPUS_FILE);

        assertThat(load.diagnostics()).flatExtracting(Diagnostic::suggestions).hasSize(changes);
        assertThat(load.diagnostics().stream().flatMap(diagnostic -> diagnostic.suggestions().stream())
                .flatMap(change -> change.edits().stream()).filter(edit -> !edit.span().isEmpty())).hasSize(replaced);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a wrong value that a symbol gives gets no change, also when the symbol is as long as its value")
    @ValueSource(strings = {"#define S \"TRUE\"\na: boolean = ${S}", "#define TRUTH \"FALSE\"\na: boolean = ${ TRUTH }",
            "#define S \"Fast\"\nscript {\n    enum Mode { Fats }\n}\na: Mode = ${S}",
            "#define S \"5sc\"\nunit T: long { sec = 1 }\na: T = ${S}", "#define TRUE \"TRUE\"\na: boolean = ${TRUE}"})
    void valueOfSymbol(@NotNull final String body) {
        final ScriptLoad load = load(Map.of(ScriptLoad.CORPUS_FILE, "#xini 1\n#scripts allow\n" + body + "\n"),
                ScriptLoad.CORPUS_FILE);

        assertThat(load.diagnostics()).flatExtracting(Diagnostic::suggestions).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a comparison gets no change where a second one follows or a pattern stands in front")
    @ValueSource(strings = {"if b = 1 == 1", "if b = 1 = 1", "if b = 1 < 2", "if Some(z) = o", "if None = o"})
    void noComparison(@NotNull final String condition) {
        final ScriptLoad load = load(Map.of(ScriptLoad.CORPUS_FILE, "#xini 1\n#scripts allow\n"
                + "a = ${ let b = true; let o: int? = 4; " + condition + " { 1 } else { 2 } }\n"),
                ScriptLoad.CORPUS_FILE);

        assertThat(load.diagnostics()).anyMatch(diagnostic -> diagnostic.severity().isError());
        assertThat(load.diagnostics()).filteredOn(diagnostic -> diagnostic.severity().isError())
                .flatExtracting(Diagnostic::suggestions).isEmpty();
    }

    /**
     * Applies every certain change of a file alone, then all of them.
     *
     * @param files the files
     * @param variant the variant
     * @param meant the text that the key {@code a} was meant to give, or {@code ?} when nobody can know
     * @param right the files without their mistakes in types, whose values the changed ones may have
     * @return the number of certain changes
     */
    private static int applyCertain(@NotNull final Map<String, String> files, @NotNull final Variant variant,
                                    @NotNull final String meant, @NotNull final Map<String, String> right) {
        final ScriptLoad load = load(files, variant.root());
        final List<Diagnostic> before = sorted(load);
        final Map<String, String> meaning = meaning(load(right, variant.root()));
        int applied = 0;
        for (final Diagnostic diagnostic : before) {
            for (final Suggestion change : certain(diagnostic).toList()) {
                compare(load, load(apply(files, load, before, change), variant.root()), diagnostic, meaning);
                applied++;
            }
        }
        if (applied == 0) {
            return 0;
        }
        final Map<String, String> repaired = rounds(files, variant, FixAppliesTest::certain);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.of(repaired), variant.root())).configOrNull();
        if (config != null) {
            final String key = config.keys().stream().map(Object::toString)
                    .filter(name -> name.equals("a") || name.equals("s.a")).findFirst().orElseThrow();
            assertThat(config.getString(key)).as("value of a").isEqualTo(meant);
        }
        return applied;
    }

    /**
     * Picks one of several choices.
     *
     * @param random the source of the choice
     * @param choices the choices
     * @param <T> the type of a choice
     * @return one of them
     */
    @NotNull
    private static <T> T pick(@NotNull final Random random, @NotNull final List<T> choices) {
        return choices.get(random.nextInt(choices.size()));
    }

    /**
     * Requires that a change can be applied and that neither its title nor its text shows a secret of the corpus.
     *
     * @param name the case
     * @param load the load that offers the change
     * @param change the change
     */
    private static void requireSound(@NotNull final String name, @NotNull final ScriptLoad load,
                                     @NotNull final Suggestion change) {
        final String title = change.message().toPlainString();
        assertThat(SecretViews.containsWindow(title, SecretViews.MARKER)).as("%s: %s", name, title).isFalse();
        assertThat(title.length()).as("%s: %s", name, title).isLessThanOrEqualTo(TextFixes.MAX_TITLE);
        assertThat(change.edits()).as("%s: %s", name, title).isNotEmpty();
        for (final TextEdit edit : change.edits()) {
            final String text = load.graph().sources().unit(edit.span().unit()).text().asString();
            assertThat(SecretViews.containsWindow(edit.replacement(), SecretViews.MARKER)).as("%s: %s", name, title)
                    .isFalse();
            assertThat(edit.span().end()).as("%s: %s", name, title).isLessThanOrEqualTo(text.length());
            for (final int offset : new int[] {edit.span().start(), edit.span().end()}) {
                assertThat(offset > 0 && offset < text.length() && (text.startsWith("\r\n", offset - 1)
                        || Character.isSurrogatePair(text.charAt(offset - 1), text.charAt(offset))))
                        .as("%s: %s splits a character at %s", name, title, offset).isFalse();
            }
        }
    }

    /**
     * Runs one variant of a case.
     *
     * @param directory the directory of the case
     * @param variant the variant
     */
    private static void check(@NotNull final Path directory, @NotNull final Variant variant) {
        final Map<String, String> files = variant.of(read(directory));
        final Map<String, String> expected = new TreeMap<>(files);
        expected.putAll(variant.of(read(directory.resolve("expected"))));
        final ScriptLoad load = load(files, variant.root());
        final List<Diagnostic> before = sorted(load);
        final List<String> offered = before.stream().flatMap(diagnostic -> diagnostic.suggestions().stream()
                .map(change -> code(diagnostic) + (change.applicability() == Applicability.MACHINE_APPLICABLE
                        ? " certain " : " likely ") + change.message().toPlainString())).toList();

        assertThat(String.join("\n", offered) + "\n").isEqualTo(text(directory.resolve("expected.fixes")));
        assertThat(sorted(load(files, variant.root()))).as("diagnostics of a second load").isEqualTo(before);
        final Map<String, String> right = meaning(load(expected, variant.root()));
        for (final Diagnostic diagnostic : before) {
            for (final Suggestion change : diagnostic.suggestions()) {
                final Map<String, String> changed = apply(files, load, before, change);
                compare(load, load(changed, variant.root()), diagnostic, right);
            }
        }
        // of two changes for one mistake the case expects the first
        final Map<String, String> all = rounds(files, variant,
                diagnostic -> diagnostic.suggestions().stream().limit(1));
        assertThat(all).isEqualTo(expected);
        assertThat(load(all, variant.root()).diagnostics().stream().filter(diagnostic -> diagnostic.severity()
                .isAtLeast(Severity.WARNING)).toList()).isEmpty();
        assertThat(values(all, variant.root())).isEqualTo(text(directory.resolve("expected.values")));
        final Map<String, String> certain = rounds(files, variant, FixAppliesTest::certain);
        assertThat(load(certain, variant.root()).diagnostics().stream().flatMap(FixAppliesTest::certain)).isEmpty();
    }

    /**
     * Applies changes and loads the result again until nothing is offered.
     *
     * <p>Two imports go to the same place, so only one of them is applied in a round, and the next round finds the
     * place behind it.
     *
     * @param files the files
     * @param variant the variant
     * @param choice the changes to apply for one diagnostic
     * @return all files, the changed ones replaced
     */
    @NotNull
    private static Map<String, String> rounds(@NotNull final Map<String, String> files, @NotNull final Variant variant,
                                              @NotNull final Function<Diagnostic, Stream<Suggestion>> choice) {
        final Map<String, String> changed = new LinkedHashMap<>(files);
        for (int round = 0; round < MAX_ROUNDS; round++) {
            final ScriptLoad load = load(changed, variant.root());
            final List<Diagnostic> found = sorted(load);
            final Set<Suggestion> chosen = Collections.newSetFromMap(new IdentityHashMap<>());
            found.stream().flatMap(choice).forEach(chosen::add);
            if (chosen.isEmpty()) {
                return changed;
            }
            changed.putAll(texts(changed, load,
                    FixApplier.apply(DiagnosticList.of(found), load.graph().sources(), chosen::contains)));
        }
        throw new AssertionError("changes are still offered after " + MAX_ROUNDS + " rounds");
    }

    /**
     * Selects the certain changes of a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return its certain changes
     */
    @NotNull
    private static Stream<Suggestion> certain(@NotNull final Diagnostic diagnostic) {
        return diagnostic.suggestions().stream()
                .filter(change -> change.applicability() == Applicability.MACHINE_APPLICABLE);
    }

    /**
     * Requires that a change removed its mistake and touched nothing else.
     *
     * @param before the load with the mistake
     * @param after the load of the changed files
     * @param repaired the diagnostic whose change was applied
     * @param right the values of the expected files, which a value with a mistake may turn into
     */
    private static void compare(@NotNull final ScriptLoad before, @NotNull final ScriptLoad after,
                                @NotNull final Diagnostic repaired, @NotNull final Map<String, String> right) {
        final Map<String, Integer> old = counts(before);
        final Map<String, Integer> now = counts(after);
        final String mistake = describe(repaired);
        assertThat(now.getOrDefault(mistake, 0)).as("reports left of %s", mistake).isLessThan(old.get(mistake));
        now.forEach((report, count) -> assertThat(count).as("new report %s", report)
                .isLessThanOrEqualTo(old.getOrDefault(report, 0)));
        final Map<String, String> meaning = meaning(after);
        meaning(before).forEach((path, value) -> assertThat(meaning.get(path)).as("value of %s", path)
                .isIn(value, right.get(path)).isNotNull());
    }

    /**
     * Applies one change.
     *
     * @param files the files
     * @param load the load that offers the change
     * @param diagnostics its diagnostics
     * @param change the change
     * @return all files, the changed ones replaced
     */
    @NotNull
    private static Map<String, String> apply(@NotNull final Map<String, String> files, @NotNull final ScriptLoad load,
                                             @NotNull final List<Diagnostic> diagnostics,
                                             @NotNull final Suggestion change) {
        final Map<String, String> changed = new LinkedHashMap<>(files);
        final FixResult result = FixApplier.apply(DiagnosticList.of(diagnostics), load.graph().sources(),
                candidate -> candidate == change);
        assertThat(result.skipped()).isEmpty();
        final Map<String, String> texts = texts(files, load, result);
        assertThat(texts).as("files that %s changes", change.message().toPlainString()).hasSize(1);
        changed.putAll(texts);
        return changed;
    }

    /**
     * Names the changed texts by their files.
     *
     * @param files the files before the change
     * @param load the load that owns the units
     * @param result the applied changes
     * @return the texts by relative file name; a byte order mark is put back, because no offset counts it
     */
    @NotNull
    private static Map<String, String> texts(@NotNull final Map<String, String> files, @NotNull final ScriptLoad load,
                                             @NotNull final FixResult result) {
        final Map<String, String> texts = new TreeMap<>();
        for (final Map.Entry<SourceId, String> text : result.texts().entrySet()) {
            final ResourceId file = Objects.requireNonNull(
                    load.graph().sources().unit(text.getKey()).resource(), "file");
            final String name = file.displayName();
            texts.put(name, files.get(name).startsWith(MARK) ? MARK + text.getValue() : text.getValue());
        }
        return texts;
    }

    /**
     * Counts the warnings and errors of a load by what they say.
     *
     * @param load the load
     * @return the counts
     */
    @NotNull
    private static Map<String, Integer> counts(@NotNull final ScriptLoad load) {
        final Map<String, Integer> counts = new TreeMap<>();
        load.diagnostics().forEach(diagnostic -> counts.merge(describe(diagnostic), 1, Integer::sum));
        return counts;
    }

    /**
     * Describes a diagnostic without its position, which a change moves.
     *
     * @param diagnostic the diagnostic
     * @return code and message
     */
    @NotNull
    private static String describe(@NotNull final Diagnostic diagnostic) {
        return code(diagnostic) + " " + diagnostic.message().toPlainString();
    }

    /**
     * Names the code of a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return the code
     */
    @NotNull
    private static String code(@NotNull final Diagnostic diagnostic) {
        return Objects.requireNonNull(diagnostic.code(), "code").id();
    }

    /**
     * Lists the diagnostics of a load by position.
     *
     * @param load the load
     * @return the diagnostics, those of the first file first
     */
    @NotNull
    private static List<Diagnostic> sorted(@NotNull final ScriptLoad load) {
        final List<Diagnostic> sorted = new ArrayList<>(load.diagnostics());
        sorted.sort(Comparator.<Diagnostic>comparingInt(diagnostic -> diagnostic.anchorSpan().unit().index())
                .thenComparingInt(diagnostic -> diagnostic.anchorSpan().range().start()));
        return sorted;
    }

    /**
     * Collects type and value of every key that is no script.
     *
     * @param load the load
     * @return the values that could be read, by path; the values of scripts are compared once the file is repaired
     */
    @NotNull
    private static Map<String, String> meaning(@NotNull final ScriptLoad load) {
        final Map<String, String> meaning = new TreeMap<>();
        for (final ResolvedEntry entry : load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).entries()) {
            final String value = FormatMeaningTest.value(entry);
            if (!value.equals("-") && !value.startsWith("script ")) {
                meaning.put(entry.path().toString(), value);
            }
        }
        return meaning;
    }

    /**
     * Loads files with the corpus host.
     *
     * @param files the texts by name
     * @param root the name of the root file
     * @return the load
     */
    @NotNull
    private static ScriptLoad load(@NotNull final Map<String, String> files, @NotNull final String root) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        files.forEach((name, text) -> bytes.put(name, text.getBytes(StandardCharsets.UTF_8)));
        return ScriptLoad.of(bytes, root, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST);
    }

    /**
     * Reads every key of the repaired files through the public API, which runs the scripts.
     *
     * @param files the repaired files
     * @param root the name of the root file
     * @return one line per key
     */
    @NotNull
    private static String values(@NotNull final Map<String, String> files, @NotNull final String root) {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.of(files), root));
        final XiniConfig config = result.configOrNull();
        assertThat(config).as(result.render()).isNotNull();
        final StringBuilder values = new StringBuilder();
        final Map<String, String> meaning = meaning(load(files, root));
        config.keys().forEach(key -> values.append(key).append(" = ").append(read(config, key, meaning)).append('\n'));
        return values.toString();
    }

    /**
     * Reads one key as text.
     *
     * @param config the configuration
     * @param key the key
     * @param meaning the types and values by key, for a list, a map and an enum value, which are no text
     * @return the text
     */
    @NotNull
    private static String read(@NotNull final XiniConfig config, @NotNull final Object key,
                               @NotNull final Map<String, String> meaning) {
        try {
            return config.getString(key.toString());
        } catch (final XiniTypeException notText) {
            return Objects.requireNonNull(meaning.get(key.toString()), notText.getMessage());
        }
    }

    /**
     * Reads the files of a case.
     *
     * @param directory the directory
     * @return the texts by name, without expectations; empty when the directory does not exist
     */
    @NotNull
    private static Map<String, String> read(@NotNull final Path directory) {
        final Map<String, String> files = new TreeMap<>();
        if (!Files.isDirectory(directory)) {
            return files;
        }
        try (Stream<Path> found = Files.list(directory)) {
            for (final Path file : found.filter(Files::isRegularFile).toList()) {
                final String name = file.getFileName().toString();
                if (!ConformanceLayout.isExpectationName(name)) {
                    files.put(name, text(file));
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list " + directory, exception);
        }
        return files;
    }

    /**
     * Reads one file.
     *
     * @param file the file
     * @return its text
     */
    @NotNull
    private static String text(@NotNull final Path file) {
        try {
            return Files.readString(file);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Ways in which the files of a case are written.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Variant {
        /**
         * As they are.
         */
        PLAIN,
        /**
         * With CRLF line ends.
         */
        CRLF,
        /**
         * With a byte order mark.
         */
        MARKED,
        /**
         * Included by another file.
         */
        INCLUDED;

        /**
         * Names the root file.
         *
         * @return the name
         */
        @NotNull
        String root() {
            return this == INCLUDED ? INCLUDER : ScriptLoad.CORPUS_FILE;
        }

        /**
         * Writes the files in this way.
         *
         * @param files the files of the case
         * @return the files to load
         */
        @NotNull
        Map<String, String> of(@NotNull final Map<String, String> files) {
            final Map<String, String> written = new TreeMap<>();
            files.forEach((name, text) -> written.put(name, switch (this) {
                case PLAIN, INCLUDED -> text;
                case CRLF -> text.replace("\n", "\r\n");
                case MARKED -> MARK + text;
            }));
            if (this == INCLUDED) {
                written.put(INCLUDER, "#xini 1\n#scripts allow\n#include '" + ScriptLoad.CORPUS_FILE + "'\n");
            }
            return written;
        }
    }
}
