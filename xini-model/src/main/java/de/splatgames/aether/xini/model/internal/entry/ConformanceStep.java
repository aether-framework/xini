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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.internal.access.EntryAccess;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.ElementConformance;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Applies one path-level declared type and its lint policy to an occurrence.
 *
 * <p>Failures retain the context-free value so diagnostics can describe the written declaration without changing what
 * provenance exposes. Successful conformance returns another immutable declaration with all source facts preserved.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConformanceStep {

    /**
     * Last key-name words that commonly carry numeric-looking text.
     */
    @NotNull
    private static final Set<String> TEXT_LIKE_WORDS = Set.of(
            "version", "id", "code", "zip", "phone", "commit", "hash", "serial");

    /**
     * Prevents construction of the static step.
     */
    private ConformanceStep() {
        throw new AssertionError("no instances");
    }

    /**
     * Applies conformance and lints to one declaration.
     *
     * @param diagnostics active query collector
     * @param document document containing the occurrence
     * @param declaration occurrence to inspect
     * @param reference symbol reference represented by the value, or {@code null}
     * @param declared path-level declaration result
     * @param types named-type resolver for the occurrence's file
     * @param cancellation cooperative cancellation token
     * @param deferredUnits whether context-free inference deferred unit-shaped composite elements
     * @param deferredFindingsTruncated whether first-pass findings truncated
     * @param deferredElementMismatchReported whether first-pass reporting emitted an element mismatch
     * @param masksSecrets whether messages mask what a {@code secret} key holds
     * @param quantities lazy quantity types the occurrence's own file can name
     * @param names lazy meanings that the occurrence's own file gives to type names
     * @param reports one-element mutable submitted-report count
     * @return original or successfully conformed declaration
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code reports} does not have exactly one element
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Declaration apply(@NotNull final Diagnostics diagnostics, @NotNull final XiniDocument document,
                             @NotNull final Declaration declaration, @Nullable final SymbolReference reference,
                             @NotNull final DeclaredType declared, @NotNull final TypeResolver types,
                             @NotNull final Cancellation cancellation, final boolean deferredUnits,
                             final boolean deferredFindingsTruncated, final boolean deferredElementMismatchReported,
                             final boolean masksSecrets,
                             @NotNull final Supplier<NameableQuantities> quantities,
                             @NotNull final Supplier<AnnotationNames> names, @NotNull final int[] reports) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(quantities, "quantities");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(reports, "reports");
        if (reports.length != 1) {
            throw new IllegalArgumentException("reports must have exactly one element");
        }
        Declaration candidate = declaration;
        XiniValue value = candidate.value();
        if (document.level() == XiniLevel.XINI && value == null && deferredUnits) {
            if (declared.status() == DeclaredType.Status.INVALID || EntryAccess.isDissenting(declared, candidate)) {
                return candidate;
            }
            final ValueView composite = composite(document, candidate, cancellation);
            final XiniType type = declared.status() == DeclaredType.Status.DECLARED ? declared.type() : null;
            final InferredValue inferred = type == null
                    ? ValueInference.infer(composite, cancellation)
                    : ValueInference.infer(composite, type, cancellation);
            if (reports[0] < ModelProviders.MAX_FORWARDED) {
                final int remaining = ModelProviders.MAX_FORWARDED - reports[0];
                final Span valueSpan = Objects.requireNonNull(candidate.valueSpan(), "declaration.valueSpan");
                reports[0] += ValueReports.emitDeferred(diagnostics, document.unit().id(), inferred,
                        masksSecrets && candidate.isSecret() ? candidate.keySpan() : null, valueSpan.start(), remaining,
                        type != null && !deferredElementMismatchReported, deferredFindingsTruncated);
            }
            final boolean masked = masksSecrets && candidate.isSecret();
            for (final ElementConformance failure : inferred.elementFailures()) {
                if (!reserve(diagnostics, document, reports)) {
                    break;
                }
                TypeReports.elementConformance(diagnostics, candidate, declared, failure, quantities, names,
                        cancellation, masked, masked);
                if (masked) {
                    break;
                }
            }
            if (type == null || inferred.status() != InferredValue.Status.VALUE) {
                return candidate;
            }
            value = Objects.requireNonNull(inferred.value(), "inferred.value");
            if (candidate.isSecret()) {
                value = XiniValue.secret(value);
            }
            candidate = candidate.withValue(value);
        }
        if (value == null || value instanceof XiniValue.Script) {
            return candidate;
        }
        if (document.level() == XiniLevel.INI) {
            if (declared.status() != DeclaredType.Status.DECLARED) {
                return declaration;
            }
            final boolean secret = value instanceof XiniValue.Secret;
            final XiniValue payload = secret ? SecretValues.reveal((XiniValue.Secret) value) : value;
            final XiniValue classified = LiteralClassifier.accessValue(payload);
            final boolean masked = secret && masksSecrets;
            final Conformance conformance = LiteralClassifier.conform(masked ? XiniValue.secret(classified)
                    : classified,
                    Objects.requireNonNull(declared.type(), "declared.type"), types, cancellation);
            if (!conformance.conforms()) {
                if (reserve(diagnostics, document, reports)) {
                    TypeReports.conformance(diagnostics, seen(candidate, masksSecrets), declared, conformance, types,
                            quantities, names, cancellation, masked, masked, null);
                }
                return candidate;
            }
            final XiniValue result = Objects.requireNonNull(conformance.value(), "conformance.value");
            return candidate.withValue(secret && !masked ? XiniValue.secret(result) : result);
        }
        if (isRedacted(value instanceof final XiniValue.Secret secret ? SecretValues.reveal(secret) : value)) {
            if (reserve(diagnostics, document, reports)) {
                TypeReports.redacted(diagnostics, candidate);
            }
            return candidate;
        }
        if (declared.status() == DeclaredType.Status.INVALID || EntryAccess.isDissenting(declared, candidate)) {
            return candidate;
        }
        if (declared.status() == DeclaredType.Status.UNDECLARED) {
            if (reference == null) {
                undeclaredLints(diagnostics, document, seen(candidate, masksSecrets), reports);
            }
            return candidate;
        }

        final XiniType type = Objects.requireNonNull(declared.type(), "declared.type");
        final Conformance conformance = LiteralClassifier.conform(value, type, types, cancellation);
        final Declaration seen = seen(candidate, masksSecrets);
        final Conformance told = seen == candidate ? conformance
                : LiteralClassifier.conform(Objects.requireNonNull(seen.value(), "seen.value"), type, types,
                        cancellation);
        if (!conformance.conforms()) {
            if (reserve(diagnostics, document, reports)) {
                final boolean secret = masksSecrets && candidate.isSecret();
                final boolean masked = secret
                        || (masksSecrets && reference != null && reference.origin() == XiniSymbols.Origin.HOST);
                TypeReports.conformance(diagnostics, seen, declared, told, types, quantities, names,
                        cancellation, masked, secret, reference == null ? null : reference.name());
            }
            return candidate;
        }
        if (reference == null) {
            declaredLints(diagnostics, document, seen, type,
                    Objects.requireNonNull(told.value(), "told.value"), reports);
        }
        return candidate.withValue(Objects.requireNonNull(conformance.value(), "conformance.value"));
    }

    /**
     * Returns a declaration as reports see it.
     *
     * @param declaration declaration being conformed
     * @param masksSecrets whether messages mask secrets
     * @return the declaration itself, or, if messages are shown in full, one that holds the value of a secret openly
     * @since 0.2.0
     */
    @NotNull
    private static Declaration seen(@NotNull final Declaration declaration, final boolean masksSecrets) {
        return !masksSecrets && declaration.value() instanceof final XiniValue.Secret secret
                ? declaration.withValue(SecretValues.reveal(secret)) : declaration;
    }

    /**
     * Locates the composite syntax node retained for a deferred declaration.
     *
     * @param document containing parsed document
     * @param declaration declaration whose value span identifies the composite
     * @param cancellation cooperative cancellation token
     * @return list or map view covering the value span exactly
     * @throws IllegalStateException if no such composite exists
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static ValueView composite(@NotNull final XiniDocument document,
                                       @NotNull final Declaration declaration,
                                       @NotNull final Cancellation cancellation) {
        final Span span = Objects.requireNonNull(declaration.valueSpan(), "declaration.valueSpan");
        final TextRange range = TextRange.of(span.start(), span.end());
        final SyntaxNode covering = document.syntax().root().coveringNode(range);
        final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
        pending.addLast(covering);
        int inspected = 0;
        while (!pending.isEmpty()) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final SyntaxNode node = pending.removeLast();
            if (node.range().equals(range)) {
                final ListValueView list = ListValueView.TYPE.cast(node);
                if (list != null) {
                    return list;
                }
                final MapValueView map = MapValueView.TYPE.cast(node);
                if (map != null) {
                    return map;
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if ((inspected & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                inspected++;
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child && child.range().contains(range)) {
                    pending.addLast(child);
                }
            }
        }
        throw new IllegalStateException("a deferred value has no matching composite syntax node");
    }

    /**
     * Raises classifier and key-name lints for an undeclared occurrence.
     *
     * @param diagnostics active collector
     * @param document containing document
     * @param declaration undeclared occurrence
     * @param reports submitted-report count
     */
    private static void undeclaredLints(@NotNull final Diagnostics diagnostics,
                                       @NotNull final XiniDocument document,
                                       @NotNull final Declaration declaration, @NotNull final int[] reports) {
        final InferredValue inferred = inferBareScalar(declaration);
        if (inferred != null && reports[0] < ModelProviders.MAX_FORWARDED) {
            final int remaining = ModelProviders.MAX_FORWARDED - reports[0];
            final Span valueSpan = Objects.requireNonNull(declaration.valueSpan(), "declaration.valueSpan");
            reports[0] += ValueReports.emit(diagnostics, document.unit().id(), document.text(), inferred, null,
                    valueSpan.start(), remaining);
        }
        final XiniValue value = Objects.requireNonNull(declaration.value(), "declaration.value");
        final Span valueSpan = declaration.valueSpan();
        if ((value instanceof XiniValue.Int || value instanceof XiniValue.Real) && valueSpan != null
                && textLikeLastWord(declaration.path().last())
                && diagnostics.isEnabled(XiniValueCodes.NUMBER_LIKE_TEXT, valueSpan)
                && reserve(diagnostics, document, reports)) {
            TypeReports.numberLikeText(diagnostics, declaration, false);
        }
        final Span bareSpan = valueSpan == null ? declaration.keySpan() : valueSpan;
        if (LiteralClassifier.isBareText(value) && diagnostics.isEnabled(XiniValueCodes.BARE_TEXT, bareSpan)
                && reserve(diagnostics, document, reports)) {
            TypeReports.bareText(diagnostics, declaration);
        }
    }

    /**
     * Raises lints whose rules remain meaningful after successful declared conformance.
     *
     * @param diagnostics active collector
     * @param document containing document
     * @param declaration declared occurrence
     * @param type resolved declared type
     * @param conformed successfully conformed value
     * @param reports submitted-report count
     */
    private static void declaredLints(@NotNull final Diagnostics diagnostics,
                                     @NotNull final XiniDocument document,
                                     @NotNull final Declaration declaration, @NotNull final XiniType type,
                                     @NotNull final XiniValue conformed, @NotNull final int[] reports) {
        final XiniValue inferredValue = Objects.requireNonNull(declaration.value(), "declaration.value");
        final Span valueSpan = declaration.valueSpan();
        final Span bareSpan = valueSpan == null ? declaration.keySpan() : valueSpan;
        if (LiteralClassifier.isBareText(inferredValue) && !(conformed instanceof XiniValue.Quantity)
                && !type.nonOptional().equals(XiniType.STRING)
                && diagnostics.isEnabled(XiniValueCodes.BARE_TEXT, bareSpan)
                && reserve(diagnostics, document, reports)) {
            TypeReports.bareText(diagnostics, declaration);
        }
        final LiteralFinding.Kind wanted;
        final XiniValueCodes code;
        if (conformed instanceof XiniValue.Int || conformed instanceof XiniValue.Real) {
            wanted = LiteralFinding.Kind.LOWERCASE_LONG_SUFFIX;
            code = XiniValueCodes.LOWERCASE_LONG_SUFFIX;
        } else if (conformed instanceof XiniValue.Size) {
            wanted = LiteralFinding.Kind.DECIMAL_KILOBYTE;
            code = XiniValueCodes.DECIMAL_KILOBYTE;
        } else {
            return;
        }
        final InferredValue inferred = inferBareScalar(declaration);
        if (inferred == null) {
            return;
        }
        for (final ValueFinding finding : inferred.findings()) {
            final LiteralFinding literal = finding.literal();
            if (literal == null || literal.kind() != wanted) {
                continue;
            }
            final Span span = Span.of(document.unit().id(), finding.start(), finding.end());
            if (diagnostics.isEnabled(code, span)
                    && reserve(diagnostics, document, reports)) {
                ValueReports.emitLint(diagnostics, document.unit().id(), finding, null);
            }
            return;
        }
    }

    /**
     * Reclassifies a bare scalar at its absolute source position for lint decisions.
     *
     * @param declaration candidate declaration
     * @return bare inference result, or {@code null} for a non-bare scalar
     */
    @Nullable
    private static InferredValue inferBareScalar(@NotNull final Declaration declaration) {
        final XiniValue value = Objects.requireNonNull(declaration.value(), "declaration.value");
        final String source = value.sourceText();
        final Span span = declaration.valueSpan();
        if (source == null || span == null || value instanceof XiniValue.ListValue
                || value instanceof XiniValue.MapValue || value instanceof XiniValue.Script
                || value instanceof XiniValue.Secret
                || (value instanceof XiniValue.Text && !LiteralClassifier.isBareText(value))) {
            return null;
        }
        return ValueInference.inferBare(source, span.start());
    }

    /**
     * Tests the final separator- or camel-case-delimited word of a key name.
     *
     * @param name final path segment
     * @return whether its final word denotes text-like data
     */
    private static boolean textLikeLastWord(@NotNull final String name) {
        int start = 0;
        for (int index = 0; index < name.length(); index++) {
            final char current = name.charAt(index);
            if (current == '_' || current == '-' || Character.isWhitespace(current)) {
                start = index + 1;
            } else if (index > start && current >= 'A' && current <= 'Z') {
                final char previous = name.charAt(index - 1);
                if ((previous >= 'a' && previous <= 'z') || (previous >= '0' && previous <= '9')) {
                    start = index;
                }
            }
        }
        final String word = name.substring(start);
        for (final String candidate : TEXT_LIKE_WORDS) {
            if (equalsAscii(word, candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares two strings after folding uppercase ASCII letters.
     *
     * @param first first string
     * @param second second string
     * @return whether the strings are equal under ASCII case
     */
    private static boolean equalsAscii(@NotNull final String first, @NotNull final String second) {
        if (first.length() != second.length()) {
            return false;
        }
        for (int index = 0; index < first.length(); index++) {
            final char left = first.charAt(index);
            final char right = second.charAt(index);
            final char folded = left >= 'A' && left <= 'Z' ? (char) (left + ('a' - 'A')) : left;
            if (folded != right) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reserves one report slot or emits the one cap diagnostic.
     *
     * @param diagnostics active collector
     * @param document containing document
     * @param reports submitted-report count
     * @return whether the caller may submit a report
     */
    private static boolean reserve(@NotNull final Diagnostics diagnostics, @NotNull final XiniDocument document,
                                   @NotNull final int[] reports) {
        if (reports[0] < ModelProviders.MAX_FORWARDED) {
            reports[0]++;
            return true;
        }
        if (reports[0] == ModelProviders.MAX_FORWARDED) {
            ModelReports.limit(diagnostics, null, document.unit().name(), ModelProviders.MAX_FORWARDED,
                    "diagnostics", null);
            reports[0]++;
        }
        return false;
    }

    /**
     * Reports whether a value is the bare placeholder that an export writes in place of a redacted value.
     *
     * @param value candidate value
     * @return whether the value is bare text spelled exactly {@link LiteralClassifier#REDACTED}
     * @since 0.2.0
     */
    private static boolean isRedacted(@NotNull final XiniValue value) {
        return LiteralClassifier.isBareText(value)
                && LiteralClassifier.REDACTED.equals(((XiniValue.Text) value).value());
    }
}
