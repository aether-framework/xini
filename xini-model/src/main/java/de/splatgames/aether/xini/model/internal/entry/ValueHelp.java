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

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Finds what to write in place of a value that has another type than its key declares.
 *
 * <p>Every literal that a help names is read by the same classifier as the values of a file and is offered only when it
 * has the declared type. The class sees the value itself, so the caller asks it only for a value that may be shown.
 *
 * <p>Methods are pure and thread-safe. The work is bounded by the short list of built-in units.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ValueHelp {

    /**
     * Longest literal that a help repeats.
     */
    private static final int MAX_LITERAL = 60;

    /**
     * Shortest unit whose misspelling can be told from another unit.
     */
    private static final int MIN_MISSPELLED_UNIT = 3;

    /**
     * Abbreviations of the month, which are one letter away from a unit and mean none.
     */
    private static final Set<String> MONTHS = Set.of("mon", "mos");

    /**
     * Prevents construction of the utility class.
     */
    private ValueHelp() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the help for a value of another type.
     *
     * @param expected type that the key declares
     * @param offending value that does not have it
     * @return text of the help, or {@code null} when nothing certain can be said
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static String find(@NotNull final XiniType expected, @NotNull final XiniValue offending) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(offending, "offending");
        final XiniValueKind kind = expected.kind();
        if (kind == XiniValueKind.BOOLEAN) {
            return "write `true` or `false`";
        }
        if (kind != XiniValueKind.DURATION && kind != XiniValueKind.SIZE) {
            return null;
        }
        if (offending instanceof XiniValue.Int || offending instanceof XiniValue.Real) {
            final String literal = offending.sourceText() + (kind == XiniValueKind.DURATION ? "s" : "MB");
            return offending.isAdaptable() && isLiteral(literal, kind)
                    ? "add a unit, for example `" + literal + "`" : null;
        }
        final List<String> near = near(expected, offending);
        return near.isEmpty() ? null : "did you mean `" + String.join("` or `", near) + "`?";
    }

    /**
     * Returns the literals that a value with one misspelled unit can mean.
     *
     * @param expected type that the key declares
     * @param offending value that does not have it
     * @return one or two literals of the type, or none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static List<String> near(@NotNull final XiniType expected, @NotNull final XiniValue offending) {
        final XiniValueKind kind = Objects.requireNonNull(expected, "expected").kind();
        return LiteralClassifier.isBareText(Objects.requireNonNull(offending, "offending"))
                && (kind == XiniValueKind.DURATION || kind == XiniValueKind.SIZE)
                ? misspelledUnit(offending.text(), kind) : List.of();
    }

    /**
     * Returns the literals that a text with one misspelled unit can mean.
     *
     * <p>Two units that are equally near are both named; more than two say nothing. A near {@code KB} is
     * suggested as {@code kB}, the same amount in the spelling that does not warn.
     *
     * @param text value as written
     * @param kind kind of the declared type
     * @return one or two literals, or none
     */
    @NotNull
    private static List<String> misspelledUnit(@NotNull final String text, @NotNull final XiniValueKind kind) {
        final UnitLiteralShape shape = text.length() > MAX_LITERAL ? null : UnitLiteralShape.split(text);
        if (shape == null) {
            return List.of();
        }
        final List<String> units = kind == XiniValueKind.DURATION
                ? UnitLiteralShape.DURATION_UNITS : UnitLiteralShape.SIZE_UNITS;
        int wrong = -1;
        for (int part = 0; part < shape.size(); part++) {
            if (!units.contains(shape.unit(part))) {
                if (wrong >= 0) {
                    return List.of();
                }
                wrong = part;
            }
        }
        if (wrong < 0 || shape.unit(wrong).length() < MIN_MISSPELLED_UNIT || MONTHS.contains(shape.unit(wrong))) {
            return List.of();
        }
        final List<String> near = new ArrayList<>();
        for (final String unit : units) {
            final String spelled = "KB".equals(unit) ? "kB" : unit;
            final String literal = text.substring(0, shape.unitStart(wrong)) + spelled
                    + text.substring(shape.unitEnd(wrong));
            if (EditDistance.distance(shape.unit(wrong), unit, 1) == 1 && isLiteral(literal, kind)
                    && !near.contains(literal)) {
                near.add(literal);
            }
        }
        return near.size() > 2 ? List.of() : near;
    }

    /**
     * Returns whether a text is a literal of one kind and short enough to be repeated.
     *
     * @param text text to read
     * @param kind wanted kind
     * @return whether the text has a value of that kind
     */
    private static boolean isLiteral(@NotNull final String text, @NotNull final XiniValueKind kind) {
        if (text.length() > MAX_LITERAL) {
            return false;
        }
        final XiniValue value = LiteralClassifier.classify(text).value();
        return value != null && value.type().kind() == kind;
    }
}
