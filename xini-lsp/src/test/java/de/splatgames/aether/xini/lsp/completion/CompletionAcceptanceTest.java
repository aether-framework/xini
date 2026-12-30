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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Accepts every offered section, key and unit in sample files and loads the result: what is offered, the language
 * takes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 15, unit = TimeUnit.SECONDS)
final class CompletionAcceptanceTest {

    /**
     * Open document of the samples.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Included file whose declarations restrict what the sample may write.
     */
    private static final String BASE = """
            #xini 1
            #module base
            #include 'deep.xini'
            #scripts allow
            x = 2
            open override y = 2
            gone = 1
            [s]
            open calc = ${ 1 }
            read-only ro = 1
            volatile vo = 1
            plain: int = 1
            [s.tls]
            open calc = ${ 1 }
            """;

    /**
     * File behind the included one.
     */
    private static final String DEEP = """
            #xini 1
            #scripts allow
            open(base) x = 1
            open y = ${ 1 }
            """;

    /**
     * Start of the sample, in front of the lines with the caret.
     */
    private static final String HEAD = "#xini 1\n#module app\n#include 'base.xini'\n#scripts allow\n";

    @ParameterizedTest
    @ValueSource(strings = {"d: duration = -5<>", "d: duration = 1h5h<>",
            "<>", "override <>", "local <>", "required <>", "volatile <>", "read-only <>",
            "secret <>", "final <>", "open <>", "deprecated(\"old\") <>", "s.<>", "s.tls.<>", "[s];<>", "[s];tls.<>",
            "[s];override <>", "[s];volatile <>", "[s];read-only <>", "read-only [s];<>", "volatile [s];<>",
            "#if false;zero = 1;#endif;<>", "#if false;zero = 1;<>;#endif", "#if false;zero = 1;#endif;override <>",
            "db.host = 1;override <>", "#if false;one = 1;#else;two = 1;#endif;<>",
            "#if true;one = 1;#else;<>;#endif", "#if false;one = 1;#elif true;two = 1;<>;#endif",
            "[<>", "[s];k = 1;[<>",
            "a: duration = 5<>", "a: duration = 5 <>", "a: duration = -5<>", "a: duration = 1minute5<>",
            "a: size = 5 <>", "a: size = -5<>", "a: duration = 1h 5<>", "a: duration = 1h5<>",
            "unit T: long {;  t = 1,;  s = 20t,;};w: T = 5 <>", "unit T: long {;  t = 1,;};w: T = -5<>",
            "l: List<duration> = [5<>]", "l: List<duration> = [1s, 5 <>]"})
    @DisplayName("what is offered loads without an error about it")
    void accepted(@NotNull final String lines) {
        final String marked = HEAD + lines.replace(";", "\n") + "\n";
        final int caret = marked.indexOf("<>");
        final String text = marked.substring(0, caret) + marked.substring(caret + 2);
        final MapFileLoader disk = new MapFileLoader().put("file:///w/base.xini", BASE)
                .put("file:///w/deep.xini", DEEP);
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text, XiniLanguageFeatures.create(), disk)) {
            final List<String> refused = new ArrayList<>();
            check(fixture, text, caret, "", refused);
            assertThat(refused).isEmpty();
        }
    }

    /**
     * Accepts every item at a caret, one after the other.
     *
     * @param fixture the open document
     * @param text its text
     * @param caret the caret
     * @param path what was accepted before
     * @param refused receives the errors
     */
    private static void check(@NotNull final XiniAnalysis fixture, @NotNull final String text, final int caret,
                              @NotNull final String path, @NotNull final List<String> refused) {
        fixture.update(text, List.of());
        final CompletionList list = fixture.analysis().completion(new FilePosition(fixture.file(), caret),
                CompletionTrigger.invoked(), Cancellation.none());
        final List<String> before = errors(fixture);
        for (final CompletionItem item : list.items()) {
            if (item.kind() != CompletionKind.PROPERTY && item.kind() != CompletionKind.MODULE
                    && item.kind() != CompletionKind.UNIT) {
                continue;
            }
            final List<TextReplacement> edits = new ArrayList<>(item.additionalEdits());
            edits.add(new TextReplacement(list.range(), item.insertText()));
            edits.sort(Comparator.comparingInt((TextReplacement edit) -> edit.range().start()).reversed());
            final StringBuilder result = new StringBuilder(text);
            int end = list.range().start() + item.insertText().length();
            for (final TextReplacement edit : edits) {
                result.replace(edit.range().start(), edit.range().end(), edit.newText());
                if (edit.range().start() < list.range().start()) {
                    end += edit.newText().length() - (edit.range().end() - edit.range().start());
                }
            }
            final int line = result.lastIndexOf("\n", end - 1) + 1;
            final boolean header = result.substring(line, end).contains("[") && item.kind() == CompletionKind.MODULE;
            final boolean last = end == result.length() || result.charAt(end) == '\n';
            if (header && last) {
                result.insert(end, "]\nzz = 1");
            } else if (item.kind() == CompletionKind.MODULE && last) {
                result.insert(end, ".");
                final int size = refused.size();
                check(fixture, result.toString(), end + 1, path + item.label() + '.', refused);
                fixture.update(text, List.of());
                assertThat(refused.size()).isGreaterThanOrEqualTo(size);
                continue;
            } else if (item.kind() == CompletionKind.PROPERTY && last) {
                result.insert(end, result.substring(line, end).contains("required") ? ": int" : " = 1");
            }
            fixture.update(result.toString(), List.of());
            errors(fixture).stream()
                    .filter(message -> !before.contains(message) && !message.startsWith("expects "))
                    .forEach(message -> refused.add(path + item.label() + ": " + message));
        }
    }

    /**
     * Loads the open document.
     *
     * @param fixture the open document
     * @return the messages of its errors
     */
    @NotNull
    private static List<String> errors(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().diagnostics(fixture.file(), Cancellation.none()).stream()
                .filter(found -> found.diagnostic().severity() == Severity.ERROR)
                .map(found -> found.diagnostic().message().toPlainString())
                .toList();
    }
}
