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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies where the editor tells that the standard library has a name of the file too.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class PreludeHintsTest {

    /**
     * Document URI of every fixture.
     */
    private static final String URI = "file:///w/own.xini";

    /**
     * Document that a fixture includes.
     */
    private static final String MODULE = "file:///w/m.xini";

    /**
     * The header of a file with scripts.
     */
    private static final String HEADER = "#xini 1.1\n#scripts allow\n";

    @Test
    @DisplayName("an item and a unit with a name of the library have one hint each")
    void everyDeclarationHasOne() {
        assertThat(hints(HEADER + "unit List: long { li = 1 }\nscript {\nstruct Map { a: int }\n"
                + "pub fn clamp(x: int) -> int = x;\npub fn other() -> int = 1;\n}\n"))
                .containsExactly(
                        "List: `List` is also in `xini.prelude` since XINI 1.0; `xini.prelude::List` is the one of the "
                                + "library",
                        "Map: `Map` is also in `xini.prelude` since XINI 1.0; `xini.prelude::Map` is the one of the "
                                + "library",
                        "clamp: `clamp` is also in `xini.prelude` since XINI 1.0; `xini.prelude::clamp` is the one of "
                                + "the library");
    }

    @Test
    @DisplayName("a name of another namespace, a parameter and a local have no hint")
    void otherNamesHaveNone() {
        assertThat(hints(HEADER + "script {\npub struct Some { a: int }\npub struct clamp { a: int }\n"
                + "pub fn f(min: int) -> int { let max = min; max }\n}\n")).isEmpty();
    }

    @Test
    @DisplayName("the check functions have their warning and no hint")
    void checkFunctionsHaveTheirWarning() {
        assertThat(hints(HEADER + "script {\npub fn fail(x: int) -> int = x;\n}\n")).isEmpty();
    }

    @Test
    @DisplayName("an import has the hint at the name that it gives")
    void importsHaveOne() {
        final String module = "#xini 1.1\n#module m\n#scripts allow\npub unit List: long { n = 1 }\n"
                + "script { pub fn max(x: int) -> int = x; pub fn own(x: int) -> int = x; }\n";
        assertThat(hints("#xini 1.1\n#include 'm.xini'\n#scripts allow\nscript {\nuse m::List;\nuse m::max;\n"
                + "use m::own as min;\nuse m::max as most;\nuse xini.prelude::clamp;\n"
                + "use xini.prelude::Map as Result;\n}\n", new MapFileLoader().put(MODULE, module)))
                .extracting(hint -> hint.substring(0, hint.indexOf(':')))
                .containsExactly("List", "max", "min", "Result");
    }

    @Test
    @DisplayName("a file whose scripts do not run has the hint at its units")
    void unitsWithoutScripts() {
        assertThat(hints("#xini 1.1\nunit Result: long { r = 1 }\na: Result = 1r\n")).singleElement().asString()
                .startsWith("Result: ");
    }

    @Test
    @DisplayName("a file of version 1.0 has the hint at an import, also for a check function")
    void olderFile() {
        final String module = "#xini 1.1\n#module m\n#scripts allow\nscript {\n@allow(\"shadowed-check\")\n"
                + "pub fn fail(x: int) -> int = x;\n}\n";
        assertThat(hints("#xini 1\n#include 'm.xini'\n#scripts allow\nscript {\nuse m::fail;\n}\n",
                new MapFileLoader().put(MODULE, module))).singleElement().asString().startsWith("fail: ");
    }

    @Test
    @DisplayName("a name that the file rejected has no hint: a private import, a unit at 1.0, an item with an error")
    void rejectedNamesHaveNone() {
        final String module = "#xini 1.1\n#module m\n#scripts allow\nscript { fn max(x: int) -> int = x; }\n";
        assertThat(hints("#xini 1.1\n#include 'm.xini'\n#scripts allow\nscript {\nuse m::max;\n}\n",
                new MapFileLoader().put(MODULE, module), true)).isEmpty();
        assertThat(hints("#xini 1\nunit Map: long { m = 1 }\n", new MapFileLoader(), true)).isEmpty();
        assertThat(hints("#xini 1\n#scripts allow\nscript {\nstruct List { a: int }\n}\n",
                new MapFileLoader(), true)).isEmpty();
        assertThat(hints(HEADER + "script {\nstruct int { a: int }\n}\n", new MapFileLoader(), true)).isEmpty();
    }

    /**
     * Returns the hints of a file that stands alone.
     *
     * @param text the file
     * @return the marked text and the message of each hint, in the order of the file
     */
    @NotNull
    private static List<String> hints(@NotNull final String text) {
        return hints(text, new MapFileLoader());
    }

    /**
     * Returns the hints of a file and checks the severity of each.
     *
     * @param text the file
     * @param files the files that it includes
     * @return the marked text and the message of each hint, in the order of the file
     */
    @NotNull
    private static List<String> hints(@NotNull final String text, @NotNull final MapFileLoader files) {
        return hints(text, files, false);
    }

    /**
     * Returns the hints of a file.
     *
     * @param text the file
     * @param files the files that it includes
     * @param errors whether the file has errors that are not the subject
     * @return the marked text and the message of each hint, in the order of the file
     */
    @NotNull
    private static List<String> hints(@NotNull final String text, @NotNull final MapFileLoader files,
                                      final boolean errors) {
        final List<String> found = new ArrayList<>();
        try (XiniAnalysis fixture = XiniAnalysis.open(URI, text, XiniLanguageFeatures.create(), files)) {
            for (final FileDiagnostic item : fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE)) {
                final String message = item.diagnostic().message().toPlainString();
                if (!errors) {
                    assertThat(item.diagnostic().severity()).as(message).isNotEqualTo(Severity.ERROR);
                }
                if ("XINI7205".equals(String.valueOf(item.diagnostic().code()))) {
                    assertThat(item.diagnostic().severity()).isEqualTo(Severity.HINT);
                    found.add(text.substring(item.range().start(), item.range().end()) + ": " + message);
                }
            }
        }
        return found;
    }
}
