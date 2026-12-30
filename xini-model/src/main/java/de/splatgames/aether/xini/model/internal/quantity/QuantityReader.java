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

package de.splatgames.aether.xini.model.internal.quantity;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.entry.TypeAnnotations;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads active quantity declarations and resolves their factors in one source-ordered pass per declaration.
 *
 * <p>Malformed and semantically invalid declarations become poisoned values. Factor arithmetic is delegated to
 * {@link UnitLiterals}; the reader adds declaration-order lookup and diagnostics without duplicating amount arithmetic.
 * Diagnostic forwarding is bounded before the query engine's accumulation ceiling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QuantityReader {

    /**
     * Unsigned 64-bit fallback used while an invalid base annotation is diagnosed.
     */
    @NotNull
    private static final XiniType U64 = XiniType.sized(64, false);

    /**
     * Built-in types of scripts whose names a quantity type may take from minor version
     * {@value TypeAnnotations#RANKED_SINCE} on.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<String> SCRIPT_TYPES = Set.of("Result", "Section", "Value");

    /**
     * Complete script reserved-word set, shared with the checker of scripts.
     */
    @NotNull
    private static final Set<String> SCRIPT_WORDS = XiniKindSets.SCRIPT_RESERVED_WORDS;

    /**
     * Prevents construction of the static reader.
     */
    private QuantityReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads active declarations in file order.
     *
     * @param resource declaring file identity
     * @param view parsed file view
     * @param steps items of the file in source order
     * @param active active-item index
     * @param module effective module name of the file, or {@code null} for an unnamed file
     * @param minor minor version of the language that the file uses
     * @param diagnostics active diagnostic collector
     * @param cancellation cooperative cancellation token
     * @return immutable declaration index, including poisoned declarations
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static QuantityTypes read(@NotNull final ResourceId resource, @NotNull final FileView view,
                              @NotNull final List<ItemWalk.Step> steps,
                              @NotNull final ActiveItems active, @Nullable final ModuleName module,
                              final int minor, @NotNull final Diagnostics diagnostics,
                              @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(steps, "steps");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final Reporter reporter = new Reporter(diagnostics, resource.displayName());
        final List<QuantityDeclaration> declarations = new ArrayList<>();
        final Map<String, Span> firstNames = new HashMap<>();
        final Map<String, Span> definitions = new HashMap<>();
        boolean definitionsIndexed = false;
        int inspectedSteps = 0;
        int inspectedDeclarations = 0;
        for (final ItemWalk.Step step : steps) {
            if ((inspectedSteps & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspectedSteps++;
            if (!(step instanceof final ItemWalk.UnitItem item) || !item.active()) {
                continue;
            }
            if ((inspectedDeclarations & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspectedDeclarations++;
            final UnitDeclarationView declaration = item.view();
            final SyntaxToken nameToken = declaration.nameToken();
            if (nameToken == null) {
                continue;
            }
            final String name = Normalizer.normalize(nameToken.text(), Normalizer.Form.NFC);
            if (declaration.isPublic() && module == null) {
                final SyntaxToken pub = declaration.syntax().token(XiniKind.KW_PUB.kind());
                if (pub != null && reporter.reserve(XiniTypeCodes.PUB_WITHOUT_MODULE, pub.span())) {
                    QuantityReports.pubWithoutModule(diagnostics, pub);
                }
            }
            final Span first = firstNames.putIfAbsent(name, nameToken.span());
            if (first != null) {
                if (reporter.reserve(XiniTypeCodes.QUANTITY_DECLARED_TWICE, nameToken.span())) {
                    QuantityReports.declaredTwice(diagnostics, nameToken.span(), first, name);
                }
                declarations.add(new QuantityDeclaration(resource, name, declaration.isPublic(),
                        declaration.syntax().span(), nameToken.span(), null,
                        unresolvedSites(declaration, cancellation), null));
                continue;
            }
            if (XiniSymbols.isValidName(name) && active.symbols().isDefined(name)
                    && reporter.reserve(XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL, nameToken.span())) {
                if (!definitionsIndexed) {
                    indexDefinitions(view, active, definitions, cancellation);
                    definitionsIndexed = true;
                }
                QuantityReports.nameIsSymbol(diagnostics, nameToken.span(), name,
                        active.symbols().originOf(name), definitions.get(name));
            }
            if (!declaration.isWellFormed()) {
                declarations.add(new QuantityDeclaration(resource, name, declaration.isPublic(),
                        declaration.syntax().span(), nameToken.span(), determineBase(declaration),
                        unresolvedSites(declaration, cancellation), null));
                continue;
            }
            declarations.add(readDeclaration(resource, declaration, name, nameToken, minor, reporter,
                    cancellation));
        }
        return QuantityTypes.of(resource, declarations);
    }

    /**
     * Reads one syntactically complete declaration.
     *
     * @param resource declaring file identity
     * @param declaration syntax declaration
     * @param name normalized quantity name
     * @param nameToken declaration-name token
     * @param minor minor version of the language that the file uses
     * @param reporter bounded report state
     * @param cancellation cooperative cancellation token
     * @return complete or poisoned declaration
     */
    @NotNull
    private static QuantityDeclaration readDeclaration(@NotNull final ResourceId resource,
                                                       @NotNull final UnitDeclarationView declaration,
                                                       @NotNull final String name,
                                                       @NotNull final SyntaxToken nameToken, final int minor,
                                                       @NotNull final Reporter reporter,
                                                       @NotNull final Cancellation cancellation) {
        boolean poisoned = false;
        final String nameReason = nameReason(name, minor);
        if (nameReason != null) {
            if (reporter.reserve(XiniTypeCodes.QUANTITY_NAME_RESERVED, nameToken.span())) {
                QuantityReports.nameReserved(reporter.diagnostics(), nameToken.span(), name, nameReason,
                        isConstructor(name) || SCRIPT_TYPES.contains(name));
            }
            poisoned = true;
        }

        final XiniType baseType = readBase(declaration, reporter);
        if (baseType == null) {
            poisoned = true;
        }
        final XiniType factorBase = baseType == null ? U64 : baseType;
        final List<UnitEntryView> entries = declaration.entries();
        final Map<String, Integer> firstIndices = firstIndices(entries, cancellation);
        final Map<String, UnitState> exactNames = new HashMap<>();
        final Map<String, UnitState> foldedNames = new HashMap<>();
        final Map<String, BigInteger> available = new HashMap<>();
        final Set<String> unavailable = new HashSet<>();
        final Map<BigInteger, UnitState> factors = new HashMap<>();
        final UnitLiterals.FactorTable factorTable = UnitLiterals.forFactors(factorBase);
        final List<QuantityDeclaration.UnitSite> sites = new ArrayList<>();
        boolean factorFailed = false;
        boolean hasBaseUnit = false;
        int inspected = 0;
        for (int index = 0; index < entries.size(); index++) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final UnitEntryView entry = entries.get(index);
            final SyntaxToken unitToken = entry.nameToken();
            final SyntaxToken factorToken = entry.factorToken();
            if (unitToken == null || factorToken == null) {
                continue;
            }
            final String unit = unitToken.text();
            final String reservedReason = unitReason(unit);
            if (reservedReason != null) {
                if (reporter.reserve(XiniTypeCodes.UNIT_NAME_RESERVED, unitToken.span())) {
                    QuantityReports.unitNameReserved(
                            reporter.diagnostics(), unitToken.span(), unit, reservedReason);
                }
                poisoned = true;
            }
            final UnitState exact = exactNames.get(unit);
            if (exact == null && SCRIPT_WORDS.contains(unit)
                    && reporter.reserve(XiniTypeCodes.UNIT_NAME_SCRIPT_WORD, unitToken.span())) {
                QuantityReports.unitNameScriptWord(reporter.diagnostics(), unitToken.span(), unit, name);
            }
            final String folded = unit.toLowerCase(Locale.ROOT);
            final UnitState caseEquivalent = foldedNames.get(folded);
            final boolean exactDuplicate = exact != null;
            if (exactDuplicate) {
                if (reporter.reserve(XiniTypeCodes.UNIT_DEFINED_TWICE, unitToken.span())) {
                    QuantityReports.unitDefinedTwice(reporter.diagnostics(), unitToken.span(), exact.span(),
                            unit, name, false);
                }
                poisoned = true;
            } else if (caseEquivalent != null) {
                if (reporter.reserve(XiniTypeCodes.UNIT_DEFINED_TWICE, unitToken.span())) {
                    QuantityReports.unitDefinedTwice(reporter.diagnostics(), unitToken.span(), caseEquivalent.span(),
                            unit, name, true);
                }
                poisoned = true;
            }

            final FactorResult resolution = factor(factorToken.text(), unit, name, index, factorBase,
                    factorTable, available, unavailable, firstIndices, cancellation);
            final BigInteger factor = resolution.factor();
            if (factor == null) {
                if (resolution.reason() != null
                        && reporter.reserve(XiniTypeCodes.INVALID_UNIT_FACTOR, factorToken.span())) {
                    QuantityReports.invalidFactor(
                            reporter.diagnostics(), factorToken.span(), unit, resolution.reason());
                }
                factorFailed = true;
                poisoned = true;
                if (!exactDuplicate) {
                    unavailable.add(unit);
                }
            }

            boolean equalFactor = false;
            if (factor != null && !exactDuplicate) {
                final UnitState earlier = factors.get(factor);
                if (earlier != null) {
                    if (reporter.reserve(XiniTypeCodes.UNITS_SAME_FACTOR, unitToken.span())) {
                        QuantityReports.sameFactor(reporter.diagnostics(), unitToken.span(), earlier.span(),
                                earlier.name(), unit, name);
                    }
                    equalFactor = true;
                    unavailable.add(unit);
                    poisoned = true;
                } else {
                    factors.put(factor, new UnitState(unit, unitToken.span()));
                }
            }
            sites.add(new QuantityDeclaration.UnitSite(unit, unitToken.span(), factorToken.span(), factor));
            if (!exactDuplicate) {
                final UnitState state = new UnitState(unit, unitToken.span());
                exactNames.put(unit, state);
                foldedNames.putIfAbsent(folded, state);
            }
            if (factor != null) {
                hasBaseUnit |= factor.equals(BigInteger.ONE);
                if (!exactDuplicate && !equalFactor) {
                    available.put(unit, factor);
                    factorTable.add(XiniUnit.of(unit, factor));
                }
            }
        }
        if (!factorFailed && !hasBaseUnit) {
            if (reporter.reserve(XiniTypeCodes.QUANTITY_WITHOUT_BASE_UNIT, nameToken.span())) {
                QuantityReports.withoutBaseUnit(reporter.diagnostics(), nameToken.span(), name);
            }
            poisoned = true;
        }

        XiniType type = null;
        if (!poisoned) {
            final List<XiniUnit> units = new ArrayList<>(sites.size());
            for (int index = 0; index < sites.size(); index++) {
                if ((index & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                final QuantityDeclaration.UnitSite site = sites.get(index);
                units.add(XiniUnit.of(site.name(), Objects.requireNonNull(site.factor(), "resolved factor")));
            }
            type = XiniType.quantity(name, Objects.requireNonNull(baseType, "baseType"), units);
        }
        return new QuantityDeclaration(resource, name, declaration.isPublic(), declaration.syntax().span(),
                nameToken.span(), baseType, sites, type);
    }

    /**
     * Resolves the base type and reports an invalid annotation.
     *
     * @param declaration declaration to inspect
     * @param reporter bounded report state
     * @return sized integer base, or {@code null}
     */
    @Nullable
    private static XiniType readBase(@NotNull final UnitDeclarationView declaration,
                                     @NotNull final Reporter reporter) {
        final TypeAnnotationView annotation = declaration.baseType();
        if (annotation == null) {
            return XiniType.LONG;
        }
        final TypeReferenceView reference = Objects.requireNonNull(annotation.type(), "well-formed base type");
        final XiniType result = acceptedBase(reference);
        if (result == null && reporter.reserve(XiniTypeCodes.QUANTITY_BASE_NOT_INTEGER, reference.syntax().span())) {
            QuantityReports.baseNotInteger(reporter.diagnostics(), reference.syntax().span(),
                    reference.syntax().text().trim());
        }
        return result;
    }

    /**
     * Determines a usable base without adding a diagnostic for malformed declaration syntax.
     *
     * @param declaration malformed declaration
     * @return a syntactically complete sized integer base, default {@code long}, or {@code null}
     */
    @Nullable
    private static XiniType determineBase(@NotNull final UnitDeclarationView declaration) {
        final TypeAnnotationView annotation = declaration.baseType();
        if (annotation == null) {
            return XiniType.LONG;
        }
        final TypeReferenceView reference = annotation.type();
        return annotation.isWellFormed() && reference != null ? acceptedBase(reference) : null;
    }

    /**
     * Checks the exact base-reference shape accepted by quantity declarations.
     *
     * @param reference parsed type reference
     * @return shared sized integer type, or {@code null}
     */
    @Nullable
    private static XiniType acceptedBase(@NotNull final TypeReferenceView reference) {
        if (!reference.qualifier().isEmpty() || reference.hasArguments() || reference.optionalMarks() != 0) {
            return null;
        }
        final String written = reference.name();
        if (written == null) {
            return null;
        }
        final XiniType builtIn = XiniType.builtIn(written);
        return builtIn != null && builtIn.minValue() != null ? builtIn : null;
    }

    /**
     * Records the name spans of the active {@code #define} directives of the file for the symbol-clash label.
     *
     * <p>One iterative walk over the tree, run on the first clash only. The script item collector keeps a copy of
     * this walk for the clash of a symbol with a script item; both read the same directives.
     *
     * @param view parsed file view
     * @param active active-item index
     * @param definitions receives the defining name span by symbol name
     * @param cancellation cooperative cancellation token
     */
    private static void indexDefinitions(@NotNull final FileView view, @NotNull final ActiveItems active,
                                         @NotNull final Map<String, Span> definitions,
                                         @NotNull final Cancellation cancellation) {
        final ArrayDeque<SyntaxNode> stack = new ArrayDeque<>();
        stack.push(view.syntax());
        int nodes = 0;
        while (!stack.isEmpty()) {
            if ((nodes++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxNode node = stack.pop();
            if (XiniKind.of(node.kind()) == XiniKind.DEFINE_DIRECTIVE && active.isActive(node.range().start())) {
                final SyntaxToken name = new DefineDirectiveView(node).name();
                if (name != null) {
                    definitions.put(name.text(), name.span());
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                if ((nodes++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    stack.push(child);
                }
            }
        }
    }

    /**
     * Retains syntactically available unit sites without resolving factors.
     *
     * @param declaration malformed or duplicate declaration
     * @param cancellation cooperative cancellation token
     * @return source-ordered sites with null factors
     */
    @NotNull
    private static List<QuantityDeclaration.UnitSite> unresolvedSites(
            @NotNull final UnitDeclarationView declaration, @NotNull final Cancellation cancellation) {
        final List<QuantityDeclaration.UnitSite> sites = new ArrayList<>();
        int inspected = 0;
        for (final UnitEntryView entry : declaration.entries()) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final SyntaxToken name = entry.nameToken();
            final SyntaxToken factor = entry.factorToken();
            if (name != null && factor != null) {
                sites.add(new QuantityDeclaration.UnitSite(name.text(), name.span(), factor.span(), null));
            }
        }
        return List.copyOf(sites);
    }

    /**
     * Indexes the first syntactically available occurrence of every unit name.
     *
     * @param entries source-ordered entries
     * @param cancellation cooperative cancellation token
     * @return first zero-based indices
     */
    @NotNull
    private static Map<String, Integer> firstIndices(@NotNull final List<UnitEntryView> entries,
                                                     @NotNull final Cancellation cancellation) {
        final Map<String, Integer> result = new HashMap<>();
        for (int index = 0; index < entries.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final String name = entries.get(index).name();
            if (name != null) {
                result.putIfAbsent(name, index);
            }
        }
        return result;
    }

    /**
     * Resolves one direct integer or amount-in-earlier-units factor.
     *
     * @param text exact factor spelling
     * @param unit unit being defined
     * @param type quantity name
     * @param index entry index
     * @param baseType valid base or unsigned fallback
     * @param table incremental index of earlier resolved units admitted to factor evaluation
     * @param available earlier factors by exact unit name
     * @param unavailable earlier names whose factor or distinctness failed
     * @param firstIndices first source index by exact unit name
     * @param cancellation cooperative cancellation token
     * @return resolved factor or failure reason
     */
    @NotNull
    private static FactorResult factor(@NotNull final String text, @NotNull final String unit,
                                       @NotNull final String type, final int index,
                                       @NotNull final XiniType baseType, @NotNull final UnitLiterals.FactorTable table,
                                       @NotNull final Map<String, BigInteger> available,
                                       @NotNull final Set<String> unavailable,
                                       @NotNull final Map<String, Integer> firstIndices,
                                       @NotNull final Cancellation cancellation) {
        final Decimal decimal = decimal(text, cancellation);
        if (decimal.matches()) {
            if (decimal.digits() > 20) {
                return FactorResult.failure(outOfRange(baseType));
            }
            final BigInteger value = decimalValue(text, cancellation);
            if (value.signum() == 0) {
                return FactorResult.failure("not positive");
            }
            if (value.compareTo(Objects.requireNonNull(baseType.maxValue(), "baseType.maxValue")) > 0) {
                return FactorResult.failure(outOfRange(baseType));
            }
            return FactorResult.value(value);
        }
        if (!text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-')) {
            return FactorResult.failure("a factor has no sign");
        }
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        if (shape == null) {
            return FactorResult.failure("expected a decimal integer or an amount in units defined above");
        }
        if (shape.size() == 1 && isSuffix(shape.unit(0))) {
            return FactorResult.failure("a factor has no literal suffix");
        }
        for (int part = 0; part < shape.size(); part++) {
            if ((part & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final String referenced = shape.unit(part);
            if (available.containsKey(referenced)) {
                continue;
            }
            if (unavailable.contains(referenced)) {
                return FactorResult.silent();
            }
            if (referenced.equals(unit)) {
                return FactorResult.failure('`' + ModelReports.bounded(referenced)
                        + "` cannot be defined by itself");
            }
            final Integer definedAt = firstIndices.get(referenced);
            if (definedAt != null && definedAt > index) {
                return FactorResult.failure('`' + ModelReports.bounded(referenced) + "` is defined below `"
                        + ModelReports.bounded(unit) + '`');
            }
            return FactorResult.failure('`' + ModelReports.bounded(referenced) + "` is not a unit of `"
                    + ModelReports.bounded(type) + "` defined above");
        }
        final UnitLiterals.Evaluation evaluation = table.evaluate(shape);
        return switch (evaluation.outcome()) {
            case VALUE -> Objects.requireNonNull(evaluation.count(), "evaluation.count").signum() == 0
                    ? FactorResult.failure("not positive") : FactorResult.value(evaluation.count());
            case NOT_DESCENDING -> FactorResult.failure("the units of a factor must descend");
            case FRACTION_NOT_LAST -> FactorResult.failure("only the last amount of a factor may have a fraction");
            case NOT_WHOLE -> FactorResult.failure('`' + ModelReports.bounded(text)
                    + "` is not a whole number of base units");
            case OUT_OF_RANGE -> FactorResult.failure(outOfRange(baseType));
            case NOT_UNIT_SHAPED, SIGN_NOT_ALLOWED, TOO_MANY_PARTS, UNKNOWN_UNIT ->
                    FactorResult.failure("expected a decimal integer or an amount in units defined above");
        };
    }

    /**
     * Scans the complete unsuffixed decimal-integer grammar without recursion or a regular expression.
     *
     * @param text factor spelling
     * @param cancellation cooperative cancellation token
     * @return match flag and digit count
     */
    @NotNull
    private static Decimal decimal(@NotNull final String text, @NotNull final Cancellation cancellation) {
        if (text.isEmpty()) {
            return new Decimal(false, 0);
        }
        if (text.charAt(0) == '0') {
            return new Decimal(text.length() == 1, 1);
        }
        if (text.charAt(0) < '1' || text.charAt(0) > '9') {
            return new Decimal(false, 0);
        }
        int digits = 1;
        int index = 1;
        int inspected = 0;
        while (index < text.length()) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final char character = text.charAt(index);
            if (character >= '0' && character <= '9') {
                digits++;
                index++;
                continue;
            }
            if (character != '_' || index + 1 >= text.length()
                    || text.charAt(index + 1) < '0' || text.charAt(index + 1) > '9') {
                return new Decimal(false, 0);
            }
            digits++;
            index += 2;
        }
        return new Decimal(true, digits);
    }

    /**
     * Converts a validated decimal factor of at most 20 digits without an intermediate digit string.
     *
     * @param text validated decimal spelling
     * @param cancellation cooperative cancellation token
     * @return exact non-negative integer
     */
    @NotNull
    private static BigInteger decimalValue(@NotNull final String text,
                                           @NotNull final Cancellation cancellation) {
        BigInteger result = BigInteger.ZERO;
        for (int index = 0; index < text.length(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final char character = text.charAt(index);
            if (character != '_') {
                result = result.multiply(BigInteger.TEN).add(BigInteger.valueOf(character - '0'));
            }
        }
        return result;
    }

    /**
     * Returns the reservation reason for a quantity name.
     *
     * @param name normalized quantity name
     * @param minor minor version of the language that the file uses
     * @return fixed reason, or {@code null}
     */
    @Nullable
    private static String nameReason(@NotNull final String name, final int minor) {
        if ("_".equals(name)) {
            return "the wildcard of scripts";
        }
        final boolean ranked = minor >= TypeAnnotations.RANKED_SINCE;
        if (XiniType.builtIn(name) != null || !ranked && isConstructor(name)) {
            return "a built-in type";
        }
        if ("never".equals(name) || !ranked && SCRIPT_TYPES.contains(name)) {
            return "a prelude type of scripts";
        }
        if (SCRIPT_WORDS.contains(name)) {
            return "a reserved word of scripts";
        }
        return QuantityDeclaration.isValidName(name) ? null : "not an identifier of scripts";
    }

    /**
     * Tests the names of the two built-in types that take type arguments.
     *
     * @param name normalized quantity name
     * @return whether the name is {@code List} or {@code Map}
     * @since 0.2.0
     */
    private static boolean isConstructor(@NotNull final String name) {
        return "List".equals(name) || "Map".equals(name);
    }

    /**
     * Returns the literal reservation reason for a unit name.
     *
     * @param name case-exact unit name
     * @return fixed reason, or {@code null}
     */
    @Nullable
    private static String unitReason(@NotNull final String name) {
        if (UnitLiteralShape.isDurationUnit(name) || UnitLiteralShape.isSizeUnit(name)) {
            return "a built-in unit";
        }
        if (isSuffix(name)) {
            return "a literal suffix";
        }
        return "e".equals(name) || "E".equals(name) ? "the exponent letter" : null;
    }

    /**
     * Tests the six case-sensitive numeric literal suffixes.
     *
     * @param unit candidate unit name
     * @return whether the name is one suffix letter
     */
    private static boolean isSuffix(@NotNull final String unit) {
        return unit.length() == 1 && "LlFfDd".indexOf(unit.charAt(0)) >= 0;
    }

    /**
     * Formats an out-of-range factor reason without source text.
     *
     * @param baseType checked base or fallback
     * @return bounded reason text
     */
    @NotNull
    private static String outOfRange(@NotNull final XiniType baseType) {
        return "out of range for `" + ModelReports.bounded(baseType.name()) + '`';
    }

    /**
     * Retains one earlier listed unit's name and label site.
     *
     * @param name case-exact unit name
     * @param span unit-name span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnitState(@NotNull String name, @NotNull Span span) {
    }

    /**
     * Describes whether text matches the direct decimal grammar and its bounded digit count.
     *
     * @param matches whether the complete text matches
     * @param digits number of digits when matched
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decimal(boolean matches, int digits) {
    }

    /**
     * Carries a resolved factor or its optional diagnostic reason.
     *
     * @param factor positive resolved factor, or {@code null}
     * @param reason failure reason, or {@code null} for dependency poisoning
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FactorResult(@Nullable BigInteger factor, @Nullable String reason) {

        /**
         * Creates a successful factor result.
         *
         * @param factor positive factor
         * @return successful result
         */
        @NotNull
        private static FactorResult value(@NotNull final BigInteger factor) {
            return new FactorResult(factor, null);
        }

        /**
         * Creates a reported factor failure.
         *
         * @param reason diagnostic reason
         * @return failed result
         */
        @NotNull
        private static FactorResult failure(@NotNull final String reason) {
            return new FactorResult(null, reason);
        }

        /**
         * Creates a silently dependency-poisoned result.
         *
         * @return failed result without a second reason
         */
        @NotNull
        private static FactorResult silent() {
            return new FactorResult(null, null);
        }
    }

    /**
     * Reserves enabled quantity diagnostics below the query accumulation ceiling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reporter {

        /**
         * Active diagnostic collector.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Display name used by the shared limit report.
         */
        @NotNull
        private final String sourceName;

        /**
         * Number of enabled quantity diagnostics reserved so far.
         */
        private int reports;

        /**
         * Whether the one truncation diagnostic has been emitted.
         */
        private boolean limitReported;

        /**
         * Starts one bounded report session.
         *
         * @param diagnostics active collector
         * @param sourceName declaring source display name
         */
        private Reporter(@NotNull final Diagnostics diagnostics, @NotNull final String sourceName) {
            this.diagnostics = diagnostics;
            this.sourceName = sourceName;
        }

        /**
         * Returns the collector used by quantity report binders.
         *
         * @return active collector
         */
        @NotNull
        private Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Reserves one enabled report or emits the one limit diagnostic.
         *
         * @param code candidate code
         * @param span candidate primary span
         * @return whether the caller may emit the candidate
         */
        private boolean reserve(@NotNull final DiagnosticCode code, @NotNull final Span span) {
            if (!this.diagnostics.isEnabled(code, span)) {
                return false;
            }
            if (this.reports < ModelProviders.MAX_FORWARDED) {
                this.reports++;
                return true;
            }
            if (!this.limitReported) {
                ModelReports.limit(this.diagnostics, span, this.sourceName, ModelProviders.MAX_FORWARDED,
                        "diagnostics", null);
                this.limitReported = true;
            }
            return false;
        }
    }
}
