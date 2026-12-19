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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no token of any kind, syntax or semantic, and no other provider output lies inside a secret value,
 * also when the secret entry is malformed and recovered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class SecretTokenSweepTest {

    /**
     * Value text that must never be covered.
     */
    private static final String MARKER = "MARKERz9";

    /**
     * Document URI of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * Fixtures: the malformed line, a valid value, a secret section with a malformed child, CRLF and an astral
     * character before the secret, calls, module paths and wildcards inside secret values and bodies, and field
     * bindings, key reads and built-in names inside a secret value.
     */
    @NotNull
    private static final List<String> TEXTS = List.of(
            "#xini 1\nsecret password " + MARKER + "\n",
            "#xini 1\nsecret password " + MARKER + " more words\nafter = 1\n",
            "#xini 1\nsecret password = \"" + MARKER + "\"\nafter = 1\n",
            "#xini 1\nsecret password = " + MARKER + "\n",
            "#xini 1\nsecret [db]\nuser " + MARKER + "\nok = 1\n",
            "#xini 1\nsecret [db]\npw = " + MARKER + "\nuser " + MARKER + "\n",
            "#xini 1\r\nsecret password " + MARKER + "\r\nafter = 1\r\n",
            "#xini 1\r\nsecret password = \"" + MARKER + "\"\r\nafter = 1\r\n",
            "#xini 1\n; 😀\nname = 😀\nsecret password " + MARKER + "\nafter = 1\n",
            "#xini 1\n; 😀\r\nname = 😀\r\nsecret password = \"" + MARKER + "\"\r\n",
            "#xini 1\n[s]\nread-only secret password " + MARKER + "\n",
            "#xini 1\nsecret password: string " + MARKER + "\n",
            "#xini 1\nsecret p: " + MARKER + "\n",
            "#xini 1\nsecret p: List<string " + MARKER + "\n",
            "#xini 1\nsecret p:: int " + MARKER + "\nafter = 1\n",
            "#xini 1\nsecret [s]\nq: string " + MARKER + "\n",
            "#xini 1\nsecret [s]\nq: int " + MARKER + "\nafter = 1\n",
            "#xini 1\nsecret required password " + MARKER + "\nafter = 1\n",
            "#xini 1\n#scripts allow\nsecret p: int = ${ match \"" + MARKER + "\".len() { 0 => 1, _ => 2 } }\n",
            "#xini 1\n#scripts allow\nsecret q: int = ${ " + MARKER + ".push(1) + m.n::" + MARKER + "() }\n",
            "#xini 1\n#scripts allow\nsecret r: m.n::Ticks = " + MARKER + "\nafter = 1\n",
            "#xini 1\n#scripts allow\nsecret [s]\ncheck c = " + MARKER + ".len() > 0\n",
            "#xini 1\n#scripts allow\n[s]\nsecret fn k() -> int = " + MARKER + ".len()\n",
            "#xini 1\n#scripts allow\nscript { struct P { v: int } }\n"
                    + "secret p: int = ${ match P { v: 1 } { P { v } => v + " + MARKER + " } }\n",
            "#xini 1\n#scripts allow\nn: int = 1\nsecret t: int = ${ self.n + " + MARKER + " }\n",
            "#xini 1\n#scripts allow\n[s]\nsecret t: string = " + MARKER + "\n"
                    + "mut fn set(v: string) { self.t = v; self.t += v; root.s.t = v; }\n",
            "#xini 1\n#scripts allow\nn: int = 1\nsecret mut fn set() { self.n = " + MARKER + "; }\n",
            "#xini 1\n#scripts allow\nsecret t: int = ${ max(" + MARKER + ", int::MAX).abs() }\n",
            "#xini 1\n#scripts allow\n[s]\nsecret fn k() -> int? = Some(max(\"" + MARKER + "\".len(), 1))\n",
            "#xini 1\n#scripts allow\nsecret [s]\ncheck c = max(\"" + MARKER + "\".len(), 1) > 0\n");

    /**
     * Verifies that nothing any provider answers touches the masked range of a fixture.
     */
    @Test
    @DisplayName("no token, hover, link, symbol or fold of any provider touches a secret value")
    void nothingTouchesASecretValue() {
        for (final String text : TEXTS) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                final List<TextRange> masked = masked(text);
                assertThat(masked).as("fixture %s", text).isNotEmpty();
                sweep(fixture.analysis(), fixture.file(), text, masked);
            }
        }
    }

    /**
     * Verifies that the key and the entries around a secret value keep their syntax tokens.
     */
    @Test
    @DisplayName("keys around a secret value stay highlighted")
    void keysAroundASecretValueStayHighlighted() {
        final String text = "#xini 1\nsecret password = \"" + MARKER + "\"\nafter = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), null,
                    Cancellation.none());
            assertThat(tokens).anyMatch(token -> token.range().start() == text.indexOf("password"));
            assertThat(tokens).anyMatch(token -> token.range().start() == text.indexOf("after"));
            assertThat(tokens).anyMatch(token -> token.range().start() == text.lastIndexOf('1'));
        }
    }

    /**
     * Verifies that a header-less file has no secret modifier: the line is an ordinary key and value.
     */
    @Test
    @DisplayName("an INI-level file has no secret modifier, its value keeps its tokens")
    void iniLevelValueKeepsTokens() {
        final String text = "[s]\nsecret password = abc\nother = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open("file:///w/a.ini", text)) {
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), null,
                    Cancellation.none());
            assertThat(tokens).anyMatch(token -> token.range().start() <= text.indexOf("abc")
                    && token.range().end() > text.indexOf("abc"));
        }
    }

    /**
     * Verifies that a header-less file named as XINI is XINI level, so its secret modifier applies.
     */
    @Test
    @DisplayName("a header-less file with the xini extension keeps its secret modifier")
    void xiniExtensionKeepsSecretModifier() {
        final String text = "[s]\nsecret password = " + MARKER + "\nother = 1\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            sweep(fixture.analysis(), fixture.file(), text, masked(text));
        }
    }

    /**
     * Verifies that a file the model did not read, here one over its size limit, masks the syntactic secret values
     * only and keeps the tokens of the other values.
     */
    @Test
    @DisplayName("a file the model did not read keeps the tokens of its non-secret values")
    void unreadFileMasksOnlySyntacticSecrets() {
        final String head = "#xini 1\nsecret password = " + MARKER + "\nplain = 12345\nsecret other " + MARKER
                + "\n";
        final String text = head + "; " + "x".repeat(1_100_000) + "\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final TextRange requested = TextRange.of(0, head.length());
            final List<HighlightToken> tokens = fixture.analysis().highlights(fixture.file(), requested,
                    Cancellation.none());
            final int value = head.indexOf("12345");
            assertThat(tokens).anyMatch(token -> token.range().start() <= value && token.range().end() > value);
            final List<TextRange> masked = masked(head);
            for (final HighlightToken token : tokens) {
                assertNone(masked, token.range(), "token " + token.kind().name());
            }
        }
    }

    /**
     * Verifies that further secret forms are masked in whole-file and ranged requests, and that ranged requests
     * still answer tokens.
     */
    @Test
    @DisplayName("trailing comments, escapes, triple quotes, modifier orders, BOM, child sections and CRLF are masked")
    void moreSecretForms() {
        final List<String> forms = List.of(
                "#xini 1\nsecret password = " + MARKER + " ; comment\nafter = 1\n",
                "#xini 1\nsecret password = \"a\\\"" + MARKER + "\"\nafter = 1\n",
                "#xini 1\nsecret password = \"\"\"\n" + MARKER + "\n\"\"\"\nafter = 1\n",
                "#xini 1\nrequired secret password = " + MARKER + "\nafter = 1\n",
                "#xini 1\nsecret required password = " + MARKER + "\nafter = 1\n",
                "\uFEFF#xini 1\nsecret password = " + MARKER + "\nafter = 1\n",
                "#xini 1\nsecret [db]\n[db.child]\npw = " + MARKER + "\nafter = 1\n",
                "#xini 1\r\nsecret password\r\nafter = 1\r\n");
        for (final String text : forms) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                final List<TextRange> masked = new ArrayList<>(masked(text));
                if (masked.isEmpty()) {
                    continue;
                }
                sweep(fixture.analysis(), fixture.file(), text, masked);
                final int key = text.indexOf("after");
                if (key >= 0) {
                    assertThat(fixture.analysis().highlights(fixture.file(), TextRange.of(key, text.length()),
                            Cancellation.none())).as(text).isNotEmpty();
                }
            }
        }
    }

    /**
     * Finds the masked ranges of a fixture: from the marker's line the value text up to the end of the line, and for
     * a recovered entry everything after the key name.
     *
     * @param text fixture text
     * @return the masked ranges
     */
    @NotNull
    private static List<TextRange> masked(@NotNull final String text) {
        final List<TextRange> found = new ArrayList<>();
        int from = 0;
        while (true) {
            final int marker = text.indexOf(MARKER, from);
            if (marker < 0) {
                return found;
            }
            final int lineStart = text.lastIndexOf('\n', marker) + 1;
            int lineEnd = text.indexOf('\n', marker);
            lineEnd = lineEnd < 0 ? text.length() : lineEnd;
            if (lineEnd > lineStart && text.charAt(lineEnd - 1) == '\r') {
                lineEnd--;
            }
            final String line = text.substring(lineStart, lineEnd);
            final int equals = line.indexOf("= ");
            final int valueStart;
            if (equals >= 0 && lineStart + equals < marker) {
                valueStart = lineStart + equals + 2;
            } else {
                int word = line.lastIndexOf("secret ");
                word = word < 0 ? 0 : word + 7;
                while (line.startsWith("required ", word) || line.startsWith("read-only ", word)) {
                    word = line.indexOf(' ', word) + 1;
                }
                final int key = line.indexOf(' ', word);
                valueStart = lineStart + (key < 0 ? 0 : key + 1);
            }
            found.add(TextRange.of(Math.min(valueStart, marker), lineEnd));
            from = lineEnd;
        }
    }

    /**
     * Requests every provider and checks each answer against the masked ranges and the marker.
     *
     * @param analysis current analysis
     * @param file open document
     * @param text document text
     * @param masked masked ranges
     */
    private static void sweep(@NotNull final Analysis analysis, @NotNull final FileId file,
                              @NotNull final String text, @NotNull final List<TextRange> masked) {
        for (final HighlightToken token : analysis.highlights(file, null, Cancellation.none())) {
            assertNone(masked, token.range(), text + " token " + token.kind().name());
        }
        for (final TextRange mask : masked) {
            for (final HighlightToken token : analysis.highlights(file, mask, Cancellation.none())) {
                assertNone(masked, token.range(), text + " ranged token " + token.kind().name());
            }
        }
        for (final DocumentLink link : analysis.links(file, Cancellation.none())) {
            assertNone(masked, link.range(), text + " link");
        }
        final ArrayDeque<DocumentSymbol> pending = new ArrayDeque<>(analysis.symbols(file, Cancellation.none()));
        while (!pending.isEmpty()) {
            final DocumentSymbol symbol = pending.removeFirst();
            assertThat(symbol.name()).as(text).doesNotContain(MARKER);
            assertThat(symbol.detail() == null ? "" : symbol.detail()).as(text).doesNotContain(MARKER);
            assertNone(masked, symbol.selectionRange(), text + " symbol selection " + symbol.name());
            pending.addAll(symbol.children());
        }
        for (final FoldingRange fold : analysis.folding(file, Cancellation.none())) {
            assertThat(fold.collapsedText() == null ? "" : fold.collapsedText()).as(text).doesNotContain(MARKER);
        }
        for (int offset = 0; offset <= text.length(); offset++) {
            final FilePosition position = new FilePosition(file, offset);
            final Hover hover = analysis.hover(position, Cancellation.none());
            if (hover != null) {
                assertThat(hover.contents().value()).as("%s offset %d", text, offset).doesNotContain(MARKER);
                assertNone(masked, hover.range(), text + " hover at " + offset);
            }
            for (final NavigationTarget target : analysis.definition(position, Cancellation.none())) {
                if (target.file().equals(file)) {
                    assertNone(masked, target.focusRange(), text + " definition at " + offset);
                }
            }
            for (final FileRange reference : analysis.references(position, true, Cancellation.none())) {
                if (reference.file().equals(file)) {
                    assertNone(masked, reference.range(), text + " reference at " + offset);
                }
            }
            for (final DocumentHighlight mark : analysis.documentHighlights(position, Cancellation.none())) {
                assertNone(masked, mark.range(), text + " mark at " + offset);
            }
        }
    }

    /**
     * Fails when a range overlaps one of the masked ranges.
     *
     * @param masked masked ranges
     * @param range answered range
     * @param what description for the failure message
     */
    private static void assertNone(@NotNull final List<TextRange> masked, @NotNull final TextRange range,
                                   @NotNull final String what) {
        for (final TextRange mask : masked) {
            assertThat(range.start() < mask.end() && mask.start() < range.end())
                    .as("%s %s overlaps %s", what, range, mask).isFalse();
        }
    }
}
