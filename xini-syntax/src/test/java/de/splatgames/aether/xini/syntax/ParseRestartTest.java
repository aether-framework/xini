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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.generate.EditGenerator;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import de.splatgames.aether.nodes.testkit.generate.GeneratedEdit;
import de.splatgames.aether.nodes.testkit.generate.Seed;
import de.splatgames.aether.nodes.testkit.invariant.IncrementalCase;
import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

/**
 * Differentially verifies full and restart-point tokenization after bounded generated edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParseRestartTest {

    /**
     * Fragments covering every stateful XINI lexical boundary used by the differential generator.
     */
    @NotNull
    private static final FragmentVocabulary FRAGMENTS = FragmentVocabulary.of(List.of(
            "[", "]", "=", ":", "${", "}", "{", "\"", "\"\"\"", "'''", "#if ", "#endif",
            "#xini 1", "unit ", "fn ", "let ", ";", "#", "\n", "\r\n", ",", "(", ")", "int",
            "5s", "secret ", " "));

    /**
     * XINI corpora covering headers, sections, collections, scripts, declarations and conditionals.
     */
    @NotNull
    private static final List<String> XINI_CORPORA = List.of(
            "#xini 1\n#define A\n#include 'base.xini'\n[server]\nport = 1\n",
            "#xini 1\n[server]\nport = 1\n[next]\nname = value\n",
            "#xini 1\nitems = [1, 2, { x = 3 }]\n[other]\ny = 2\n",
            "#xini 1\n#scripts allow\nx = ${ let a = 1; a + 2 }\nfn f(a: int) { a + 1 }\n",
            "#xini 1\npub unit Ticks: long { t = 1, sec = 20t }\n[game]\ntime: Ticks = 2sec\n",
            "#xini 1\n#if PROFILE == 'prod'\nworkers = 8\n#else\nworkers = 2\n#endif\n");

    /**
     * Library corpora with header documentation, file attributes, attributes, type parameters and ordinary sections.
     */
    @NotNull
    private static final List<String> LIBRARY_CORPORA = List.of(
            "#xini 1.1\n#module m\n#![stable(version = \"1.0\")]\n//! Docs.\n//!\n[a]\nk = 1\n",
            "#![x]\n//! One #![two] line.\nscript {\n  #[intrinsic] pub type List<T>;\n}\n[s]\nk = 2\n",
            "script {\n  /// Doc.\n  #[stable(version = \"1\")]\n"
                    + "  impl<T: ord> T? { fn f<U>(mut self) -> T where T: data; }\n}\n"
                    + "[next]\nname = value\n",
            "#xini 1.1\n[server]\nitems = [1, #[x]]\nscript { pub const C: int; }\n[after]\nz = 1\n");

    /**
     * INI corpus valid across all three loader profiles.
     */
    private static final String INI_CORPUS = "[server]\nport = 1\nname: value\n[next]\nflag = yes\n";

    @Test
    @Timeout(60)
    @DisplayName("XINI restart points produce the same tokens as full tokenization")
    void xiniRestartsEqualFullTokenization() throws Exception {
        final XiniLanguage language = XiniLanguage.xini();
        final XiniLexer lexer = XiniLexer.xini();
        for (int index = 0; index < XINI_CORPORA.size(); index++) {
            verify("ParseRestartTest.xini-" + index, language.language(), lexer, XINI_CORPORA.get(index));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("library restart points produce the same tokens as full tokenization")
    void libraryRestartsEqualFullTokenization() throws Exception {
        final XiniLanguage language = XiniLanguage.library();
        final XiniLexer lexer = XiniLexer.library();
        for (int index = 0; index < LIBRARY_CORPORA.size(); index++) {
            verify("ParseRestartTest.library-" + index, language.language(), lexer, LIBRARY_CORPORA.get(index));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("every INI profile restart point produces the same tokens as full tokenization")
    void iniRestartsEqualFullTokenization() throws Exception {
        for (final XiniProfile profile : XiniProfile.values()) {
            final XiniLanguage language = XiniLanguage.ini(
                    XiniParseOptions.defaults().withProfile(profile));
            verify("ParseRestartTest.ini-" + profile.id(), language.language(), XiniLexer.ini(profile), INI_CORPUS);
        }
    }

    /**
     * Checks 2,000 reproducible independent edits over one language and corpus.
     *
     * @param seedName stable seed name
     * @param language configured framework language
     * @param lexer matching XINI lexer
     * @param corpus complete base text
     * @throws Exception if the invariant reports a mismatch
     */
    private static void verify(@NotNull final String seedName,
                               @NotNull final Language language,
                               @NotNull final XiniLexer lexer,
                               @NotNull final String corpus) throws Exception {
        final long seed = Seed.forTest(seedName);
        final EditGenerator generator = EditGenerator.of(FRAGMENTS, seed);
        final Invariant<IncrementalCase> invariant = Invariants.incrementalEqualsFull(
                text -> full(language, lexer, text),
                (previous, testCase) -> incremental(language, lexer, previous, testCase),
                ParseRestartTest::dump);
        try (final java.util.stream.Stream<IncrementalCase> cases = generator.cases(corpus, 2_000)) {
            final java.util.Iterator<IncrementalCase> iterator = cases.iterator();
            while (iterator.hasNext()) {
                invariant.check(iterator.next());
            }
        }
    }

    /**
     * Tokenizes complete text while recording lookahead extents and restartable starting modes.
     *
     * @param language configured framework language
     * @param lexer matching XINI lexer
     * @param text complete source text
     * @return immutable token rows
     */
    @NotNull
    private static Scan full(@NotNull final Language language,
                             @NotNull final XiniLexer lexer,
                             @NotNull final String text) {
        final SourceUnit unit = unit(text);
        final LexOptions base = language.lexOptions();
        final ModeTable states = ModeTable.create(base.initialModes());
        final LexOptions options = base.withStates(states).withLookahead(true);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, XiniKind.VOCABULARY, lexer.lexer(), options);
        return rows(tokens, lexer, true);
    }

    /**
     * Re-tokenizes from the latest safe restart point and retains the unaffected prefix.
     *
     * @param language configured framework language
     * @param lexer matching XINI lexer
     * @param previous fully tokenized pre-edit input
     * @param testCase generated independent edit case
     * @return merged token rows for the edited input
     */
    @NotNull
    private static Scan incremental(@NotNull final Language language,
                                    @NotNull final XiniLexer lexer,
                                    @NotNull final Scan previous,
                                    @NotNull final IncrementalCase testCase) {
        final GeneratedEdit edit = testCase.edit();
        int restart = -1;
        int priorLookaheadEnd = 0;
        for (int index = 0; index < previous.rows().size(); index++) {
            final TokenRow row = previous.rows().get(index);
            if (row.start() <= edit.start() && row.restartable() && priorLookaheadEnd <= edit.start()) {
                restart = index;
            }
            priorLookaheadEnd = Math.max(priorLookaheadEnd, row.lookaheadEnd());
        }

        final int start = restart < 0 ? 0 : previous.rows().get(restart).start();
        final ModeStack modes = restart < 0 ? language.lexOptions().initialModes()
                : ModeStack.of(new XiniMode.Line(false));
        final SourceUnit changed = unit(testCase.after());
        final LexOptions options = language.lexOptions()
                .withLookahead(true)
                .withRange(start, testCase.after().length())
                .withInitialModes(modes);
        final TokenBuffer suffix = Tokenizer.tokenize(
                changed, XiniKind.VOCABULARY, lexer.lexer(), options);
        final List<TokenRow> merged = new ArrayList<>();
        if (restart >= 0) {
            merged.addAll(previous.rows().subList(0, restart));
        }
        final List<TokenRow> suffixRows = new ArrayList<>(rows(suffix, lexer, false).rows());
        if (start > 0 && isLineBreakBefore(testCase.after(), start)) {
            // The framework's TokenBuffer differs from a full scan: its ranged scan sets AT_LINE_START
            // but omits PRECEDED_BY_NEWLINE on its first token.
            for (int index = 0; index < suffixRows.size(); index++) {
                final TokenRow row = suffixRows.get(index);
                if ((row.flags() & TokenFlags.AT_LINE_START) != 0) {
                    suffixRows.set(index, new TokenRow(row.kind(), row.start(), row.end(),
                            row.flags() | TokenFlags.PRECEDED_BY_NEWLINE, row.lookaheadEnd(),
                            row.restartable(), row.codes()));
                    break;
                }
            }
        }
        merged.addAll(suffixRows);
        return new Scan(List.copyOf(merged));
    }

    /**
     * Tests whether a ranged scan begins immediately after a physical line break.
     *
     * @param text complete edited text
     * @param start ranged scan start
     * @return whether the preceding unit ends a CR, LF or CRLF line break
     */
    private static boolean isLineBreakBefore(@NotNull final String text, final int start) {
        return start > 0 && (text.charAt(start - 1) == '\n' || text.charAt(start - 1) == '\r');
    }

    /**
     * Converts one token buffer to immutable differential rows.
     *
     * @param tokens completed token buffer
     * @param lexer matching XINI lexer
     * @param restartable whether recorded states should be evaluated
     * @return immutable token rows
     */
    @NotNull
    private static Scan rows(@NotNull final TokenBuffer tokens,
                             @NotNull final XiniLexer lexer,
                             final boolean restartable) {
        final List<TokenRow> rows = new ArrayList<>(tokens.size());
        for (int index = 0; index < tokens.size(); index++) {
            final int state = tokens.hasStates() ? tokens.state(index) : ModeTable.UNINTERNED;
            final boolean canRestart = restartable && state != ModeTable.UNINTERNED
                    && lexer.isRestartable(tokens.modeTable().stack(state));
            final List<String> codes = tokens.diagnostics(index).stream()
                    .map(ParseRestartTest::codeId)
                    .toList();
            rows.add(new TokenRow(tokens.kind(index).name(), tokens.start(index), tokens.end(index),
                    tokens.flags(index), tokens.lookaheadEnd(index), canRestart, codes));
        }
        return new Scan(List.copyOf(rows));
    }

    /**
     * Returns a stable identifier for an attached diagnostic.
     *
     * @param diagnostic attached lexer diagnostic
     * @return code identifier or a codeless marker
     */
    @NotNull
    private static String codeId(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code() == null ? "-" : diagnostic.code().id();
    }

    /**
     * Dumps token identity, ranges, flags and attached diagnostic codes.
     *
     * @param scan immutable token rows
     * @return deterministic newline-terminated dump
     */
    @NotNull
    private static String dump(@NotNull final Scan scan) {
        final StringBuilder result = new StringBuilder();
        for (final TokenRow row : scan.rows()) {
            result.append(row.kind()).append('@').append(row.start()).append("..").append(row.end())
                    .append(" flags=").append(row.flags()).append(" diagnostics=").append(row.codes()).append('\n');
        }
        return result.toString();
    }

    /**
     * Creates one standalone source unit for a differential run.
     *
     * @param text complete source text
     * @return source unit named for restartability tests
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("restart.xini", text));
    }

    /**
     * Holds immutable token rows for one full or incrementally merged scan.
     *
     * @param rows token rows including EOF
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scan(@NotNull List<TokenRow> rows) {
    }

    /**
     * Holds one source-free token observation and restart metadata.
     *
     * @param kind stable syntax-kind name
     * @param start inclusive token start
     * @param end exclusive token end
     * @param flags complete token flags
     * @param lookaheadEnd exclusive lexer inspection end
     * @param restartable whether this token's starting modes form a restart point
     * @param codes attached diagnostic identifiers
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TokenRow(@NotNull String kind,
                            int start,
                            int end,
                            int flags,
                            int lookaheadEnd,
                            boolean restartable,
                            @NotNull List<String> codes) {
    }
}
