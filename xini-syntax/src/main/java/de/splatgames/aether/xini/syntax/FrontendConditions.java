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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Re-reports framework frontend conditions in XINI's public diagnostic vocabulary.
 *
 * <p>Source-derived framework messages, secondary labels and suggestions are intentionally not copied. Rewritten
 * diagnostics preserve only the primary range and identify the originating framework code in a fixed note. Instances
 * cannot be created.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrontendConditions {

    /**
     * Number of diagnostics or ancestors between cooperative cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Maximum number of UTF-16 units retained from a source-unit name.
     */
    private static final int NAME_LIMIT = 60;

    /**
     * Node kinds that own lexical and parse conditions raised inside structured script forms.
     */
    @NotNull
    private static final KindSet SCRIPT_REGIONS = XiniKind.KINDS.setOf(
            XiniKind.COMPUTED_VALUE, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.SCRIPT_BLOCK);

    /**
     * Prevents construction of the stateless re-reporting pass.
     */
    private FrontendConditions() {
    }

    /**
     * Emits public XINI diagnostics for one completed raw frontend diagnostic list.
     *
     * @param raw raw diagnostics in frontend order
     * @param unit parsed source unit
     * @param tokens token buffer for the source unit
     * @param tree completed lossless syntax tree
     * @param limits configured XINI syntax limits
     * @param maxEvents configured framework parser-event limit
     * @param target mutable target collector
     * @param cancellation cooperative cancellation token
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    static void rewrite(@NotNull final DiagnosticList raw,
                        @NotNull final SourceUnit unit,
                        @NotNull final TokenBuffer tokens,
                        @NotNull final SyntaxTree tree,
                        @NotNull final SyntaxLimits limits,
                        final int maxEvents,
                        @NotNull final Diagnostics target,
                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(cancellation, "cancellation");
        for (int index = 0; index < raw.size(); index++) {
            poll(cancellation, index);
            final Diagnostic diagnostic = raw.get(index);
            final DiagnosticCode code = diagnostic.code();
            if (code == null || code.space() == XiniCodeSpace.SPACE
                    || (diagnostic.severity() == Severity.BUG
                    && code != ParseCodes.OUT_OF_FUEL && code != ParseCodes.REPEATED_ERRORS)) {
                target.emit(diagnostic);
            } else if (code == LexCodes.TOO_MANY_TOKENS) {
                emitLimit(diagnostic, unit, limits.maxTokens(), "tokens",
                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file", target);
            } else if (code == LexCodes.MODE_DEPTH_EXCEEDED) {
                emitLimit(diagnostic, unit, limits.maxModeDepth(), "nested lexer modes",
                        "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file", target);
            } else if (code == ParseCodes.NESTING_TOO_DEEP) {
                emitLimit(diagnostic, unit, limits.maxNesting(), "nested brackets",
                        "raise the limit with `SyntaxLimits.withMaxNesting(int)` or split the file", target);
            } else if (code == ParseCodes.OUT_OF_FUEL) {
                emitLimit(diagnostic, unit, limits.maxParserFuel(), "parser lookups without progress",
                        "raise the limit with `SyntaxLimits.withMaxParserFuel(int)` or simplify the file", target);
            } else if (code == ParseCodes.REPEATED_ERRORS) {
                emitLimit(diagnostic, unit, limits.maxRepeatedErrors(), "errors at one position",
                        "raise the limit with `SyntaxLimits.withMaxRepeatedErrors(int)` or fix the syntax", target);
            } else if (code == ParseCodes.INPUT_TOO_LARGE) {
                emitLimit(diagnostic, unit, maxEvents, "parser events", "split the file", target);
            } else if (code instanceof LexCodes) {
                emitLexical(diagnostic, unit, tree, target, cancellation);
            } else {
                emitSyntactic(diagnostic, unit, tokens, tree, target, cancellation);
            }
        }
    }

    /**
     * Bounds a source-unit name with the suffix rule also used by {@code ModelReports.boundedFileName}.
     *
     * @param name source-unit name
     * @return the original name at no more than 60 UTF-16 units, otherwise an ellipsis and a surrogate-safe suffix
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    static String boundedName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.length() <= NAME_LIMIT) {
            return name;
        }
        int start = name.length() - NAME_LIMIT;
        if (Character.isLowSurrogate(name.charAt(start))) {
            start++;
        }
        return "..." + name.substring(start);
    }

    /**
     * Emits one frontend-limit condition with fixed XINI arguments.
     *
     * @param original originating framework diagnostic
     * @param unit parsed source unit
     * @param maximum configured inclusive maximum
     * @param measuredUnit fixed unit phrase
     * @param help fixed repair guidance
     * @param target destination collector
     */
    private static void emitLimit(@NotNull final Diagnostic original,
                                  @NotNull final SourceUnit unit,
                                  final int maximum,
                                  @NotNull final String measuredUnit,
                                  @NotNull final String help,
                                  @NotNull final Diagnostics target) {
        target.emit(Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED,
                        XiniSyntaxCodes.LIMIT_EXCEEDED.message(
                                Arg.code("file", boundedName(unit.name())), Arg.number("max", maximum),
                                Arg.text("unit", measuredUnit)))
                .primary(anchor(original, unit), null)
                .note(frameworkNote(original))
                .help(help)
                .build());
    }

    /**
     * Emits a safe unexpected-character condition without copying source text.
     *
     * @param original originating framework diagnostic
     * @param unit parsed source unit
     * @param tree completed syntax tree
     * @param target destination collector
     * @param cancellation cooperative cancellation token
     */
    private static void emitLexical(@NotNull final Diagnostic original,
                                    @NotNull final SourceUnit unit,
                                    @NotNull final SyntaxTree tree,
                                    @NotNull final Diagnostics target,
                                    @NotNull final Cancellation cancellation) {
        final Span span = anchor(original, unit);
        final String input = unit.text().asString();
        final String character = span.start() >= input.length() ? "end of input"
                : String.format(Locale.ROOT, "U+%04X", input.codePointAt(span.start()));
        final boolean script = inScriptRegion(tree, span.start(), cancellation);
        if (script) {
            target.emit(Diagnostic.builder(XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER,
                            XiniScriptSyntaxCodes.UNEXPECTED_CHARACTER.message(Arg.code("char", character)))
                    .primary(span, null)
                    .note(frameworkNote(original))
                    .build());
        } else {
            target.emit(Diagnostic.builder(XiniSyntaxCodes.UNEXPECTED_CHARACTER,
                            XiniSyntaxCodes.UNEXPECTED_CHARACTER.message(Arg.code("char", character)))
                    .primary(span, null)
                    .note(frameworkNote(original))
                    .build());
        }
    }

    /**
     * Emits a safe unexpected-syntax condition without copying framework message text.
     *
     * @param original originating framework diagnostic
     * @param unit parsed source unit
     * @param tokens token buffer for the source unit
     * @param tree completed syntax tree
     * @param target destination collector
     * @param cancellation cooperative cancellation token
     */
    private static void emitSyntactic(@NotNull final Diagnostic original,
                                      @NotNull final SourceUnit unit,
                                      @NotNull final TokenBuffer tokens,
                                      @NotNull final SyntaxTree tree,
                                      @NotNull final Diagnostics target,
                                      @NotNull final Cancellation cancellation) {
        final Span span = anchor(original, unit);
        final String found = foundToken(tokens, span.start(), unit.text().length());
        final boolean script = inScriptRegion(tree, span.start(), cancellation);
        if (script) {
            target.emit(Diagnostic.builder(XiniScriptSyntaxCodes.EXPECTED_SYNTAX,
                            XiniScriptSyntaxCodes.EXPECTED_SYNTAX.message(
                                    Arg.text("expected", "a different token"), Arg.text("found", found)))
                    .primary(span, null)
                    .note(frameworkNote(original))
                    .build());
        } else {
            target.emit(Diagnostic.builder(XiniSyntaxCodes.EXPECTED_TOKEN,
                            XiniSyntaxCodes.EXPECTED_TOKEN.message(
                                    Arg.text("expected", "a different token"), Arg.text("found", found)))
                    .primary(span, null)
                    .note(frameworkNote(original))
                    .build());
        }
    }

    /**
     * Returns an original anchor or a zero-width fallback at the end of the source unit.
     *
     * @param diagnostic diagnostic whose anchor is requested
     * @param unit parsed source unit
     * @return non-null source span
     */
    @NotNull
    private static Span anchor(@NotNull final Diagnostic diagnostic, @NotNull final SourceUnit unit) {
        final Span original = diagnostic.anchorSpan();
        return original == null ? Span.of(unit.id(), unit.text().length(), unit.text().length()) : original;
    }

    /**
     * Produces the fixed provenance note for one framework diagnostic.
     *
     * @param diagnostic originating framework diagnostic
     * @return exact framework-code note
     */
    @NotNull
    private static String frameworkNote(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = diagnostic.code();
        return "framework code: " + (code == null ? "unknown" : code.id());
    }

    /**
     * Describes the token at an anchor without including source text.
     *
     * @param tokens token buffer for the parsed input
     * @param offset anchor start
     * @param inputEnd exclusive end of the input
     * @return fixed end phrase or normalized token-kind name
     */
    @NotNull
    private static String foundToken(@NotNull final TokenBuffer tokens, final int offset, final int inputEnd) {
        if (offset >= inputEnd) {
            return "the end of the input";
        }
        final int index = tokens.indexAt(offset);
        return tokens.kind(index).name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /**
     * Reports whether a diagnostic position is owned by a structured script-form node.
     *
     * @param tree completed syntax tree
     * @param offset diagnostic anchor start
     * @param cancellation cooperative cancellation token
     * @return whether a script region is an ancestor of the selected token
     */
    private static boolean inScriptRegion(@NotNull final SyntaxTree tree,
                                          final int offset,
                                          @NotNull final Cancellation cancellation) {
        final SyntaxNode root = tree.root();
        final int boundedOffset = Math.max(root.fullRange().start(), Math.min(offset, root.fullRange().end()));
        final TokenAtOffset atOffset = root.tokenAtOffset(boundedOffset);
        final SyntaxToken token = boundedOffset == root.fullRange().end()
                ? atOffset.left() : atOffset.preferRight();
        SyntaxNode node = token == null ? null : token.parent();
        int depth = 0;
        while (node != null) {
            poll(cancellation, depth);
            if (SCRIPT_REGIONS.contains(node.kind())) {
                return true;
            }
            node = node.parent();
            depth++;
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
