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

package de.splatgames.aether.xini.model.doc;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves what the documentation check reports for the doc comments of one file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("DocumentationCheck")
class DocumentationCheckTest {

    /**
     * Proves that an unknown tag is named, with the tag it is close to.
     */
    @Test
    @DisplayName("an unknown tag is XINI0123 with the closest tag")
    void unknownTag() {
        final List<Diagnostic> found = check("#xini 1.1\n/// The port.\n/// @returns the port\nport = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0123 unknown tag `@returns`");
        assertThat(helps(found.getFirst())).containsExactly("did you mean `@return`?");
    }

    /**
     * Proves that a tag for what the declaration says itself points to the declaration.
     */
    @Test
    @DisplayName("@default is XINI0123 with the help that the value is the default")
    void factTag() {
        final List<Diagnostic> found = check("#xini 1.1\n/// The port.\n/// @default 8080\nport = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0123 unknown tag `@default`");
        assertThat(helps(found.getFirst())).containsExactly("the default is the value of the key");
    }

    /**
     * Proves that a tag given twice is reported at its second line.
     */
    @Test
    @DisplayName("@since given twice is XINI0124")
    void sinceTwice() {
        assertThat(lines(check("#xini 1.1\n/// The port.\n/// @since 0.2\n/// @since 0.3\nport = 8080\n")))
                .containsExactly("XINI0124 `@since` is given twice");
    }

    /**
     * Proves that a function tag on a key is reported.
     */
    @Test
    @DisplayName("@param on a key is XINI0124")
    void paramOnKey() {
        assertThat(lines(check("#xini 1.1\n/// The port.\n/// @param x the x\nport = 8080\n")))
                .containsExactly("XINI0124 `@param` applies to functions, methods and attribute declarations");
    }

    /**
     * Proves that a link to a key path that names nothing is reported with the close path.
     */
    @Test
    @DisplayName("an unknown key path is XINI0120 with did you mean")
    void brokenLink() {
        final List<Diagnostic> found = check("#xini 1.1\n[server]\n/// Falls back to [server.prot].\nport = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0120 unresolved link `server.prot`");
        assertThat(helps(found.getFirst())).containsExactly("did you mean `server.port`?");
    }

    /**
     * Proves that links that resolve, and bracketed prose, report nothing.
     */
    @Test
    @DisplayName("resolved links and prose report nothing")
    void resolvedLinks() {
        assertThat(check("#xini 1.1\n[server]\n/// See [server.port], [key@server.port], [`server`], [0, 1],\n"
                + "/// [the site](https://example.org) and [Ticks].\nport = 8080\n")).isEmpty();
    }

    /**
     * Proves that a destination that is neither a target nor an allowed address is reported.
     */
    @Test
    @DisplayName("a javascript destination is XINI0120")
    void badDestination() {
        final List<Diagnostic> found = check("#xini 1.1\n/// See [this](javascript:x).\nport = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0120 unresolved link `javascript:x`");
        assertThat(helps(found.getFirst()))
                .containsExactly("a link goes to a declaration or to an `https`, `http` or `mailto` URL");
    }

    /**
     * Proves that a target naming a module and a section is ambiguous.
     */
    @Test
    @DisplayName("a module and a section of one name are XINI0121")
    void ambiguousLink() {
        final List<Diagnostic> found = check("#xini 1.1\n#module app.db\n//! See [app.db].\n\n[app.db]\nurl = 'x'\n");
        assertThat(lines(found)).containsExactly("XINI0121 `app.db` names a module and a section");
        assertThat(helps(found.getFirst())).containsExactly("write `module@app.db`", "write `section@app.db`");
    }

    /**
     * Proves that an example without a marker is reported.
     */
    @Test
    @DisplayName("an example without #xini is XINI0125")
    void exampleWithoutMarker() {
        final List<Diagnostic> found = check("#xini 1.1\n/// The port.\n///\n/// ```xini\n/// port = 1\n/// ```\n"
                + "port = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0125 example 1 of `port` is no file");
        assertThat(helps(found.getFirst())).containsExactly("an example is a file; begin it with `#xini 1.1`");
    }

