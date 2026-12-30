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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionExpressionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionView;
import de.splatgames.aether.xini.syntax.view.directive.MessageDirectiveView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Builds conditional-evaluation diagnostics and enforces one provider emission bound.
 *
 * <p>All file-controlled arguments are bounded before construction. Symbol values are never accepted by the helper,
 * and message directives are decoded literally without interpolation. One instance is confined to one query execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionReports {

    /**
     * Maximum diagnostics emitted by one active-items provider.
     */
    private static final int MAX_DIAGNOSTICS = 1_000_000;

    /**
     * Active query collector.
     */
    @NotNull
    private final Diagnostics diagnostics;
    /**
     * Source display name for a limit report.
     */
    @NotNull
    private final String file;
    /**
     * Number of ordinary diagnostics emitted.
     */
    private int count;
    /**
     * Whether the one cap report has been emitted.
     */
    private boolean limited;

    /**
     * Creates one confined diagnostic factory.
     *
     * @param diagnostics active collector
     * @param file source display name
     * @throws NullPointerException if an argument is {@code null}
     */
    public ConditionReports(@NotNull final Diagnostics diagnostics, @NotNull final String file) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.file = Objects.requireNonNull(file, "file");
    }

    /**
     * Reports an invalid symbol token.
     *
     * @param token rejected token
     */
    void invalidName(@NotNull final SyntaxToken token) {
        this.report(XiniPreprocessCodes.INVALID_SYMBOL_NAME, token.span(),
                Arg.code("text", ModelReports.bounded(token.text())));
    }

    /**
     * Reports an invalid symbol in an expression.
     *
     * @param expression symbol expression
     * @param name reconstructed symbol name
     * @since 0.2.0
     */
    void invalidName(@NotNull final ConditionExpressionView expression, @NotNull final String name) {
        this.report(XiniPreprocessCodes.INVALID_SYMBOL_NAME, expression.syntax().span(),
                Arg.code("text", ModelReports.bounded(name)));
    }

    /**
     * Reports a file definition in a reserved namespace.
     *
     * @param token symbol-name token
     * @param namespace first dotted part including its dot
     */
    void reservedNamespace(@NotNull final SyntaxToken token, @NotNull final String namespace) {
        this.report(XiniPreprocessCodes.RESERVED_SYMBOL_NAMESPACE, token.span(),
                Arg.code("namespace", ModelReports.bounded(namespace)));
    }

    /**
     * Reports a repeated file definition.
     *
     * @param token later symbol-name token
     * @param first first definition's symbol-name span
     */
    void alreadyDefined(@NotNull final SyntaxToken token, @NotNull final Span first) {
        if (!this.reserve()) {
            return;
        }
        this.diagnostics.emit(Diagnostic.builder(XiniPreprocessCodes.SYMBOL_ALREADY_DEFINED,
                        XiniPreprocessCodes.SYMBOL_ALREADY_DEFINED.message(
                                Arg.code("name", ModelReports.bounded(token.text()))))
                .primary(token.span(), null)
                .secondary(first, "first defined here")
                .help("write `#undef` first")
                .build());
    }

    /**
     * Reports an attempt to change a protected host or built-in symbol.
     *
     * @param token symbol-name token
     * @param origin human-readable supplying layer
     */
    void hostSymbol(@NotNull final SyntaxToken token, @NotNull final String origin) {
        if (!this.reserve()) {
            return;
        }
        this.diagnostics.emit(Diagnostic.builder(XiniPreprocessCodes.HOST_SYMBOL_CHANGED,
                        XiniPreprocessCodes.HOST_SYMBOL_CHANGED.message(
                                Arg.code("name", ModelReports.bounded(token.text()))))
                .primary(token.span(), null)
                .note(origin)
                .build());
    }

    /**
     * Reports a definition body that is not one supported literal.
     *
     * @param span first body token or complete directive span
     */
    void notALiteral(@NotNull final Span span) {
        this.report(XiniPreprocessCodes.DEFINE_NOT_LITERAL, span);
    }

    /**
     * Reports a function-shaped macro definition.
     *
     * @param token function-shaped name token
     * @param form bounded source prefix through the first opening parenthesis
     */
    void functionLikeMacro(@NotNull final SyntaxToken token, @NotNull final String form) {
        this.report(XiniPreprocessCodes.FUNCTION_LIKE_MACRO, token.span(),
                Arg.code("form", ModelReports.bounded(form)));
    }

    /**
     * Reports removal of an already undefined name.
     *
     * @param token name token
     */
    void undefNotDefined(@NotNull final SyntaxToken token) {
        this.report(XiniPreprocessCodes.UNDEF_NOT_DEFINED, token.span(),
                Arg.code("form", ModelReports.bounded("#undef " + token.text())));
    }

    /**
     * Reports an evaluated undefined symbol.
     *
     * @param expression symbol expression
     * @param name reconstructed symbol name
     */
    void undefinedSymbol(@NotNull final ConditionExpressionView expression, @NotNull final String name) {
        if (!this.reserve()) {
            return;
        }
        this.diagnostics.emit(Diagnostic.builder(XiniPreprocessCodes.UNDEFINED_SYMBOL,
                        XiniPreprocessCodes.UNDEFINED_SYMBOL.message(
                                Arg.code("name", ModelReports.bounded(name))))
                .primary(expression.syntax().span(), null)
                .help("test it with `defined(NAME)` or let the host define it")
                .build());
    }

    /**
     * Reports an operator applied to one or two incompatible known operand types.
     *
     * @param operator operator token
     * @param left left operand span
     * @param leftType left operand type
     * @param right right operand span, or {@code null} for a prefix operator
     * @param rightType right operand type, or {@code null} for a prefix operator
     */
    void operandTypes(@NotNull final SyntaxToken operator, @NotNull final Span left,
                      @NotNull final SymbolType leftType, @Nullable final Span right,
                      @Nullable final SymbolType rightType) {
        if (!this.reserve()) {
            return;
        }
        final String operands = rightType == null ? '`' + leftType.keyword() + '`'
                : '`' + leftType.keyword() + "` and `" + rightType.keyword() + '`';
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.OPERAND_TYPES,
                        XiniPreprocessCodes.OPERAND_TYPES.message(
                                Arg.code("op", ModelReports.bounded(operator.text())),
                                Arg.text("operands", operands)))
                .primary(operator.span(), null)
                .secondary(left, leftType.keyword());
        final Diagnostic result = right != null && rightType != null
                ? builder.secondary(right, rightType.keyword()).build() : builder.build();
        this.diagnostics.emit(result);
    }

    /**
     * Reports a condition whose static type is not boolean.
     *
     * @param condition complete condition
     * @param expression root expression
     * @param type non-boolean result type
     */
    void notBool(@NotNull final ConditionView condition, @NotNull final ConditionExpressionView expression,
                 @NotNull final SymbolType type) {
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.CONDITION_NOT_BOOL,
                        XiniPreprocessCodes.CONDITION_NOT_BOOL.message(Arg.type("type", type.keyword())))
                .primary(condition.syntax().span(), null);
        final Diagnostic result = expression.form() == ConditionExpressionView.Form.SYMBOL
                ? builder.help("compare it, for example `NAME != 0`").build()
                : builder.help("write `#if false`").build();
        this.diagnostics.emit(result);
    }

    /**
     * Reports a signed integer literal outside the supported range.
     *
     * @param span literal or prefixed-expression span
     * @param literal literal spelling
     */
    void integerOutOfRange(@NotNull final Span span, @NotNull final String literal) {
        this.report(XiniPreprocessCodes.INTEGER_OUT_OF_RANGE, span,
                Arg.code("literal", ModelReports.bounded(literal)));
    }

    /**
     * Reports one unknown string escape through the syntax-owned diagnostic declaration.
     *
     * @param token string token
     */
    void unknownEscape(@NotNull final SyntaxToken token) {
        if (this.reserve()) {
            ModelReports.unknownEscape(this.diagnostics, token.span());
        }
    }

    /**
     * Fires one active error or warning directive after literal decoding.
     *
     * @param directive well-formed active message directive
     */
    void messageDirective(@NotNull final MessageDirectiveView directive) {
        final SyntaxToken token = Objects.requireNonNull(directive.message(), "message");
        final StringValueView.Form form = token.kind().equals(XiniKind.STRING.kind())
                ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING;
        final DecodedString decoded = StringLiterals.decode(form, token.text());
        if (decoded.outcome() == DecodedString.Outcome.INVALID_ESCAPE) {
            this.unknownEscape(token);
            return;
        }
        if (!decoded.isDecoded()) {
            return;
        }
        final String message = boundedMessage(Objects.requireNonNull(decoded.value(), "decoded.value"));
        final Span keyword = Objects.requireNonNull(directive.keyword(), "keyword").span();
        final Span anchor = keyword.cover(token.span());
        this.report(directive.isError() ? XiniPreprocessCodes.ERROR_DIRECTIVE
                : XiniPreprocessCodes.WARNING_DIRECTIVE, anchor, Arg.text("message", message));
    }

    /**
     * Emits a withheld diagnostic unchanged within this provider's cap.
     *
     * @param diagnostic original diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    void unchanged(@NotNull final Diagnostic diagnostic) {
        if (this.reserve()) {
            this.diagnostics.emit(Objects.requireNonNull(diagnostic, "diagnostic"));
        }
    }

    /**
     * Re-reports a demotable syntax error as an inactive-branch warning with its labels and fixes preserved.
     *
     * @param original original syntax diagnostic
     * @throws NullPointerException if {@code original} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    void demoted(@NotNull final Diagnostic original) {
        Objects.requireNonNull(original, "original");
        if (!this.reserve()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.INACTIVE_BRANCH,
                        XiniPreprocessCodes.INACTIVE_BRANCH.message(
                                Arg.text("message", original.message().toPlainString())))
                .note("reported as " + Objects.requireNonNull(original.code(), "code").id() + " in an active branch");
        for (final Label label : original.labels()) {
            builder.label(label);
        }
        for (final Suggestion suggestion : original.suggestions()) {
            builder.suggest(suggestion);
        }
        builder.payload(original.payload());
        this.diagnostics.emit(builder.build());
    }

    /**
     * Reports a duplicate path with at least one inactive occurrence.
     *
     * @param path duplicate path
     * @param first earlier declaration
     * @param later later declaration
     */
    public void inactiveDuplicate(@NotNull final XiniPath path, @NotNull final Declaration first,
                           @NotNull final Declaration later) {
        if (!this.reserve()) {
            return;
        }
        final String message = "duplicate key `" + ModelReports.bounded(path.toString()) + '`';
        this.diagnostics.emit(Diagnostic.builder(XiniPreprocessCodes.INACTIVE_BRANCH,
                        XiniPreprocessCodes.INACTIVE_BRANCH.message(Arg.text("message", message)))
                .primary(later.keySpan(), null)
                .secondary(first.keySpan(), "first defined here")
                .build());
    }

    /**
     * Reports the shared model limit within this provider's diagnostic cap.
     *
     * @param span optional source span
     * @param maximum configured maximum
     * @param unit unit text
     * @param help optional actionable help
     */
    void limit(@Nullable final Span span, final long maximum, @NotNull final String unit,
               @Nullable final String help) {
        if (this.reserve()) {
            ModelReports.limit(this.diagnostics, span, this.file, maximum, unit, help);
        }
    }

    /**
     * Emits one code with an optional argument list.
     *
     * @param code diagnostic declaration
     * @param span primary span
     * @param arguments typed message arguments
     */
    private void report(@NotNull final XiniPreprocessCodes code, @NotNull final Span span,
                        @NotNull final Arg... arguments) {
        if (this.reserve()) {
            this.diagnostics.report(code, span, arguments);
        }
    }

    /**
     * Reserves one ordinary diagnostic slot or emits the sole cap report.
     *
     * @return whether the caller may emit an ordinary diagnostic
     */
    private boolean reserve() {
        if (this.count < MAX_DIAGNOSTICS) {
            this.count++;
            return true;
        }
        if (!this.limited) {
            ModelReports.limit(this.diagnostics, null, this.file, MAX_DIAGNOSTICS, "diagnostics", null);
            this.limited = true;
        }
        return false;
    }

    /**
     * Bounds a literal message without splitting a surrogate pair.
     *
     * @param message decoded directive text
     * @return complete text up to the limit, or a truncated value with an ellipsis
     */
    @NotNull
    private static String boundedMessage(@NotNull final String message) {
        if (message.length() <= 1_024) {
            return message;
        }
        int end = 1_024;
        if (Character.isHighSurrogate(message.charAt(end - 1))) {
            end--;
        }
        return message.substring(0, end) + "...";
    }
}
