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
package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.LibraryComment;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations;
import de.splatgames.aether.xini.architecture.support.LibrarySources;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Evaluates the examples of the standard library and compares each value with the comment behind it.
 *
 * <p>The examples of the capability modules need a host and give another value each time, so they are only analysed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryExamplesTest {

    /**
     * List of the built-ins without an implementation.
     */
    private static final String PENDING =
            "xini-architecture-tests/src/test/resources/closed-world/pending-builtins.txt";

    /**
     * Line that names a section.
     */
    private static final Pattern SECTION = Pattern.compile("\\[(.+)]");

    /**
     * Computed key with the value that its comment states.
     */
    private static final Pattern COMPUTED =
            Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)(?:: [^=]+)? = \\$\\{.*} # (.*)");

    /**
     * Key of a flat export with its value.
     */
    private static final Pattern EXPORTED = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)(?:: [^=]+)? = (.*)");

    /**
     * Loader without a capability.
     */
    private static final XiniLoader LOADER = Xini.loader().scripts(ScriptMode.ALLOW).build();

    /**
     * Loader that denies scripts. Its audit analyses a file as if everything were granted and leaves out what only a
     * grant decides, which the audit of a loader that allows scripts does not.
     */
    private static final XiniLoader AUDITOR = Xini.loader().build();

    @Test
    @Timeout(60)
    @DisplayName("every example of the library gives the values that it states")
    void examplesHold() {
        final Repository repository = Repository.current();
        final ListingFile pending = ListingFile.read(repository, PENDING);
        assertThat(pending).as(PENDING).isNotNull();

        final Outcome outcome = run(LibrarySources.read(repository),
                pending.entries().stream().map(ListingFile.Entry::text).collect(Collectors.toSet()));

        assertThat(outcome.findings()).isEmpty();
        assertThat(outcome.evaluated()).isGreaterThan(200);
        assertThat(outcome.analysed()).isEqualTo(6);
        assertThat(outcome.skipped() == 0).as("only a pending built-in is skipped")
                .isEqualTo(pending.entries().isEmpty());
    }

    /**
     * Runs the examples of a library.
     *
     * @param parts parts to read
     * @param pending ids of the built-ins without an implementation
     * @return what was found and how much was run
     */
    @NotNull
    private static Outcome run(@NotNull final List<LibraryPart> parts, @NotNull final Set<String> pending) {
        final Findings findings = Findings.create();
        int evaluated = 0;
        int analysed = 0;
        int skipped = 0;
        for (final LibraryComment comment : LibraryComment.read(parts, LibraryDeclarations.read(parts))) {
            final String subject = comment.subject();
            // The example of a type shows a member, which is pending under the name of the type.
            final boolean waits = pending.stream().anyMatch(id -> id.equals(subject) || id.startsWith(subject + "."));
            for (final LibraryDoc.Example example : comment.doc().examples()) {
                final String place = comment.part().resource().canonical();
                final int line = LibraryComment.lineAt(comment.part(), example.range().start()) + 1;
                if (waits) {
                    skipped++;
                } else if (comment.part().module().equals("prelude")) {
                    evaluated++;
                    evaluate(place, line, example.text(), findings);
                } else {
                    analysed++;
                    analyse(place, line, example.text(), findings);
                }
            }
        }
        return new Outcome(findings.list(), evaluated, analysed, skipped);
    }

    /**
     * Type-checks an example without running it.
     *
     * @param place part that holds the example
     * @param line line of the part that holds the first line of the example
     * @param text the example
     * @param findings list that takes the findings
     */
    private static void analyse(@NotNull final String place, final int line, @NotNull final String text,
                                @NotNull final Findings findings) {
        for (final XiniDiagnostic diagnostic
                : AUDITOR.audit(XiniSource.text("example.xini", text)).analysisDiagnostics()) {
            if (diagnostic.severity() == XiniDiagnostic.Severity.ERROR) {
                findings.add(place, (long) line + diagnostic.line() - 1,
                        diagnostic.code() + ": " + diagnostic.message());
            }
        }
    }

    /**
     * Loads an example, evaluates its computed keys and compares the values.
     *
     * @param place part that holds the example
     * @param line line of the part that holds the first line of the example
     * @param text the example
     * @param findings list that takes the findings
     */
    private static void evaluate(@NotNull final String place, final int line, @NotNull final String text,
                                 @NotNull final Findings findings) {
        final XiniLoadResult result = LOADER.tryLoad(XiniSource.text("example.xini", text));
        final XiniConfig config = result.configOrNull();
        if (config == null || result.hasErrors()) {
            findings.add(place, line, "the example does not load: " + result.codes());
            return;
        }
        final Map<String, String> values = new HashMap<>();
        try {
            final String export = config.snapshot()
                    .export(XiniExport.flatXini().withComputed(XiniExport.Computed.EVALUATE));
            String section = "";
            for (final String written : export.split("\n")) {
                final Matcher header = SECTION.matcher(written);
                final Matcher key = EXPORTED.matcher(written);
                if (header.matches()) {
                    section = header.group(1);
                } else if (key.matches()) {
                    values.put(section + '/' + key.group(1), key.group(2));
                }
            }
        } catch (final XiniException exception) {
            findings.add(place, line, "the example stops with " + exception.code());
            return;
        }
        String section = "";
        int number = line;
        boolean computed = false;
        for (final String written : text.split("\n")) {
            final Matcher header = SECTION.matcher(written);
            if (header.matches()) {
                section = header.group(1);
            } else if (written.contains("${")) {
                computed = true;
                final Matcher key = COMPUTED.matcher(written);
                if (!key.matches()) {
                    findings.add(place, number, "a computed key needs its value in a comment: `" + written + '`');
                } else {
                    final String value = values.get(section + '/' + key.group(1));
                    if (!key.group(2).equals(value)) {
                        findings.add(place, number, key.group(1) + " is " + value + ", the comment says "
                                + key.group(2));
                    }
                }
            }
            number++;
        }
        if (!computed) {
            findings.add(place, line, "the example computes nothing");
        }
    }

    /**
     * Holds the result of a run.
     *
     * @param findings mistakes of the examples
     * @param evaluated number of evaluated examples
     * @param analysed number of examples that were only type-checked
     * @param skipped number of examples that wait for an implementation
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Outcome(@NotNull List<String> findings, int evaluated, int analysed, int skipped) {
    }

    /**
     * Verifies the runner on examples with a mistake.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @Nested
    class CheckerItself {

        @Test
        @DisplayName("accepts true values, and tells keys of one name in two sections apart")
        void acceptsTrueValues() {
            final List<LibraryPart> parts = library("prelude",
                    "a = ${ 1 + 1 } # 2\nb: long = ${ 3L } # 3L\n[other]\na = ${ \"x\" } # \"x\"");

            assertThat(run(parts, Set.of())).isEqualTo(new Outcome(List.of(), 1, 0, 0));
        }

        @Test
        @DisplayName("reports a wrong value at its line")
        void reportsWrongValues() {
            assertThat(run(library("prelude", "a = ${ 1 + 1 } # 3\n[other]\na = ${ 3 } # 3"), Set.of()).findings())
                    .containsExactly("xini:prelude:11: a is 2, the comment says 3");
        }

        @Test
        @DisplayName("reports a value that is not stated, and an example that computes nothing")
        void reportsMissingValues() {
            assertThat(run(library("prelude", "a = ${ 1 }"), Set.of()).findings())
                    .containsExactly("xini:prelude:11: a computed key needs its value in a comment: `a = ${ 1 }`");
            assertThat(run(library("prelude", "a = 1"), Set.of()).findings())
                    .containsExactly("xini:prelude:7: the example computes nothing");
        }

        @Test
        @DisplayName("reports an example that does not load and one that stops")
        void reportsFailures() {
            assertThat(run(library("prelude", "a = ${ gone(1) } # 1"), Set.of()).findings())
                    .singleElement().asString().startsWith("xini:prelude:7: the example does not load: [XINI2");
            assertThat(run(library("prelude", "n: int = 0\na = ${ 1 / self.n } # 1"), Set.of()).findings())
                    .singleElement().asString().startsWith("xini:prelude:7: the example stops with XINI");
        }

        @Test
        @DisplayName("a capability example is type-checked without its grant and never run")
        void analysesCapabilities() {
            assertThat(run(library("clock", "a = ${ clock::now() }\nscript { extern clock; }"), Set.of()))
                    .isEqualTo(new Outcome(List.of(), 0, 1, 0));
            assertThat(run(library("clock", "n: int = 0\na = ${ 1 / self.n }"), Set.of()))
                    .isEqualTo(new Outcome(List.of(), 0, 1, 0));
            assertThat(run(library("clock", "a = ${ 1 + true }"), Set.of()).findings())
                    .singleElement().asString().startsWith("xini:clock:11: XINI2");
        }

        @Test
        @DisplayName("an example waits only while its declaration or a member of its type is pending")
        void skipsPendingExamples() {
            final List<LibraryPart> parts = library("prelude", "a = ${ 1 } # 2");

            assertThat(run(parts, Set.of("T.f"))).isEqualTo(new Outcome(List.of(), 0, 0, 1));
            assertThat(run(parts, Set.of("T"))).isEqualTo(new Outcome(List.of(), 0, 0, 1));
            assertThat(run(parts, Set.of("Text.f")).findings()).hasSize(1);
            assertThat(run(parts, Set.of()).findings()).hasSize(1);
        }

        /**
         * Makes a library with one example, whose keys begin in line 11.
         *
         * @param module module id
         * @param keys keys of the section {@code demo}
         * @return the library
         */
        @NotNull
        private static List<LibraryPart> library(@NotNull final String module, @NotNull final String keys) {
            return List.of(new LibraryPart(ResourceId.parse("xini:" + module), module, "#xini 1.1\n#module xini."
                    + module + "\n//! A part.\nscript {\n/// T.\n/// ```xini\n/// #xini 1\n/// #scripts allow\n///\n"
                    + "/// [demo]\n" + keys.lines().map(line -> "/// " + line + '\n').collect(Collectors.joining())
                    + "/// ```\n#[intrinsic] pub type T;\n}\n"));
        }
    }
}
