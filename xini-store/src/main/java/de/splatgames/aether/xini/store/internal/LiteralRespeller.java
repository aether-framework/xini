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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralStyle;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.profile.LexicalRules;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Respells typed values while preserving a compatible prior literal style.
 *
 * <p>Every candidate is parsed again with the supplied language and inferred before it is returned. Failed parse
 * diagnostics and inference findings are discarded rather than rendered because a candidate can contain a secret.
 * Composite rendering and content comparison are iterative and poll cancellation every 1,024 values.
 *
 * <p>The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LiteralRespeller {

    /**
     * Number of composite values between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Maximum candidate count including the canonical fallback.
     */
    private static final int MAX_CANDIDATES = 3;

    /**
     * Maximum INI candidate count: a kept quantity or size in and out of the old quotes, the value's text in the old
     * quotes, and the canonical fallback.
     *
     * @since 0.2.0
     */
    private static final int MAX_INI_CANDIDATES = 4;

    /**
     * Prevents construction of the stateless namespace.
     */
    private LiteralRespeller() {
        throw new AssertionError("no instances");
    }

    /**
     * Respells a value without declaration context or a cancellation request.
     *
     * @param oldLiteral prior complete value-node text, or {@code null}
     * @param value requested typed value, possibly secret
     * @param language language level, INI profile and parser used by the self-check
     * @return the first checked spelling or an unrepresentable result
     * @throws NullPointerException if {@code value} or {@code language} is {@code null}
     */
    @NotNull
    public static Spelling respell(@Nullable final CharSequence oldLiteral, @NotNull final XiniValue value,
                                   @NotNull final XiniLanguage language) {
        return respell(oldLiteral, value, language, null, TypeResolver.NONE, Cancellation.NONE);
    }

    /**
     * Respells a value and verifies optional declared-type conformance.
     *
     * @param oldLiteral prior complete value-node text, or {@code null}
     * @param value requested typed value, possibly secret
     * @param language language level, INI profile and parser used by the self-check
     * @param declaredType declared key type, or {@code null}
     * @param types named-type resolver used for declaration conformance
     * @param cancellation cooperative cancellation token
     * @return the first checked spelling or an unrepresentable result
     * @throws NullPointerException if a required argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Spelling respell(@Nullable final CharSequence oldLiteral, @NotNull final XiniValue value,
                                   @NotNull final XiniLanguage language, @Nullable final XiniType declaredType,
                                   @NotNull final TypeResolver types, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final XiniValue revealed = SecretValues.unmask(value);
        if (revealed instanceof XiniValue.Script || revealed instanceof XiniValue.Typed
                || revealed instanceof XiniValue.Struct) {
            return unrepresentable();
        }
        final String old = oldLiteral == null ? null : oldLiteral.toString();
        final WalkCounter counter = new WalkCounter(cancellation);
        final List<Candidate> candidates = language.level() == XiniLevel.INI
                ? iniCandidates(old, revealed, language.options().profile().lexicalRules())
                : xiniCandidates(old, revealed, counter);
        for (final Candidate candidate : candidates) {
            if (selfCheck(candidate.text(), revealed, language, declaredType, types, counter)) {
                return new Spelling(candidate.style(), candidate.text());
            }
        }
        return unrepresentable();
    }

    /**
     * Builds INI candidates from text, a unit literal or a canonical scalar literal.
     *
     * <p>A quantity or a size keeps the units and the digit groups of the old literal, which is read without its
     * enclosing quotes, unless it names units of its own, first in the old quotes and then without them, since a
     * quoted text need not read as a quantity or a size. Its own text stays a candidate after them, so a kept spelling
     * that does not read back still leaves a fallback. The rule is the one of a XINI-level file, as
     * {@link #styledCount(String, UnitLiterals, BigInteger)} states it.
     *
     * @param old prior literal
     * @param value requested value
     * @param rules active profile rules
     * @return at most four distinct candidates
     */
    @NotNull
    private static List<Candidate> iniCandidates(@Nullable final String old, @NotNull final XiniValue value,
                                                 @NotNull final LexicalRules rules) {
        final String content;
        String kept = null;
        if (value instanceof XiniValue.Text text) {
            content = text.value();
        } else if (value instanceof XiniValue.Quantity quantity) {
            kept = old == null ? null : styledQuantity(unquoted(old), quantity.value());
            content = quantity.value().text();
        } else if (value instanceof XiniValue.Size size) {
            kept = old == null ? null : styledSize(unquoted(old), size);
            content = LiteralClassifier.print(value);
        } else {
            content = LiteralClassifier.print(value);
        }
        if (content == null || hasLineBreak(content)) {
            return List.of();
        }
        final List<Candidate> result = new ArrayList<>(MAX_INI_CANDIDATES);
        if (old != null) {
            final char oldQuote = enclosingQuote(old);
            if (kept != null && !hasLineBreak(kept)) {
                add(result, StringSpelling.ini(kept, rules, oldQuote), SpellingStyle.KEPT);
                add(result, StringSpelling.ini(kept, rules, '\0'), SpellingStyle.KEPT);
            }
            add(result, StringSpelling.ini(content, rules, oldQuote), SpellingStyle.KEPT);
        }
        add(result, StringSpelling.ini(content, rules, '\0'), SpellingStyle.CANONICAL);
        return List.copyOf(result);
    }

    /**
     * Tests whether text contains a line feed or a carriage return.
     *
     * @param text the text
     * @return whether a line break occurs
     * @since 0.2.0
     */
    private static boolean hasLineBreak(@NotNull final String text) {
        return text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
    }

    /**
     * Builds XINI old-style, widened and canonical candidates.
     *
     * @param old prior literal
     * @param value requested value
     * @param counter cancellation counter
     * @return at most three distinct candidates
     */
    @NotNull
    private static List<Candidate> xiniCandidates(@Nullable final String old, @NotNull final XiniValue value,
                                                  @NotNull final WalkCounter counter) {
        final List<Candidate> result = new ArrayList<>(MAX_CANDIDATES);
        if (old != null && !old.startsWith("${")) {
            addOldCandidates(result, old, value, counter);
        }
        add(result, canonical(value, counter), SpellingStyle.CANONICAL);
        return List.copyOf(result);
    }

    /**
     * Adds old-style and documented widened candidates.
     *
     * @param result destination candidate list
     * @param old prior literal
     * @param value requested value
     * @param counter cancellation counter
     */
    private static void addOldCandidates(@NotNull final List<Candidate> result, @NotNull final String old,
                                         @NotNull final XiniValue value, @NotNull final WalkCounter counter) {
        if (old.startsWith("\"\"\"") && value instanceof XiniValue.Text text) {
            add(result, StringSpelling.textBlock(text.value(), closingIndentation(old, "\"\"\""),
                    lineEnding(old), false), SpellingStyle.KEPT);
            return;
        }
        if (old.startsWith("'''") && value instanceof XiniValue.Text text) {
            add(result, StringSpelling.textBlock(text.value(), closingIndentation(old, "'''"),
                    lineEnding(old), true), SpellingStyle.KEPT);
            return;
        }
        if (old.startsWith("\"") && value instanceof XiniValue.Text text) {
            add(result, StringSpelling.quoted(text.value()), SpellingStyle.KEPT);
            return;
        }
        if (old.startsWith("'") && value instanceof XiniValue.Text text) {
            add(result, StringSpelling.raw(text.value()), SpellingStyle.KEPT);
            return;
        }
        if (old.startsWith("[") && value instanceof final XiniValue.ListValue list) {
            add(result, styledComposite(list, old, counter), SpellingStyle.KEPT);
            add(result, oldComposite(value, old, counter, null), SpellingStyle.KEPT);
            return;
        }
        if (old.startsWith("{") && value instanceof XiniValue.MapValue) {
            add(result, styledComposite(value, old, counter), SpellingStyle.KEPT);
            add(result, oldComposite(value, old, counter, null), SpellingStyle.KEPT);
            return;
        }
        final LiteralStyle style = LiteralClassifier.classify(old).style();
        switch (value) {
            case XiniValue.Int integer -> {
                if (style.form() == LiteralStyle.Form.INTEGER) {
                    add(result, styledInteger(integer, style, style.suffix()), SpellingStyle.KEPT);
                    if (style.suffix() == LiteralStyle.NO_SUFFIX) {
                        add(result, styledInteger(integer, style, 'L'), SpellingStyle.KEPT);
                    }
                }
            }
            case XiniValue.Real real -> {
                if (style.form() == LiteralStyle.Form.FLOAT) {
                    add(result, styledReal(real, old, style, style.suffix()), SpellingStyle.KEPT);
                    if (style.suffix() == LiteralStyle.NO_SUFFIX && real.type().equals(XiniType.FLOAT)) {
                        add(result, styledReal(real, old, style, 'F'), SpellingStyle.KEPT);
                    }
                }
            }
            case XiniValue.Decimal decimal ->
                    add(result, DecimalText.exact(decimal.value()), SpellingStyle.KEPT);
            case XiniValue.Bool bool ->
                    add(result, Boolean.toString(bool.value()), SpellingStyle.KEPT);
            case XiniValue.DurationValue duration -> add(result, styledCount(old, UnitLiterals.DURATION,
                    durationNanos(duration.value())), SpellingStyle.KEPT);
            case XiniValue.Size size -> add(result, styledSize(old, size), SpellingStyle.KEPT);
            case XiniValue.Quantity quantity -> add(result, styledQuantity(old, quantity.value()),
                    SpellingStyle.KEPT);
            case XiniValue.PeriodValue period -> {
                if (style.form() == LiteralStyle.Form.PERIOD) {
                    add(result, LiteralClassifier.print(period), SpellingStyle.KEPT);
                }
            }
            case XiniValue.Temporal temporal -> {
                if (sameTemporalForm(style.form(), temporal)) {
                    add(result, styledTemporal(temporal, style), SpellingStyle.KEPT);
                }
            }
            case XiniValue.Text text -> {
                if (!LiteralClassifier.REDACTED.equals(text.value())) {
                    // The bare placeholder of a redacted export never loads, so a real string is quoted instead.
                    add(result, text.value(), SpellingStyle.KEPT);
                }
            }
            case XiniValue.ListValue ignored -> {
                // A non-list old form has no list-style candidate.
            }
            case XiniValue.MapValue ignored -> {
                // A non-map old form has no map-style candidate.
            }
            case XiniValue.Struct ignored -> {
                // Rejected before candidate construction.
            }
            case XiniValue.Typed ignored -> {
                // Rejected before candidate construction.
            }
            case XiniValue.Script ignored -> {
                // Rejected before candidate construction.
            }
            case XiniValue.Secret ignored -> {
                // The top-level secret was unwrapped before candidate construction.
            }
        }
    }

    /**
     * Prints a quantity in the style of an old unit literal, unless the quantity names units of its own.
     *
     * @param old prior literal
     * @param quantity requested quantity
     * @return old-style literal, or {@code null} when the quantity names other units than the old literal, or when
     *         {@link #styledCount(String, UnitLiterals, BigInteger)} finds no style to keep
     * @since 0.2.0
     */
    @Nullable
    private static String styledQuantity(@NotNull final String old, @NotNull final XiniQuantity quantity) {
        return ownUnitsAllow(old, quantity.writtenUnits())
                ? styledCount(old, UnitLiterals.of(quantity.type()), quantity.toBigInteger()) : null;
    }

    /**
     * Prints a size in the style of an old unit literal, unless the size names units of its own.
     *
     * @param old prior literal
     * @param size requested size
     * @return old-style literal, or {@code null} when the size names other units than the old literal, or when
     *         {@link #styledCount(String, UnitLiterals, BigInteger)} finds no style to keep
     * @since 0.2.0
     */
    @Nullable
    private static String styledSize(@NotNull final String old, @NotNull final XiniValue.Size size) {
        return ownUnitsAllow(old, writtenUnits(size.sourceText()))
                ? styledCount(old, UnitLiterals.SIZE, size.bytes()) : null;
    }

    /**
     * Tests whether the units a requested value names leave room for the units of the old literal.
     *
     * <p>A value that names no units, because it was made from a count or a record, takes the units of the literal it
     * replaces; a value that names the old literal's units does too. A value that names other units keeps them.
     *
     * @param old prior literal
     * @param own units the requested value was created or read with, empty when none
     * @return whether the old literal's units may be used
     * @since 0.2.0
     */
    private static boolean ownUnitsAllow(@NotNull final String old, @NotNull final List<String> own) {
        return own.isEmpty() || own.equals(writtenUnits(old));
    }

    /**
     * Reads the unit names of a unit literal.
     *
     * @param literal a literal, or {@code null}
     * @return the unit names in written order, empty when the text is no unit literal
     * @since 0.2.0
     */
    @NotNull
    private static List<String> writtenUnits(@Nullable final String literal) {
        final UnitLiteralShape shape = literal == null ? null : UnitLiteralShape.split(literal);
        if (shape == null) {
            return List.of();
        }
        final List<String> units = new ArrayList<>(shape.size());
        for (int index = 0; index < shape.size(); index++) {
            units.add(shape.unit(index));
        }
        return units;
    }

    /**
     * Prints a count in the style of an old unit literal.
     *
     * <p>A duration keeps the unit of an old literal with one amount when that unit divides the count, also when the
     * old amount had a fraction; otherwise, and for an old compound literal, the canonical unit is used. A size or a
     * quantity is printed as {@link UnitLiterals#printLike(BigInteger, String)} prints it: in the old units with whole
     * amounts when they spell the count, else as one readable amount in the largest old unit, so {@code 1.5kg} set to
     * 2,500 grams becomes {@code 2.5kg}. An amount is readable when it is at least one in magnitude and a finite
     * decimal with at most three fraction digits, or with as many as the old literal had; an amount below one is
     * readable only when the old literal had an amount below one, so {@code 0.5kg} set to one gram becomes {@code
     * 0.001kg} while {@code 1kg} set to one gram does not.
     *
     * <p>Nothing of the old literal is kept when the count needs a unit the old literal does not have: the result is
     * {@code null} then, and the caller writes the value's own text. Regular groups of three digits in an old amount
     * are kept in the first amount of a result in the old units and never carried into another unit, so a value that
     * names a unit of its own is written the same whether the old literal was grouped or not.
     *
     * @param old prior literal
     * @param literals units of the requested value's type
     * @param count requested count in base units
     * @return old-style literal, or {@code null} when the old text is no literal in units of the type, or when the old
     *         units do not apply to the count
     */
    @Nullable
    private static String styledCount(@NotNull final String old, @NotNull final UnitLiterals literals,
                                      @NotNull final BigInteger count) {
        final UnitLiteralShape shape = UnitLiteralShape.split(old);
        if (shape == null) {
            return null;
        }
        final List<String> units = new ArrayList<>(shape.size());
        boolean grouped = false;
        for (int index = 0; index < shape.size(); index++) {
            if (literals.factor(shape.unit(index)) == null) {
                return null;
            }
            units.add(shape.unit(index));
            grouped |= isGroupedByThree(shape.amount(index));
        }
        final String kept;
        if (literals.type().equals(XiniType.DURATION)) {
            if (units.size() != 1) {
                return null;
            }
            kept = literals.print(count, units.getFirst());
        } else {
            final String printed = literals.printLike(count, old);
            kept = units.containsAll(writtenUnits(printed)) ? printed : null;
        }
        if (!grouped || kept == null) {
            return kept;
        }
        final String printed = kept;
        final int start = printed.startsWith("-") ? 1 : 0;
        int end = start;
        while (end < printed.length() && printed.charAt(end) >= '0' && printed.charAt(end) <= '9') {
            end++;
        }
        return printed.substring(0, start) + groupDigits(printed.substring(start, end), 3) + printed.substring(end);
    }

    /**
     * Tests whether the integer part of an amount is written in regular groups of three digits.
     *
     * @param amount unsigned amount, possibly with separators and a fraction
     * @return whether there is a separator, the first group has one to three digits and every other exactly three
     */
    private static boolean isGroupedByThree(@NotNull final String amount) {
        final int point = amount.indexOf('.');
        final int end = point < 0 ? amount.length() : point;
        int group = 0;
        boolean first = true;
        for (int index = 0; index < end; index++) {
            if (amount.charAt(index) != '_') {
                group++;
                continue;
            }
            if (first ? group == 0 || group > 3 : group != 3) {
                return false;
            }
            first = false;
            group = 0;
        }
        return !first && group == 3;
    }

    /**
     * Returns a canonical scalar or iteratively rendered composite.
     *
     * @param value requested value
     * @param counter cancellation counter
     * @return canonical literal, or {@code null} when unsupported or excessive
     */
    @Nullable
    private static String canonical(@NotNull final XiniValue value, @NotNull final WalkCounter counter) {
        final XiniValue revealed = SecretValues.unmask(value);
        if (revealed instanceof XiniValue.ListValue || revealed instanceof XiniValue.MapValue) {
            return canonicalComposite(revealed, counter);
        }
        return canonicalScalar(revealed);
    }

    /**
     * Spells a list or a map whose quantities and sizes follow the unit rule of a single literal.
     *
     * <p>Each direct element of a list is spelled against the old element at the same position, and each direct value
     * of a map against the old value of the same key: as for a single literal, it keeps the old units and digit
     * groups while they give whole amounts or a readable amount, and an element that names a unit of its own keeps
     * that unit. This holds for a list or a map on one line and over several lines, with and without a trailing
     * comma, and for sizes as for quantities.
     *
     * <p>The limits: an element without an old counterpart, an element of a list or map nested in this one, and
     * every element when the old text cannot be split into elements, because it holds a comment or a text block, or
     * when one of its elements is no literal in units of the type, as in a malformed list, is written in its own
     * text, which is the canonical one for a value made from a count. The layout is the one
     * {@link #oldComposite(XiniValue, String, WalkCounter, OldElements)} keeps and no more: an old literal on one
     * line is written on one line with normalised spacing, one blank after each comma, none inside the brackets of a
     * list and one inside the braces of a map that has an entry, with canonical map keys and without a trailing comma.
     *
     * @param value requested list or map
     * @param old prior literal, which starts with the opening bracket of the same kind
     * @param counter cancellation counter
     * @return the literal, or {@code null} when no direct element is a quantity or a size, the old text cannot be
     *         split or holds an element in no unit of the type, or an element is unsupported
     * @since 0.2.0
     */
    @Nullable
    private static String styledComposite(@NotNull final XiniValue value, @NotNull final String old,
                                          @NotNull final WalkCounter counter) {
        final UnitLiterals literals = elementUnits(value, counter);
        if (literals == null) {
            return null;
        }
        final OldElements olds = OldElements.read(old, value instanceof XiniValue.ListValue);
        return olds == null || !olds.areLiteralsOf(literals) ? null : oldComposite(value, old, counter, olds);
    }

    /**
     * Returns the units of the first direct element of a list, or direct value of a map, that is a quantity or a size.
     *
     * @param value requested list or map
     * @param counter cancellation counter
     * @return the units the unit rule applies with, or {@code null} when no direct element has a unit
     * @since 0.2.0
     */
    @Nullable
    private static UnitLiterals elementUnits(@NotNull final XiniValue value, @NotNull final WalkCounter counter) {
        final Iterable<? extends XiniValue> elements = value instanceof final XiniValue.ListValue list
                ? list.elements() : ((XiniValue.MapValue) value).entries().values();
        for (final XiniValue element : elements) {
            counter.step();
            final XiniValue revealed = SecretValues.unmask(element);
            if (revealed instanceof final XiniValue.Quantity quantity) {
                return UnitLiterals.of(quantity.type());
            }
            if (revealed instanceof XiniValue.Size) {
                return UnitLiterals.SIZE;
            }
        }
        return null;
    }

    /**
     * Spells one direct element of a list or map, against its old element when there is one.
     *
     * @param value requested element
     * @param old the old element text, or {@code null} when the element has no old counterpart or the unit rule is
     *            not applied
     * @param counter cancellation counter
     * @return a quantity or size in the style of its old element where that applies, else the canonical literal, or
     *         {@code null} when the element is unsupported
     * @since 0.2.0
     */
    @Nullable
    private static String element(@NotNull final XiniValue value, @Nullable final String old,
                                  @NotNull final WalkCounter counter) {
        if (old != null) {
            final XiniValue revealed = SecretValues.unmask(value);
            final String kept;
            if (revealed instanceof final XiniValue.Quantity quantity) {
                kept = styledQuantity(old, quantity.value());
            } else if (revealed instanceof final XiniValue.Size size) {
                kept = styledSize(old, size);
            } else {
                kept = null;
            }
            if (kept != null) {
                return kept;
            }
        }
        return canonical(value, counter);
    }

    /**
     * Returns one canonical non-composite literal.
     *
     * @param value requested scalar
     * @return literal, or {@code null} for an unsupported carrier
     */
    @Nullable
    private static String canonicalScalar(@NotNull final XiniValue value) {
        final String printed = LiteralClassifier.print(value);
        if (printed != null) {
            return printed;
        }
        return switch (value) {
            case XiniValue.Decimal decimal -> DecimalText.exact(decimal.value());
            case XiniValue.Text text -> StringSpelling.quoted(text.value());
            case XiniValue.Quantity quantity -> quantity.value().text();
            case XiniValue.Bool ignored -> null;
            case XiniValue.Int ignored -> null;
            case XiniValue.Real ignored -> null;
            case XiniValue.DurationValue ignored -> null;
            case XiniValue.PeriodValue ignored -> null;
            case XiniValue.Size ignored -> null;
            case XiniValue.Temporal ignored -> null;
            case XiniValue.ListValue ignored -> null;
            case XiniValue.MapValue ignored -> null;
            case XiniValue.Struct ignored -> null;
            case XiniValue.Typed ignored -> null;
            case XiniValue.Script ignored -> null;
            case XiniValue.Secret ignored -> null;
        };
    }

    /**
     * Renders nested composites on one line with an explicit task stack.
     *
     * @param root list or map root
     * @param counter cancellation counter
     * @return canonical composite literal, or {@code null} when an element is unsupported
     */
    @Nullable
    private static String canonicalComposite(@NotNull final XiniValue root, @NotNull final WalkCounter counter) {
        final Deque<RenderFrame> frames = new ArrayDeque<>();
        final Parts parts = new Parts();
        XiniValue current = root;
        while (true) {
            counter.step();
            final XiniValue revealed = SecretValues.unmask(current);
            if (revealed instanceof XiniValue.ListValue list) {
                if (!parts.add("[")) {
                    return null;
                }
                final ListFrame frame = new ListFrame(list.elements());
                if (frame.hasNext()) {
                    frames.push(frame);
                    current = frame.next();
                    continue;
                }
                if (!parts.add("]")) {
                    return null;
                }
            } else if (revealed instanceof XiniValue.MapValue map) {
                if (!parts.add(map.entries().isEmpty() ? "{" : "{ ")) {
                    return null;
                }
                final MapFrame frame = new MapFrame(map.entries().entrySet().iterator());
                if (frame.hasNext()) {
                    frames.push(frame);
                    final Map.Entry<String, XiniValue> entry = frame.next();
                    if (!addMapKey(parts, entry.getKey())) {
                        return null;
                    }
                    current = entry.getValue();
                    continue;
                }
                if (!parts.add("}")) {
                    return null;
                }
            } else {
                final String scalar = canonicalScalar(revealed);
                if (scalar == null || !parts.add(scalar)) {
                    return null;
                }
            }

            boolean advanced = false;
            while (!frames.isEmpty()) {
                counter.step();
                final RenderFrame frame = frames.peek();
                if (frame instanceof final ListFrame listFrame) {
                    if (listFrame.hasNext()) {
                        if (!parts.add(", ")) {
                            return null;
                        }
                        current = listFrame.next();
                        advanced = true;
                        break;
                    }
                    frames.pop();
                    if (!parts.add("]")) {
                        return null;
                    }
                } else {
                    final MapFrame mapFrame = (MapFrame) frame;
                    if (mapFrame.hasNext()) {
                        final Map.Entry<String, XiniValue> entry = mapFrame.next();
                        if (!parts.add(", ") || !addMapKey(parts, entry.getKey())) {
                            return null;
                        }
                        current = entry.getValue();
                        advanced = true;
                        break;
                    }
                    frames.pop();
                    if (!parts.add(" }")) {
                        return null;
                    }
                }
            }
            if (!advanced) {
                return parts.join();
            }
        }
    }

    /**
     * Adds one canonical map key and its delimiter after charging both pieces.
     *
     * @param parts output collector
     * @param key decoded map key
     * @return whether both pieces are representable
     */
    private static boolean addMapKey(@NotNull final Parts parts, @NotNull final String key) {
        final String rendered = canonicalKey(key);
        return rendered != null && parts.add(rendered) && parts.add(" = ");
    }

    /**
     * Renders a list or map with the prior one-line or multiline layout.
     *
     * <p>Of an old literal on one line only that it is on one line is kept: the spacing is the canonical one and a
     * trailing comma is dropped. Of an old literal over several lines the line ending, the indentation of the first
     * element and of the closing bracket and a trailing comma are kept, with one element on each line; comments and
     * blank lines inside it are not.
     *
     * @param value requested composite
     * @param old prior composite literal
     * @param counter cancellation counter
     * @param olds the old elements that direct quantities and sizes are spelled against, or {@code null} to spell
     *             every element canonically
     * @return complete composite spelling, or {@code null} for an unsupported element
     */
    @Nullable
    private static String oldComposite(@NotNull final XiniValue value, @NotNull final String old,
                                       @NotNull final WalkCounter counter, @Nullable final OldElements olds) {
        if (!hasLineBreak(old)) {
            return olds == null ? canonicalComposite(value, counter) : oneLine(value, olds, counter);
        }
        final String ending = lineEnding(old);
        final String elementIndent = firstElementIndentation(old);
        final char closer = value instanceof XiniValue.ListValue ? ']' : '}';
        final String closerIndent = closingIndentation(old, Character.toString(closer));
        final boolean trailing = hasTrailingComma(old, closer);
        final Parts parts = new Parts();
        if (!parts.add(value instanceof XiniValue.ListValue ? "[" : "{") || !parts.add(ending)) {
            return null;
        }
        if (value instanceof XiniValue.ListValue list) {
            for (int index = 0; index < list.elements().size(); index++) {
                counter.step();
                final String element = element(list.elements().get(index),
                        olds == null ? null : olds.at(index), counter);
                if (element == null || !parts.add(elementIndent) || !parts.add(element)
                        || ((index + 1 < list.elements().size() || trailing) && !parts.add(","))
                        || !parts.add(ending)) {
                    return null;
                }
            }
        } else {
            final XiniValue.MapValue map = (XiniValue.MapValue) value;
            int index = 0;
            for (final Map.Entry<String, XiniValue> entry : map.entries().entrySet()) {
                counter.step();
                final String key = canonicalKey(entry.getKey());
                final String element = element(entry.getValue(),
                        olds == null ? null : olds.of(entry.getKey()), counter);
                if (key == null || element == null || !parts.add(elementIndent) || !parts.add(key)
                        || !parts.add(" = ") || !parts.add(element)
                        || ((index + 1 < map.entries().size() || trailing) && !parts.add(","))
                        || !parts.add(ending)) {
                    return null;
                }
                index++;
            }
        }
        if (!parts.add(closerIndent) || !parts.add(Character.toString(closer))) {
            return null;
        }
        return parts.join();
    }

    /**
     * Renders a list or map on one line, each direct element against its old element.
     *
     * @param value requested composite
     * @param olds the old elements
     * @param counter cancellation counter
     * @return the literal in the formatter's spacing, or {@code null} for an unsupported element
     * @since 0.2.0
     */
    @Nullable
    private static String oneLine(@NotNull final XiniValue value, @NotNull final OldElements olds,
                                  @NotNull final WalkCounter counter) {
        final Parts parts = new Parts();
        final boolean isList = value instanceof XiniValue.ListValue;
        final boolean padded = value instanceof final XiniValue.MapValue map && !map.entries().isEmpty();
        if (!parts.add(isList ? "[" : padded ? "{ " : "{")) {
            return null;
        }
        int index = 0;
        if (value instanceof final XiniValue.ListValue list) {
            for (final XiniValue item : list.elements()) {
                counter.step();
                final String element = element(item, olds.at(index), counter);
                if (element == null || (index > 0 && !parts.add(", ")) || !parts.add(element)) {
                    return null;
                }
                index++;
            }
        } else {
            for (final Map.Entry<String, XiniValue> entry : ((XiniValue.MapValue) value).entries().entrySet()) {
                counter.step();
                final String element = element(entry.getValue(), olds.of(entry.getKey()), counter);
                if (element == null || (index > 0 && !parts.add(", ")) || !addMapKey(parts, entry.getKey())
                        || !parts.add(element)) {
                    return null;
                }
                index++;
            }
        }
        return parts.add(isList ? "]" : padded ? " }" : "}") ? parts.join() : null;
    }

    /**
     * Writes a map key as a bare identifier or quoted string.
     *
     * @param key decoded map key
     * @return key literal, or {@code null} when text is not writable
     */
    @Nullable
    private static String canonicalKey(@NotNull final String key) {
        return PathSegment.isIdentifier(key) ? key : StringSpelling.quoted(key);
    }

    /**
     * Formats an integer with one observed radix, width, grouping and suffix.
     *
     * @param value requested integer
     * @param style observed style
     * @param suffix selected suffix
     * @return old-style candidate
     */
    @NotNull
    private static String styledInteger(@NotNull final XiniValue.Int value, @NotNull final LiteralStyle style,
                                        final char suffix) {
        final boolean negative = value.value().signum() < 0;
        String digits = value.value().abs().toString(style.radix());
        if (style.radix() == 16 && (style.digitCase() == LiteralStyle.LetterCase.UPPER
                || style.digitCase() == LiteralStyle.LetterCase.MIXED)) {
            digits = digits.toUpperCase(java.util.Locale.ROOT);
        }
        if ((style.radix() == 2 || style.radix() == 16) && digits.length() < style.digitCount()) {
            digits = "0".repeat(style.digitCount() - digits.length()) + digits;
        }
        if (style.hasSeparators() && style.groupSize() > 0) {
            digits = groupDigits(digits, style.groupSize());
        }
        final String sign = negative ? "-" : style.hasPlusSign() ? "+" : "";
        final String prefix = switch (style.radix()) {
            case 2 -> "0b";
            case 8 -> "0o";
            case 16 -> "0x";
            default -> "";
        };
        return sign + prefix + digits + (suffix == LiteralStyle.NO_SUFFIX ? "" : Character.toString(suffix));
    }

    /**
     * Formats a real while retaining exponent, grouping, sign and suffix preferences.
     *
     * @param value requested real
     * @param old prior literal
     * @param style observed style
     * @param suffix selected suffix
     * @return old-style candidate
     */
    @NotNull
    private static String styledReal(@NotNull final XiniValue.Real value, @NotNull final String old,
                                     @NotNull final LiteralStyle style, final char suffix) {
        String result = value.type().equals(XiniType.FLOAT)
                ? Float.toString((float) value.value()) : Double.toString(value.value());
        if (!style.hasExponent() && exponentIndex(result) >= 0) {
            result = new BigDecimal(result).toPlainString();
            if (style.hasFraction() && result.indexOf('.') < 0) {
                result += ".0";
            }
        } else if (style.hasExponent() && exponentIndex(result) < 0 && Double.isFinite(value.value())) {
            result = scientific(result);
        }
        final int exponent = exponentIndex(result);
        if (exponent >= 0) {
            final char letter = old.indexOf('e') >= 0 ? 'e' : 'E';
            result = result.substring(0, exponent) + letter + result.substring(exponent + 1);
        }
        if (style.hasSeparators() && style.groupSize() > 0) {
            result = groupRealInteger(result, style.groupSize());
        }
        if (style.hasPlusSign() && !result.startsWith("-") && !result.startsWith("+")) {
            result = '+' + result;
        }
        return result + (suffix == LiteralStyle.NO_SUFFIX ? "" : Character.toString(suffix));
    }

    /**
     * Writes a finite decimal spelling in normalized scientific notation.
     *
     * @param text finite decimal text
     * @return one digit before the point and an exponent
     */
    @NotNull
    private static String scientific(@NotNull final String text) {
        final BigDecimal decimal = new BigDecimal(text).stripTrailingZeros();
        if (decimal.signum() == 0) {
            return "0E0";
        }
        final String digits = decimal.unscaledValue().abs().toString();
        final int exponent = digits.length() - decimal.scale() - 1;
        final String magnitude = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
        return (decimal.signum() < 0 ? "-" : "") + magnitude + 'E' + exponent;
    }

    /**
     * Groups the integer part of one real spelling from the right.
     *
     * @param text real spelling without suffix
     * @param size positive group size
     * @return grouped spelling
     */
    @NotNull
    private static String groupRealInteger(@NotNull final String text, final int size) {
        int start = text.startsWith("-") || text.startsWith("+") ? 1 : 0;
        int end = text.indexOf('.', start);
        if (end < 0) {
            final int exponent = exponentIndex(text);
            end = exponent < 0 ? text.length() : exponent;
        }
        if (end - start <= size || !allDigits(text, start, end)) {
            return text;
        }
        return text.substring(0, start) + groupDigits(text.substring(start, end), size) + text.substring(end);
    }

    /**
     * Groups an unsigned digit sequence from its right edge.
     *
     * @param digits digit sequence
     * @param size positive group width
     * @return grouped digits
     */
    @NotNull
    private static String groupDigits(@NotNull final String digits, final int size) {
        final int first = digits.length() % size == 0 ? size : digits.length() % size;
        final StringBuilder result = new StringBuilder(digits.length() + digits.length() / size);
        result.append(digits, 0, first);
        for (int offset = first; offset < digits.length(); offset += size) {
            result.append('_').append(digits, offset, offset + size);
        }
        return result.toString();
    }

    /**
     * Tests whether a range holds ASCII decimal digits only.
     *
     * @param text complete text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether every character is a digit
     */
    private static boolean allDigits(@NotNull final String text, final int start, final int end) {
        for (int index = start; index < end; index++) {
            if (text.charAt(index) < '0' || text.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds an exponent letter.
     *
     * @param text candidate numeric text
     * @return letter index, or negative one
     */
    private static int exponentIndex(@NotNull final String text) {
        final int upper = text.indexOf('E');
        return upper >= 0 ? upper : text.indexOf('e');
    }

    /**
     * Tests temporal carrier and observed grammar form correspondence.
     *
     * @param form observed form
     * @param temporal requested temporal value
     * @return whether forms match
     */
    private static boolean sameTemporalForm(@NotNull final LiteralStyle.Form form,
                                            @NotNull final XiniValue.Temporal temporal) {
        return switch (form) {
            case DATE -> temporal.type().equals(XiniType.DATE);
            case TIME -> temporal.type().equals(XiniType.TIME);
            case DATETIME -> temporal.type().equals(XiniType.DATETIME);
            case OFFSET_DATETIME -> temporal.type().equals(XiniType.OFFSET_DATETIME);
            default -> false;
        };
    }

    /**
     * Retains explicit seconds when the prior temporal spelling had them.
     *
     * @param temporal requested temporal
     * @param style prior style
     * @return printed temporal spelling
     */
    @Nullable
    private static String styledTemporal(@NotNull final XiniValue.Temporal temporal,
                                         @NotNull final LiteralStyle style) {
        final String printed = LiteralClassifier.print(temporal);
        if (printed == null || !style.hasSeconds()) {
            return printed;
        }
        final TemporalAccessor value = temporal.value();
        if (value instanceof LocalTime time && time.getSecond() == 0 && time.getNano() == 0) {
            return printed + ":00";
        }
        if (value instanceof LocalDateTime dateTime && dateTime.getSecond() == 0 && dateTime.getNano() == 0) {
            return printed + ":00";
        }
        if (value instanceof OffsetDateTime dateTime && dateTime.getSecond() == 0 && dateTime.getNano() == 0) {
            return dateTime.toLocalDateTime() + ":00" + dateTime.getOffset();
        }
        return printed;
    }

    /**
     * Checks one candidate through syntax, inference, optional conformance and content equality.
     *
     * <p>At INI level a requested text value is read through the profile's string rule rather than typed inference.
     * At XINI level a candidate that untyped inference rejects, such as a list of unit literals, is inferred again
     * with the declared type, which is the only context that makes its elements quantities.
     *
     * @param candidate candidate literal
     * @param desired requested unmasked value
     * @param language parser language
     * @param declaredType optional declared type
     * @param types named-type resolver
     * @param counter cancellation counter
     * @return whether the candidate reads back exactly
     */
    private static boolean selfCheck(@NotNull final String candidate, @NotNull final XiniValue desired,
                                     @NotNull final XiniLanguage language, @Nullable final XiniType declaredType,
                                     @NotNull final TypeResolver types, @NotNull final WalkCounter counter) {
        counter.check();
        if (!characterRule(candidate, language.level())) {
            return false;
        }
        final boolean ini = language.level() == XiniLevel.INI;
        // These profiles report every entry before the first section, so their literals are read inside one.
        final boolean sectioned = ini && language.options().profile() != XiniProfile.INI_1;
        final String prefix = (sectioned ? "[s]\n" : "") + (ini ? "k=" : "k = ");
        final String name = ini ? "respell.ini" : "respell.xini";
        final XiniParse parse = language.parse(SourceUnit.standalone(
                SourceText.of(name, prefix + candidate + '\n')), counter.cancellation());
        if (parse.diagnostics().size() != 0) {
            return false;
        }
        final FileView file = new FileView(parse.tree().root());
        final SectionView root = file.rootSection();
        if ((root == null) != sectioned || file.sections().size() != (sectioned ? 1 : 0)) {
            return false;
        }
        final List<EntryView> entries = (sectioned ? file.sections().getFirst() : root).entries();
        if (entries.size() != 1) {
            return false;
        }
        final EntryView entry = entries.getFirst();
        if (!"k".equals(XiniAnchors.nameOf(entry.syntax()))) {
            return false;
        }
        final ValueView view = entry.value();
        final XiniValue inferred;
        if (view == null) {
            if (!ini || !candidate.isEmpty()) {
                return false;
            }
            inferred = new XiniValue.Text("", XiniType.STRING, null);
        } else {
            final String parsedLiteral = parse.tree().text().substring(
                    view.syntax().range().start(), view.syntax().range().end());
            if (!parsedLiteral.equals(candidate)) {
                return false;
            }
            if (ini && desired instanceof XiniValue.Text && view instanceof PlainValueView plain) {
                final String content = plain.isQuoted() && language.options().profile().lexicalRules().stripQuotes()
                        ? plain.unquotedText() : parsedLiteral;
                inferred = new XiniValue.Text(content, XiniType.STRING, null);
            } else {
                final InferredValue inference = ValueInference.infer(view, counter.cancellation());
                if (inference.status() == InferredValue.Status.VALUE && inference.value() != null) {
                    inferred = inference.value();
                } else if (declaredType != null && !ini) {
                    // Unit-shaped elements of a list or map are no literals without the declared type: the untyped
                    // pass rejects them, the typed pass reads them as quantities and already conforms the result.
                    final InferredValue typed = ValueInference.infer(view, declaredType, counter.cancellation());
                    if (typed.status() != InferredValue.Status.VALUE || typed.value() == null) {
                        return false;
                    }
                    return contentEquals(desired, typed.value(), counter);
                } else {
                    return false;
                }
            }
        }
        final XiniValue compared;
        if (declaredType == null) {
            compared = inferred;
        } else {
            final Conformance conformance = LiteralClassifier.conform(
                    inferred, declaredType, types, counter.cancellation());
            if (conformance.conforms() && conformance.value() != null) {
                compared = conformance.value();
            } else if (desired instanceof XiniValue.Quantity && inferred instanceof XiniValue.Text) {
                final XiniConversion.Outcome conversion = SecretValues.convertLenient(inferred, declaredType);
                if (!(conversion instanceof final XiniConversion.Converted converted)
                        || !(converted.value() instanceof final XiniQuantity quantity)) {
                    return false;
                }
                compared = new XiniValue.Quantity(quantity, candidate);
            } else {
                return false;
            }
        }
        return contentEquals(desired, compared, counter);
    }

    /**
     * Enforces scalar Unicode and line-boundary rules before parsing.
     *
     * @param candidate candidate literal
     * @param level language level
     * @return whether the character shape is eligible
     */
    private static boolean characterRule(@NotNull final String candidate, @NotNull final XiniLevel level) {
        if (!StringSpelling.isWritable(candidate)) {
            return false;
        }
        final boolean multiline = candidate.startsWith("\"\"\"") || candidate.startsWith("'''")
                || candidate.startsWith("[") || candidate.startsWith("{");
        if (!multiline && (candidate.indexOf('\n') >= 0 || candidate.indexOf('\r') >= 0)) {
            return false;
        }
        if (level == XiniLevel.INI || candidate.startsWith("\"")) {
            return true;
        }
        for (int offset = 0; offset < candidate.length();) {
            final int codePoint = candidate.codePointAt(offset);
            if ((codePoint >= 0 && codePoint <= 8) || codePoint == 11 || codePoint == 12
                    || (codePoint >= 14 && codePoint <= 31) || codePoint == 127
                    || (codePoint >= 0x202A && codePoint <= 0x202E)
                    || (codePoint >= 0x2066 && codePoint <= 0x2069)) {
                return false;
            }
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Compares value content iteratively while ignoring source spelling and adaptability.
     *
     * @param desired requested value
     * @param actual inferred or conformed value
     * @param counter cancellation counter
     * @return whether semantic carriers agree
     */
    private static boolean contentEquals(@NotNull final XiniValue desired, @NotNull final XiniValue actual,
                                         @NotNull final WalkCounter counter) {
        final Deque<ComparisonTask> pending = new ArrayDeque<>();
        pending.push(new ValuePair(desired, actual));
        while (!pending.isEmpty()) {
            counter.step();
            final ComparisonTask task = pending.pop();
            if (task instanceof final ListComparison list) {
                if (list.hasNext()) {
                    pending.push(list);
                    pending.push(list.next());
                }
                continue;
            }
            if (task instanceof final MapComparison map) {
                if (map.hasNext()) {
                    pending.push(map);
                    final ValuePair pair = map.next();
                    if (!map.keysMatch()) {
                        return false;
                    }
                    pending.push(pair);
                }
                continue;
            }
            final ValuePair pair = (ValuePair) task;
            final XiniValue left = SecretValues.unmask(pair.left());
            final XiniValue right = SecretValues.unmask(pair.right());
            if (left instanceof XiniValue.Decimal decimal && !(right instanceof XiniValue.Decimal)) {
                if (decimalCompatible(decimal, right)) {
                    continue;
                }
                return false;
            }
            if (left.getClass() != right.getClass()) {
                return false;
            }
            switch (left) {
                case XiniValue.Bool bool -> {
                    if (bool.value() != ((XiniValue.Bool) right).value()) {
                        return false;
                    }
                }
                case XiniValue.Int integer -> {
                    final XiniValue.Int other = (XiniValue.Int) right;
                    if (!integer.value().equals(other.value()) || !integer.type().equals(other.type())) {
                        return false;
                    }
                }
                case XiniValue.Real real -> {
                    final XiniValue.Real other = (XiniValue.Real) right;
                    if (Double.compare(real.value(), other.value()) != 0 || !real.type().equals(other.type())) {
                        return false;
                    }
                }
                case XiniValue.Decimal decimal -> {
                    if (decimal.value().compareTo(((XiniValue.Decimal) right).value()) != 0) {
                        return false;
                    }
                }
                case XiniValue.Text text -> {
                    if (!text.value().equals(((XiniValue.Text) right).value())) {
                        return false;
                    }
                }
                case XiniValue.DurationValue duration -> {
                    if (!duration.value().equals(((XiniValue.DurationValue) right).value())) {
                        return false;
                    }
                }
                case XiniValue.PeriodValue period -> {
                    if (!period.value().equals(((XiniValue.PeriodValue) right).value())) {
                        return false;
                    }
                }
                case XiniValue.Size size -> {
                    if (!size.bytes().equals(((XiniValue.Size) right).bytes())) {
                        return false;
                    }
                }
                case XiniValue.Quantity quantity -> {
                    final XiniQuantity first = quantity.value();
                    final XiniQuantity second = ((XiniValue.Quantity) right).value();
                    if (!first.type().name().equals(second.type().name())
                            || !first.toBigInteger().equals(second.toBigInteger())) {
                        return false;
                    }
                }
                case XiniValue.Temporal temporal -> {
                    if (!temporal.value().equals(((XiniValue.Temporal) right).value())) {
                        return false;
                    }
                }
                case XiniValue.ListValue list -> {
                    final List<XiniValue> first = list.elements();
                    final List<XiniValue> second = ((XiniValue.ListValue) right).elements();
                    if (first.size() != second.size()) {
                        return false;
                    }
                    if (!first.isEmpty()) {
                        pending.push(new ListComparison(first, second));
                    }
                }
                case XiniValue.MapValue map -> {
                    final Map<String, XiniValue> first = map.entries();
                    final Map<String, XiniValue> second = ((XiniValue.MapValue) right).entries();
                    if (first.size() != second.size()) {
                        return false;
                    }
                    if (!first.isEmpty()) {
                        pending.push(new MapComparison(first.entrySet().iterator(), second.entrySet().iterator()));
                    }
                }
                case XiniValue.Struct ignored -> {
                    return false;
                }
                case XiniValue.Typed ignored -> {
                    return false;
                }
                case XiniValue.Script ignored -> {
                    return false;
                }
                case XiniValue.Secret ignored -> {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Compares a requested decimal with a decimal-looking inferred integer or real.
     *
     * @param desired requested decimal
     * @param actual inferred scalar
     * @return whether exact decimal magnitudes agree
     */
    private static boolean decimalCompatible(@NotNull final XiniValue.Decimal desired,
                                             @NotNull final XiniValue actual) {
        if (!(actual instanceof XiniValue.Int) && !(actual instanceof XiniValue.Real)) {
            return false;
        }
        try {
            return desired.value().compareTo(new BigDecimal(actual.text().replace("_", ""))) == 0;
        } catch (final NumberFormatException ignored) {
            return false;
        }
    }

    /**
     * Adds one non-null distinct candidate while preserving the three-candidate bound.
     *
     * @param result destination list
     * @param text candidate text, or {@code null}
     * @param style result category for a passing candidate
     */
    private static void add(@NotNull final List<Candidate> result, @Nullable final String text,
                            @NotNull final SpellingStyle style) {
        if (text == null || result.size() >= MAX_CANDIDATES) {
            return;
        }
        for (final Candidate existing : result) {
            if (existing.text().equals(text)) {
                return;
            }
        }
        result.add(new Candidate(text, style));
    }

    /**
     * Returns an unrepresentable spelling result.
     *
     * @return new payload-free result
     */
    @NotNull
    private static Spelling unrepresentable() {
        return new Spelling(SpellingStyle.UNREPRESENTABLE, null);
    }

    /**
     * Returns an old INI literal without its enclosing quote pair.
     *
     * @param old prior literal
     * @return the text between the quotes, or the literal itself when it has none
     * @since 0.2.0
     */
    @NotNull
    private static String unquoted(@NotNull final String old) {
        return enclosingQuote(old) == '\0' ? old : old.substring(1, old.length() - 1);
    }

    /**
     * Finds an equal enclosing INI quote pair.
     *
     * @param old prior literal
     * @return quote character, or NUL
     */
    private static char enclosingQuote(@NotNull final String old) {
        if (old.length() >= 2) {
            final char first = old.charAt(0);
            if ((first == '\'' || first == '"') && old.charAt(old.length() - 1) == first) {
                return first;
            }
        }
        return '\0';
    }

    /**
     * Finds the first source line terminator, defaulting to LF.
     *
     * @param text prior multiline literal
     * @return CRLF, lone CR or LF
     */
    @NotNull
    private static String lineEnding(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r') {
                return index + 1 < text.length() && text.charAt(index + 1) == '\n' ? "\r\n" : "\r";
            }
            if (character == '\n') {
                return "\n";
            }
        }
        return "\n";
    }

    /**
     * Finds indentation in front of the old closing delimiter.
     *
     * @param text prior literal
     * @param closer closing delimiter text
     * @return blanks and tabs before the closer, or empty text
     */
    @NotNull
    private static String closingIndentation(@NotNull final String text, @NotNull final String closer) {
        final int closing = text.lastIndexOf(closer);
        if (closing < 0) {
            return "";
        }
        int lineStart = closing;
        while (lineStart > 0 && text.charAt(lineStart - 1) != '\n' && text.charAt(lineStart - 1) != '\r') {
            lineStart--;
        }
        for (int index = lineStart; index < closing; index++) {
            if (text.charAt(index) != ' ' && text.charAt(index) != '\t') {
                return "";
            }
        }
        return text.substring(lineStart, closing);
    }

    /**
     * Finds indentation behind the first old line terminator.
     *
     * @param text prior multiline composite
     * @return old first-element indentation or four blanks
     */
    @NotNull
    private static String firstElementIndentation(@NotNull final String text) {
        int start = -1;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                start = index + 1;
                break;
            }
            if (text.charAt(index) == '\r') {
                start = index + 1 < text.length() && text.charAt(index + 1) == '\n' ? index + 2 : index + 1;
                break;
            }
        }
        if (start < 0) {
            return "    ";
        }
        int end = start;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return end == start ? "    " : text.substring(start, end);
    }

    /**
     * Reports whether the old final element carried a comma.
     *
     * @param text prior composite
     * @param closer closing delimiter
     * @return whether a comma precedes closer trivia
     */
    private static boolean hasTrailingComma(@NotNull final String text, final char closer) {
        int index = text.lastIndexOf(closer) - 1;
        while (index >= 0 && Character.isWhitespace(text.charAt(index))) {
            index--;
        }
        return index >= 0 && text.charAt(index) == ',';
    }

    /**
     * Converts a duration to exact nanoseconds.
     *
     * @param value duration payload
     * @return exact signed count
     */
    @NotNull
    private static BigInteger durationNanos(@NotNull final Duration value) {
        return BigInteger.valueOf(value.getSeconds()).multiply(BigInteger.valueOf(1_000_000_000L))
                .add(BigInteger.valueOf(value.getNano()));
    }

    /**
     * Carries one candidate and its successful result category.
     *
     * @param text exact literal candidate
     * @param style returned style when the candidate passes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Candidate(@NotNull String text, @NotNull SpellingStyle style) {

        /**
         * Returns style and length without rendering candidate text.
         *
         * @return bounded candidate description
         */
        @NotNull
        @Override
        public String toString() {
            return "Candidate[style=" + this.style + ", length=" + this.text.length() + ']';
        }
    }

    /**
     * Marks one bounded continuation frame for iterative composite rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface RenderFrame permits ListFrame, MapFrame {
    }

    /**
     * Retains the next element index of one list without copying its elements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ListFrame implements RenderFrame {

        /**
         * Original immutable elements.
         */
        @NotNull
        private final List<XiniValue> elements;

        /**
         * Index of the next element.
         */
        private int index;

        /**
         * Starts at the first element.
         *
         * @param elements original elements
         */
        private ListFrame(@NotNull final List<XiniValue> elements) {
            this.elements = elements;
        }

        /**
         * Reports whether another element remains.
         *
         * @return whether {@link #next()} is available
         */
        private boolean hasNext() {
            return this.index < this.elements.size();
        }

        /**
         * Returns and advances past one element.
         *
         * @return next element
         */
        @NotNull
        private XiniValue next() {
            return this.elements.get(this.index++);
        }
    }

    /**
     * Retains an insertion-ordered map iterator without copying its entries.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MapFrame implements RenderFrame {

        /**
         * Iterator over original map entries.
         */
        @NotNull
        private final Iterator<Map.Entry<String, XiniValue>> entries;

        /**
         * Stores one original entry iterator.
         *
         * @param entries original iterator
         */
        private MapFrame(@NotNull final Iterator<Map.Entry<String, XiniValue>> entries) {
            this.entries = entries;
        }

        /**
         * Reports whether another entry remains.
         *
         * @return whether {@link #next()} is available
         */
        private boolean hasNext() {
            return this.entries.hasNext();
        }

        /**
         * Returns and advances past one entry.
         *
         * @return next map entry
         */
        @NotNull
        private Map.Entry<String, XiniValue> next() {
            return this.entries.next();
        }
    }

    /**
     * Marks one work item for iterative semantic comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface ComparisonTask permits ValuePair, ListComparison, MapComparison {
    }

    /**
     * Holds one pair for iterative semantic comparison.
     *
     * @param left requested value
     * @param right read-back value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ValuePair(@NotNull XiniValue left, @NotNull XiniValue right) implements ComparisonTask {

        /**
         * Returns value kinds without rendering either value.
         *
         * @return bounded value-pair description
         */
        @NotNull
        @Override
        public String toString() {
            return "ValuePair[left=" + this.left.kind() + ", right=" + this.right.kind() + ']';
        }
    }

    /**
     * Advances through one equal-sized list pair without copying its elements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ListComparison implements ComparisonTask {

        /**
         * Requested elements.
         */
        @NotNull
        private final List<XiniValue> left;

        /**
         * Read-back elements.
         */
        @NotNull
        private final List<XiniValue> right;

        /**
         * Index of the next pair.
         */
        private int index;

        /**
         * Starts a synchronized list walk.
         *
         * @param left requested elements
         * @param right read-back elements
         */
        private ListComparison(@NotNull final List<XiniValue> left, @NotNull final List<XiniValue> right) {
            this.left = left;
            this.right = right;
        }

        /**
         * Reports whether another pair remains.
         *
         * @return whether {@link #next()} is available
         */
        private boolean hasNext() {
            return this.index < this.left.size();
        }

        /**
         * Returns and advances past one element pair.
         *
         * @return next pair
         */
        @NotNull
        private ValuePair next() {
            final ValuePair result = new ValuePair(this.left.get(this.index), this.right.get(this.index));
            this.index++;
            return result;
        }
    }

    /**
     * Advances through one equal-sized insertion-ordered map pair without copying entries.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MapComparison implements ComparisonTask {

        /**
         * Requested entry iterator.
         */
        @NotNull
        private final Iterator<Map.Entry<String, XiniValue>> left;

        /**
         * Read-back entry iterator.
         */
        @NotNull
        private final Iterator<Map.Entry<String, XiniValue>> right;

        /**
         * Whether the last pair had equal keys.
         */
        private boolean keysMatch = true;

        /**
         * Starts a synchronized map walk.
         *
         * @param left requested entries
         * @param right read-back entries
         */
        private MapComparison(@NotNull final Iterator<Map.Entry<String, XiniValue>> left,
                              @NotNull final Iterator<Map.Entry<String, XiniValue>> right) {
            this.left = left;
            this.right = right;
        }

        /**
         * Reports whether another entry pair remains.
         *
         * @return whether {@link #next()} is available
         */
        private boolean hasNext() {
            return this.left.hasNext();
        }

        /**
         * Returns and advances past one entry-value pair.
         *
         * @return next value pair
         */
        @NotNull
        private ValuePair next() {
            final Map.Entry<String, XiniValue> leftEntry = this.left.next();
            final Map.Entry<String, XiniValue> rightEntry = this.right.next();
            this.keysMatch = leftEntry.getKey().equals(rightEntry.getKey());
            return new ValuePair(leftEntry.getValue(), rightEntry.getValue());
        }

        /**
         * Reports whether the most recently advanced keys agree.
         *
         * @return key equality of the last pair
         */
        private boolean keysMatch() {
            return this.keysMatch;
        }
    }

    /**
     * The element texts of an old list literal, or the value texts of an old map literal by their written key.
     *
     * <p>The texts are only a hint for the units and digit groups of a new element: every candidate built from them is
     * parsed and compared with the requested value before it is written.
     *
     * @param elements the old list elements in order, empty for a map
     * @param values the old map values by key text as written, quotes included, empty for a list
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record OldElements(@NotNull List<String> elements, @NotNull Map<String, String> values) {

        /**
         * Splits an old list or map literal into its direct elements.
         *
         * <p>Brackets and quoted strings are skipped over. A text block, a comment or unbalanced brackets end the
         * attempt, since then a comma need not separate two elements.
         *
         * @param old prior literal that starts with its opening bracket
         * @param list whether the literal is a list and not a map
         * @return the elements, or {@code null} when the text cannot be split reliably
         */
        @Nullable
        private static OldElements read(@NotNull final String old, final boolean list) {
            if (old.length() < 2 || old.charAt(old.length() - 1) != (list ? ']' : '}')) {
                return null;
            }
            final List<String> pieces = split(old.substring(1, old.length() - 1), ',');
            if (pieces == null) {
                return null;
            }
            if (pieces.getLast().isEmpty()) {
                pieces.removeLast();
            }
            final Map<String, String> values = new HashMap<>();
            for (final String piece : pieces) {
                if (piece.isEmpty()) {
                    return null;
                }
                if (!list) {
                    final List<String> sides = split(piece, '=');
                    if (sides == null || sides.size() != 2 || sides.getFirst().isEmpty()
                            || sides.getLast().isEmpty()) {
                        return null;
                    }
                    values.put(sides.getFirst(), sides.getLast());
                }
            }
            return list ? new OldElements(List.copyOf(pieces), Map.of()) : new OldElements(List.of(), values);
        }

        /**
         * Tests whether every old element that is no nested list or map is a literal in given units.
         *
         * <p>An old text with an element in an unknown unit, or with one that is no unit literal, is malformed or of
         * another type; its other elements are then no reliable hint either.
         *
         * @param literals the units of the requested elements
         * @return whether the old elements can serve as hints
         */
        private boolean areLiteralsOf(@NotNull final UnitLiterals literals) {
            final Iterable<String> texts = this.values.isEmpty() ? this.elements : this.values.values();
            for (final String text : texts) {
                if (text.startsWith("[") || text.startsWith("{")) {
                    continue;
                }
                final UnitLiteralShape shape = UnitLiteralShape.split(text);
                if (shape == null) {
                    return false;
                }
                for (int index = 0; index < shape.size(); index++) {
                    if (literals.factor(shape.unit(index)) == null) {
                        return false;
                    }
                }
            }
            return true;
        }

        /**
         * Returns the old list element at a position.
         *
         * @param index zero-based position
         * @return the element text, or {@code null} when the old list was shorter
         */
        @Nullable
        private String at(final int index) {
            return index < this.elements.size() ? this.elements.get(index) : null;
        }

        /**
         * Returns the old map value of a key, written bare, quoted or raw.
         *
         * @param key decoded map key
         * @return the value text, or {@code null} when the old map had no such key
         */
        @Nullable
        private String of(@NotNull final String key) {
            String found = this.values.get(key);
            if (found == null) {
                final String quoted = StringSpelling.quoted(key);
                found = quoted == null ? null : this.values.get(quoted);
            }
            return found != null ? found : this.values.get("'" + key + "'");
        }

        /**
         * Splits text at a separator outside brackets and quoted strings.
         *
         * @param body text between two brackets, or one map entry
         * @param separator the separating character
         * @return the stripped pieces, at least one, or {@code null} when the text holds a text block, a comment, an
         *         unterminated string or unbalanced brackets
         */
        @Nullable
        private static List<String> split(@NotNull final String body, final char separator) {
            final List<String> pieces = new ArrayList<>();
            int depth = 0;
            int start = 0;
            int index = 0;
            while (index < body.length()) {
                final char character = body.charAt(index);
                if (character == '"' || character == '\'') {
                    if (body.startsWith(Character.toString(character).repeat(3), index)) {
                        return null;
                    }
                    index = closingQuote(body, index);
                    if (index < 0) {
                        return null;
                    }
                } else if (character == '[' || character == '{' || character == '(') {
                    depth++;
                } else if (character == ']' || character == '}' || character == ')') {
                    depth--;
                    if (depth < 0) {
                        return null;
                    }
                } else if (character == '#' || character == ';' || (character == '/' && index + 1 < body.length()
                        && (body.charAt(index + 1) == '/' || body.charAt(index + 1) == '*'))) {
                    return null;
                } else if (character == separator && depth == 0) {
                    pieces.add(body.substring(start, index).strip());
                    start = index + 1;
                }
                index++;
            }
            if (depth != 0) {
                return null;
            }
            pieces.add(body.substring(start).strip());
            return pieces;
        }

        /**
         * Finds the quote that closes a one-line string.
         *
         * @param body the text
         * @param open index of the opening quote
         * @return index of the closing quote, or {@code -1} when the string does not end
         */
        private static int closingQuote(@NotNull final String body, final int open) {
            final char quote = body.charAt(open);
            for (int index = open + 1; index < body.length(); index++) {
                final char character = body.charAt(index);
                if (character == quote) {
                    return index;
                }
                if (character == '\\' && quote == '"') {
                    index++;
                }
            }
            return -1;
        }
    }

    /**
     * Collects output pieces only after their combined length is charged.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Parts {

        /**
         * Output pieces in order.
         */
        @NotNull
        private final List<String> values = new ArrayList<>();

        /**
         * Checked total UTF-16 length.
         */
        private int length;

        /**
         * Charges and retains one output piece.
         *
         * @param value non-secret rendering piece
         * @return whether total length remains representable
         */
        private boolean add(@NotNull final String value) {
            try {
                this.length = Math.addExact(this.length, value.length());
                this.values.add(value);
                return true;
            } catch (final ArithmeticException ignored) {
                return false;
            }
        }

        /**
         * Allocates and joins the already charged pieces.
         *
         * @return exact output
         */
        @NotNull
        private String join() {
            final StringBuilder result = new StringBuilder(this.length);
            for (final String value : this.values) {
                result.append(value);
            }
            return result.toString();
        }
    }

    /**
     * Shares bounded cancellation polling across rendering, parsing and comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class WalkCounter {

        /**
         * Cooperative token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of values processed.
         */
        private int steps;

        /**
         * Stores the cooperative token.
         *
         * @param cancellation token to poll
         */
        private WalkCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Returns the token for delegated cancellable operations.
         *
         * @return cooperative token
         */
        @NotNull
        private Cancellation cancellation() {
            return this.cancellation;
        }

        /**
         * Polls immediately before a candidate check.
         */
        private void check() {
            this.cancellation.checkCancelled();
        }

        /**
         * Counts one value and polls at the fixed interval.
         */
        private void step() {
            this.steps++;
            if (this.steps % CANCELLATION_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
        }
    }
}
