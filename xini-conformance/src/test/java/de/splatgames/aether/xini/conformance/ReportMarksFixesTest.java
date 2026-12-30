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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asks for the quick fixes of a script before and after a line break at each place between two of its tokens.
 *
 * <p>When an expression of a file goes over two lines and the same codes are reported, the same fixes have to be
 * offered.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReportMarksFixesTest {

    /**
     * Start of the files written here.
     */
    private static final String HEAD = "#xini 1\n#scripts allow\n";

    /**
     * Fewest broken forms that have to be compared, so that a moved corpus cannot pass.
     */
    private static final int MINIMUM_COMPARED = 100;

    /**
     * Files with a fix that the cases of the corpus do not write with more than one token at the mark.
     */
    private static final Map<String, String> WRITTEN = Map.of(
            "name-that-does-not-fit", HEAD + "script { const SLOTS: int = 1; }\na: int = ${ SLOTZ.to_string() }\n",
            "arm-with-alternatives", HEAD + "script { fn f(x: int) -> int { match x { 1 | 2 => 1, 1 | 2 => 3, "
                    + "_ => 4, } } }\na = ${ f(1) }\n",
            "call-of-a-result", HEAD + "script { fn g(x: int, y: int) -> fn(int) -> int = |n| n + x + y; }\n"
                    + "a = ${ g(1, 2)(3, 4) }\n",
            "too-few-for-a-result", HEAD + "script { fn g(x: int) -> fn(int, int) -> int = |n, m| n + m + x; }\n"
                    + "a: int = ${ g(1)(3) }\n",
            "type-of-a-read-path", HEAD + "[a]\np: double = 1.5\n[b]\nprice: decimal = ${ root.a.p }\n",
            "conversion-of-a-text", HEAD + "script { fn f() -> int = \"5\"; }\na = ${ f() }\n");

    /**
     * Compares the fixes of each file with those of its broken forms.
     *
     * @param folder the workspace
     */
    @Test
    @Timeout(value = 240, unit = TimeUnit.SECONDS)
    @DisplayName("the same quick fixes are offered when a line break stands inside the marked code")
    void fixesOverLines(@TempDir @NotNull final Path folder) {
        final Map<String, String> files = new LinkedHashMap<>(WRITTEN);
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.resolved())) {
            if (input.label().contains("quick-fix") && input.files().size() == 1) {
                files.put(input.label(), new String(input.files().get(input.rootName()), StandardCharsets.UTF_8));
            }
        }
        final List<String> changed = new ArrayList<>();
        int number = 0;
        int compared = 0;
        try (EditorServer server = EditorServer.open(folder)) {
            for (final Map.Entry<String, String> file : files.entrySet()) {
                final String text = file.getValue().replace("<|>", "");
                final List<String> codes = codes(text);
                if (codes.isEmpty()) {
                    continue;
                }
                final List<String> titles = titles(server, folder + "/" + number++ + ".xini", text, codes);
                if (titles.isEmpty()) {
                    continue;
                }
                for (final Map.Entry<Integer, Integer> gap : gaps(text).entrySet()) {
                    final String broken = text.substring(0, gap.getKey()) + "\n" + text.substring(gap.getValue());
                    if (!codes(broken).equals(codes)) {
                        continue;
                    }
                    compared++;
                    final List<String> offered = titles(server, folder + "/" + number++ + ".xini", broken, codes);
                    if (!Set.copyOf(offered).equals(Set.copyOf(titles))) {
                        changed.add(file.getKey() + " at " + gap.getKey() + " `"
                                + text.substring(Math.max(0, gap.getKey() - 12), gap.getKey()) + "^`: " + titles
                                + " is " + offered);
                    }
                }
            }
        }
        assertThat(changed).as("%s broken forms with other fixes", changed.size()).isEmpty();
        assertThat(compared).isGreaterThan(MINIMUM_COMPARED);
    }

    /**
     * Asks the editor server for the titles of the fixes of a file.
     *
     * @param server the server
     * @param name the file
     * @param text its text
     * @param codes the codes that the loader reports for it
     * @return the titles, without blanks
     */
    @NotNull
    private static List<String> titles(@NotNull final EditorServer server, @NotNull final String name,
                                       @NotNull final String text, @NotNull final List<String> codes) {
        final String file = name.substring(name.lastIndexOf('/') + 1);
        server.show("/" + file, text);
        server.messages("/" + file, codes.getFirst());
        final List<String> titles = server.quickFixes("/" + file, text).stream()
                .map(action -> action.title().replaceAll("\\s+", "")).distinct().toList();
        server.hide("/" + file);
        return titles;
    }

    /**
     * Loads a text and lists the codes of its reports.
     *
     * @param text the text
     * @return the codes, in order of the alphabet
     */
    @NotNull
    private static List<String> codes(@NotNull final String text) {
        return new ArrayList<>(new TreeSet<>(Xini.loader().scripts(ScriptMode.ALLOW)
                .build().tryLoad(XiniSource.text("a.xini", text)).diagnostics().stream()
                .map(XiniDiagnostic::code).toList()));
    }

    /**
     * Finds the places between two tokens of the scripts of a text.
     *
     * @param text the text
     * @return the start and end of the blanks at each place, both the same where the tokens touch
     */
    @NotNull
    private static Map<Integer, Integer> gaps(@NotNull final String text) {
        final Map<Integer, Integer> gaps = new LinkedHashMap<>();
        for (final SyntaxNode node : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root().descendants()) {
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BODY) {
                continue;
            }
            final SyntaxToken last = node.lastToken();
            SyntaxToken token = node.firstToken();
            while (token != null && last != null && !token.equals(last)) {
                final SyntaxToken next = token.nextToken();
                if (next != null && token.span().end() <= next.span().start()
                        && text.substring(token.span().end(), next.span().start()).isBlank()
                        && text.substring(token.span().end(), next.span().start()).indexOf('\n') < 0) {
                    gaps.put(token.span().end(), next.span().start());
                }
                token = next;
            }
        }
        return gaps;
    }
}
