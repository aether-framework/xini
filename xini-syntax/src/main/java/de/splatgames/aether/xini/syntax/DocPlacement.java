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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Checks that the documentation comments of one parsed file stand where they document something.
 *
 * <p>Documentation lines are trivia, so the parser never sees them. This pass walks the token buffer once.
 * Documentation lines without a blank line between them form one run, and the next token that is no trivia decides what
 * becomes of the run. Ordinary comments and file documentation between a run and its declaration are passed over. A run
 * is reported at most once.
 *
 * <p>The documentation of the file stands before every other documentation and outside every conditional branch, so
 * a {@code //!} line behind a {@code ///} line, behind the header or inside a branch is reported as well. What a file
 * is does not depend on a condition.
 *
 * <p>A list, map or unit list that was never closed owns the rest of the file and already carries a diagnostic, so the
 * pass reports nothing inside one.
 *
 * <p>An instance belongs to one check and to one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DocPlacement {

    /**
     * Number of tokens between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Help for a run that nothing documentable follows.
     */
    private static final String HELP_DECLARATION = "a doc comment stands before a declaration";

    /**
     * Help for a run that a blank line separates from what follows.
     */
    private static final String HELP_BLANK_LINE =
            "remove the blank line between the doc comment and its declaration";

    /**
     * Help for a run before a directive.
     */
    private static final String HELP_DIRECTIVE = "a directive takes no doc comment";

    /**
     * Help for a run before the module directive.
     */
    private static final String HELP_MODULE = "document the file with `//!` in the header";

    /**
     * Help for a run inside a list or a map.
     */
    private static final String HELP_ELEMENT =
            "an element of a value takes no doc comment; document the key that holds it";

    /**
     * Help for a file doc that stands behind the header.
     */
    private static final String HELP_FILE_DOC = "move the `//!` lines above the first section or declaration";

    /**
     * Help for a file doc that stands behind a doc comment.
     */
    private static final String HELP_FILE_DOC_FIRST =
            "move the `//!` lines to the top of the file, before any `///` line";

    /**
     * Help for a file doc inside a conditional branch.
     */
    private static final String HELP_FILE_DOC_CONDITION =
            "move the `//!` lines out of the condition to the top of the file";

    /**
     * Tokens of the checked file.
     */
    @NotNull
    private final TokenBuffer tokens;

    /**
     * Tree of the checked file.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Open collector that receives the diagnostics.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cancellation source polled during scans.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Whether a {@code ///} line was met so far.
     */
    private boolean documentsSeen;

    /**
     * Creates the state of one check.
     *
     * @param tokens tokens of the file
     * @param tree tree parsed from the tokens
     * @param diagnostics open diagnostic collector
     * @param cancellation cancellation source
     */
    private DocPlacement(@NotNull final TokenBuffer tokens, @NotNull final SyntaxTree tree,
                         @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        this.tokens = tokens;
        this.tree = tree;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
    }

    /**
     * Reports every misplaced documentation comment of one file.
     *
     * @param tokens tokens of the file
     * @param tree tree parsed from the tokens
     * @param diagnostics open diagnostic collector
     * @param cancellation cancellation source
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void check(@NotNull final TokenBuffer tokens, @NotNull final SyntaxTree tree,
                      @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        new DocPlacement(Objects.requireNonNull(tokens, "tokens"), Objects.requireNonNull(tree, "tree"),
                Objects.requireNonNull(diagnostics, "diagnostics"),
                Objects.requireNonNull(cancellation, "cancellation")).run();
    }

    /**
     * Walks the token buffer and hands every stretch of trivia with documentation to its check.
     */
    private void run() {
        boolean header = true;
        int conditions = 0;
        int documented = -1;
        for (int index = 0; index < this.tokens.size(); index++) {
            this.poll(index);
            final XiniKind kind = XiniKind.of(this.tokens.kind(index));
            if (kind == XiniKind.DOC_LINE || kind == XiniKind.INNER_DOC_LINE) {
                if (documented < 0) {
                    documented = index;
                }
            } else if (!this.tokens.isTrivia(index)) {
                if (documented >= 0) {
                    this.stretch(documented, index, kind, header, conditions > 0);
                    documented = -1;
                }
                if (kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF) {
                    conditions++;
                } else if (kind == XiniKind.KW_ENDIF && conditions > 0) {
                    conditions--;
                }
                if ((this.tokens.flags(index) & TokenFlags.AT_LINE_START) != 0
                        && !XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind())) {
                    header = false;
                }
            }
        }
    }

    /**
     * Checks the documentation between two tokens that are no trivia.
     *
     * @param from index of the first documentation line
     * @param next index of the following token, which the final token of every buffer ends
     * @param kind kind of the following token
     * @param header whether the lines stand in the header
     * @param conditional whether the lines stand inside a conditional branch
     */
    private void stretch(final int from, final int next, @NotNull final XiniKind kind, final boolean header,
                         final boolean conditional) {
        final Place place = this.place(from, next, kind);
        if (place == Place.UNCLOSED) {
            return;
        }
        int run = -1;
        int fileDoc = -1;
        String fileHelp = HELP_FILE_DOC;
        boolean blank = false;
        boolean emptyLine = false;
        for (int index = from; index < next; index++) {
            this.poll(index);
            switch (XiniKind.of(this.tokens.kind(index))) {
                case DOC_LINE -> {
                    this.documentsSeen = true;
                    if (run >= 0 && blank) {
                        this.dangling(run, separated(kind, place));
                        run = -1;
                    }
                    if (run < 0) {
                        run = index;
                    }
                    blank = false;
                    emptyLine = false;
                }
                case INNER_DOC_LINE -> {
                    if (fileDoc < 0 && (this.documentsSeen || conditional || !header)) {
                        fileDoc = index;
                        if (this.documentsSeen) {
                            fileHelp = HELP_FILE_DOC_FIRST;
                        } else if (conditional) {
                            fileHelp = HELP_FILE_DOC_CONDITION;
                        }
                    }
                    emptyLine = false;
                }
                case NEWLINE -> {
                    blank |= emptyLine;
                    emptyLine = true;
                }
                case WHITESPACE -> {
                    // Blanks do not fill a line.
                }
                default -> emptyLine = false;
            }
        }
        if (fileDoc >= 0) {
            this.diagnostics.emit(Diagnostic.builder(XiniDocSyntaxCodes.FILE_DOC_OUTSIDE_HEADER,
                            XiniDocSyntaxCodes.FILE_DOC_OUTSIDE_HEADER.message())
                    .primary(this.tokens.span(fileDoc), null)
                    .help(fileHelp)
                    .build());
        }
        if (run < 0) {
            return;
        }
        final String help = help(kind, place, blank);
        if (help != null) {
            this.dangling(run, help);
        } else if (place == Place.UNIT) {
            this.sharedLine(next);
        }
    }

    /**
     * Classifies the surroundings of the token behind a stretch.
     *
     * <p>The end of the file belongs to no construct, so there the token before the stretch tells whether an open one
     * reaches it.
     *
     * @param from index of the first documentation line
     * @param next index of the token behind the stretch
     * @param kind kind of that token
     * @return the surroundings that decide about the documentation
     */
    @NotNull
    private Place place(final int from, final int next, @NotNull final XiniKind kind) {
        if (kind != XiniKind.EOF) {
            return this.placeOf(next);
        }
        final int previous = this.tokens.previousSignificant(from);
        return previous >= 0 && this.placeOf(previous) == Place.UNCLOSED ? Place.UNCLOSED : Place.LINE;
    }

    /**
     * Classifies the surroundings of one token.
     *
     * @param index index of a token that is no trivia
     * @return the surroundings of the token
     */
    @NotNull
    private Place placeOf(final int index) {
        final SyntaxToken token = this.tree.root().tokenAtOffset(this.tokens.start(index)).right();
        if (token == null) {
            return Place.LINE;
        }
        Place result = Place.LINE;
        for (final SyntaxNode node : token.ancestors()) {
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind != XiniKind.LIST_VALUE && kind != XiniKind.MAP_VALUE && kind != XiniKind.UNIT_LIST) {
                continue;
            }
            final XiniKind closer = kind == XiniKind.LIST_VALUE ? XiniKind.R_BRACKET : XiniKind.R_BRACE;
            if (!(node.element(node.elementCount() - 1) instanceof final SyntaxToken last)
                    || XiniKind.of(last.kind()) != closer) {
                return Place.UNCLOSED;
            }
            if (result == Place.LINE) {
                result = kind == XiniKind.UNIT_LIST ? unitPlace(token) : Place.ELEMENT;
            }
        }
        return result;
    }

    /**
     * Tells whether a token of a unit list starts one of its entries.
     *
     * @param token token inside a unit list
     * @return the surroundings of the token
     */
    @NotNull
    private static Place unitPlace(@NotNull final SyntaxToken token) {
        for (final SyntaxNode node : token.ancestors()) {
            if (XiniKind.of(node.kind()) == XiniKind.UNIT_ENTRY) {
                return token.equals(node.firstToken()) ? Place.UNIT : Place.UNIT_LIST;
            }
        }
        return Place.UNIT_LIST;
    }

    /**
     * Chooses the help for a run from what follows it.
     *
     * @param kind kind of the token behind the run
     * @param place surroundings of that token
     * @param blank whether a blank line follows the run
     * @return the help text, or {@code null} when the run documents the token's declaration
     */
    @Nullable
    private static String help(@NotNull final XiniKind kind, @NotNull final Place place, final boolean blank) {
        if (place == Place.ELEMENT) {
            return HELP_ELEMENT;
        }
        if (place == Place.UNIT_LIST || kind == XiniKind.EOF) {
            return HELP_DECLARATION;
        }
        if (kind == XiniKind.KW_MODULE) {
            return HELP_MODULE;
        }
        if (kind != XiniKind.KW_DEFINE && XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind())) {
            return HELP_DIRECTIVE;
        }
        if (blank) {
            return HELP_BLANK_LINE;
        }
        return kind == XiniKind.KW_SCRIPT ? HELP_DECLARATION : null;
    }

    /**
     * Chooses the help for a run that another run follows behind a blank line.
     *
     * @param kind kind of the token behind both runs
     * @param place surroundings of that token
     * @return the help text
     */
    @NotNull
    private static String separated(@NotNull final XiniKind kind, @NotNull final Place place) {
        final String help = help(kind, place, true);
        return help == null ? HELP_BLANK_LINE : help;
    }

    /**
     * Reports one run that documents nothing.
     *
     * @param index index of the first line of the run
     * @param help help text
     */
    private void dangling(final int index, @NotNull final String help) {
        this.diagnostics.emit(Diagnostic.builder(XiniDocSyntaxCodes.DANGLING_DOC,
                        XiniDocSyntaxCodes.DANGLING_DOC.message())
                .primary(this.tokens.span(index), null)
                .help(help)
                .build());
    }

    /**
     * Reports the first further unit that starts on the line of a documented unit.
     *
     * @param first index of the name of the documented unit
     */
    private void sharedLine(final int first) {
        for (int index = first + 1; index < this.tokens.size(); index++) {
            this.poll(index);
            final XiniKind kind = XiniKind.of(this.tokens.kind(index));
            if (kind == XiniKind.NEWLINE || kind == XiniKind.R_BRACE) {
                return;
            }
            if (kind != XiniKind.COMMA) {
                continue;
            }
            final int next = this.tokens.nextSignificant(index + 1);
            if ((this.tokens.flags(next) & TokenFlags.AT_LINE_START) != 0) {
                return;
            }
            if (this.placeOf(next) == Place.UNIT) {
                final String name = this.tokens.text(next);
                this.diagnostics.emit(Diagnostic.builder(XiniDocSyntaxCodes.SHARED_DOC_LINE,
                                XiniDocSyntaxCodes.SHARED_DOC_LINE.message(Arg.code("name", name)))
                        .primary(this.tokens.span(next), null)
                        .help("put `" + name + "` on its own line after the doc comment")
                        .build());
                return;
            }
        }
    }

    /**
     * Polls cancellation at a bounded token interval.
     *
     * @param index current token index
     */
    private void poll(final int index) {
        if (index % POLL_INTERVAL == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Tells the surroundings of a token that decide about the documentation before it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Place {

        /**
         * The token stands outside every list, map and unit list.
         */
        LINE,

        /**
         * The token starts an entry of a unit list.
         */
        UNIT,

        /**
         * The token stands elsewhere in a unit list.
         */
        UNIT_LIST,

        /**
         * The token stands in a list or map.
         */
        ELEMENT,

        /**
         * The token stands in a list, map or unit list without a closer.
         */
        UNCLOSED
    }
}
