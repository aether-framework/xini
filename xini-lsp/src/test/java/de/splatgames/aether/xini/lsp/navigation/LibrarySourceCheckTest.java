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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.xini.lsp.XiniServer;
import de.splatgames.aether.xini.lsp.diagnostic.XiniLspCodes;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a source file of the standard library is checked for what its syntax allows and the library cannot
 * have.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LibrarySourceCheckTest {

    /**
     * Root of the tree in memory.
     */
    @NotNull
    private static final String ROOT = "file:///w/lib/";

    /**
     * Address of the source file about the clock.
     */
    @NotNull
    private static final String CLOCK = ROOT + "capability/clock.xini";

    /**
     * Address of the source file about options.
     */
    @NotNull
    private static final String OPTION = ROOT + "prelude/outcome/option.xini";

    @Test
    @DisplayName("every real mistake in a source file is an error with the code of its kind")
    void mistakesAreReported() {
        final String clock = clock();
        final String script = "script {\n";
        final List<String[]> cases = List.of(
                new String[] {clock.replace("-> offsetdatetime", "-> offsetdatetme"), "ERROR XINI2202"},
                new String[] {clock.replace("#[intrinsic]\n    pub fn now", "#[intrinsci]\n    pub fn now"),
                        "ERROR XINI2116"},
                new String[] {clock.replace("#[intrinsic]\n    pub fn now",
                        "#[stable(since = \"1.0\")]\n    pub fn now"), "ERROR XINI2116"},
                new String[] {clock.replace("#module xini.clock", "#module xini.nope"), "ERROR XINI1500"},
                new String[] {clock.replace(script, "a = 1\n" + script), "ERROR XINI7203"},
                new String[] {clock.replace(script, "[s]\n" + script), "ERROR XINI7203"},
                new String[] {clock + "b =\n", "ERROR XINI7203"},
                new String[] {clock.replace("#[intrinsic]\n    ", ""), "ERROR XINI7203"},
                new String[] {clock.replace("pub fn unix_millis()", "pub fn now()"), "ERROR XINI2203"},
                new String[] {clock.replace("/// Returns the current date and time in UTC. The",
                        "/// Returns [no_such_thing] in UTC. The"), "WARNING XINI7204"});
        for (final String[] each : cases) {
            assertThat(each[0]).isNotEqualTo(clock);
            try (XiniAnalysis fixture = open(CLOCK, each[0])) {
                assertThat(messages(fixture)).as(each[1]).anyMatch(message -> message.startsWith(each[1] + ' '));
            }
        }
    }

    @Test
    @DisplayName("misspelled bounds, constants, attributes and repeated names are reported")
    void declarationMistakesAreReported() {
        final List<String[]> cases = List.of(
                new String[] {"pub fn f<T: ordd>(a: T) -> T { a }", "ERROR XINI2202"},
                new String[] {"pub fn f<T>(a: T) -> T where T: ordd { a }", "ERROR XINI2202"},
                new String[] {"pub const A: int = 1;\npub const A: int = 2;", "ERROR XINI2203"},
                new String[] {"#[stable]\npub fn f() -> int { 1 }", "ERROR XINI7203"},
                new String[] {"#[stable(version = \"one\")]\npub fn f() -> int { 1 }", "ERROR XINI7203"},
                new String[] {"#[stable(version = 1)]\npub fn f() -> int { 1 }", "ERROR XINI7203"},
                new String[] {"#[intrinsic]\npub fn f() -> int { 1 }", "ERROR XINI7203"},
                new String[] {"pub struct P { a: int, a: int }", "ERROR XINI2203"},
                new String[] {"pub fn f(a: int, a: int) -> int { a }", "ERROR XINI2203"},
                new String[] {"pub struct Q { a: int }\nimpl Q { pub fn m() -> int { 1 } }\n"
                        + "impl Q { pub fn m() -> int { 2 } }", "ERROR XINI2203"});
        for (final String[] each : cases) {
            try (XiniAnalysis fixture = open(CLOCK, "#xini 1.1\n#module xini.clock\nscript {\n" + each[0]
                    + "\n}\n")) {
                assertThat(messages(fixture)).as(each[0]).anyMatch(message -> message.startsWith(each[1] + ' '));
            }
        }
    }

    @Test
    @DisplayName("a wrong documentation tag is reported at its line, in a file doc and at a declaration")
    void tagMistakesAreReported() {
        final List<String[]> cases = List.of(
                new String[] {"@author", "`@author` has no name"},
                new String[] {"@author <https://example.org>", "`@author` has no name"},
                new String[] {"@author Ada <ada@example.org>", "is written `<https://...>`"},
                new String[] {"@author Ada\n%s @author Ada", "named twice"},
                new String[] {"@since 1.0", "`@since` is not written in the library"},
                new String[] {"@authors Ada", "the library has the tags"});
        for (final String[] each : cases) {
            for (final String mark : List.of("//!", "///")) {
                final String comment = mark + " Text.\n" + mark + " " + each[0].replace("%s", mark) + "\n";
                final String text = "#xini 1.1\n#module xini.clock\n" + (mark.equals("//!") ? comment : "")
                        + "script {\n" + (mark.equals("///") ? comment : "") + "pub fn f() -> int { 1 }\n}\n";
                try (XiniAnalysis fixture = open(CLOCK, text)) {
                    assertThat(messages(fixture)).as(text).singleElement().asString().startsWith("ERROR XINI7203 ")
                            .contains(each[1]);
                    final var label = fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE).getFirst()
                            .diagnostic().labels().get(0).span();
                    assertThat(label.start()).as(text).isEqualTo(text.lastIndexOf(" @") + 1);
                }
            }
        }
    }

    @Test
    @DisplayName("the same person with and without an address, or spelled in two normal forms, is named twice")
    void samePersonIsNamedTwice() {
        for (final String second : List.of("Ren\u00e9", "Rene\u0301 <https://example.org/r>")) {
            final String text = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Rene\u0301\n//! @author "
                    + second + "\n";
            try (XiniAnalysis fixture = open(CLOCK, text)) {
                assertThat(messages(fixture)).as(second).singleElement().asString().contains("named twice");
            }
        }
        final String different = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Ada\n//! @author ada\n";
        try (XiniAnalysis fixture = open(CLOCK, different)) {
            assertThat(messages(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("text below an empty line or a fence is no part of an author and is reported there")
    void strayTextIsReported() {
        final String text = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Ada\n//! <https://example.org/a>\n"
                + "//!\n//! More about it.\n";
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).singleElement().asString().startsWith("ERROR XINI7203 ")
                    .contains("ends at an empty line");
            final var label = fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE).getFirst()
                    .diagnostic().labels().get(0).span();
            assertThat(text.substring(label.start(), label.end())).isEqualTo("More about it.");
        }
        final String fenced = "#xini 1.1\n#module xini.clock\nscript {\n/// A.\n/// @author Ada\n/// ```\n/// x\n"
                + "/// ```\n"
                + "pub fn f() -> int { 1 }\n}\n";
        try (XiniAnalysis fixture = open(CLOCK, fenced)) {
            assertThat(messages(fixture)).singleElement().asString().contains("ends at an empty line or a code block");
        }
    }

    @Test
    @DisplayName("a tag with a wrong case or a colon is reported with the tag it was meant to be")
    void nearMissesAreReported() {
        final List<String[]> cases = List.of(
                new String[] {"@Author Ada", "`@Author` is no tag; did you mean `@author`?"},
                new String[] {"@author: Ada", "`@author:` is no tag; did you mean `@author`?"},
                new String[] {"@retrn x", "and @author only; did you mean `@return`?"},
                new String[] {"@Zebra x", "`@Zebra` is no tag"},
                new String[] {"@returns x", "did you mean `@return`?"});
        for (final String[] each : cases) {
            final String text = "#xini 1.1\n#module xini.clock\nscript {\n/// Text.\n/// " + each[0]
                    + "\npub fn f() -> int { 1 }\n}\n";
            try (XiniAnalysis fixture = open(CLOCK, text)) {
                assertThat(messages(fixture)).as(each[0]).singleElement().asString().contains(each[1]);
            }
        }
        final String code = "#xini 1.1\n#module xini.clock\nscript {\n/// Text.\n/// ```text\n/// @Author in code\n"
                + "/// ```\n"
                + "pub fn f() -> int { 1 }\n}\n";
        try (XiniAnalysis fixture = open(CLOCK, code)) {
            assertThat(messages(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("a detached comment block above the real one does not make its author a second one")
    void detachedBlockIsNotJoined() {
        final String text = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Ada\n\nscript {\n"
                + "/// Old.\n/// @author Ada\n\n/// Real.\n/// @author Ada\npub fn f() -> int { 1 }\n}\n";
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).isEmpty();
        }
        final String same = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Ada\n//! @author Ada\n";
        try (XiniAnalysis fixture = open(CLOCK, same)) {
            assertThat(messages(fixture)).singleElement().asString().contains("named twice");
        }
    }

    @Test
    @DisplayName("authors with and without an address and tags in an example give no error")
    void validTagsAreSilent() {
        final String text = "#xini 1.1\n#module xini.clock\n//! Text.\n//! @author Erik Pförtner\n"
                + "//! @author 山田 <https://example.org/y>\nscript {\n/// One.\n///\n"
                + "/// ```text\n/// @author\n/// ```\n"
                + "/// @return one\n/// @author Ada\npub fn f() -> int { 1 }\n}\n";
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("a link to a constant or a field, and Markdown that is no link, give no warning")
    void validLinksAreSilent() {
        final String text = "#xini 1.1\n#module xini.clock\nscript {\n"
                + "    pub const LIMIT: int = 1;\n"
                + "    /// A point. See [LIMIT], [P::a] and [P::b].\n"
                + "    ///\n"
                + "    /// - [x] done\n"
                + "    /// - [ ] open\n"
                + "    ///\n"
                + "    /// Read [the text][reference] or [another](url), see [other]: below.\n"
                + "    pub struct P { a: int, b: int }\n"
                + "}\n";
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).noneMatch(message -> message.contains("XINI7204"));
        }
    }

    @Test
    @DisplayName("a file in a marked folder without the module line of the library is an ordinary file")
    void fileWithoutModuleIsOrdinary() {
        final String text = "#xini 1\n[s]\nk = 1\nb =\n";
        try (XiniAnalysis marked = open(ROOT + "prelude/x.xini", text);
             XiniAnalysis plain = XiniAnalysis.open(ROOT + "prelude/x.xini", text)) {
            assertThat(messages(marked)).isEqualTo(messages(plain));
            assertThat(marked.analysis().symbols(marked.file(), Cancellation.NONE))
                    .isEqualTo(plain.analysis().symbols(plain.file(), Cancellation.NONE));
        }
    }

    @Test
    @DisplayName("a marked file with a secret answers every request as an ordinary file and shows no secret text")
    void secretFilesAreOrdinary() {
        final String key = "#xini 1.1\n#module xini.clock\n"
                + "secret k = ${ const TOK: string = \"VALUE9SECRET\"; TOK }\n";
        final List<String> texts = List.of("#xini 1\nsecret hunter2SECRET\n",
                "#xini 1\nsecret hunter2SECRET tok = 1\n", "#xini 1\nsecret tok = VALUE9SECRET\n", key,
                "#xini 1.1\n#module xini.clock\nscript {\n    pub fn f() -> int { let hunter2SECRET = 1; 2 }\n}\n"
                        + "[s]\nsecret hunter2SECRET tok = \"VALUE9SECRET\"\n",
                "#xini 1.1\n#module xini.clock\nsecret hunter2SECRET\n");
        for (final String text : texts) {
            try (XiniAnalysis marked = open(CLOCK, text); XiniAnalysis plain = XiniAnalysis.open(CLOCK, text)) {
                final String left = answers(marked, text);
                assertThat(left).as(text).isEqualTo(answers(plain, text)).doesNotContain("VALUE9SECRET");
            }
        }
    }

    @Test
    @DisplayName("the text request answers the same with a secret file open below a marker")
    void libraryTextIgnoresOpenFiles() throws IOException {
        final Path folder = Files.createTempDirectory("xini-library-secret");
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            final String before = libraryText(client);
            Files.writeString(folder.resolve(".xini-library"), "");
            client.open(folder.resolve("clock.xini").toUri().toString(), "xini",
                    "#xini 1.1\n#module xini.clock\nsecret hunter2SECRET\n");
            assertThat(libraryText(client)).isEqualTo(before).doesNotContain("hunter2SECRET");
            assertThat(client.shutdownAndExit()).isZero();
        } finally {
            Files.deleteIfExists(folder.resolve(".xini-library"));
            Files.deleteIfExists(folder);
        }
    }

    @Test
    @DisplayName("a source file with thousands of mistakes shows the limit and a note")
    void diagnosticsAreBounded() {
        final String text = clock().replace("script {\n", "a = 1\n".repeat(5000) + "script {\n");
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            final List<String> messages = messages(fixture);
            assertThat(messages).hasSizeLessThanOrEqualTo(1001);
            assertThat(messages).anyMatch(message -> message.contains(XiniLspCodes.DIAGNOSTICS_OMITTED.id()));
        }
    }

    @Test
    @DisplayName("a struct of a source file has a hover and a definition")
    void structsAreNavigable() {
        final String text = clock().replace("script {\n", "script {\n    pub struct Point { x: int }\n\n"
                + "    #[intrinsic]\n    pub fn origin() -> Point;\n\n");
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).isEmpty();
            final int use = text.indexOf("-> Point") + 3;
            final var targets = fixture.analysis().definition(new FilePosition(fixture.file(), use), Cancellation.NONE);
            assertThat(targets).hasSize(1);
            assertThat(targets.getFirst().focusRange().start()).isEqualTo(text.indexOf("struct Point") + 7);
            assertThat(hover(fixture, text.indexOf("struct Point") + 7)).startsWith("```xini\npub struct Point");
        }
    }

    @Test
    @DisplayName("a declaration of a source file that nothing uses has no unused-name hint")
    void unusedDeclarationsShowNoHint() {
        final String body = "script {\n    fn unused_helper(x: int) -> int { let spare = 1; x }\n\n"
                + "    pub struct Lonely { field: int }\n}\n";
        final String text = "#xini 1.1\n#module xini.clock\n" + body;
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            assertThat(messages(fixture)).noneMatch(message -> message.contains(XiniLspCodes.UNUSED_NAME.id()));
        }
        try (XiniAnalysis plain = XiniAnalysis.open(CLOCK, "#xini 1.1\n#scripts allow\n" + body)) {
            assertThat(messages(plain)).anyMatch(message -> message.contains(XiniLspCodes.UNUSED_NAME.id()));
        }
    }

    @Test
    @DisplayName("a hover shows the signature of a declaration, never its body or its value")
    void hoverShowsSignaturesOnly() {
        final String text = clock().replace("script {\n", "script {\n    pub fn double(x: int) -> int { x * 2 }\n\n"
                + "    pub const LIMIT: int = 4242;\n\n");
        try (XiniAnalysis fixture = open(CLOCK, text)) {
            final String function = hover(fixture, text.indexOf("fn double") + 4);
            assertThat(function).startsWith("```xini\npub fn double(x: int) -> int\n```").doesNotContain("x * 2");
            final String constant = hover(fixture, text.indexOf("const LIMIT") + 7);
            assertThat(constant).startsWith("```xini\npub const LIMIT: int").doesNotContain("4242");
        }
    }

    @Test
    @DisplayName("a type declared in another open file of the tree is known")
    void openFilesOfTheTreeAreKnown() {
        final String other = "#xini 1.1\n#module xini.prelude\n\nscript {\n    pub type brandnew;\n}\n";
        final String use = option().replace("script {\n",
                "script {\n    #[intrinsic]\n    pub fn made() -> brandnew;\n\n");
        try (XiniAnalysis fixture = open(OPTION, use)) {
            assertThat(messages(fixture)).anyMatch(message -> message.startsWith("ERROR XINI2202 "));
            fixture.overlay(ROOT + "prelude/core/brandnew.xini", other);
            assertThat(messages(fixture)).noneMatch(message -> message.startsWith("ERROR XINI2202 "));
        }
    }

    /**
     * Lists the diagnostics of the open file.
     *
     * @param fixture the open file
     * @return severity, code and message of each
     */
    @NotNull
    private static List<String> messages(@NotNull final XiniAnalysis fixture) {
        final List<String> result = new ArrayList<>();
        for (final FileDiagnostic each : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
            final Diagnostic diagnostic = each.diagnostic();
            result.add(diagnostic.severity() + " " + diagnostic.code().id() + " "
                    + diagnostic.message().toPlainString());
        }
        return result;
    }

    /**
     * Collects every answer of the features for a document.
     *
     * @param fixture the open file
     * @param text its text
     * @return the answers as one text
     */
    @NotNull
    private static String answers(@NotNull final XiniAnalysis fixture, @NotNull final String text) {
        final StringBuilder all = new StringBuilder(String.join("\n", messages(fixture)));
        final var analysis = fixture.analysis();
        all.append(analysis.highlights(fixture.file(), null, Cancellation.NONE))
                .append(analysis.symbols(fixture.file(), Cancellation.NONE))
                .append(analysis.folding(fixture.file(), Cancellation.NONE));
        for (int offset = 0; offset <= text.length(); offset++) {
            final FilePosition position = new FilePosition(fixture.file(), offset);
            all.append(analysis.hover(position, Cancellation.NONE))
                    .append(analysis.definition(position, Cancellation.NONE));
        }
        return all.toString();
    }

    /**
     * Describes a name.
     *
     * @param fixture the open file
     * @param offset the caret
     * @return Markdown, or {@code null}
     */
    @Nullable
    private static String hover(@NotNull final XiniAnalysis fixture, final int offset) {
        final Hover hover = fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.NONE);
        return hover == null ? null : hover.contents().value();
    }

    /**
     * Returns the shipped text about the clock.
     *
     * @return the text
     */
    @NotNull
    private static String clock() {
        return LibraryTexts.parts().stream().filter(part -> part.resource().canonical().equals("xini:clock"))
                .findFirst().orElseThrow().text();
    }

    /**
     * Returns the shipped text about options.
     *
     * @return the text
     */
    @NotNull
    private static String option() {
        return LibraryTexts.parts().stream()
                .filter(part -> part.resource().canonical().equals("xini:prelude/outcome/option"))
                .findFirst().orElseThrow().text();
    }

    /**
     * Requests the library text of the clock.
     *
     * @param client initialized test client
     * @return canonical JSON text
     */
    @NotNull
    private static String libraryText(@NotNull final LspTestClient client) {
        return client.request("xini/libraryText",
                LspTextDocumentIdentifier.CODEC.encode(new LspTextDocumentIdentifier("xini:clock"))).toString();
    }

    /**
     * Opens a text in the tree in memory.
     *
     * @param address its address
     * @param text the text
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String address, @NotNull final String text) {
        final MapFileLoader files = new MapFileLoader().put(ROOT + ".xini-library", "");
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String name = part.resource().canonical().substring("xini:".length());
            files.put(ROOT + (name.contains("/") ? "" : "capability/") + name + ".xini", part.text());
        }
        return XiniAnalysis.open(address, text, XiniLanguageFeatures.create(), LibraryDocuments.over(files));
    }
}
