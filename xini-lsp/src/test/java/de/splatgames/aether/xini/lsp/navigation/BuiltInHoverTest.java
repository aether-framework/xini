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
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.MarkupKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the hover of built-in names: the declared head, the documentation and where the name is declared.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class BuiltInHoverTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    @Test
    @DisplayName("a method shows its declared head with the type parameter, its cost and its version")
    void methodShowsHeadAndCost() {
        final String text = "#xini 1\n#scripts allow\na = ${ [1, 2].find(|x| x > 1) }\n";
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("find") + 2);
            assertThat(hover).isNotNull();
            assertThat(slice(text, hover.range())).isEqualTo("find");
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            assertThat(hover.contents().value())
                    .startsWith("xini:prelude › collections › list\n\n```xini\n"
                            + "fn find(self, p: fn(T) -> bool) -> T?\n```\n\n")
                    .contains("Cost: steps ")
                    .endsWith("\n\n*Since XINI 1.0*");
        }
    }

    @Test
    @DisplayName("the name of a library module shows the documentation of its file, its author and its version")
    void moduleShowsItsFile() {
        final String text = "#xini 1\n#scripts allow\n"
                + "script { extern clock; fn f() -> offsetdatetime = clock::now(); }\n";
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("clock;") + 1);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            // the lines of the file may move, so only the file of a link is compared
            final String page = hover.contents().value().replaceAll("#L[0-9]+,[0-9]+>", "#L>");
            assertThat(page).isEqualTo("""
                    xini:clock

                    ```xini
                    #module xini.clock
                    ```

                    ---

                    The current time.

                    Begin with [`now`](<xini:clock/time#L>), which gives a moment with its parts, or with \
                    [`unix_millis`](<xini:clock/time#L>) for a plain number.

                    The clock is a capability: a script has it only when the file asks and the host agrees. The file \
                    writes
                    `extern clock;` in a `script` block, and without this line a use is the error `XINI2619`. The \
                    host grants it with
                    `ScriptPolicy.allow().clock(Clock.systemUTC())`. When the scripts of a file may run but the \
                    clock is not granted,
                    the file does not load and reports `XINI2613`.

                    The host may also pass a clock that stands still, for example in a test. A key that is computed \
                    from the clock is
                    not fixed when the file loads, so do not expect the same value from two reads.

                    **Author:** Erik Pförtner

                    *Since XINI 1.0*""");
        }
    }

    @Test
    @DisplayName("a use declaration shows no library module, a call path and the extern line do")
    void useShowsNoLibraryModule() {
        final String used = "#xini 1\n#scripts allow\nscript { extern clock; use clock::foo; }\n";
        try (XiniAnalysis fixture = open(used)) {
            final Hover imported = hover(fixture, used.indexOf("use clock") + 5);
            assertThat(imported).isNotNull();
            assertThat(imported.contents().value()).contains("clock").doesNotContain("xini.clock");
            final Hover extern = hover(fixture, used.indexOf("clock;") + 1);
            assertThat(extern).isNotNull();
            assertThat(extern.contents().value()).startsWith("xini:clock\n\n```xini\n#module xini.clock\n");
        }
        final String called = "#xini 1\n#scripts allow\n"
                + "script { extern clock; fn f() -> offsetdatetime = clock::now(); }\n";
        try (XiniAnalysis fixture = open(called)) {
            final Hover hover = hover(fixture, called.indexOf("clock::now") + 1);
            assertThat(hover).isNotNull();
            assertThat(hover.contents().value()).startsWith("xini:clock\n");
        }
    }

    @Test
    @DisplayName("the prelude shows the documentation of its first file in a path, a use declaration and a type")
    void preludeShowsItsFile() {
        final String page = "xini:prelude\n\n```xini\n#module xini.prelude\n```\n\n---\n\n"
                + "Everything that a script has without a `use`.\n\n";
        for (final String line : List.of("a = ${ xini.prelude::max(1, 2) }",
                "script { use xini.prelude::max as larger; }",
                "a: xini.prelude::List<int> = [1]")) {
            final String text = "#xini 1.1\n#scripts allow\n" + line + "\n";
            try (XiniAnalysis fixture = open(text)) {
                final Hover hover = hover(fixture, text.indexOf("prelude") + 1);
                assertThat(hover).as(line).isNotNull();
                assertThat(slice(text, hover.range())).as(line).isEqualTo("prelude");
                assertThat(hover.contents().value()).as(line).startsWith(page).endsWith("\n\n*Since XINI 1.0*");
            }
        }
    }

    @Test
    @DisplayName("a module of a file that is named like the prelude keeps its own page")
    void ownPreludeStaysItsOwn() {
        final String text = "#xini 1.1\n#module prelude\n#scripts allow\n"
                + "script { pub fn f() -> int = 1; fn g() -> int = prelude::f(); }\n";
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("prelude::f") + 1);
            assertThat(hover == null ? "" : hover.contents().value()).doesNotContain("xini.prelude")
                    .doesNotContain("Everything that a script has");
        }
    }

    @Test
    @DisplayName("a bare name of a module written in XINI is not the library module of the same name")
    void bareWrittenModuleNameShowsNoLibraryPage() {
        for (final String module : List.of("checks", "units")) {
            for (final String script : List.of("a = ${ " + module + "::unprivileged(80) }",
                    "script { extern " + module + "; }")) {
                final String text = "#xini 1.1\n#scripts allow\n" + script + "\n";
                try (XiniAnalysis fixture = open(text)) {
                    final Hover hover = hover(fixture, text.indexOf(module) + 1);
                    assertThat(hover == null ? "" : hover.contents().value()).as(script)
                            .doesNotContain("#module xini." + module);
                }
            }
        }
    }

    @Test
    @DisplayName("a key whose value a script computes says so")
    void keyOfAScript() {
        final String text = "#xini 1\n#scripts allow\na = ${ max(1, 2) }\n";
        try (XiniAnalysis fixture = open(text)) {
            final Hover hover = hover(fixture, text.indexOf("a = "));
            assertThat(hover).isNotNull();
            assertThat(hover.contents().kind()).isEqualTo(MarkupKind.MARKDOWN);
            assertThat(hover.contents().value()).contains("\n**Value:** computed by a script\n");
        }
    }

    @Test
    @DisplayName("cutting a declaration to its signature changes no head of an intrinsic of the library")
    void signatureKeepsEveryShippedHead() {
        final List<BuiltinDeclaration> declarations = new ArrayList<>();
        BuiltinSignatures.standard().all().forEach(signature -> declarations.add(signature.declaration()));
        BuiltinSignatures.standard().preludeNames().stream()
                .map(name -> BuiltinSignatures.standard().typeDeclaration(name)).filter(Objects::nonNull)
                .forEach(declarations::add);
        assertThat(declarations).hasSizeGreaterThan(100);
        for (final BuiltinDeclaration declaration : declarations) {
            final LibraryPart part = LibraryTexts.find(declaration.source());
            assertThat(part).isNotNull();
            final String head = LibraryDoc.head(part.text(), declaration.range());
            assertThat(SourceLibrary.signature(head)).isEqualTo(head);
        }
    }

    /**
     * Opens the example of every built-in and asks at the places that write its name.
     */
    @Test
    @DisplayName("every built-in answers in the example of its own documentation")
    void everyBuiltInAnswersInItsExample() {
        final List<String> missing = new ArrayList<>();
        int asked = 0;
        for (final BuiltinSignature signature : BuiltinSignatures.standard().all()) {
            final LibraryPart part = LibraryTexts.find(signature.declaration().source());
            assertThat(part).as(signature.id()).isNotNull();
            final LibraryDoc doc = LibraryDoc.of(part.text(), signature.declaration().range());
            assertThat(doc.examples()).as(signature.id()).isNotEmpty();
            asked++;
            if (!answers(signature, part, doc)) {
                missing.add(signature.id());
            }
        }
        assertThat(asked).isGreaterThan(100);
        assertThat(missing).isEmpty();
    }

    /**
     * Asks for hover and definition at every place of the examples that writes the name.
     *
     * @param signature the built-in
     * @param part the part that declares it
     * @param doc its documentation
     * @return whether one place answers with this declaration
     */
    private static boolean answers(@NotNull final BuiltinSignature signature, @NotNull final LibraryPart part,
                                   @NotNull final LibraryDoc doc) {
        final String declared = LibraryDoc.head(part.text(), signature.declaration().range());
        final int parameters = declared.indexOf('(');
        // a long declaration has its parameters on lines of their own
        final String head = part.resource().canonical().replace("/", " › ") + "\n\n```xini\n"
                + (parameters < 0 ? declared : declared.substring(0, parameters + 1));
        boolean found = false;
        for (final LibraryDoc.Example example : doc.examples()) {
            final String text = example.text();
            try (XiniAnalysis fixture = open(text)) {
                for (int at = text.indexOf(signature.name()); at >= 0;
                        at = text.indexOf(signature.name(), at + 1)) {
                    final Hover hover = hover(fixture, at);
                    if (hover == null || hover.contents().kind() != MarkupKind.MARKDOWN
                            || !hover.contents().value().startsWith(head)) {
                        continue;
                    }
                    assertThat(doc.summary()).as(signature.id()).isNotEmpty();
                    final List<NavigationTarget> targets = fixture.analysis()
                            .definition(new FilePosition(fixture.file(), at), Cancellation.none());
                    assertThat(targets).as(signature.id()).singleElement().satisfies(target -> {
                        assertThat(target.fullRange()).isEqualTo(signature.declaration().range());
                        assertThat(target.focusRange()).isEqualTo(signature.declaration().name());
                        assertThat(slice(part.text(), target.focusRange())).isEqualTo(signature.name());
                    });
                    found = true;
                }
            }
        }
        return found;
    }

    /**
     * Opens a document in a host that serves the library texts.
     *
     * @param text the document text
     * @return the fixture
     */
    @NotNull
    private static XiniAnalysis open(@NotNull final String text) {
        return XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), LibraryDocuments.over(new MapFileLoader()));
    }

    /**
     * Requests the hover in the fixture's open document.
     *
     * @param fixture the open fixture
     * @param offset caret offset
     * @return the hover, or {@code null}
     */
    @Nullable
    private static Hover hover(@NotNull final XiniAnalysis fixture, final int offset) {
        return fixture.analysis().hover(new FilePosition(fixture.file(), offset), Cancellation.none());
    }

    /**
     * Cuts a range out of a text.
     *
     * @param text the text
     * @param range a range of it
     * @return the text of the range
     */
    @NotNull
    private static String slice(@NotNull final String text, @NotNull final TextRange range) {
        return text.substring(range.start(), range.end());
    }
}
