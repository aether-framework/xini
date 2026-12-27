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
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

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
    @DisplayName("a secret of three characters is not compared")
    void shortSecret() {
        assertThat(check("#xini 1.1\n/// Use abc here.\nsecret password = 'abc'\n")).isEmpty();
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