    /**
     * Proves that an unknown option of an example is reported.
     */
    @Test
    @DisplayName("an unknown example option is XINI0123")
    void unknownOption() {
        assertThat(lines(check("#xini 1.1\n/// The port.\n///\n/// ```xini,run\n/// #xini 1.1\n/// ```\n"
                + "port = 8080\n"))).containsExactly("XINI0123 unknown example option `run`");
    }

    /**
     * Proves that documentation repeating a secret value is an error that names the key.
     */
    @Test
    @DisplayName("a secret value in a doc comment is XINI0127")
    void secretInDoc() {
        final List<Diagnostic> found = check("#xini 1.1\n/// Use Hunter-22 here.\nsecret password = 'hunter22'\n");
        assertThat(lines(found)).containsExactly("XINI0127 the documentation contains the value of secret key "
                + "`password`");
        assertThat(found.getFirst().message().toPlainString()).doesNotContain("hunter");
    }

    /**
     * Proves that a short secret value is not compared.
     */
    @Test
    @DisplayName("a secret that is too short as read or after normalisation is not compared")
    void shortSecret() {
        assertThat(check("#xini 1.1\n/// Use abc here.\nsecret password = 'abc'\n")).isEmpty();
        assertThat(check("#xini 1.1\n/// Use a here.\nsecret password = '!!!!a'\n")).isEmpty();
    }

    /**
     * Proves that a file before version 1.1 is not checked.
     */
    @Test
    @DisplayName("a file at 1.0 is not checked")
    void oldVersion() {
        assertThat(check("#xini 1.0\n/// @returns [server.prot]\nport = 8080\n")).isEmpty();
    }

    /**
     * Proves that the written text of a computed value is not compared.
     */
    @Test
    @DisplayName("a computed secret is not compared")
    void computedSecret() {
        assertThat(codes(check("#xini 1.1\n#scripts allow\n/// Set env API_TOKEN first.\n"
                + "secret token = ${ env(\"API_TOKEN\") }\n"))).doesNotContain("XINI0127");
    }

    /**
     * Proves that a symbol reference compares the value of the symbol and not its name.
     */
    @Test
    @DisplayName("a secret referring to a symbol compares the value and not the name")
    void symbolSecret() {
        assertThat(codes(check("#xini 1.1\n#define SHARED_TOKEN 'hunter22'\n/// Set by SHARED_TOKEN.\n"
                + "secret token = ${ SHARED_TOKEN }\n"))).doesNotContain("XINI0127");
        assertThat(codes(check("#xini 1.1\n#define SHARED_TOKEN 'hunter22'\n/// It is hunter22.\n"
                + "secret token = ${ SHARED_TOKEN }\n"))).contains("XINI0127");
    }

    /**
     * Proves that a secret is found only as whole words.
     */
    @Test
    @DisplayName("a secret matches whole words only")
    void secretWordBoundaries() {
        assertThat(check("#xini 1.1\n/// The latest build.\nsecret a = 'test'\n")).isEmpty();
        assertThat(check("#xini 1.1\n/// Port 12345.\nsecret a = 1_234\n")).isEmpty();
        assertThat(check("#xini 1.1\n/// Testing.\nsecret a = 'test'\n")).isEmpty();
        assertThat(codes(check("#xini 1.1\n/// Use 1,234 here.\nsecret a = 1_234\n"))).containsExactly("XINI0127");
        assertThat(codes(check("#xini 1.1\n/// Use HUNT ER-22.\nsecret a = 'hunter22'\n")))
                .containsExactly("XINI0127");
        assertThat(codes(check("#xini 1.1\n/// Use hunter\n/// 22 now.\nsecret a = 'hunter22'\n")))
                .containsExactly("XINI0127");
    }

    /**
     * Proves that the shortest compared secret is four characters.
     */
    @Test
    @DisplayName("a secret counts its characters, not its letters")
    void secretLength() {
        assertThat(codes(check("#xini 1.1\n/// Use a-b now.\nsecret a = 'a-b-'\n"))).containsExactly("XINI0127");
        assertThat(check("#xini 1.1\n/// Use ab now.\nsecret a = 'ab-'\n")).isEmpty();
        assertThat(check("#xini 1.1\n/// Anything.\nsecret a = '----'\n")).isEmpty();
    }

