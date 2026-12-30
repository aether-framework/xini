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
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Asks completion at every caret of sample files, whole and cut off behind the caret as a file that is being typed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
final class CompletionSweepTest {

    /**
     * Open document of the sweep.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Files with every construct that the classification of a caret reads.
     */
    private static final List<String> SAMPLES = List.of(
            "#!/usr/bin/xini\n#xini 1.1\n#module a\n#include 'b.xini' ; note\n#scripts allow\n#define F 1\n"
                    + "unit T: long {\n  t = 1, s = 20t,\n}\n[a.\"b c\"] # note\nsecret read-only k: T = 5s\n"
                    + "l: List<Map<string, int>> = [\n  1,\n  {a: 1},\n]\n#if defined(F) && F\n[s]\nflag: bool = true\n"
                    + "t = \"\"\"\n abc\n \"\"\"\n#endif\n",
            "#xini 1.1\r\n#scripts allow\r\n/// doc\r\nsecret script { /* c */ struct P { x: int }\r\n"
                    + "  fn f(a: int) -> int { let s = \"v \\{a + 1}\"; a } }\r\noverride fn g() = 'x';\r\n"
                    + "c = ${ g() } ; note\r\ndeprecated('b') a.b: xini.prelude::bool? = false\r\n"
                    + "\uD83D\uDE00 = 1\r\n");

    @Test
    @DisplayName("every caret answers with a range that touches it")
    void everyCaret() {
        for (final String sample : SAMPLES) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, sample, XiniLanguageFeatures.create(),
                    new MapFileLoader().put("file:///w/b.xini", "#xini 1\n"))) {
                for (int offset = 0; offset <= sample.length(); offset++) {
                    ask(fixture, sample, offset);
                }
            }
        }
    }

    @Test
    @DisplayName("every caret of a half-typed file answers with a range that touches it")
    void everyHalfTypedFile() {
        for (final String sample : SAMPLES) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, "", XiniLanguageFeatures.create(),
                    new MapFileLoader().put("file:///w/b.xini", "#xini 1\n"))) {
                for (int offset = 0; offset <= sample.length(); offset++) {
                    final String typed = sample.substring(0, offset);
                    fixture.update(typed, List.of());
                    ask(fixture, typed, offset);
                }
            }
        }
    }

    /**
     * Completes at one caret and checks the range of the answer.
     *
     * @param fixture the open document
     * @param text its text
     * @param offset the caret
     */
    private static void ask(@NotNull final XiniAnalysis fixture, @NotNull final String text, final int offset) {
        final CompletionList list = fixture.analysis().completion(new FilePosition(fixture.file(), offset),
                CompletionTrigger.invoked(), Cancellation.none());
        final TextRange range = list.range();
        final String at = text.substring(0, offset) + "<|>" + text.substring(offset);
        assertThat(range.start()).as(at).isLessThanOrEqualTo(offset);
        assertThat(range.end()).as(at).isGreaterThanOrEqualTo(offset).isLessThanOrEqualTo(text.length());
        assertThat(text.substring(range.start(), range.end())).as(at).doesNotContain("\n", "\r");
    }
}
