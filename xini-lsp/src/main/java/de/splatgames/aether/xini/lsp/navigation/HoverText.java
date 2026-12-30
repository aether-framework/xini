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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Builds the plaintext of a hover.
 *
 * <p>Lines are separated by a line feed and omitted when empty. The whole text is capped at {@link #MAX_HOVER}
 * characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HoverText {

    /**
     * Largest number of characters of a value before the ellipsis.
     */
    static final int MAX_HOVER = 4_096;

    /**
     * The checks that {@code @allow} can silence.
     *
     * @since 0.2.0
     */
    @NotNull
    static final Set<String> LINTS = Set.of("unused", PreludeNames.SHADOWED_CHECK, PreludeNames.MISSING_CATCH_ALL);

    /**
     * Largest number of overridden occurrences a key hover lists.
     */
    static final int MAX_OVERRIDES = 8;

    /**
     * Largest number of units a quantity-type hover lists.
     */
    static final int MAX_UNITS = 16;

    /**
     * Prevents instances of the static helper.
     *
     * @throws AssertionError always
     */
    private HoverText() {
        throw new AssertionError("no instances");
    }

    /**
     * Shows the value of a key declaration.
     *
     * @param declaration the declaration
     * @param text the text of the declaration's file
     * @param quantity the quantity type the key is declared with, or {@code null}; a value that is a literal of it
     *                 shows its count in base units behind the spelling
     * @return the value, or {@code null} when the declaration has no written value
     * @throws NullPointerException if a required argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    static DocPage.Entry value(@NotNull final Declaration declaration, @NotNull final String text,
                               @Nullable final XiniType quantity) {
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(text, "text");
        final Span span = declaration.valueSpan();
        if (span == null || span.end() > text.length()) {
            return null;
        }
        if (declaration.value() instanceof XiniValue.Script) {
            return new DocPage.Entry("", "computed by a script", null, true);
        }
        final String written = text.substring(span.start(), span.end());
        final String base = quantity == null ? null : baseUnit(quantity);
        if (base != null) {
            final UnitLiterals.Evaluation evaluation = UnitLiterals.of(quantity).evaluate(written);
            final String count = evaluation.count() + " " + base;
            if (evaluation.outcome() == UnitLiterals.Outcome.VALUE && evaluation.count() != null
                    && !count.replace(" ", "").equals(written.replace(" ", ""))) {
                return DocPage.Entry.code(written + " = " + count);
            }
        }
        return DocPage.Entry.code(DocPage.cut(written, MAX_HOVER));
    }

    /**
     * Says what a unit of a built-in type is worth in the next smaller unit that divides it.
     *
     * @param literals the units of the type
     * @param unit the name of the unit
     * @return the text, such as {@code 60 s}, or {@code null} for the smallest and for an unknown unit
     * @since 0.2.0
     */
    @Nullable
    static String worth(@NotNull final UnitLiterals literals, @NotNull final String unit) {
        final BigInteger factor = literals.factor(unit);
        if (factor == null) {
            return null;
        }
        for (final String smaller : literals.units()) {
            final BigInteger other = Objects.requireNonNull(literals.factor(smaller), "factor");
            if (other.compareTo(factor) < 0) {
                final BigInteger[] parts = factor.divideAndRemainder(other);
                if (parts[1].signum() == 0) {
                    return parts[0] + " " + smaller;
                }
            }
        }
        return null;
    }

    /**
     * Says what a unit of a quantity type is worth in base units.
     *
     * @param unit the unit entry
     * @param base the base unit's name, or {@code null} when the type has none
     * @return the text, such as {@code 20 t}, or {@code null} when it is not known
     * @since 0.2.0
     */
    @Nullable
    static String worth(@NotNull final QuantityDeclaration.UnitSite unit, @Nullable final String base) {
        return unit.factor() == null || base == null ? null : unit.factor() + " " + base;
    }

    /**
     * Says what a directive does.
     *
     * @param directive the directive
     * @return the text, a sentence without its capital letter and its period
     * @throws NullPointerException if {@code directive} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static String directive(@NotNull final Site.Directive directive) {
        return switch (Objects.requireNonNull(directive, "directive")) {
            case XINI -> "the version of the language this file is written in";
            case SCRIPTS -> "what the scripts of this file ask to do";
            case DEFINE -> "gives a name a value that conditions and values of this file read";
            case IF -> "the lines of a branch are read only when its condition holds";
            case UNDEF -> "removes a symbol, so that the lines below no longer see it";
            case INCLUDE -> "reads another file at this place";
            case MODULE -> "names this file, so that scripts can use what it makes public";
            case FEATURE -> "asks for a feature of XINI that is not stable yet, for one release line";
        };
    }

    /**
     * Turns a text into a sentence.
     *
     * @param text the text
     * @return the text with a capital letter and a period
     * @throws NullPointerException if {@code text} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static String sentence(@NotNull final String text) {
        return text.isEmpty() ? "" : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1) + '.';
    }

    /**
     * Says what an {@code @allow} attribute silences.
     *
     * @param lints the names of the checks that it silences, as written
     * @return Markdown, one sentence for each check that exists
     * @throws NullPointerException if {@code lints} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static String allow(@NotNull final List<String> lints) {
        final StringJoiner result = new StringJoiner("\n\n");
        if (lints.contains("unused")) {
            result.add("Silences XINI2801, which reports an unused value or variable.");
        }
        if (lints.contains(PreludeNames.SHADOWED_CHECK)) {
            result.add("Silences XINI2814, which reports a name that hides a check function.");
        }
        if (lints.contains(PreludeNames.MISSING_CATCH_ALL)) {
            result.add("Silences XINI2409, which reports a match without an arm for the variants that later versions "
                    + "add. A match written directly in ${ ... } belongs to no item: add an arm _ there, or move it "
                    + "into a function that carries this attribute.");
        }
        // An unknown name can be any text, so the answer does not repeat it.
        return result.length() == 0 ? "Silences nothing." : result.toString();
    }

    /**
     * Spells a unit's factor in base units.
     *
     * @param unit the unit entry
     * @param base the base unit's name, or {@code null} when the type has none
     * @return {@code 1} for a factor of one, the factor and the base unit otherwise, {@code ?} when unresolved
     */
    @NotNull
    static String factor(@NotNull final QuantityDeclaration.UnitSite unit, @Nullable final String base) {
        if (BigInteger.ONE.equals(unit.factor())) {
            return "1";
        }
        final String worth = worth(unit, base);
        return worth == null ? "?" : worth;
    }

    /**
     * Returns the name of a declaration's base unit, the first unit whose factor is one.
     *
     * @param declaration the declaration
     * @return the base unit's name, or {@code null} when no unit has factor one
     */
    @Nullable
    static String baseUnit(@NotNull final QuantityDeclaration declaration) {
        for (final QuantityDeclaration.UnitSite unit : declaration.units()) {
            if (BigInteger.ONE.equals(unit.factor())) {
                return unit.name();
            }
        }
        return null;
    }

    /**
     * Returns the name of a quantity type's base unit.
     *
     * @param type a quantity type, optional or not
     * @return the base unit's name, or {@code null} when the type is no quantity type with a base unit
     */
    @Nullable
    private static String baseUnit(@NotNull final XiniType type) {
        final XiniType required = type.nonOptional();
        if (required.kind() != XiniValueKind.QUANTITY) {
            return null;
        }
        for (final XiniUnit unit : required.units()) {
            if (unit.isBase()) {
                return unit.name();
            }
        }
        return null;
    }

    /**
     * Returns the type shown after a key path.
     *
     * @param declaration the declaration
     * @param text the text of the declaration's file
     * @param level the language level of the file
     * @return the written annotation, else the classified kind; {@code null} for a script or a missing value
     */
    @Nullable
    static String type(@NotNull final Declaration declaration, @NotNull final String text,
                       @NotNull final XiniLevel level) {
        final Span annotation = declaration.typeSpan();
        if (annotation != null && annotation.unit().equals(declaration.keySpan().unit())
                && annotation.end() <= text.length()) {
            return text.substring(annotation.start(), annotation.end());
        }
        final XiniValue value = declaration.value();
        if (value == null || value instanceof XiniValue.Script) {
            return null;
        }
        return level == XiniLevel.INI ? "text" : value.type().name();
    }

    /**
     * Lists modifiers in front of a name.
     *
     * @param modifiers the modifiers to list
     * @return their words with a blank behind each, or the empty string without modifiers
     */
    @NotNull
    static String modifiers(@NotNull final ModifierSet modifiers) {
        final StringBuilder result = new StringBuilder();
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (modifiers.contains(modifier)) {
                result.append(modifier.keyword()).append(' ');
            }
        }
        return result.toString();
    }

    /**
     * The name of a file as hover text shows it: its last path segment, never the URI of the workspace.
     *
     * @param resource the file
     * @return the last segment of the resource's path, or its canonical form when it has none
     */
    @NotNull
    static String shown(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        final int slash = canonical.lastIndexOf('/');
        return slash >= 0 && slash < canonical.length() - 1 ? canonical.substring(slash + 1) : canonical;
    }
}
