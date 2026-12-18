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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * Classifies completed XINI input from raw frontend diagnostics and token ownership.
 *
 * <p>The classifier deliberately runs before framework diagnostics are re-reported. Lexer diagnostic identity and token
 * attachment then distinguish an unterminated token at the input boundary from an error on a completed line. Instances
 * cannot be created.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputClassifier {

    /**
     * Number of inspected diagnostics or tokens between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless classifier.
     */
    private InputClassifier() {
    }

    /**
     * Classifies one completed token buffer using XINI's open-input rules.
     *
     * @param raw raw diagnostics from lexing, parsing and marker validation
     * @param tokens completed token buffer for the same source unit
     * @param inputEnd exclusive UTF-16 end of the complete input
     * @param cancellation cooperative cancellation token
     * @return XINI's classification of the input
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static InputStatus classify(@NotNull final DiagnosticList raw,
                                @NotNull final TokenBuffer tokens,
                                final int inputEnd,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");

        int errors = 0;
        for (int index = 0; index < raw.size(); index++) {
            poll(cancellation, index);
            final Diagnostic diagnostic = raw.get(index);
            if (invalidRegardlessOfEnd(diagnostic)) {
                return InputStatus.INVALID;
            }
            if (diagnostic.severity().isError()) {
                errors++;
            }
        }
        if (errors == 0) {
            return hasSignificantToken(tokens, cancellation) ? InputStatus.COMPLETE : InputStatus.EMPTY;
        }

        final IdentityHashMap<Diagnostic, Boolean> lexerDiagnostics = new IdentityHashMap<>();
        int attachedIndex = 0;
        int lastStart = -1;
        boolean trailingBlanks = true;
        for (int index = tokens.size() - 2; index >= 0; index--) {
            poll(cancellation, tokens.size() - 2 - index);
            if (lastStart < 0) {
                if (!XiniKindSets.TRIVIA.contains(tokens.kind(index))) {
                    lastStart = tokens.start(index);
                } else if (XiniKind.of(tokens.kind(index)) != XiniKind.WHITESPACE) {
                    trailingBlanks = false;
                }
            }
            final boolean openToken = (tokens.flags(index) & TokenFlags.UNTERMINATED) != 0
                    && tokens.end(index) == inputEnd;
            for (final Diagnostic diagnostic : tokens.diagnostics(index)) {
                poll(cancellation, attachedIndex);
                lexerDiagnostics.put(diagnostic,
                        openToken || Boolean.TRUE.equals(lexerDiagnostics.get(diagnostic)));
                attachedIndex++;
            }
        }

        for (int index = 0; index < raw.size(); index++) {
            poll(cancellation, index);
            final Diagnostic diagnostic = raw.get(index);
            if (diagnostic.severity().isError()
                    && !openAtEnd(diagnostic, lexerDiagnostics, tokens, lastStart, trailingBlanks, cancellation)) {
                return InputStatus.INVALID;
            }
        }
        return InputStatus.INCOMPLETE;
    }

    /**
     * Reports whether a condition makes the input invalid independently of the final token.
     *
     * @param diagnostic condition to inspect
     * @return whether the condition is a defect or bounded-resource failure
     */
    private static boolean invalidRegardlessOfEnd(@NotNull final Diagnostic diagnostic) {
        if (diagnostic.severity() == Severity.BUG) {
            return true;
        }
        final DiagnosticCode code = diagnostic.code();
        return code == LexCodes.TOO_MANY_TOKENS
                || code == LexCodes.MODE_DEPTH_EXCEEDED
                || code == ParseCodes.NESTING_TOO_DEEP
                || code == ParseCodes.INPUT_TOO_LARGE
                || code == ParseCodes.OUT_OF_FUEL
                || code == ParseCodes.REPEATED_ERRORS
                || code == XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP
                || code == XiniPreprocessSyntaxCodes.CONDITION_TOO_DEEP
                || code == XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP;
    }

    /**
     * Reports whether a successful parse contains a non-trivia token before EOF.
     *
     * @param tokens completed token buffer
     * @param cancellation cooperative cancellation token
     * @return whether at least one significant token is present
     */
    private static boolean hasSignificantToken(@NotNull final TokenBuffer tokens,
                                               @NotNull final Cancellation cancellation) {
        for (int index = 0; index < tokens.size() - 1; index++) {
            poll(cancellation, index);
            if (!XiniKindSets.TRIVIA.contains(tokens.kind(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether one error describes only an open construct at the end of the input.
     *
     * @param diagnostic error to inspect
     * @param lexerDiagnostics identity map from lexer diagnostics to open-end ownership
     * @param tokens completed token buffer
     * @param lastStart start of the final significant token, or {@code -1}
     * @param trailingBlanks whether only blanks follow the final significant token
     * @param cancellation cooperative cancellation token
     * @return whether appending input can complete this condition
     */
    private static boolean openAtEnd(@NotNull final Diagnostic diagnostic,
                                     @NotNull final IdentityHashMap<Diagnostic, Boolean> lexerDiagnostics,
                                     @NotNull final TokenBuffer tokens,
                                     final int lastStart,
                                     final boolean trailingBlanks,
                                     @NotNull final Cancellation cancellation) {
        if (lexerDiagnostics.containsKey(diagnostic)) {
            return Boolean.TRUE.equals(lexerDiagnostics.get(diagnostic));
        }
        final DiagnosticCode code = diagnostic.code();
        if (code == XiniValueSyntaxCodes.UNCLOSED_COLLECTION
                || code == XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION) {
            return unclosedCollectionAtEnd(diagnostic, tokens, cancellation);
        }
        if (code == XiniPreprocessSyntaxCodes.UNCLOSED_GROUP
                || code == XiniScriptSyntaxCodes.UNTERMINATED_REGION) {
            return true;
        }
        return trailingBlanks
                && diagnostic.anchorSpan() != null
                && diagnostic.anchorSpan().start() >= lastStart
                && (code != XiniDirectiveCodes.MALFORMED_DIRECTIVE
                || anchorIsDirectiveKeyword(diagnostic, tokens, cancellation))
                && code != XiniSyntaxCodes.EMPTY_KEY
                && code != XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER
                && code != XiniPreprocessSyntaxCodes.BRANCH_AFTER_ELSE
                && code != XiniSyntaxCodes.UNCLOSED_SECTION_HEADER
                && code != XiniSyntaxCodes.INVALID_NAME_CHARACTER
                && code != XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER
                && code != XiniSyntaxCodes.TEXT_AFTER_VALUE
                && code != XiniScriptSyntaxCodes.TEXT_AFTER_COMPUTED_VALUE
                && !anchorIsClosingDelimiter(diagnostic, tokens, cancellation);
    }

    /**
     * Reports whether a malformed-directive diagnostic is anchored at its directive keyword.
     *
     * @param diagnostic directive diagnostic to inspect
     * @param tokens completed token buffer
     * @param cancellation cooperative cancellation token
     * @return whether appending directive arguments can complete the directive
     */
    private static boolean anchorIsDirectiveKeyword(@NotNull final Diagnostic diagnostic,
                                                    @NotNull final TokenBuffer tokens,
                                                    @NotNull final Cancellation cancellation) {
        if (diagnostic.anchorSpan() == null) {
            return false;
        }
        for (int index = 0; index < tokens.size(); index++) {
            poll(cancellation, index);
            if (tokens.start(index) == diagnostic.anchorSpan().start()) {
                final XiniKind kind = XiniKind.of(tokens.kind(index));
                return kind != null && switch (kind) {
                    case KW_XINI, KW_MODULE, KW_INCLUDE, KW_INCLUDE_OPTIONAL, KW_SCRIPTS, KW_DEFINE, KW_UNDEF,
                            KW_IF, KW_IFDEF, KW_IFNDEF, KW_ELIF, KW_ELSE, KW_ENDIF, KW_ERROR, KW_WARNING, KW_REGION,
                            KW_ENDREGION, KW_ELIFDEF, KW_ELIFNDEF, KW_OPEN, KW_PRAGMA, KW_ONCE, KW_REQUIRE, KW_SCHEMA,
                            KW_STRICT, KW_FEATURE, KW_PREVIEW, KW_UNSAFE -> true;
                    default -> false;
                };
            }
        }
        return false;
    }

    /**
     * Reports whether an unclosed collection diagnostic belongs to an opener without a later closer.
     *
     * @param diagnostic collection diagnostic to inspect
     * @param tokens completed token buffer
     * @param cancellation cooperative cancellation token
     * @return whether the opener remains unclosed at the input boundary
     */
    private static boolean unclosedCollectionAtEnd(@NotNull final Diagnostic diagnostic,
                                                   @NotNull final TokenBuffer tokens,
                                                   @NotNull final Cancellation cancellation) {
        if (diagnostic.anchorSpan() == null) {
            return false;
        }
        int depth = 0;
        boolean opened = false;
        for (int index = 0; index < tokens.size(); index++) {
            poll(cancellation, index);
            if (tokens.start(index) != diagnostic.anchorSpan().start()) {
                continue;
            }
            final XiniKind first = XiniKind.of(tokens.kind(index));
            if (first != XiniKind.L_BRACKET && first != XiniKind.L_BRACE) {
                return false;
            }
            for (int candidate = index; candidate < tokens.size(); candidate++) {
                poll(cancellation, candidate);
                final XiniKind kind = XiniKind.of(tokens.kind(candidate));
                if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
                    depth++;
                    opened = true;
                } else if (kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE) {
                    depth--;
                    if (depth == 0) {
                        return false;
                    }
                }
            }
            return opened;
        }
        return false;
    }

    /**
     * Reports whether a diagnostic is anchored at a closing delimiter that is already present.
     *
     * @param diagnostic diagnostic to inspect
     * @param tokens completed token buffer
     * @param cancellation cooperative cancellation token
     * @return whether the anchor starts at a closing delimiter
     */
    private static boolean anchorIsClosingDelimiter(@NotNull final Diagnostic diagnostic,
                                                    @NotNull final TokenBuffer tokens,
                                                    @NotNull final Cancellation cancellation) {
        if (diagnostic.anchorSpan() == null) {
            return false;
        }
        for (int index = 0; index < tokens.size(); index++) {
            poll(cancellation, index);
            if (tokens.start(index) == diagnostic.anchorSpan().start()) {
                final XiniKind kind = XiniKind.of(tokens.kind(index));
                return kind == XiniKind.R_PAREN || kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE;
            }
        }
        return false;
    }

    /**
     * Polls cancellation on the first item and after each fixed interval.
     *
     * @param cancellation cooperative cancellation token
     * @param index zero-based inspection index
     */
    private static void poll(@NotNull final Cancellation cancellation, final int index) {
        if ((index & (POLL_INTERVAL - 1)) == 0) {
            cancellation.checkCancelled();
        }
    }
}