    /**
     * Proves that a link reference definition wins over a doc target of the same label.
     */
    @Test
    @DisplayName("a link reference definition wins over a doc target")
    void definitionWins() {
        assertThat(check("#xini 1.1\n/// See [the docs][docs.site] and [Docs.Site] and [docs.site][].\n///\n"
                + "/// [docs.site]: https://example.org/docs\nport = 8080\n")).isEmpty();
    }

    /**
     * Proves that addresses, images and indented code refer to nothing.
     */
    @Test
    @DisplayName("addresses, images and indented code refer to nothing")
    void refersToNothing() {
        assertThat(check("#xini 1.1\n/// <https://example.org/a[b.c]> and https://example.org/q?x[a.b]=1 end.\n"
                + "/// ![logo](logo.png) ![other.png] [site](<https://example.org/a>) [s](https://e.org/a_(b))\n"
                + "/// [a.b](https://example.org \"title\") \\[c.d]\n///\n///     [e.f] indented\n"
                + "port = 8080\n")).isEmpty();
    }

    /**
     * Proves that a relative destination is no address and no target.
     */
    @Test
    @DisplayName("a relative destination is broken with the help for destinations")
    void relativeDestination() {
        final List<Diagnostic> found = check("#xini 1.1\n/// See [guide](guide.md).\nport = 8080\n");
        assertThat(lines(found)).containsExactly("XINI0120 unresolved link `guide.md`");
        assertThat(helps(found.getFirst()))
                .containsExactly("a link goes to a declaration or to an `https`, `http` or `mailto` URL");
    }

    /**
     * Proves that the brackets of a @see are no part of its target.
     */
    @Test
    @DisplayName("@see with brackets names the target without them")
    void seeBrackets() {
        assertThat(check("#xini 1.1\n[server]\n/// The port.\n/// @see [server.port]\n"
                + "/// @see <https://example.org>\n/// @see [the site](https://example.org)\nport = 1\n")).isEmpty();
        assertThat(lines(check("#xini 1.1\n[server]\n/// The port.\n/// @see [server.prot]\nport = 1\n")))
                .containsExactly("XINI0120 unresolved link `server.prot`");
    }

    /**
     * Proves that a fence closes only with its own mark and length.
     */
    @Test
    @DisplayName("a fence is read as the doc reader reads it")
    void fences() {
        assertThat(check("#xini 1.1\n/// ````text\n/// ```\n/// [a.b]\n/// ~~~~\n/// [c.d]\n/// ````\n"
                + "port = 1\n")).isEmpty();
        assertThat(codes(check("#xini 1.1\n///     ```\n///\n/// [a.b]\nport = 1\n"))).containsExactly("XINI0120");
        assertThat(codes(check("#xini 1.1\n/// ``` `x` ```\n/// [a.b]\nport = 1\n"))).containsExactly("XINI0120");
    }

    /**
     * Proves that a target may use letters beyond ASCII.
     */
    @Test
    @DisplayName("a target may use any letter")
    void unicodeTarget() {
        assertThat(lines(check("#xini 1.1\n/// See [größe.max].\nport = 1\n")))
                .containsExactly("XINI0120 unresolved link `größe.max`");
    }

