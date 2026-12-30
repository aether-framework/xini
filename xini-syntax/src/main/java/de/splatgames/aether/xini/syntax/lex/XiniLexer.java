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

import de.splatgames.aether.nodes.lex.EnumLexer;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Tokenizes configuration source at INI or XINI language level.
 *
 * <p>An INI-level instance recognizes horizontal profile blanks, LF, CRLF and lone CR terminators, full-line comments,
 * section headers and opaque key/value entries. A profile supplies exactly its blank characters, full-line comment
 * starters and entry delimiters. Quote stripping, continuation and inline-comment settings do not alter INI
 * tokenization. Values remain one opaque {@link XiniKind#BARE_VALUE}; XINI-shaped source remains data or a comment.
 *
 * <p>The XINI-level instance recognizes leading and body directive keywords, path segments in keys and section headers,
 * type annotations, unit-declaration heads, four string forms, lists, maps and blank-gated inline comments. A directive
 * keyword includes its leading number sign, and its blank-separated arguments are retained without interpretation. The
 * first non-blank value character commits the value form. A bare value is always tokenizable; classification belongs to
 * a later phase. A list or map may remain open at the end of a run, where the parser reports the missing closer.
 *
 * <h2>Diagnostics and recovery</h2>
 * XINI-level lexical errors report {@code XINI0011}, {@code XINI0013}, {@code XINI1000},
 * {@code XINI1003}-{@code XINI1007}, or the applicable {@code XINI2003}-{@code XINI2017} script code. A hash comment
 * that closely resembles a reserved directive reports {@code XINI0230} while remaining a comment. A malformed or
 * unterminated single-token form carries the corresponding lexer flag. Stray positional text remains an ordinary
 * {@link XiniKind#STRAY_TEXT} for parser context; the reserved dollar-prefixed string is an
 * {@link XiniKind#ERROR_TOKEN}. Diagnostic arguments never contain value text.
 *
 * <h2>Usage</h2>
 * A run supplies the XINI vocabulary and the selected lexer's initial modes together with the adapted framework lexer.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=iniTokens :
 * final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
 * final TokenBuffer tokens = Tokenizer.tokenize(
 *         SourceUnit.standalone(SourceText.of("app.ini", "port = 8080\n")),
 *         XiniKind.VOCABULARY,
 *         lexer.lexer(),
 *         LexOptions.defaults().withInitialModes(lexer.initialModes()));
 * return tokens.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=xiniTokens :
 * final XiniLexer lexer = XiniLexer.xini();
 * final TokenBuffer tokens = Tokenizer.tokenize(
 *         SourceUnit.standalone(SourceText.of("app.xini", "port: int = 8080 ; default\n")),
 *         XiniKind.VOCABULARY,
 *         lexer.lexer(),
 *         LexOptions.defaults().withInitialModes(lexer.initialModes()));
 * return tokens.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptTokens :
 * final XiniLexer lexer = XiniLexer.xini();
 * final TokenBuffer tokens = Tokenizer.tokenize(
 *         SourceUnit.standalone(SourceText.of("app.xini", "x = ${ 1 + 2 }")),
 *         XiniKind.VOCABULARY,
 *         lexer.lexer(),
 *         LexOptions.defaults().withInitialModes(lexer.initialModes()));
 * return tokens;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Special characters</h2>
 * At both levels, U+FEFF at complete-text offset zero becomes {@link XiniKind#BYTE_ORDER_MARK} only when decoding did
 * not already remove a byte-order mark. U+FEFF elsewhere is content. At INI level, one final U+001A may become
 * {@link XiniKind#EOF_CHARACTER} according to the profile and reports {@code XINI0012}; at XINI level U+001A is a
 * forbidden control and reports {@code XINI0011}. U+0085, U+2028 and U+2029 never terminate a line.
 *
 * <h2>Losslessness, restarts and performance</h2>
 * Every source unit in the selected range belongs to exactly one non-virtual token and each terminator retains its
 * spelling. A token is restartable exactly when its starting stack consists only of {@code Line(false)}. Every unit is
 * visited a bounded number of times, so a run takes linear time and uses constant lexer-owned space apart from the
 * framework's bounded token and mode storage. Bulk scans observe cancellation at their documented intervals.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #ini(XiniProfile)} returns one shared instance per profile;
 * {@link #xini()}, {@link #xiniDocs()} and {@link #library()} return one shared XINI-level instance each. The adapted
 * {@link #lexer()} and {@link #initialModes()} objects are shared as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniMode
 */
public final class XiniLexer implements EnumLexer<XiniKind> {

    /**
     * Marks the token on which an opaque script form ends.
     *
     * <p>The flag appears on the closing curly bracket of a block, the script close of a computed value, or the newline
     * or final source token of a zero-depth head or single-expression body. A parser that reaches the end of input
     * without seeing the flag treats the form as unterminated. INI-level lexing never sets it.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=regionEndFlag :
     * final TokenBuffer tokens = LexerExamples.scriptTokens();
     * final int close = tokens.size() - 2;
     * return (tokens.flags(close) & XiniLexer.REGION_END) != 0;
     * }
     * <!-- @formatter:on -->
     */
    public static final int REGION_END = TokenFlags.USER_1;

    /**
     * Marks the token at which a form without its closing bracket ends.
     *
     * <p>The next line can only be a line of the file, for example a section header or a key, so the open list, map,
     * unit list or script region ends before it. The form counts as unterminated: {@link #REGION_END} is not set. A
     * form that has its closing bracket further down is never cut. For such a form the token is the line terminator.
     * An expression in a text also ends where the next expression of that text begins and at a quote that nothing
     * closes; the flag then stands on that token. INI-level lexing never sets it.
     *
     * <p>A block inside a region can lack its opening brace instead. The region then goes on behind closing braces that
     * would end it, and the flag stands on each of them, the last one included.
     *
     * @since 0.2.0
     */
    public static final int REGION_CUT = TokenFlags.USER_2;

    /**
     * Shared whole-file base stack for both language levels.
     */
    @NotNull
    private static final ModeStack INITIAL_MODES = ModeStack.of(new XiniMode.Line(false));

    /**
     * Shared whole-file base stack for the XINI header phase.
     */
    @NotNull
    private static final ModeStack XINI_INITIAL_MODES = ModeStack.of(new XiniMode.Line(true));

    /**
     * Identity-stable lexer for the reference profile.
     */
    @NotNull
    private static final XiniLexer INI_1_LEXER = new XiniLexer(XiniProfile.INI_1);

    /**
     * Identity-stable lexer for the Windows profile.
     */
    @NotNull
    private static final XiniLexer WINDOWS_LEXER = new XiniLexer(XiniProfile.WINDOWS);

    /**
     * Identity-stable lexer for the configparser profile.
     */
    @NotNull
    private static final XiniLexer CONFIGPARSER_LEXER = new XiniLexer(XiniProfile.CONFIGPARSER);

    /**
     * Identity-stable XINI-level lexer.
     */
    @NotNull
    private static final XiniLexer XINI_LEXER = new XiniLexer(false, false, new XiniLexer(false, false, null));

    /**
     * Identity-stable XINI-level lexer that also recognizes documentation comments.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final XiniLexer DOCS_LEXER = new XiniLexer(false, true, new XiniLexer(false, true, null));

    /**
     * Identity-stable XINI-level lexer that also accepts the forms of library files and documentation comments.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final XiniLexer LIBRARY_LEXER = new XiniLexer(true, true, null);

    /**
     * Loader profile represented by an INI-level instance, or {@code null} at XINI level.
     */
    @Nullable
    private final XiniProfile profile;

    /**
     * Whether the forms of library files are accepted.
     *
     * @since 0.2.0
     */
    private final boolean library;

    /**
     * Whether documentation comments are recognized at the data level.
     *
     * @since 0.2.0
     */
    private final boolean docs;

    /**
     * Precomputed token rules selected by the language level.
     */
    @NotNull
    private final LevelRules rules;

    /**
     * Framework adapter cached for every run made from the instance.
     */
    @NotNull
    private final Lexer lexer;

    /**
     * Creates one immutable INI-level lexer and its framework adapter.
     *
     * @param profile loader profile represented by the instance
     */
    private XiniLexer(@NotNull final XiniProfile profile) {
        this.profile = profile;
        this.library = false;
        this.docs = false;
        this.rules = new IniRules(profile.lexicalRules());
        this.lexer = Lexer.of(XiniKind.KINDS, this);
    }

    /**
     * Creates one immutable XINI-level lexer and its framework adapter.
     *
     * @param library whether the forms of library files are accepted
     * @param docs whether documentation comments are recognized at the data level
     * @param unrecovered same lexer without recovery, which tells whether an open form closes, or {@code null} when
     *         no form without its closing bracket ends early
     */
    private XiniLexer(final boolean library, final boolean docs, @Nullable final XiniLexer unrecovered) {
        this.profile = null;
        this.library = library;
        this.docs = docs;
        this.rules = new XiniRules(library, docs, unrecovered == null ? null : unrecovered.lexer);
        this.lexer = Lexer.of(XiniKind.KINDS, this);
    }

    /**
     * Returns the INI-level lexer for a loader profile.
     *
     * <p>Repeated calls for the same profile return the identical immutable instance. Profiles affect blank characters,
     * full-line comment starters and entry delimiters only.
     *
     * @param profile profile selected by the host
     * @return the shared INI-level lexer for {@code profile}
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLexer ini(@NotNull final XiniProfile profile) {
        return switch (Objects.requireNonNull(profile, "profile")) {
            case INI_1 -> INI_1_LEXER;
            case WINDOWS -> WINDOWS_LEXER;
            case CONFIGPARSER -> CONFIGPARSER_LEXER;
        };
    }

    /**
     * Returns the shared XINI-level lexer.
     *
     * <p>The XINI lexical rule set is independent of loader profiles. Repeated calls return the identical immutable
     * instance.
     *
     * @return the one shared XINI-level lexer
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLexer xini() {
        return XINI_LEXER;
    }

    /**
     * Returns the shared XINI-level lexer that recognizes documentation comments.
     *
     * <p>Outside the forms below it scans exactly like {@link #xini()}. A line that starts with {@code ///} but not
     * with {@code ////} is one {@link XiniKind#DOC_LINE} token and a line that starts with {@code //!} is one
     * {@link XiniKind#INNER_DOC_LINE} token, at the start of a line and inside a list, a map or a unit list. Neither
     * ends the header. The same characters after anything but blanks belong to the text they stand in.
     *
     * @return the one shared lexer for files with documentation comments
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLexer xiniDocs() {
        return DOCS_LEXER;
    }

    /**
     * Returns the shared XINI-level lexer for the files of the standard library.
     *
     * <p>Outside the forms below it scans exactly like {@link #xiniDocs()}, except that a {@code //!} line below the
     * header is no documentation line and stays the error of an ordinary file. In a script, {@code #} directly before
     * {@code [} is one {@link XiniKind#HASH} token. Before the first section or key, a line that starts with
     * {@code //!} is a line comment and a line that starts with {@code #![} is a hash comment without a diagnostic.
     *
     * @return the one shared library lexer
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLexer library() {
        return LIBRARY_LEXER;
    }

    /**
     * Returns the framework lexer adapter for tokenizer and language-builder calls.
     *
     * <p>The adapter maps declarations through {@link XiniKind#KINDS}. Tokenizer calls must separately receive
     * {@link XiniKind#VOCABULARY}, not the vocabulary derived from the enum mapping.
     *
     * @return the same immutable adapter on every call
     */
    @NotNull
    @Contract(pure = true)
    public Lexer lexer() {
        return this.lexer;
    }

    /**
     * Returns the mode stack for the beginning of a complete configuration file.
     *
     * <p>The stack has depth one. INI-level instances contain {@code Line(false)}; the XINI-level instance contains
     * {@code Line(true)} until its first section or key-position token. A tokenizer run supplies it through its lexical
     * options.
     *
     * @return the shared whole-file mode stack for this instance's level
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack initialModes() {
        return this.profile == null ? XINI_INITIAL_MODES : INITIAL_MODES;
    }

    /**
     * Scans one token according to the instance's language level.
     *
     * <p>The callback consumes at least one UTF-16 unit whenever the framework invokes it. Malformed input becomes
     * tokens and diagnostics; cancellation from framework bulk scans propagates.
     *
     * @param cx thread-confined framework context valid for this callback
     * @return declaration of the consumed token
     * @throws NullPointerException if {@code cx} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public XiniKind next(@NotNull final LexContext cx) {
        return this.rules.next(Objects.requireNonNull(cx, "cx"));
    }

    /**
     * Reports whether a token's starting modes permit independent rescanning.
     *
     * @param modes immutable starting modes of the token
     * @return {@code true} exactly for a base stack containing {@code Line(false)}
     * @throws NullPointerException if {@code modes} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean isRestartable(@NotNull final ModeStack modes) {
        final ModeStack checked = Objects.requireNonNull(modes, "modes");
        return checked.isBase() && checked.top().equals(INITIAL_MODES.top());
    }

    /**
     * Returns a bounded summary naming the language level and optional loader profile.
     *
     * @return {@code XiniLexer[xini]} or {@code XiniLexer[ini, profile=}<var>id</var>{@code ]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        if (this.profile != null) {
            return "XiniLexer[ini, profile=" + this.profile.id() + "]";
        }
        if (this.library) {
            return "XiniLexer[xini, library]";
        }
        return this.docs ? "XiniLexer[xini, docs]" : "XiniLexer[xini]";
    }
}
