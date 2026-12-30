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
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.source.text.TextRange;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the source files of the standard library in an editor: a folder with the marker holds library files.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class LibrarySourceTreeTest {

    /**
     * The real source tree.
     */
    @NotNull
    private static final Path TREE = Path.of("..", "xini-model", "src", "main", "stdlib");

    /**
     * Root of the tree in memory.
     */
    @NotNull
    private static final String ROOT = "file:///w/lib/";

    /**
     * Address of the source file about lists.
     */
    @NotNull
    private static final String LIST = ROOT + "prelude/collections/list.xini";

    /**
     * Address of the source file about options.
     */
    @NotNull
    private static final String OPTION = ROOT + "prelude/outcome/option.xini";

    /**
     * Address of the source file about the clock.
     */
    @NotNull
    private static final String CLOCK = ROOT + "clock/time.xini";

    /**
     * A declared name.
     */
    @NotNull
    private static final Pattern DECLARATION =
            Pattern.compile("(?m)^ +(?:pub )?(?:fn|type|enum|const) ([A-Za-z_][A-Za-z0-9_]*)");

    /**
     * The address of a link.
     */
    @NotNull
    private static final Pattern ADDRESS = Pattern.compile("]\\(<[^>\n]*+>\\)");

    @Test
    @DisplayName("every file of the real tree looks like the shipped text and has no diagnostic")
    void realTreeIsClean() throws IOException {
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(TREE.toRealPath())) {
            files = walk.filter(path -> path.toString().endsWith(".xini")).sorted().toList();
        }
        assertThat(files).hasSize(42);
        for (final Path file : files) {
            final String relative = TREE.toRealPath().relativize(file).toString().replace('\\', '/');
            final String name = "xini:" + relative.replace(".xini", "");
            final String text = text(name);
            assertThat(Files.readString(file)).as(relative).isEqualTo(text);
            try (XiniAnalysis source = XiniAnalysis.open(file.toUri().toString(), text,
                    XiniLanguageFeatures.create(), LibraryDocuments.over(DiskFileLoader.strict()));
                 XiniAnalysis shipped = open(name, text, new MapFileLoader())) {
                assertThat(codes(source)).as(relative).isEmpty();
                final Analysis left = source.analysis();
                final Analysis right = shipped.analysis();
                assertThat(left.highlights(source.file(), null, Cancellation.NONE)).as(relative)
                        .isEqualTo(right.highlights(shipped.file(), null, Cancellation.NONE))
                        .noneMatch(token -> token.kind().equals(HighlightKind.PROPERTY));
                assertThat(left.symbols(source.file(), Cancellation.NONE)).as(relative)
                        .isEqualTo(right.symbols(shipped.file(), Cancellation.NONE));
                assertThat(left.folding(source.file(), Cancellation.NONE)).as(relative)
                        .isEqualTo(right.folding(shipped.file(), Cancellation.NONE));
                final Matcher names = DECLARATION.matcher(text);
                while (names.find()) {
                    assertThat(hover(source, names.start(1))).as(relative + ' ' + names.group(1)).isNotNull();
                    // a link leads into the tree here and into the shipped text there
                    assertThat(ADDRESS.matcher(hover(source, names.start(1))).replaceAll("]()")).as(relative)
                            .isEqualTo(ADDRESS.matcher(hover(shipped, names.start(1))).replaceAll("]()"));
                }
            }
        }
    }

    @Test
    @DisplayName("a module written in XINI describes its functions in its own text")
    void writtenModuleDescribesItsFunctions() {
        final String text = text("xini:checks/rules");
        try (XiniAnalysis fixture = open("xini:checks/rules", text, new MapFileLoader())) {
            assertThat(hover(fixture, text.indexOf("fn distinct_ports") + 3))
                    .startsWith("xini:checks › rules\n\n```xini\npub fn distinct_ports(ports: List<int>)")
                    .contains("Tells whether every port of a list occurs once.");
            assertThat(codes(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("a mistake in a source file is an error")
    void mistakesAreErrors() {
        final String clock = text("xini:clock/time");
        for (final String broken : List.of(clock.replace("pub fn now()", "pub fn now("),
                clock.replace("#[intrinsic]\n    pub fn now", "#[intrinsic\n    pub fn now"),
                clock.replace("#[intrinsic]\n    pub fn now", "#[stable(version = 1.1)]\n    pub fn now"))) {
            assertThat(broken).isNotEqualTo(clock);
            try (XiniAnalysis fixture = open(CLOCK, broken, tree())) {
                // a function below the mistake is still read, and its page names the damaged one
                assertThat(codes(fixture)).anyMatch(code -> code.startsWith("ERROR XINI"))
                        .allMatch(code -> code.startsWith("ERROR XINI") || code.equals("WARNING XINI7204"))
                        .doesNotContain("ERROR XINI1501", "ERROR XINI0029");
            }
        }
    }

    @Test
    @DisplayName("without the marker above it a file that claims a module of the library keeps its error")
    void otherFilesKeepTheirErrors() {
        final String text = "#xini 1.1\n#module xini.foo\na = 1\n";
        for (final String address : List.of("file:///w/foo.xini", "file:///w/lib.xini", "file:///w/library/foo.xini",
                "file:///foo.xini")) {
            try (XiniAnalysis fixture = open(address, text, tree())) {
                assertThat(codes(fixture)).as(address).contains("ERROR XINI1501");
            }
        }
        try (XiniAnalysis fixture = open(LIST, text("xini:prelude/collections/list"), new MapFileLoader())) {
            assertThat(codes(fixture)).contains("ERROR XINI1501", "ERROR XINI0052");
        }
        try (XiniAnalysis fixture = open(ROOT + "prelude/a/b/c/foo.xini", text, tree())) {
            assertThat(codes(fixture)).containsExactly("ERROR XINI1500", "ERROR XINI7203");
        }
        try (XiniAnalysis fixture = open(ROOT + "notes.ini", "a = 1\n", tree())) {
            assertThat(fixture.analysis().symbols(fixture.file(), Cancellation.NONE)).hasSize(1);
        }
    }

    @Test
    @DisplayName("a definition follows the current texts of the same tree")
    void definitionFollowsEdits() {
        final String moved = text("xini:prelude/outcome/option").replace("\nscript {\n", "\n// one\n// two\nscript {\n")
                .replace("fn ok_or<", "fn or_error<");
        final String list = text("xini:prelude/collections/list").replace("\nscript {\n", "\n// new\nscript {\n")
                .replace("//! ", "//! [Option::or_error] [Option::ok_or] [Option::None] [List::push] ");
        try (XiniAnalysis fixture = open(LIST, list, tree())) {
            fixture.overlay(OPTION, moved);
            assertThat(target(fixture, list, "[Option::or_error", 10, moved)).isEqualTo(OPTION + " fn or_error");
            assertThat(target(fixture, list, "[Option::None", 10, moved)).isEqualTo(
                    OPTION + " pub enum Option<T> { Some(T), None");
            assertThat(target(fixture, list, "[List::push", 8, list)).isEqualTo(LIST + " fn push");
            assertThat(target(fixture, list, "[Option::ok_or", 10, moved)).isNull();
            assertThat(hover(fixture, list.indexOf("[Option::or_error") + 10))
                    .startsWith("xini:prelude › outcome › option\n\n```xini\nfn or_error<U>(")
                    .endsWith("\n\n*Since XINI 1.0*");
        }
    }

    @Test
    @DisplayName("every name in brackets in a source file leads to a declaration of the tree")
    void everyLinkHasATarget() {
        final List<String> dead = new ArrayList<>();
        int links = 0;
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String file = ROOT + part.resource().canonical().substring("xini:".length()) + ".xini";
            try (XiniAnalysis fixture = open(file, part.text(), tree())) {
                for (final TextRange link : LibrarySitesTest.links(part.text())) {
                    links++;
                    final List<NavigationTarget> targets = fixture.analysis().definition(
                            new FilePosition(fixture.file(), link.end()), Cancellation.NONE);
                    if (targets.size() != 1 || !fixture.analysis().path(targets.getFirst().file()).value()
                            .startsWith(ROOT)) {
                        dead.add(file + ' ' + part.text().substring(link.start(), link.end()));
                    }
                }
            }
        }
        assertThat(dead).isEmpty();
        assertThat(links).isGreaterThan(150);
    }

    @Test
    @DisplayName("a function without a path is found in the current text of another part of the module")
    void functionsOfTheSameModule() {
        final String time = text("xini:clock/time").replace("fn now(", "fn moment(");
        final String module = text("xini:clock/module").replace("[unix_millis]", "[moment] and [next_int]");
        try (XiniAnalysis fixture = open(ROOT + "clock/module.xini", module, tree())) {
            fixture.overlay(CLOCK, time);
            assertThat(target(fixture, module, "[moment]", 1, time)).isEqualTo(CLOCK + " pub fn moment");
            assertThat(target(fixture, module, "[now]", 1, time)).isNull();
            assertThat(target(fixture, module, "[next_int]", 1, time)).isNull();
        }
    }

    @Test
    @DisplayName("a call with brackets in a comment means the function of the same text")
    void callsOfTheSameText() {
        final String function = "\n    #[intrinsic]\n    pub fn helper() -> int;\n";
        final String time = text("xini:clock/time")
                .replace("/// @return the current date and time in UTC", "/// After [helper()].\n    ///\n"
                        + "    /// @return the current date and time in UTC")
                .replace("pub fn now() -> offsetdatetime;\n", "pub fn now() -> offsetdatetime;\n" + function);
        final String module = text("xini:clock/module") + "\nscript {" + function + "}\n";
        try (XiniAnalysis fixture = open(ROOT + "clock/module.xini", module, tree())) {
            fixture.overlay(CLOCK, time);
            assertThat(hover(fixture, module.indexOf("[now]") + 1))
                    .containsPattern("\\[`helper\\(\\)`]\\(<" + ROOT + "clock/time\\.xini#");
        }
    }

    @Test
    @DisplayName("a new declaration has a description with the version around it")
    void newDeclarations() {
        final String any = text("xini:prelude/core/any").replace("    impl Any {\n", "    impl Any {\n"
                + "        /// Says [Any::hello].\n        #[intrinsic]\n        fn hello(self) -> Any;\n\n");
        try (XiniAnalysis fixture = open(ROOT + "prelude/core/any.xini", any, tree())) {
            assertThat(codes(fixture)).isEmpty();
            assertThat(hover(fixture, any.indexOf("fn hello") + 4)).isEqualTo("""
                    xini:prelude › core › any

                    ```xini
                    fn hello(self) -> Any
                    ```

                    ---

                    Says [`Any::hello`](<file:///w/lib/prelude/core/any.xini#L48,12>).

                    *Since XINI 1.1*""");
            assertThat(target(fixture, any, "[Any::hello", 7, any))
                    .isEqualTo(ROOT + "prelude/core/any.xini fn hello");
        }
    }

    @Test
    @DisplayName("a declaration of a later major says so")
    void laterMajorInHover() {
        final String any = text("xini:prelude/core/any").replace("    impl Any {\n", "    impl Any {\n"
                + "        /// Says hello.\n        #[stable(version = \"2.0\")]\n        #[intrinsic]\n"
                + "        fn hello(self) -> Any;\n\n");
        try (XiniAnalysis fixture = open(ROOT + "prelude/core/any.xini", any, tree())) {
            assertThat(hover(fixture, any.indexOf("fn hello") + 4)).endsWith("*Since XINI 2.0*");
        }
    }

    @Test
    @DisplayName("an ordinary file leads to the shipped library, also beside the tree")
    void ordinaryFilesLeadToTheLibrary() {
        final String use = "#xini 1\n#scripts allow\na = ${ [1, 2].find(|x| x > 1) }\n";
        try (XiniAnalysis fixture = open("file:///w/a.xini", use, tree())) {
            fixture.overlay(LIST, "// changed\n");
            assertThat(target(fixture, use, "find(", 1, text("xini:prelude/collections/list")))
                    .isEqualTo("xini:prelude/collections/list fn find");
        }
    }

    @Test
    @DisplayName("the marker counts in a session that starts with it, and a session without it keeps the error")
    void markerCountsFromTheStartOfASession() {
        try (XiniAnalysis fixture = open(CLOCK, text("xini:clock/time"), new MapFileLoader())) {
            assertThat(codes(fixture)).contains("ERROR XINI1501");
        }
        try (XiniAnalysis fixture = open(CLOCK, text("xini:clock/time"), tree())) {
            assertThat(codes(fixture)).isEmpty();
        }
    }

    /**
     * Follows a name.
     *
     * @param fixture the open files
     * @param text text of the document
     * @param anchor text around the name
     * @param shift distance of the caret from the start of the anchor
     * @param other text of the file with the declaration
     * @return address of the target and the line up to the declared name, or {@code null} without a target
     */
    @Nullable
    private static String target(@NotNull final XiniAnalysis fixture, @NotNull final String text,
                                 @NotNull final String anchor, final int shift, @NotNull final String other) {
        assertThat(text).contains(anchor);
        final List<NavigationTarget> targets = fixture.analysis().definition(
                new FilePosition(fixture.file(), text.indexOf(anchor) + shift), Cancellation.NONE);
        if (targets.isEmpty()) {
            return null;
        }
        assertThat(targets).hasSize(1);
        final NavigationTarget target = targets.getFirst();
        final int name = target.focusRange().start();
        return fixture.analysis().path(target.file()).value() + ' '
                + other.substring(other.lastIndexOf('\n', name) + 1, target.focusRange().end()).strip();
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
     * Lists the diagnostics of the open file.
     *
     * @param fixture the open file
     * @return severity and code of each
     */
    @NotNull
    private static List<String> codes(@NotNull final XiniAnalysis fixture) {
        final FileId file = fixture.file();
        final List<String> result = new ArrayList<>();
        for (final FileDiagnostic each : fixture.analysis().diagnostics(file, Cancellation.NONE)) {
            final Diagnostic diagnostic = each.diagnostic();
            result.add(diagnostic.severity() + " " + diagnostic.code().id());
        }
        return result;
    }

    /**
     * Builds the source tree in memory.
     *
     * @return a loader with the marker and every file
     */
    @NotNull
    private static MapFileLoader tree() {
        final MapFileLoader files = new MapFileLoader().put(ROOT + ".xini-library", "");
        for (final LibraryPart part : LibraryTexts.parts()) {
            final String name = part.resource().canonical().substring("xini:".length());
            files.put(ROOT + name + ".xini", part.text());
        }
        return files;
    }

    /**
     * Returns the text of a library address.
     *
     * @param address the address
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final String address) {
        return LibraryTexts.parts().stream().filter(part -> part.resource().canonical().equals(address))
                .findFirst().orElseThrow().text();
    }

    /**
     * Opens a text as the server does.
     *
     * @param address its address
     * @param text the text
     * @param files the files on the disk
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String address, @NotNull final String text,
                                     @NotNull final MapFileLoader files) {
        return XiniAnalysis.open(address, text, XiniLanguageFeatures.create(), LibraryDocuments.over(files));
    }
}