    /**
     * Proves that the time of the check grows with the number of broken links and secrets, not with their square.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("twice the links and secrets take about twice the time")
    void scales() {
        time(500);
        final long small = time(2_000);
        final long large = time(4_000);
        assertThat(large).isLessThan(3 * Math.max(small, 100_000_000L));
    }

    /**
     * Times the check of a file with that many secret keys, each with a broken link in its comment.
     *
     * @param keys number of keys
     * @return the best time of two runs in nanoseconds
     */
    private static long time(final int keys) {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        for (int index = 0; index < keys; index++) {
            text.append("/// See [missing.key").append(index).append("] for more about this one.\n")
                    .append("secret key").append(index).append(" = 'value-").append(index).append("-x'\n");
        }
        final ModelLoads.Load load = ModelLoads.load("app.xini", text.toString());
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 2; run++) {
            final long start = System.nanoTime();
            assertThat(DocumentationCheck.check(graph, snapshot, Cancellation.NONE)).hasSize(keys);
            best = Math.min(best, System.nanoTime() - start);
        }
        return best;
    }

    /**
     * Proves that a doc comment in script code that documents nothing is reported.
     */
    @Test
    @DisplayName("a script doc comment without a target is XINI0103")
    void danglingScriptDoc() {
        final List<Diagnostic> found = check("#xini 1.1\n#scripts allow\nscript {\n    fn f() -> int {\n"
                + "        /// Nothing.\n        let x = 1;\n        x\n    }\n}\nport = 1\n");
        assertThat(lines(found)).containsExactly("XINI0103 this doc comment in script code documents nothing");
    }

    /**
     * Proves that a script doc comment before a function documents it and is not reported.
     */
    @Test
    @DisplayName("a script doc comment before a function is no XINI0103")
    void scriptDocOnFunction() {
        assertThat(check("#xini 1.1\n#scripts allow\nscript {\n    /// Doubles.\n    fn f(x: int) -> int {\n"
                + "        x * 2\n    }\n}\nport = 1\n")).isEmpty();
    }

    /**
     * Proves that a doc comment of a pub function that links to a private one is reported.
     */
    @Test
    @DisplayName("a pub doc that links to a private function is XINI0122")
    void privateLink() {
        final List<Diagnostic> found = check("#xini 1.1\n#scripts allow\nscript {\n    fn helper() -> int {\n"
                + "        1\n    }\n    /// Uses [helper()].\n    pub fn api() -> int {\n"
                + "        helper()\n    }\n}\nport = 1\n");
        assertThat(lines(found)).containsExactly(
                "XINI0122 the doc of pub member `api` links to `helper`, which other files cannot see");
    }

    /**
     * Proves that a private doc may link to a private function.
     */
    @Test
    @DisplayName("a private doc may link to a private function")
    void privateLinkFromPrivate() {
        assertThat(check("#xini 1.1\n#scripts allow\nscript {\n    fn helper() -> int {\n"
                + "        1\n    }\n    /// Uses [helper()].\n    fn api() -> int {\n"
                + "        helper()\n    }\n}\nport = 1\n")).isEmpty();
    }

    /**
     * Proves that a link with a close name carries the change to that name.
     */
    @Test
    @DisplayName("a link with a close name carries the change to it")
    void linkFix() {
        final List<Diagnostic> found = check("#xini 1.1\n[server]\n/// See [server.prot].\nport = 8080\n");
        assertThat(found).hasSize(1);
        assertThat(found.getFirst().suggestions()).hasSize(1);
        assertThat(found.getFirst().suggestions().getFirst().message().toPlainString())
                .isEqualTo("Change to `server.port`");
        assertThat(found.getFirst().suggestions().getFirst().edits().getFirst().replacement())
                .isEqualTo("server.port");
    }

    /**
     * Proves that an allow-by-default lint is reported only when a level enables it.
     */
    @Test
    @DisplayName("missing-docs is reported only when enabled")
    void missingDocsLevel() {
        final String text = "#xini 1.1\n#module app.lib\n#scripts allow\nscript {\n"
                + "    /// Doubles.\n    pub fn twice(x: int) -> int = x * 2;\n"
                + "    pub fn helper(x: int) -> int = x * 2;\n    fn hidden(x: int) -> int = x;\n}\nport = 1\n";
        assertThat(check(text)).isEmpty();
        assertThat(lines(check(text, Map.of("missing-docs", LintLevel.WARN), null))).containsExactlyInAnyOrder(
                "XINI0128 `app.lib` has no documentation", "XINI0128 `helper` has no documentation");
        assertThat(check(text, Map.of("missing-docs", LintLevel.DENY), null).getFirst().severity())
                .isEqualTo(Severity.ERROR);
        assertThat(check("#xini 1.1\n/// See [a.b].\nport = 1\n", Map.of("XINI0120", LintLevel.ALLOW), null))
                .isEmpty();
    }

    /**
     * Proves that an example that does not load is reported at the doc line of its first error.
     */
    @Test
    @DisplayName("an example that does not load is XINI0125 at its error")
    void exampleDoesNotLoad() {
        final String text = "#xini 1.1\n/// The port.\n///\n/// ```xini\n/// #xini 1.1\n/// port = 1\n"
                + "/// port = 2\n/// ```\nport = 1\n";
        final List<Diagnostic> found = check(text, Map.of(), DocumentationCheckTest::example);
        assertThat(lines(found)).containsExactly("XINI0125 example 1 of `port` does not load");
        final Diagnostic diagnostic = found.getFirst();
        assertThat(text.substring(diagnostic.anchorSpan().range().start(), diagnostic.anchorSpan().range().end()))
                .isEqualTo("port");
        assertThat(text.lastIndexOf("/// port = 2") + 4).isEqualTo(diagnostic.anchorSpan().range().start());
        assertThat(diagnostic.labels()).hasSize(1);
        assertThat(helps(diagnostic)).hasSize(1).first().asString().startsWith("error[XINI").contains("`port`");
    }

    /**
     * Proves that an example that loads passes, and one marked ignore is never loaded.
     */
    @Test
    @DisplayName("an example that loads passes, an ignored one is not loaded")
    void exampleLoads() {
        assertThat(check("#xini 1.1\n/// The port.\n///\n/// ```xini\n/// #xini 1.1\n/// port = 1\n/// ```\n"
                + "port = 1\n", Map.of(), DocumentationCheckTest::example)).isEmpty();
        final int[] calls = {0};
        assertThat(check("#xini 1.1\n/// The port.\n///\n/// ```xini,ignore\n/// #xini 1.1\n/// port = 1\n"
                + "/// port = 2\n/// ```\nport = 1\n", Map.of(), (file, text, cancellation) -> {
                    calls[0]++;
                    return example(file, text, cancellation);
                })).isEmpty();
        assertThat(calls[0]).isZero();
    }

    /**
     * Proves that fails= holds only for an example that fails with that code.
     */
    @Test
    @DisplayName("fails= expects an error of its code")
    void exampleFails() {
        final String doubled = "/// ```xini,fails=XINI%s\n/// #xini 1.1\n/// port = 1\n/// port = 2\n/// ```\n";
        final String duplicate = codes(example(null, "#xini 1.1\nport = 1\nport = 2\n", Cancellation.NONE)
                .diagnostics()).getFirst().substring(4);
        assertThat(check("#xini 1.1\n/// The port.\n///\n" + doubled.formatted(duplicate) + "port = 1\n",
                Map.of(), DocumentationCheckTest::example)).isEmpty();
        assertThat(lines(check("#xini 1.1\n/// The port.\n///\n" + doubled.formatted("9999") + "port = 1\n",
                Map.of(), DocumentationCheckTest::example)))
                .containsExactly("XINI0125 example 1 of `port` fails with XINI" + duplicate + ", not XINI9999");
        assertThat(lines(check("#xini 1.1\n/// The port.\n///\n/// ```xini,fails=XINI1234\n/// #xini 1.1\n"
                + "/// port = 1\n/// ```\nport = 1\n", Map.of(), DocumentationCheckTest::example)))
                .containsExactly("XINI0125 example 1 of `port` loads, but `fails=XINI1234` expects an error");
    }

    /**
     * Proves that a check loads at most 1,024 examples and says so once.
     */
    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a check loads at most 1,024 examples")
    void exampleBudget() {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        for (int index = 0; index < 1_030; index++) {
            text.append("/// Key.\n///\n/// ```xini\n/// #xini 1.1\n/// ```\nk").append(index).append(" = 1\n");
        }
        final int[] calls = {0};
        final List<Diagnostic> found = check(text.toString(), Map.of(), (file, example, cancellation) -> {
            calls[0]++;
            return new DocumentationCheck.ExampleOutcome(List.of(), file.unit().id(), 0);
        });
        assertThat(calls[0]).isEqualTo(1_024);
        assertThat(lines(found)).containsExactly(
                "XINI0126 the documentation of `k1024` exceeds 1,024 examples per check");
    }

    /**
     * Proves that an attribute between or before doc lines does not change what they document.
     */
    @Test
    @DisplayName("doc lines and attribute lines interleave")
    void attributesInterleave() {
        final String head = "#xini 1.1\n#module app.lib\n#scripts allow\nscript {\n    fn helper() -> int = 1;\n";
        final String api = "    pub fn api() -> int = helper();\n}\nport = 1\n";
        for (final String docs : List.of("    /// Uses [helper()].\n    @deprecated\n",
                "    @deprecated\n    /// Uses [helper()].\n",
                "    /// Runs.\n    @deprecated\n    /// Uses [helper()].\n")) {
            assertThat(lines(check(head + docs + api))).as(docs).containsExactly(
                    "XINI0122 the doc of pub member `api` links to `helper`, which other files cannot see");
            assertThat(lines(check(head + docs + api, Map.of("missing-docs", LintLevel.WARN), null))).as(docs)
                    .noneMatch(line -> line.contains("`api`") && line.startsWith("XINI0128"));
        }
        assertThat(lines(check(head + "    @deprecated\n" + api, Map.of("missing-docs", LintLevel.WARN), null)))
                .contains("XINI0128 `api` has no documentation")
                .noneMatch(line -> line.contains("`deprecated`"));
        assertThat(lines(check("#xini 1.1\n#scripts allow\nscript {\n    /// ```xini\n    /// x = 1\n"
                + "    /// ```\n    @deprecated\n    pub fn api() -> int = 1;\n}\nport = 1\n")))
                .containsExactly("XINI0125 example 1 of `api` is no file");
        assertThat(lines(check(head + "    /// Uses it.\n\n    @deprecated\n    /// Doc.\n" + api)))
                .containsExactly("XINI0103 this doc comment in script code documents nothing");
        assertThat(lines(check(head + "    /// Uses it.\n\n" + api)))
                .containsExactly("XINI0103 this doc comment in script code documents nothing");
    }

    /**
     * Proves that the quick fix of a broken link changes the target and not the label or the kind.
     */
    @Test
    @DisplayName("the change to a close name edits the target only")
    void linkFixTarget() {
        final String text = "#xini 1.1\n[server]\n/// See [server.prot](server.prot).\nport = 8080\n";
        assertThat(edited(text)).isEqualTo("#xini 1.1\n[server]\n/// See [server.prot](server.port).\nport = 8080\n");
        assertThat(edited("#xini 1.1\n[sects]\n/// See [section@sect].\nport = 8080\n"))
                .isEqualTo("#xini 1.1\n[sects]\n/// See [section@sects].\nport = 8080\n");
        assertThat(edited("#xini 1.1\n[server]\n/// See [server.prot][server.prot].\nport = 8080\n"))
                .isEqualTo("#xini 1.1\n[server]\n/// See [server.prot][server.port].\nport = 8080\n");
        assertThat(edited("#xini 1.1\n[server]\n/// Port.\n/// @see [server.prot](server.prot)\nport = 8080\n"))
                .isEqualTo("#xini 1.1\n[server]\n/// Port.\n/// @see [server.prot](server.port)\nport = 8080\n");
    }

    /**
     * Applies the only suggestion of the check.
     *
     * @param text file text
     * @return the edited text
     */
    @NotNull
    private static String edited(@NotNull final String text) {
        final List<Diagnostic> found = check(text);
        assertThat(found).hasSize(1);
        final var edit = found.getFirst().suggestions().getFirst().edits().getFirst();
        return text.substring(0, edit.span().range().start()) + edit.replacement()
                + text.substring(edit.span().range().end());
    }

    /**
     * Proves that a method takes the visibility of its type.
     */
    @Test
    @DisplayName("a method of a pub type is as visible as its type")
    void methodVisibility() {
        final String text = "#xini 1.1\n#module app.lib\n#scripts allow\nscript {\n"
                + "    %sstruct S { x: int }\n    impl S {\n        fn get(self) -> int = self.x;\n    }\n"
                + "    /// Uses [get()].\n    pub fn api() -> int = 1;\n}\nport = 1\n";
        assertThat(check(text.formatted("pub "))).isEmpty();
        assertThat(codes(check(text.formatted("")))).containsExactly("XINI0122");
        assertThat(lines(check(text.formatted("pub "), Map.of("missing-docs", LintLevel.WARN), null)))
                .contains("XINI0128 `get` has no documentation");
        assertThat(lines(check(text.formatted(""), Map.of("missing-docs", LintLevel.WARN), null)))
                .noneMatch(line -> line.startsWith("XINI0128 `get`"));
    }

    /**
     * Proves that the column of an error in an indented example is the column in the doc line.
     */
    @Test
    @DisplayName("an indented fence keeps the column of its errors")
    void indentedFence() {
        final String text = "#xini 1.1\n/// The port.\n///\n///  ```xini\n///  #xini 1.1\n///  port = 1\n"
                + "///  port = 2\n///  ```\nport = 1\n";
        final Diagnostic diagnostic = check(text, Map.of(), DocumentationCheckTest::example).getFirst();
        assertThat(diagnostic.anchorSpan().range().start()).isEqualTo(text.lastIndexOf("///  port = 2") + 5);
    }

    /**
     * Proves that an error of an unknown unit is labelled at the fence.
     */
    @Test
    @DisplayName("without the unit of the example the error stands at the fence")
    void unknownExampleUnit() {
        final String text = "#xini 1.1\n/// ```xini\n/// #xini 1.1\n/// port = 1\n/// port = 2\n/// ```\nport = 1\n";
        final Diagnostic diagnostic = check(text, Map.of(), (file, written, cancellation) -> {
            final DocumentationCheck.ExampleOutcome real = example(file, written, cancellation);
            return new DocumentationCheck.ExampleOutcome(real.diagnostics(), null, 0);
        }).getFirst();
        assertThat(diagnostic.anchorSpan().range().start()).isEqualTo(text.indexOf("```"));
    }

    /**
     * Proves that loading examples stops when their loads have read the budget.
     */
    @Test
    @DisplayName("examples stop loading when their loads have read 16 MiB")
    void exampleReadBudget() {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        for (int index = 0; index < 40; index++) {
            text.append("/// Key.\n///\n/// ```xini\n/// #xini 1.1\n/// ```\nk").append(index).append(" = 1\n");
        }
        final int[] calls = {0};
        final List<Diagnostic> found = check(text.toString(), Map.of(), (file, example, cancellation) -> {
            calls[0]++;
            return new DocumentationCheck.ExampleOutcome(List.of(), file.unit().id(), 1L << 20);
        });
        assertThat(calls[0]).isEqualTo(16);
        assertThat(lines(found)).containsExactly(
                "XINI0126 the documentation of `k16` exceeds 16 MiB read by examples per check");
    }

    /**
     * Loads one example as its own file, as the facade does.
     *
     * @param file the documented file
     * @param text the text of the example
     * @param cancellation cancellation
     * @return the diagnostics of the load
     */
    @NotNull
    private static DocumentationCheck.ExampleOutcome example(@Nullable final XiniDocument file,
                                                             @NotNull final String text,
                                                             @NotNull final Cancellation cancellation) {
        final ModelLoads.Load load = ModelLoads.load("example.xini", text);
        final List<Diagnostic> found = load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(),
                Accumulator.DIAGNOSTICS);
        return new DocumentationCheck.ExampleOutcome(found,
                load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()).root().unit().id(), text.length());
    }

    /**
     * Runs the check on one file with lint levels and an example loader.
     *
     * @param text file text
     * @param levels lint levels
     * @param examples example loader, or {@code null}
     * @return the diagnostics
     */
    @NotNull
    private static List<Diagnostic> check(@NotNull final String text, @NotNull final Map<String, LintLevel> levels,
                                          @Nullable final DocumentationCheck.ExampleLoader examples) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", text);
        return DocumentationCheck.check(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()), levels, examples, Cancellation.NONE);
    }

    /**
     * Describes each diagnostic by its code.
     *
     * @param found diagnostics
     * @return the codes
     */
    @NotNull
    private static List<String> codes(@NotNull final List<Diagnostic> found) {
        return found.stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Runs the check on one file.
     *
     * @param text file text
     * @return the diagnostics
     */
    @NotNull
    private static List<Diagnostic> check(@NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", text);
        return DocumentationCheck.check(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()), Cancellation.NONE);
    }

    /**
     * Describes each diagnostic by its code and message.
     *
     * @param found diagnostics
     * @return one line each
     */
    @NotNull
    private static List<String> lines(@NotNull final List<Diagnostic> found) {
        return found.stream().map(diagnostic -> diagnostic.code().id() + " "
                + diagnostic.message().toPlainString()).toList();
    }

    /**
     * Returns the texts of the notes of one diagnostic.
     *
     * @param diagnostic diagnostic
     * @return the note texts
     */
    @NotNull
    private static List<String> helps(@NotNull final Diagnostic diagnostic) {
        return diagnostic.notes().stream().map(note -> note.message().toPlainString()).toList();
    }
}
