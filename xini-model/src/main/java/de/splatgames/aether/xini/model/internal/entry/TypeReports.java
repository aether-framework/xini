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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.ElementConformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Binds declared-type and conformance facts to source-positioned diagnostics.
 *
 * <p>Every argument derived from a value is bounded before binding and is replaced by the fixed secret mask when the
 * caller marks the declaration secret. The helper does not retain configuration values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeReports {

    /**
     * Maximum enum variants displayed by the fallback help.
     */
    private static final int MAX_VARIANTS = 8;
    /**
     * Maximum unit names displayed in an unknown-unit note.
     */
    private static final int MAX_UNITS = 16;
    /**
     * Number of own-file quantity declarations and units between cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the static binder.
     */
    private TypeReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a non-optional typed declaration without a value or absence rule.
     *
     * @param diagnostics active collector
     * @param declaration declaration without a delimiter
     * @throws NullPointerException if an argument is {@code null}
     */
    static void declarationWithoutValue(@NotNull final Diagnostics diagnostics,
                                        @NotNull final Declaration declaration) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(declaration, "declaration");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.DECLARATION_WITHOUT_VALUE,
                XiniTypeCodes.DECLARATION_WITHOUT_VALUE.message(
                        Arg.code("key", ModelReports.bounded(declaration.path().toString()))))
                .primary(declaration.keySpan(), null);
        final Span type = declaration.typeSpan();
        if (type != null) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Allow no value with `?`",
                    TextEdit.insert(type.unit(), type.end(), "?")));
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports a later cross-file annotation that differs from its declaring site.
     *
     * @param diagnostics active collector
     * @param site first annotated occurrence
     * @param siteType type resolved at the first occurrence
     * @param siteQuantity quantity declaration named at the first occurrence, or {@code null}
     * @param later later incompatible occurrence
     * @param laterType type resolved at the later occurrence
     * @param laterQuantity quantity declaration named at the later occurrence, or {@code null}
     * @param siteNames meanings that the file of the first occurrence gives to type names
     * @param laterNames meanings that the file of the later occurrence gives to type names
     * @param siteFile unit name of the file that holds the first occurrence
     * @param siteOrigin file whose scripts declare the type of the first occurrence, or {@code null}
     * @param laterOrigin file whose scripts declare the type of the later occurrence, or {@code null}
     * @throws NullPointerException if a non-nullable argument is {@code null}
     */
    public static void declaredTypeDiffers(@NotNull final Diagnostics diagnostics, @NotNull final Declaration site,
                                    @NotNull final XiniType siteType,
                                    @Nullable final QuantityDeclaration siteQuantity,
                                    @NotNull final Declaration later, @NotNull final XiniType laterType,
                                    @Nullable final QuantityDeclaration laterQuantity,
                                    @NotNull final AnnotationNames siteNames,
                                    @NotNull final AnnotationNames laterNames,
                                    @NotNull final String siteFile, @Nullable final ResourceId siteOrigin,
                                    @Nullable final ResourceId laterOrigin) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Span laterSpan = Objects.requireNonNull(later.typeSpan(), "later.typeSpan");
        final Span siteSpan = Objects.requireNonNull(site.typeSpan(), "site.typeSpan");
        Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.DECLARED_TYPE_DIFFERS,
                        XiniTypeCodes.DECLARED_TYPE_DIFFERS.message(
                                Arg.code("key", ModelReports.bounded(later.path().toString())),
                                Arg.type("type", TypeTexts.of(siteType, siteNames, site.typeRef())),
                                Arg.path("file", ModelReports.bounded(Objects.requireNonNull(siteFile, "siteFile"))),
                                Arg.type("other", TypeTexts.of(laterType, laterNames, later.typeRef()))))
                .primary(laterSpan, null)
                .secondary(siteSpan, "declared here");
        if (siteQuantity != null && laterQuantity != null && siteQuantity.name().equals(laterQuantity.name())
                && !(siteQuantity.resource().equals(laterQuantity.resource()))) {
            builder = builder.note("`" + ModelReports.bounded(siteQuantity.name()) + "` of "
                    + ModelReports.displayName(siteQuantity.resource()) + " and `"
                    + ModelReports.bounded(laterQuantity.name()) + "` of "
                    + ModelReports.displayName(laterQuantity.resource())
                    + " are two unit declarations; a type is its declaration");
        } else if (siteOrigin != null && laterOrigin != null && siteType.equals(laterType)) {
            builder = builder.note("`" + TypeTexts.of(siteType, siteNames, site.typeRef()) + "` in "
                    + ModelReports.displayName(siteOrigin) + " and `"
                    + TypeTexts.of(laterType, laterNames, later.typeRef())
                    + "` in " + ModelReports.displayName(laterOrigin)
                    + " are two types; a type is its declaration");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports an undeclared path whose higher file changes its inferred value kind.
     *
     * @param diagnostics active collector
     * @param lower lower-ranked file winner
     * @param lowerKind lower inferred kind name
     * @param higher higher-ranked file winner
     * @param higherKind higher inferred kind name
     * @param lowerFile unit name of the file that holds the lower winner
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void overrideChangesKind(@NotNull final Diagnostics diagnostics, @NotNull final Declaration lower,
                                    @NotNull final String lowerKind, @NotNull final Declaration higher,
                                    @NotNull final String higherKind, @NotNull final String lowerFile) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(lower, "lower");
        Objects.requireNonNull(higher, "higher");
        diagnostics.emit(Diagnostic.builder(XiniTypeCodes.OVERRIDE_CHANGES_KIND,
                        XiniTypeCodes.OVERRIDE_CHANGES_KIND.message(
                                Arg.code("key", ModelReports.bounded(higher.path().toString())),
                                Arg.text("kind", ModelReports.bounded(Objects.requireNonNull(lowerKind, "lowerKind"))),
                                Arg.path("file", ModelReports.bounded(Objects.requireNonNull(lowerFile, "lowerFile"))),
                                Arg.text("other",
                                        ModelReports.bounded(Objects.requireNonNull(higherKind, "higherKind")))))
                .primary(higher.keySpan(), null)
                .secondary(lower.keySpan(), "defined here")
                .build());
    }

    /**
     * Reports one failed conformance outcome.
     *
     * @param diagnostics active collector
     * @param declaration occurrence whose value failed
     * @param declared path-level declared-type result
     * @param conformance failed result
     * @param types resolver used for named variants
     * @param quantities lazy quantity types the occurrence's own file can name
     * @param names lazy meanings that the occurrence's own file gives to type names
     * @param cancellation cooperative cancellation token
     * @param masked whether value-derived arguments must be masked
     * @param secret whether the declaration is actually secret
     * @param symbol symbol name represented by the value, or {@code null}
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the result conforms
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void conformance(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration,
                            @NotNull final DeclaredType declared, @NotNull final Conformance conformance,
                            @NotNull final TypeResolver types, @NotNull final Supplier<NameableQuantities> quantities,
                            @NotNull final Supplier<AnnotationNames> names,
                            @NotNull final Cancellation cancellation, final boolean masked, final boolean secret,
                            @Nullable final String symbol) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(conformance, "conformance");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(quantities, "quantities");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(cancellation, "cancellation");
        if (conformance.conforms()) {
            throw new IllegalArgumentException("a conforming result has no diagnostic");
        }
        final Span valueSpan = masked || declaration.valueSpan() == null
                ? declaration.keySpan() : declaration.valueSpan();
        Diagnostic.Builder builder = conformanceBuilder(declaration, declared, conformance, types, quantities,
                names, cancellation, valueSpan, masked, secret, symbol);
        if (!masked && !conformance.at().isEmpty()) {
            builder = builder.child(ModelReports.note(NoteKind.NOTE, "in element {at}",
                    Arg.code("at", conformance.at())));
        }
        if (symbol != null) {
            builder = builder.note("the value is the symbol `" + ModelReports.bounded(symbol) + "`");
        }
        final Declaration site = declared.site();
        if (site != null && !site.keySpan().equals(declaration.keySpan()) && site.typeSpan() != null) {
            builder = builder.secondary(site.typeSpan(), "declared here");
        }
        if (conformance.outcome() == Conformance.Outcome.EMPTY
                && Objects.requireNonNull(declared.type(), "declared.type").isOptional()) {
            builder = builder.help("to leave the key unset, omit `=`");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports one failed deferred composite element at its exact source range.
     *
     * @param diagnostics active collector
     * @param declaration occurrence whose element failed
     * @param declared path-level declared-type result
     * @param element positioned element failure
     * @param quantities lazy quantity types the occurrence's own file can name
     * @param names lazy meanings that the occurrence's own file gives to type names
     * @param cancellation cooperative cancellation token
     * @param masked whether the primary label must move to the key
     * @param secret whether the declaration is actually secret
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void elementConformance(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration,
                                   @NotNull final DeclaredType declared, @NotNull final ElementConformance element,
                                   @NotNull final Supplier<NameableQuantities> quantities,
                                   @NotNull final Supplier<AnnotationNames> names,
                                   @NotNull final Cancellation cancellation, final boolean masked,
                                   final boolean secret) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(quantities, "quantities");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(cancellation, "cancellation");
        final Span primary = masked ? declaration.keySpan()
                : Span.of(declaration.keySpan().unit(), element.start(), element.end());
        Diagnostic.Builder builder = conformanceBuilder(declaration, declared, element.conformance(),
                TypeResolver.NONE, quantities, names, cancellation, primary, masked, secret, null);
        final Declaration site = declared.site();
        if (site != null && !site.keySpan().equals(declaration.keySpan()) && site.typeSpan() != null) {
            builder = builder.secondary(site.typeSpan(), "declared here");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Builds the diagnostic specific to one terminal conformance outcome.
     *
     * @param declaration failing occurrence
     * @param declared path-level declaration
     * @param conformance failed conformance
     * @param types named-type resolver
     * @param quantities lazy quantity types the occurrence's own file can name
     * @param names lazy meanings that the occurrence's own file gives to type names
     * @param cancellation cooperative cancellation token
     * @param primary primary label span
     * @param masked whether value-derived arguments are masked
     * @param secret whether the declaration is secret
     * @param symbol represented symbol name, or {@code null}
     * @return open diagnostic builder
     * @throws IllegalArgumentException if {@code conformance} represents success
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Diagnostic.Builder conformanceBuilder(@NotNull final Declaration declaration,
                                                          @NotNull final DeclaredType declared,
                                                          @NotNull final Conformance conformance,
                                                          @NotNull final TypeResolver types,
                                                          @NotNull final Supplier<NameableQuantities> quantities,
                                                          @NotNull final Supplier<AnnotationNames> names,
                                                          @NotNull final Cancellation cancellation,
                                                          @NotNull final Span primary, final boolean masked,
                                                          final boolean secret, @Nullable final String symbol) {
        final XiniType expected = Objects.requireNonNull(conformance.expected(), "expected");
        final XiniValue offending = Objects.requireNonNull(conformance.offending(), "offending");
        final Declaration site = declared.site();
        final TypeRef written = site == null ? null : site.typeRef();
        Diagnostic.Builder builder = switch (conformance.outcome()) {
            case MISMATCH -> mismatch(declaration, expected, TypeTexts.of(expected, names.get(), written), offending,
                    primary, masked, secret, symbol == null);
            case OUT_OF_RANGE -> valueFailure(XiniTypeCodes.VALUE_OUT_OF_RANGE, primary,
                    TypeTexts.of(expected, names.get(), written), offending, masked);
            case NOT_EXACT -> valueFailure(XiniTypeCodes.VALUE_NOT_EXACT, primary,
                    TypeTexts.of(expected, names.get(), written), offending, masked);
            case EMPTY -> Diagnostic.builder(XiniTypeCodes.EMPTY_TYPED_VALUE,
                            XiniTypeCodes.EMPTY_TYPED_VALUE.message(
                                    Arg.code("key", ModelReports.bounded(declaration.path().toString())),
                                    Arg.type("type", TypeTexts.of(
                                            Objects.requireNonNull(declared.type(), "declared.type"), names.get(),
                                            written))))
                    .primary(declaration.keySpan(), null);
            case CHAR_LENGTH -> Diagnostic.builder(XiniTypeCodes.CHAR_LENGTH,
                            XiniTypeCodes.CHAR_LENGTH.message(masked
                                    ? Arg.text("count", XiniValue.MASK)
                                    : Arg.number("count", conformance.count())))
                    .primary(primary, null);
            case INVALID_TEXT -> Diagnostic.builder(XiniTypeCodes.INVALID_PATH_OR_URI,
                            XiniTypeCodes.INVALID_PATH_OR_URI.message(
                                    Arg.code("text", shown(offending, masked)),
                                    Arg.text("form", expected.equals(XiniType.PATH) ? "path" : "uri")))
                    .primary(primary, null);
            case UNKNOWN_VARIANT -> unknownVariant(primary, expected, offending, types, masked, symbol == null);
            case UNKNOWN_UNIT -> unknownUnit(primary, expected, declared.quantity(), offending, conformance.count(),
                    quantities, cancellation, masked, symbol == null);
            case UNITS_NOT_DESCENDING -> malformedUnit(primary, offending, masked, "units must descend");
            case FRACTION_NOT_LAST -> malformedUnit(primary, offending, masked,
                    "only the last amount may have a fraction");
            case CONFORMS -> throw new IllegalArgumentException("a conforming result has no diagnostic");
        };
        if (conformance.outcome() == Conformance.Outcome.MISMATCH && symbol == null && !masked
                && expected.kind() == XiniValueKind.QUANTITY
                && offending instanceof final XiniValue.Int integer && integer.isAdaptable()
                && integer.sourceText() != null && decimalIntegerSpelling(integer.sourceText())) {
            final XiniUnit base = baseUnit(expected, cancellation);
            builder = builder.help("write `" + ModelReports.bounded(integer.sourceText())
                    + ModelReports.bounded(base.name()) + "`");
        }
        if ((conformance.outcome() == Conformance.Outcome.OUT_OF_RANGE
                || conformance.outcome() == Conformance.Outcome.NOT_EXACT)
                && expected.kind() == XiniValueKind.QUANTITY) {
            if (conformance.outcome() == Conformance.Outcome.OUT_OF_RANGE) {
                builder = builder.note("the base type of `" + ModelReports.bounded(expected.name()) + "` is `"
                        + ModelReports.bounded(Objects.requireNonNull(expected.baseType(), "baseType").name()) + "`");
            } else {
                builder = builder.note("a value of `" + ModelReports.bounded(expected.name())
                        + "` is a whole number of `"
                        + ModelReports.bounded(baseUnit(expected, cancellation).name()) + "`");
            }
        }
        return builder;
    }

    /**
     * Reports whether an adaptable integer spelling can become a unit literal by appending one unit name.
     *
     * <p>Only signed decimal integers have that property. Radix prefixes produce an integer value but appending a unit
     * name creates an invalid bare-value spelling rather than a unit literal.
     *
     * @param source exact adaptable integer spelling
     * @return whether appending a unit name produces a valid unit-literal spelling
     */
    private static boolean decimalIntegerSpelling(@NotNull final String source) {
        int index = source.startsWith("+") || source.startsWith("-") ? 1 : 0;
        if (index == source.length()) {
            return false;
        }
        for (; index < source.length(); index++) {
            final char character = source.charAt(index);
            if ((character < '0' || character > '9') && character != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports a numeric inferred value on a name whose last word denotes text-like data.
     *
     * @param diagnostics active collector
     * @param declaration numeric declaration
     * @param secret whether the value is secret
     */
    static void numberLikeText(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration,
                               final boolean secret) {
        final XiniValue value = Objects.requireNonNull(declaration.value(), "declaration.value");
        final Span span = Objects.requireNonNull(declaration.valueSpan(), "declaration.valueSpan");
        diagnostics.report(XiniValueCodes.NUMBER_LIKE_TEXT, span,
                Arg.code("key", ModelReports.bounded(declaration.path().last())),
                Arg.code("text", shown(value, secret)));
    }

    /**
     * Reports the placeholder that an export wrote in place of a redacted value.
     *
     * <p>The message binds no argument: the key may be secret, and the placeholder says nothing about its value.
     *
     * @param diagnostics active collector
     * @param declaration occurrence whose value is the placeholder
     * @since 0.2.0
     */
    static void redacted(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration) {
        final Span span = declaration.valueSpan() == null ? declaration.keySpan() : declaration.valueSpan();
        diagnostics.emit(Diagnostic.builder(XiniValueCodes.REDACTED_VALUE, XiniValueCodes.REDACTED_VALUE.message())
                .primary(span, null)
                .help("replace `<redacted>` with the real value, or remove the key")
                .build());
    }

    /**
     * Reports retained bare text outside a declared string path.
     *
     * @param diagnostics active collector
     * @param declaration bare-text declaration
     */
    static void bareText(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration) {
        final Span span = declaration.valueSpan() == null ? declaration.keySpan() : declaration.valueSpan();
        diagnostics.report(XiniValueCodes.BARE_TEXT, span,
                Arg.code("key", ModelReports.bounded(declaration.path().toString())));
    }

    /**
     * Starts an unknown-unit diagnostic and adds type-local guidance without scanning other files.
     *
     * @param span primary value or element span
     * @param expected expected quantity type
     * @param expectedDeclaration declaration of the expected quantity type, or {@code null} when unknown
     * @param offending bare unit-literal text
     * @param part zero-based amount containing the unknown unit
     * @param quantities lazy quantity types the occurrence's file can name
     * @param cancellation cooperative cancellation token
     * @param masked whether value-derived information must be hidden
     * @param written whether the value stands in the file and comes from no symbol
     * @return open diagnostic builder
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Diagnostic.Builder unknownUnit(@NotNull final Span span, @NotNull final XiniType expected,
                                                  @Nullable final QuantityDeclaration expectedDeclaration,
                                                  @NotNull final XiniValue offending, final int part,
                                                  @NotNull final Supplier<NameableQuantities> quantities,
                                                  @NotNull final Cancellation cancellation,
                                                  final boolean masked, final boolean written) {
        final String rawUnit;
        final String unit;
        int start = -1;
        if (masked) {
            rawUnit = XiniValue.MASK;
            unit = XiniValue.MASK;
        } else {
            final UnitLiteralShape shape = Objects.requireNonNull(UnitLiteralShape.split(offending.text()),
                    "unit literal shape");
            rawUnit = shape.unit(part);
            if (written && covers(span, offending)) {
                start = span.range().start() + shape.unitStart(part);
            }
            unit = ModelReports.bounded(rawUnit);
        }
        Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNIT_NOT_OF_TYPE,
                        XiniTypeCodes.UNIT_NOT_OF_TYPE.message(
                                Arg.code("unit", unit), Arg.type("type", expected.name())))
                .primary(span, null);
        if (masked) {
            return builder;
        }
        cancellation.checkCancelled();
        String otherType = null;
        long inspected = 0L;
        final NameableQuantities nameable = Objects.requireNonNull(quantities.get(), "quantities.get()");
        for (final NameableQuantities.Candidate entry : nameable.candidates()) {
            inspected++;
            if (inspected % CANCELLATION_INTERVAL == 0L) {
                cancellation.checkCancelled();
            }
            final QuantityDeclaration declaration = entry.declaration();
            final XiniType candidate = Objects.requireNonNull(declaration.type(), "candidate type");
            final boolean isExpected = expectedDeclaration == null ? candidate.equals(expected)
                    : declaration.resource().equals(expectedDeclaration.resource())
                    && declaration.name().equals(expectedDeclaration.name());
            if (isExpected) {
                continue;
            }
            for (final XiniUnit candidateUnit : candidate.units()) {
                inspected++;
                if (inspected % CANCELLATION_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                if (candidateUnit.name().equals(rawUnit)) {
                    otherType = entry.written();
                    break;
                }
            }
            if (otherType != null) {
                break;
            }
        }
        if (otherType != null) {
            builder = builder.note("`" + unit + "` is a unit of `" + ModelReports.bounded(otherType)
                    + "`, not of `" + ModelReports.bounded(expected.name()) + "`");
        } else {
            final List<String> names = new ArrayList<>(expected.units().size());
            for (final XiniUnit expectedUnit : expected.units()) {
                inspected++;
                if (inspected % CANCELLATION_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                names.add(expectedUnit.name());
            }
            final List<String> near = TextFixes.nearest(rawUnit, names);
            if (!near.isEmpty()) {
                builder = builder.help("did you mean `" + ModelReports.bounded(near.getFirst()) + "`?");
                if (start >= 0) {
                    final Span place = Span.of(span.unit(), start, start + rawUnit.length());
                    for (final Suggestion change : TextFixes.changes(place, near)) {
                        builder = builder.suggest(change);
                    }
                }
            }
        }
        return builder.note(unitList(expected));
    }

    /**
     * Starts a malformed-unit-literal diagnostic with a fixed reason.
     *
     * @param span primary value or element span
     * @param offending source text carrier
     * @param masked whether source text must be hidden
     * @param reason fixed grammar reason
     * @return open diagnostic builder
     */
    @NotNull
    private static Diagnostic.Builder malformedUnit(@NotNull final Span span, @NotNull final XiniValue offending,
                                                     final boolean masked, @NotNull final String reason) {
        return Diagnostic.builder(XiniTypeCodes.MALFORMED_UNIT_LITERAL,
                        XiniTypeCodes.MALFORMED_UNIT_LITERAL.message(
                                Arg.code("text", shown(offending, masked)), Arg.text("reason", reason)))
                .primary(span, null);
    }

    /**
     * Renders the bounded source-ordered unit list of one quantity type.
     *
     * @param type quantity type
     * @return fixed note text with at most sixteen names
     */
    @NotNull
    private static String unitList(@NotNull final XiniType type) {
        final List<String> names = new ArrayList<>();
        final List<XiniUnit> units = type.units();
        for (int index = 0; index < units.size() && index < MAX_UNITS; index++) {
            names.add('`' + ModelReports.bounded(units.get(index).name()) + '`');
        }
        final int omitted = units.size() - names.size();
        final String suffix = omitted == 0 ? "" : ", and " + omitted + " more";
        return "the units of `" + ModelReports.bounded(type.name()) + "` are "
                + String.join(", ", names) + suffix;
    }

    /**
     * Finds the factor-one unit required by a complete quantity type.
     *
     * @param type complete quantity type
     * @param cancellation cooperative cancellation token
     * @return base unit
     * @throws IllegalStateException if the type has no base unit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static XiniUnit baseUnit(@NotNull final XiniType type,
                                     @NotNull final Cancellation cancellation) {
        int inspected = 0;
        for (final XiniUnit unit : type.units()) {
            if (inspected % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            if (unit.factor().equals(BigInteger.ONE)) {
                return unit;
            }
        }
        throw new IllegalStateException("a complete quantity type has no base unit");
    }

    /**
     * Starts the mismatch diagnostic and its spelling-sensitive help.
     *
     * @param declaration failing occurrence
     * @param expected expected type
     * @param type expected type as the message writes it
     * @param offending offending value
     * @param span value span
     * @param masked whether source-derived arguments are masked
     * @param secret whether the declaration is actually secret
     * @param written whether the value stands in the file and comes from no symbol
     * @return open diagnostic builder
     */
    @NotNull
    private static Diagnostic.Builder mismatch(@NotNull final Declaration declaration,
                                               @NotNull final XiniType expected,
                                               @NotNull final String type,
                                               @NotNull final XiniValue offending, @NotNull final Span span,
                                               final boolean masked, final boolean secret,
                                               final boolean written) {
        Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.TYPE_MISMATCH,
                        XiniTypeCodes.TYPE_MISMATCH.message(
                                Arg.code("text", shown(offending, masked)),
                                Arg.text("kind", secret ? "a secret value" : kind(offending)),
                                Arg.code("key", ModelReports.bounded(declaration.path().toString())),
                                Arg.type("type", type)))
                .primary(span, null);
        boolean helped = false;
        if (!masked && LiteralClassifier.isBareText(offending)) {
            final String switched = switchWord(offending.text());
            if (switched != null && written && expected.nonOptional().kind() == XiniValueKind.BOOLEAN
                    && covers(span, offending)) {
                builder = builder.suggest(TextFixes.likely("Change to `" + switched + "`",
                        TextEdit.replace(span, switched)));
            }
            for (final LiteralFinding finding : LiteralClassifier.classify(offending.text()).findings()) {
                if (finding.kind() == LiteralFinding.Kind.NEAR_LITERAL) {
                    final String detail = Objects.requireNonNull(finding.detail(), "detail");
                    if (!accepts(expected, detail)) {
                        break;
                    }
                    builder = builder.help("did you mean `" + detail + "`?");
                    helped = true;
                    if (written && covers(span, offending)) {
                        final String title = "Change to `" + detail + "`";
                        final TextEdit edit = TextEdit.replace(span, detail);
                        builder = builder.suggest(expected.nonOptional().kind() == XiniValueKind.BOOLEAN
                                ? TextFixes.certain(title, edit) : TextFixes.likely(title, edit));
                    }
                    break;
                }
            }
        }
        if ((offending instanceof XiniValue.Int || offending instanceof XiniValue.Real)
                && !offending.isAdaptable() && numeric(expected)) {
            builder = builder.help("a fixed literal must have the declared type; remove the suffix");
            helped = true;
        }
        final String help = masked || !written || helped ? null : ValueHelp.find(expected, offending);
        if (help == null) {
            return builder;
        }
        builder = builder.help(help);
        if (covers(span, offending)) {
            for (final Suggestion change : TextFixes.changes(span, ValueHelp.near(expected, offending))) {
                builder = builder.suggest(change);
            }
        }
        return builder;
    }

    /**
     * Returns whether a type accepts a literal.
     *
     * @param type type that a key declares
     * @param literal text of the literal
     * @return whether the text has a value of the type
     * @since 0.2.0
     */
    private static boolean accepts(@NotNull final XiniType type, @NotNull final String literal) {
        final XiniValue value = LiteralClassifier.classify(literal).value();
        return value != null
                && LiteralClassifier.conform(value, type).outcome() == Conformance.Outcome.CONFORMS;
    }

    /**
     * Starts an out-of-range or exactness diagnostic.
     *
     * @param code diagnostic declaration
     * @param span primary source span
     * @param type expected type as the message writes it
     * @param offending offending value
     * @param masked whether source-derived arguments are masked
     * @return open builder
     */
    @NotNull
    private static Diagnostic.Builder valueFailure(@NotNull final XiniTypeCodes code, @NotNull final Span span,
                                                   @NotNull final String type,
                                                   @NotNull final XiniValue offending, final boolean masked) {
        return Diagnostic.builder(code, code.message(
                        Arg.code("value", shown(offending, masked)), Arg.type("type", type)))
                .primary(span, null);
    }

    /**
     * Starts an unknown-enum-variant diagnostic with deterministic help.
     *
     * @param span primary source span
     * @param expected enum type
     * @param offending written variant
     * @param types resolver supplying variant names
     * @param masked whether source-derived arguments are masked
     * @param written whether the value stands in the file and comes from no symbol
     * @return open builder
     */
    @NotNull
    private static Diagnostic.Builder unknownVariant(@NotNull final Span span, @NotNull final XiniType expected,
                                                     @NotNull final XiniValue offending,
                                                     @NotNull final TypeResolver types, final boolean masked,
                                                     final boolean written) {
        Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNKNOWN_ENUM_VARIANT,
                        XiniTypeCodes.UNKNOWN_ENUM_VARIANT.message(
                                Arg.code("text", shown(offending, masked)), Arg.type("enum", expected.name())))
                .primary(span, null);
        if (masked) {
            return builder;
        }
        final List<String> variants = types.enumVariants(expected.name());
        if (variants == null || variants.isEmpty()) {
            return builder;
        }
        final List<String> near = TextFixes.nearest(offending.text(), variants);
        if (!near.isEmpty()) {
            builder = builder.help("did you mean `" + ModelReports.bounded(near.getFirst()) + "`?");
            if (written && LiteralClassifier.isBareText(offending) && covers(span, offending)) {
                for (final Suggestion change : TextFixes.changes(span, near)) {
                    builder = builder.suggest(change);
                }
            }
            return builder;
        }
        final List<String> shown = new ArrayList<>();
        for (int index = 0; index < variants.size() && index < MAX_VARIANTS; index++) {
            shown.add('`' + ModelReports.bounded(variants.get(index)) + '`');
        }
        return builder.help("expected one of " + String.join(", ", shown));
    }

    /**
     * Tests whether a value stands in the file as it reads, without a continued line or an escape in it.
     *
     * @param span place of the value
     * @param value bare value
     * @return whether an offset in the value is the same offset in the file
     * @since 0.2.0
     */
    private static boolean covers(@NotNull final Span span, @NotNull final XiniValue value) {
        return span.range().length() == value.text().length();
    }

    /**
     * Translates a word that other formats have for a truth value.
     *
     * @param text the written word
     * @return {@code true} or {@code false} as a word, or {@code null} for any other text
     * @since 0.2.0
     */
    @Nullable
    private static String switchWord(@NotNull final String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "yes", "on" -> "true";
            case "no", "off" -> "false";
            default -> null;
        };
    }

    /**
     * Says what an offending value is.
     *
     * @param value offending value
     * @return the words that follow "is" in the message
     */
    @NotNull
    private static String kind(@NotNull final XiniValue value) {
        if (LiteralClassifier.isBareText(value)) {
            return "text";
        }
        if (value instanceof XiniValue.Text) {
            return "a string";
        }
        if (value instanceof XiniValue.Int integer) {
            return integer.isAdaptable() ? "an integer" : ofType(integer);
        }
        if (value instanceof XiniValue.Real real) {
            return real.isAdaptable() ? "a decimal number" : ofType(real);
        }
        return switch (value.kind()) {
            case BOOLEAN -> "a boolean";
            case LIST -> "a list";
            case MAP -> "a map";
            default -> ofType(value);
        };
    }

    /**
     * Names the type of a value for which there is no plain word.
     *
     * @param value offending value
     * @return the words that follow "is" in the message
     * @since 0.2.0
     */
    @NotNull
    private static String ofType(@NotNull final XiniValue value) {
        return "of type `" + value.type().name() + "`";
    }

    /**
     * Tests whether a type accepts a numeric carrier.
     *
     * @param type candidate type
     * @return whether the kind is integer, real or decimal
     */
    private static boolean numeric(@NotNull final XiniType type) {
        final XiniValueKind kind = type.nonOptional().kind();
        return kind == XiniValueKind.INTEGER || kind == XiniValueKind.FLOAT || kind == XiniValueKind.DECIMAL;
    }

    /**
     * Masks or bounds a value's string view.
     *
     * @param value source-derived value
     * @param secret whether it belongs to a secret key
     * @return fixed mask or bounded text
     */
    @NotNull
    private static String shown(@NotNull final XiniValue value, final boolean secret) {
        return secret ? XiniValue.MASK : ModelReports.bounded(value.text());
    }
}
