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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

/**
 * Provides literal token fixtures without hiding tokenizer options from lexer tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LexerSupport {

    /**
     * Prevents construction of the stateless test namespace.
     */
    private LexerSupport() {
    }

    /**
     * Tokenizes complete text with the profile's whole-file initial modes and throwing contract policy.
     *
     * @param profile loader profile
     * @param text complete source text
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final XiniProfile profile, @NotNull final String text) {
        return tokens(profile, text, options(profile));
    }

    /**
     * Tokenizes complete text with explicit options.
     *
     * @param profile loader profile
     * @param text complete source text
     * @param options complete lexer-run options, including initial modes
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer tokens(@NotNull final XiniProfile profile,
                              @NotNull final String text,
                              @NotNull final LexOptions options) {
        return Tokenizer.tokenize(unit(text), XiniKind.VOCABULARY, XiniLexer.ini(profile).lexer(), options);
    }

    /**
     * Creates the ordinary strict test options for a profile.
     *
     * @param profile loader profile
     * @return options carrying the profile lexer's initial modes
     */
    @NotNull
    static LexOptions options(@NotNull final XiniProfile profile) {
        final XiniLexer lexer = XiniLexer.ini(profile);
        return LexOptions.defaults()
                .withInitialModes(lexer.initialModes())
                .withContractPolicy(GrammarBugPolicy.THROW);
    }

    /**
     * Tokenizes complete text with the XINI-level whole-file modes.
     *
     * @param text complete source text
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer xiniTokens(@NotNull final String text) {
        return xiniTokens(text, xiniOptions());
    }

    /**
     * Tokenizes complete text at XINI level with explicit options.
     *
     * @param text complete source text
     * @param options complete lexer-run options, including initial modes
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer xiniTokens(@NotNull final String text, @NotNull final LexOptions options) {
        return Tokenizer.tokenize(unit(text), XiniKind.VOCABULARY, XiniLexer.xini().lexer(), options);
    }

    /**
     * Tokenizes complete text at XINI level with documentation comments.
     *
     * @param text complete source text
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer docTokens(@NotNull final String text) {
        return docTokens(text, xiniOptions());
    }

    /**
     * Tokenizes complete text at XINI level with documentation comments and explicit options.
     *
     * @param text complete source text
     * @param options complete lexer-run options, including initial modes
     * @return the immutable token buffer
     */
    @NotNull
    static TokenBuffer docTokens(@NotNull final String text, @NotNull final LexOptions options) {
        return Tokenizer.tokenize(unit(text), XiniKind.VOCABULARY, XiniLexer.xiniDocs().lexer(), options);
    }

    /**
     * Creates strict whole-file options for the XINI-level lexer.
     *
     * @return options carrying the XINI lexer's initial modes
     */
    @NotNull
    static LexOptions xiniOptions() {
        final XiniLexer lexer = XiniLexer.xini();
        return LexOptions.defaults()
                .withInitialModes(lexer.initialModes())
                .withContractPolicy(GrammarBugPolicy.THROW);
    }

    /**
     * Renders diagnostics as stable code, span and plain-message rows.
     *
     * @param buffer token buffer whose diagnostics are rendered
     * @return one row per diagnostic in buffer order
     */
    @NotNull
    static String diagnostics(@NotNull final TokenBuffer buffer) {
        final StringBuilder result = new StringBuilder();
        for (final Diagnostic diagnostic : buffer.diagnostics()) {
            if (!result.isEmpty()) {
                result.append('\n');
            }
            result.append(diagnostic.code().id())
                    .append('@')
                    .append(diagnostic.anchorSpan().start())
                    .append("..")
                    .append(diagnostic.anchorSpan().end())
                    .append(' ')
                    .append(diagnostic.message().toPlainString());
        }
        return result.toString();
    }

    /**
     * Returns only lexer-settable flags at one token index.
     *
     * @param buffer token buffer
     * @param index token index
     * @return lexer-settable flag subset
     */
    static int flags(@NotNull final TokenBuffer buffer, final int index) {
        return buffer.flags(index) & TokenFlags.LEXER_SETTABLE;
    }

    /**
     * Creates the named standalone source unit shared by test runs.
     *
     * @param text exact decoded text
     * @return a fresh standalone source unit
     */
    @NotNull
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.ini", text));
    }

    /**
     * Renders non-EOF tokens as literal kind and text pairs.
     *
     * <p>Whitespace and newline names are abbreviated. Every non-ASCII-printable UTF-16 unit uses a four-digit,
     * upper-case Unicode escape, including each unit of a surrogate pair.
     *
     * @param buffer token buffer to render
     * @return the single-line compact form
     */
    @NotNull
    static String compact(@NotNull final TokenBuffer buffer) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < buffer.size(); index++) {
            final XiniKind kind = XiniKind.of(buffer.kind(index));
            if (kind == XiniKind.EOF) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(kind == XiniKind.WHITESPACE ? "WS" : kind == XiniKind.NEWLINE ? "NL" : kind.name());
            result.append('<');
            appendEscaped(result, buffer.text(index));
            result.append('>');
        }
        return result.toString();
    }

    /**
     * Appends one token spelling in the compact fixture notation.
     *
     * @param target destination builder
     * @param text exact token spelling
     */
    private static void appendEscaped(@NotNull final StringBuilder target, @NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit >= 0x20 && unit <= 0x7E) {
                target.append(unit);
            } else {
                target.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) {
                    target.append(Character.toUpperCase(Character.forDigit((unit >>> shift) & 0xF, 16)));
                }
            }
        }
    }
}
