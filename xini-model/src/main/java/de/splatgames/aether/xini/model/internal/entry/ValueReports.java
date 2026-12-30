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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Binds source-positioned value findings to XINI diagnostics without exposing secret value text.
 *
 * <p>The caller supplies whether the containing key is secret. Every argument derived from source text or from a
 * literal detail is then replaced by the fixed mask. Escape-specific notes and help are omitted for a secret value,
 * because they would reveal the class of text present in the masked range. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueReports {

    /**
     * Prevents construction of the static binder.
     */
    private ValueReports() {
    }

    /**
     * Emits retained findings in source order up to a caller-supplied occurrence limit.
     *
     * <p>A non-null {@code secretKey} moves every primary label to that key, masks every value-derived argument, drops
     * related value labels and truncation notes, and emits each diagnostic code at most once. The malformed-input byte
     * offset then identifies the beginning of the value position rather than the malformed unit.
     *
     * @param diagnostics active diagnostic collector
     * @param unit source unit containing every finding range
     * @param value inferred value result
     * @param secretKey key span for a secret value, or {@code null}
     * @param valueStart start of the value position used for a secret malformed-input offset
     * @param limit maximum number of diagnostic occurrences to submit
     * @return number of occurrences submitted to {@code diagnostics}
     * @throws NullPointerException if {@code diagnostics}, {@code unit}, or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code limit} or {@code valueStart} is negative
     * @throws IllegalStateException if {@code diagnostics} is not open
     */
    static int emit(@NotNull final Diagnostics diagnostics, @NotNull final SourceId unit,
                    @NotNull final InferredValue value, @Nullable final Span secretKey,
                    final int valueStart, final int limit) {
        return emit(diagnostics, unit, null, value, secretKey, valueStart, limit);
    }

    /**
     * Emits retained findings together with the changes that need the text of the file.
     *
     * @param diagnostics active diagnostic collector
     * @param unit source unit containing every finding range
     * @param text complete text of the unit, or {@code null} to offer no change
     * @param value inferred value result
     * @param secretKey key span for a secret value, or {@code null}; a secret value gets no change
     * @param valueStart start of the value position used for a secret malformed-input offset
     * @param limit maximum number of diagnostic occurrences to submit
     * @return number of occurrences submitted to {@code diagnostics}
     * @throws NullPointerException if {@code diagnostics}, {@code unit}, or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code limit} or {@code valueStart} is negative
     * @throws IllegalStateException if {@code diagnostics} is not open
     * @since 0.2.0
     */
    static int emit(@NotNull final Diagnostics diagnostics, @NotNull final SourceId unit, @Nullable final String text,
                    @NotNull final InferredValue value, @Nullable final Span secretKey,
                    final int valueStart, final int limit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(value, "value");
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
        if (valueStart < 0) {
            throw new IllegalArgumentException("valueStart must not be negative");
        }
        final boolean secret = secretKey != null;
        final int lastEmittingIndex = lastEmittingIndex(value);
        final Set<DiagnosticCode> reported = new HashSet<>();
        int emitted = 0;
        for (int index = 0; index < value.findings().size() && emitted < limit; index++) {
            final ValueFinding finding = value.findings().get(index);
            if (finding.kind() == ValueFinding.Kind.INTERPOLATION_ESCAPE || deferred(value, finding)) {
                continue;
            }
            final DiagnosticCode code = code(finding);
            if (secret && !reported.add(code)) {
                continue;
            }
            final Span findingSpan = Span.of(unit, finding.start(), finding.end());
            final Span primary = secret ? Objects.requireNonNull(secretKey, "secretKey") : findingSpan;
            if (finding.kind() == ValueFinding.Kind.MALFORMED_UTF16) {
                final Diagnostic.Builder malformed = Diagnostic.builder(XiniSyntaxCodes.MALFORMED_INPUT,
                                XiniSyntaxCodes.MALFORMED_INPUT.message(Arg.text("charset", "UTF-16"),
                                        Arg.number("offset", 2L * (secret ? valueStart : finding.start()))))
                        .primary(primary, null);
                diagnostics.emit((!secret && value.findingsTruncated() && index == lastEmittingIndex
                        ? malformed.note("further findings in this value are not shown") : malformed).build());
                emitted++;
                continue;
            }
            final Diagnostic.Builder builder = diagnostic(finding, primary, unit, secret);
            if (builder == null) {
                continue;
            }
            final Suggestion raw = secret || text == null || code != XiniValueSyntaxCodes.UNKNOWN_ESCAPE ? null
                    : TextFixes.backslash(unit, text, 0, finding.start());
            if (raw != null) {
                final Diagnostic.Builder _ = builder.suggest(raw);
            }
            final Diagnostic.Builder completed;
            if (!secret && value.findingsTruncated() && index == lastEmittingIndex) {
                completed = builder.note("further findings in this value are not shown");
            } else {
                completed = builder;
            }
            diagnostics.emit(completed.build());
            emitted++;
        }
        return emitted;
    }

    /**
     * Emits findings postponed until a composite is interpreted under its path-level declared type.
     *
     * <p>Unit elements that remain text use {@code XINI1011}, including literal findings at the same exact range.
     * Element-type mismatches retained by the declared pass are emitted because at least one of their ranges belongs to
     * a quantity leaf. A secret moves labels to the key, masks value-derived arguments and emits each code once.
     *
     * @param diagnostics active diagnostic collector
     * @param unit source unit containing every finding range
     * @param value declared-pass inference result
     * @param secretKey key span for a secret value, or {@code null}
     * @param valueStart non-negative start of the complete value position
     * @param remaining maximum number of occurrences to submit
     * @return number of occurrences submitted
     * @throws NullPointerException if {@code diagnostics}, {@code unit}, or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code remaining} or {@code valueStart} is negative
     * @throws IllegalStateException if {@code diagnostics} is not open
     */
    static int emitDeferred(@NotNull final Diagnostics diagnostics, @NotNull final SourceId unit,
                            @NotNull final InferredValue value, @Nullable final Span secretKey,
                            final int valueStart, final int remaining) {
        return emitDeferred(diagnostics, unit, value, secretKey, valueStart, remaining, true, false);
    }

    /**
     * Emits postponed findings while selecting whether the declared pass owns element-type mismatches.
     *
     * <p>An undeclared path is inferred context-free both before and during the chain. Its ordinary mismatch findings
     * were already emitted by the first pass and must not be replayed. A declared pass suppresses those old findings
     * and retains only mismatches involving a newly interpreted quantity leaf.
     *
     * @param diagnostics active diagnostic collector
     * @param unit source unit containing every finding range
     * @param value second inference result
     * @param secretKey key span for a secret value, or {@code null}
     * @param valueStart non-negative start of the complete value position
     * @param remaining maximum number of occurrences to submit
     * @param includeTypeMismatches whether newly discovered element-type mismatches belong to this pass
     * @param includeBareElements whether first-pass truncation requires retained bare elements to be recovered
     * @return number of occurrences submitted
     * @throws NullPointerException if {@code diagnostics}, {@code unit}, or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code remaining} or {@code valueStart} is negative
     * @throws IllegalStateException if {@code diagnostics} is not open
     */
    static int emitDeferred(@NotNull final Diagnostics diagnostics, @NotNull final SourceId unit,
                            @NotNull final InferredValue value, @Nullable final Span secretKey,
                            final int valueStart, final int remaining, final boolean includeTypeMismatches,
                            final boolean includeBareElements) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(value, "value");
        if (remaining < 0) {
            throw new IllegalArgumentException("remaining must not be negative");
        }
        if (valueStart < 0) {
            throw new IllegalArgumentException("valueStart must not be negative");
        }
        final boolean secret = secretKey != null;
        final int last = lastDeferredIndex(value, includeTypeMismatches, includeBareElements, secret);
        final Set<DiagnosticCode> reported = new HashSet<>();
        int emitted = 0;
        for (int index = 0; index < value.findings().size() && emitted < remaining; index++) {
            final ValueFinding finding = value.findings().get(index);
            if (!deferredEmission(value, finding, includeTypeMismatches, includeBareElements, secret)) {
                continue;
            }
            final DiagnosticCode code = code(finding);
            if (secret && !reported.add(code)) {
                continue;
            }
            final Span primary = secret ? Objects.requireNonNull(secretKey, "secretKey")
                    : Span.of(unit, finding.start(), finding.end());
            final Diagnostic.Builder builder = diagnostic(finding, primary, unit, secret);
            if (builder == null) {
                continue;
            }
            diagnostics.emit((!secret && value.findingsTruncated() && index == last
                    ? builder.note("further findings in this value are not shown") : builder).build());
            emitted++;
        }
        return emitted;
    }

    /**
     * Emits one retained finding as a lint diagnostic.
     *
     * @param diagnostics active diagnostic collector
     * @param unit source unit containing the finding range
     * @param finding retained finding
     * @param secretKey key span for a secret value, or {@code null}
     * @return whether the finding produced a diagnostic
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is not open
     */
    static boolean emitLint(@NotNull final Diagnostics diagnostics, @NotNull final SourceId unit,
                            @NotNull final ValueFinding finding, @Nullable final Span secretKey) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(finding, "finding");
        final boolean secret = secretKey != null;
        final Span span = secret ? Objects.requireNonNull(secretKey, "secretKey")
                : Span.of(unit, finding.start(), finding.end());
        final Diagnostic.Builder builder = diagnostic(finding, span, unit, secret);
        if (builder == null) {
            return false;
        }
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports whether context-free emission must postpone one finding.
     *
     * @param value inference result owning the finding
     * @param finding candidate finding
     * @return whether the finding is a unit element or a literal lint at the same exact range
     */
    private static boolean deferred(@NotNull final InferredValue value, @NotNull final ValueFinding finding) {
        return finding.kind() == ValueFinding.Kind.UNIT_ELEMENT
                || (finding.kind() == ValueFinding.Kind.LITERAL && sharesUnitRange(value, finding));
    }

    /**
     * Reports whether deferred-chain emission owns one retained finding.
     *
     * @param value second inference result
     * @param finding candidate finding
     * @param includeTypeMismatches whether this pass can discover a new element-type mismatch
     * @param includeBareElements whether a truncated first pass omitted bare-element findings
     * @param secret whether the containing declaration is secret
     * @return whether the finding was unavailable to context-free emission
     */
    private static boolean deferredEmission(@NotNull final InferredValue value,
                                            @NotNull final ValueFinding finding,
                                            final boolean includeTypeMismatches, final boolean includeBareElements,
                                            final boolean secret) {
        if (secret && finding.kind() == ValueFinding.Kind.UNIT_ELEMENT && hasBareElement(value)) {
            return false;
        }
        return deferred(value, finding) || (includeBareElements && finding.kind() == ValueFinding.Kind.BARE_ELEMENT)
                || (includeTypeMismatches && finding.kind() == ValueFinding.Kind.ELEMENT_TYPE_MISMATCH);
    }

    /**
     * Reports whether an inference retained one ordinary bare element.
     *
     * @param value inferred composite value
     * @return whether context-free reporting has already emitted {@code XINI1011}
     */
    private static boolean hasBareElement(@NotNull final InferredValue value) {
        return value.findings().stream().anyMatch(finding -> finding.kind() == ValueFinding.Kind.BARE_ELEMENT);
    }

    /**
     * Tests whether one finding shares the exact primary range of a deferred unit element.
     *
     * @param value inference result
     * @param finding candidate finding
     * @return whether an exact unit-element range exists
     */
    private static boolean sharesUnitRange(@NotNull final InferredValue value,
                                           @NotNull final ValueFinding finding) {
        for (final ValueFinding candidate : value.findings()) {
            if (candidate.kind() == ValueFinding.Kind.UNIT_ELEMENT
                    && candidate.start() == finding.start() && candidate.end() == finding.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the last retained finding emitted by the deferred-chain binder.
     *
     * @param value second inference result
     * @param includeTypeMismatches whether this pass can discover a new element-type mismatch
     * @param includeBareElements whether a truncated first pass omitted bare-element findings
     * @param secret whether the containing declaration is secret
     * @return last emitting index, or {@code -1}
     */
    private static int lastDeferredIndex(@NotNull final InferredValue value,
                                         final boolean includeTypeMismatches, final boolean includeBareElements,
                                         final boolean secret) {
        for (int index = value.findings().size() - 1; index >= 0; index--) {
            if (deferredEmission(value, value.findings().get(index), includeTypeMismatches, includeBareElements,
                    secret)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Finds the last retained finding that creates an emitted diagnostic.
     *
     * <p>Interpolation escapes are reserved for the script layer and are therefore silent here. The truncation note
     * belongs to the last actual emission, including a malformed-UTF-16 diagnostic.
     *
     * @param value inferred value whose retained findings are examined
     * @return index of the last emitting finding, or {@code -1} when every finding is silent
     */
    private static int lastEmittingIndex(@NotNull final InferredValue value) {
        for (int index = value.findings().size() - 1; index >= 0; index--) {
            final ValueFinding finding = value.findings().get(index);
            if (finding.kind() != ValueFinding.Kind.INTERPOLATION_ESCAPE && !deferred(value, finding)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the diagnostic code produced by one non-silent finding.
     *
     * @param finding retained finding
     * @return emitted diagnostic code
     * @throws IllegalArgumentException if the finding is intentionally silent
     */
    @NotNull
    private static DiagnosticCode code(@NotNull final ValueFinding finding) {
        return switch (finding.kind()) {
            case UNKNOWN_ESCAPE, MALFORMED_ESCAPE, CODE_POINT_OUT_OF_RANGE, SURROGATE_ESCAPE, NUL_BEFORE_DIGIT ->
                    XiniValueSyntaxCodes.UNKNOWN_ESCAPE;
            case MALFORMED_UTF16 -> XiniSyntaxCodes.MALFORMED_INPUT;
            case SUSPICIOUS_ESCAPE -> XiniValueCodes.SUSPICIOUS_ESCAPE;
            case BARE_ELEMENT, UNIT_ELEMENT -> XiniValueCodes.BARE_ELEMENT;
            case ELEMENT_TYPE_MISMATCH -> XiniValueCodes.ELEMENT_TYPE_MISMATCH;
            case DUPLICATE_MAP_KEY -> XiniValueCodes.DUPLICATE_MAP_KEY;
            case LITERAL -> switch (Objects.requireNonNull(finding.literal(), "finding.literal").kind()) {
                case NUMBER_OUT_OF_RANGE -> XiniValueCodes.NUMBER_OUT_OF_RANGE;
                case LOWERCASE_LONG_SUFFIX -> XiniValueCodes.LOWERCASE_LONG_SUFFIX;
                case DOUBLE_SUFFIX_LOOKS_LIKE_UNIT -> XiniValueCodes.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT;
                case NEAR_LITERAL -> XiniValueCodes.NEAR_LITERAL;
                case INVALID_DATE_TIME -> XiniValueCodes.INVALID_DATE_TIME;
                case FRACTIONAL_BASE_UNIT -> XiniValueCodes.FRACTIONAL_BASE_UNIT;
                case COMMENT_LIKE_VALUE -> XiniSyntaxCodes.COMMENT_LIKE_VALUE;
                case DECIMAL_KILOBYTE -> XiniValueCodes.DECIMAL_KILOBYTE;
            };
            case INTERPOLATION_ESCAPE -> throw new IllegalArgumentException("interpolation escape is silent");
        };
    }

    /**
     * Creates a diagnostic builder for one non-silent, non-encoding finding.
     *
     * @param finding source finding
     * @param span primary source span
     * @param unit source unit for an optional related range
     * @param secret whether source-derived arguments are masked
     * @return open diagnostic builder, or {@code null} for a silent finding
     */
    @Nullable
    private static Diagnostic.Builder diagnostic(@NotNull final ValueFinding finding, @NotNull final Span span,
                                                 @NotNull final SourceId unit, final boolean secret) {
        return switch (finding.kind()) {
            case LITERAL -> literal(finding, span, secret);
            case UNKNOWN_ESCAPE -> secret ? escape(span) : escape(span)
                    .help("write `\\\\` for a backslash, or use a raw string `'...'`");
            case MALFORMED_ESCAPE -> secret ? escape(span) : escape(span)
                    .note("a `\\u` escape is `\\uXXXX` with four hexadecimal digits or `\\u{...}` with one to six");
            case CODE_POINT_OUT_OF_RANGE -> secret ? escape(span) : escape(span)
                    .note("the largest code point is `10FFFF`");
            case SURROGATE_ESCAPE -> secret ? escape(span) : escape(span)
                    .note("a surrogate is written as a pair `\\uD83D\\uDE00` or as one `\\u{1F600}`");
            case NUL_BEFORE_DIGIT -> secret ? escape(span) : escape(span)
                    .note("a digit must not follow `\\0`; write `\\u{0}`");
            case INTERPOLATION_ESCAPE, MALFORMED_UTF16 -> null;
            case SUSPICIOUS_ESCAPE -> builder(XiniValueCodes.SUSPICIOUS_ESCAPE, span,
                    Arg.code("escape", shown(Objects.requireNonNull(finding.first(), "finding.first"), secret)));
            case BARE_ELEMENT, UNIT_ELEMENT -> builder(XiniValueCodes.BARE_ELEMENT, span,
                    Arg.code("text", shown(Objects.requireNonNull(finding.first(), "finding.first"), secret)));
            case ELEMENT_TYPE_MISMATCH -> related(builder(XiniValueCodes.ELEMENT_TYPE_MISMATCH, span,
                            Arg.type("first", secret ? XiniValue.MASK
                                    : Objects.requireNonNull(finding.first(), "finding.first")),
                            Arg.type("other", secret ? XiniValue.MASK
                                    : Objects.requireNonNull(finding.second(), "finding.second"))),
                    unit, finding, secret, "the first element");
            case DUPLICATE_MAP_KEY -> related(builder(XiniValueCodes.DUPLICATE_MAP_KEY, span,
                            Arg.code("key", shown(Objects.requireNonNull(finding.first(), "finding.first"), secret))),
                    unit, finding, secret, "first defined here");
        };
    }

    /**
     * Starts a value-escape diagnostic without a value-specific explanation.
     *
     * @param span primary source span
     * @return open escape diagnostic builder
     */
    @NotNull
    private static Diagnostic.Builder escape(@NotNull final Span span) {
        return Diagnostic.builder(XiniValueSyntaxCodes.UNKNOWN_ESCAPE, XiniValueSyntaxCodes.UNKNOWN_ESCAPE.message())
                .primary(span, null);
    }

    /**
     * Binds one context-free literal finding to its declared lint diagnostic.
     *
     * @param finding positioned wrapper
     * @param span primary source span
     * @param secret whether source-derived arguments are masked
     * @return open diagnostic builder
     */
    @NotNull
    private static Diagnostic.Builder literal(@NotNull final ValueFinding finding, @NotNull final Span span,
                                              final boolean secret) {
        final LiteralFinding literal = Objects.requireNonNull(finding.literal(), "finding.literal");
        final String text = shown(Objects.requireNonNull(finding.first(), "finding.first"), secret);
        return switch (literal.kind()) {
            case NUMBER_OUT_OF_RANGE -> builder(XiniValueCodes.NUMBER_OUT_OF_RANGE, span,
                    Arg.code("text", text), Arg.text("kind",
                            shown(Objects.requireNonNull(literal.subject(), "subject"), secret)));
            case LOWERCASE_LONG_SUFFIX -> builder(XiniValueCodes.LOWERCASE_LONG_SUFFIX, span);
            case DOUBLE_SUFFIX_LOOKS_LIKE_UNIT -> builder(XiniValueCodes.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, span,
                    Arg.code("text", text), Arg.text("value", secret ? XiniValue.MASK
                            : Objects.requireNonNull(literal.detail(), "detail")));
            case NEAR_LITERAL -> builder(XiniValueCodes.NEAR_LITERAL, span,
                    Arg.code("text", text), Arg.text("kind",
                            shown(Objects.requireNonNull(literal.subject(), "subject"), secret)),
                    Arg.code("fix", secret ? XiniValue.MASK : Objects.requireNonNull(literal.detail(), "detail")));
            case INVALID_DATE_TIME -> builder(XiniValueCodes.INVALID_DATE_TIME, span,
                    Arg.code("text", text), Arg.text("form",
                            shown(Objects.requireNonNull(literal.subject(), "subject"), secret)));
            case FRACTIONAL_BASE_UNIT -> builder(XiniValueCodes.FRACTIONAL_BASE_UNIT, span,
                    Arg.code("text", text), Arg.text("unit",
                            shown(Objects.requireNonNull(literal.subject(), "subject"), secret)));
            case COMMENT_LIKE_VALUE -> builder(XiniSyntaxCodes.COMMENT_LIKE_VALUE, span,
                    Arg.code("char", secret ? XiniValue.MASK
                            : Objects.requireNonNull(literal.detail(), "detail")));
            case DECIMAL_KILOBYTE -> builder(XiniValueCodes.DECIMAL_KILOBYTE, span);
        };
    }

    /**
     * Starts a primary-labelled builder from one declaration and its exact arguments.
     *
     * @param code diagnostic declaration
     * @param span primary source span
     * @param args complete template arguments
     * @return open builder
     */
    @NotNull
    private static Diagnostic.Builder builder(@NotNull final DiagnosticCode code, @NotNull final Span span,
                                              @NotNull final Arg... args) {
        return Diagnostic.builder(code, code.template().bind(args)).primary(span, null);
    }

    /**
     * Adds a related value label only for a non-secret finding.
     *
     * @param builder open diagnostic builder
     * @param unit source unit
     * @param finding finding with a related range
     * @param secret whether the value is secret
     * @param text fixed secondary-label text
     * @return the same builder, optionally with its secondary label
     */
    @NotNull
    private static Diagnostic.Builder related(@NotNull final Diagnostic.Builder builder,
                                              @NotNull final SourceId unit,
                                              @NotNull final ValueFinding finding, final boolean secret,
                                              @NotNull final String text) {
        return secret ? builder : builder.secondary(related(unit, finding), text);
    }

    /**
     * Builds the secondary span required by a related-range finding.
     *
     * @param unit source unit
     * @param finding finding with a related range
     * @return related source span
     * @throws IllegalArgumentException if the finding has no related range
     */
    @NotNull
    private static Span related(@NotNull final SourceId unit, @NotNull final ValueFinding finding) {
        if (!finding.hasRelated()) {
            throw new IllegalArgumentException("finding has no related range");
        }
        return Span.of(unit, finding.relatedStart(), finding.relatedEnd());
    }

    /**
     * Masks or safely bounds one source-derived diagnostic argument.
     *
     * @param text source-derived text
     * @param secret whether the text belongs to a secret key
     * @return fixed mask or bounded visible text
     */
    @NotNull
    private static String shown(@NotNull final String text, final boolean secret) {
        return secret ? XiniValue.MASK : ModelReports.bounded(text);
    }
}
