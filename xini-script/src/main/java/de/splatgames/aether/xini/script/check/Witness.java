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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Writes an example of an uncovered value as a pattern.
 *
 * <p>The search decides about a value part by part, the value itself first and its parts from left to right. The list
 * of these decisions is therefore the value in prefix order, and a decision that is missing at the end means that every
 * value does. The text names constructors, positions of literals between the limits of a type, and nothing else.
 *
 * <p>The instance is confined to the search that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Witness {

    /**
     * Text for a part that may have any value.
     */
    static final String ANY = "_";

    /**
     * How a constructor is written.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Form {
        /**
         * The text alone.
         */
        PLAIN,
        /**
         * The parts in parentheses behind the text, which is empty for a tuple.
         */
        PARENTHESES,
        /**
         * The parts with their names in braces behind the text.
         */
        BRACES
    }

    /**
     * Describes one constructor of a type: a way to build values that a pattern can test for.
     *
     * @param form how the constructor is written
     * @param text the text in front of the parts
     * @param single whether the type has no other constructor, so that testing for it says nothing
     * @param names the names of the parts for {@link Form#BRACES}, otherwise empty
     * @param parts the types of the parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Shape(@NotNull Form form, @NotNull String text, boolean single, @NotNull @Unmodifiable List<String> names,
                 @NotNull @Unmodifiable List<CheckType> parts) {

        /**
         * Creates the shape of a value without parts.
         *
         * @param text the text of the value
         * @return the shape
         */
        @NotNull
        static Shape plain(@NotNull final String text) {
            return new Shape(Form.PLAIN, text, false, List.of(), List.of());
        }
    }

    /**
     * One decision of the search.
     *
     * @param shape the chosen constructor, or {@code null} when any value will do
     * @param open whether the decisions about the parts follow; otherwise every part may have any value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Step(@Nullable Shape shape, boolean open) {
    }

    /**
     * Decisions in prefix order.
     */
    @NotNull private final List<Step> steps;
    /**
     * Number of decisions read so far.
     */
    private int next;

    /**
     * Stores the decisions.
     *
     * @param steps the decisions in prefix order
     * @throws NullPointerException if {@code steps} is {@code null}
     */
    private Witness(@NotNull final List<Step> steps) {
        this.steps = Objects.requireNonNull(steps, "steps");
    }

    /**
     * Writes the value that a list of decisions describes.
     *
     * @param steps the decisions in prefix order, nested at most as deep as the search recurses
     * @return the bounded text of the value
     */
    @NotNull
    static String render(@NotNull final List<Step> steps) {
        return CheckReports.bounded(new Witness(steps).value(1));
    }

    /**
     * Writes the next value and everything inside it.
     *
     * @param level the nesting level of the value, starting at one
     * @return the text, {@link #ANY} below {@link MatchChecker#MAX_WITNESS_DEPTH} levels
     */
    @NotNull
    private String value(final int level) {
        if (this.next >= this.steps.size()) {
            return ANY;
        }
        final Step step = this.steps.get(this.next++);
        final Shape shape = step.shape();
        if (shape == null) {
            return ANY;
        }
        if (shape.form() == Form.PLAIN) {
            return level > MatchChecker.MAX_WITNESS_DEPTH ? ANY : shape.text();
        }
        final StringBuilder text = new StringBuilder(shape.text())
                .append(shape.form() == Form.BRACES ? " { " : "(");
        boolean first = true;
        boolean free = true;
        boolean left = false;
        for (int index = 0; index < shape.parts().size(); index++) {
            // the decisions are read even when the text is dropped, so that the next value starts at its own
            final String part = step.open() ? this.value(level + 1) : ANY;
            final boolean any = ANY.equals(part);
            free &= any;
            if (shape.form() == Form.BRACES && any) {
                left = true;
                continue;
            }
            if (text.length() <= CheckReports.MAX_TEXT) {
                text.append(first ? "" : ", ")
                        .append(shape.form() == Form.BRACES ? shape.names().get(index) + ": " : "").append(part);
            }
            first = false;
        }
        if (level > MatchChecker.MAX_WITNESS_DEPTH || (free && shape.single())) {
            return ANY;
        }
        if (shape.parts().isEmpty()) {
            return shape.text() + (shape.form() == Form.BRACES ? " {}" : "()");
        }
        if (left) {
            text.append(first ? "" : ", ").append("..");
        }
        return text.append(shape.form() == Form.BRACES ? " }" : ")").toString();
    }
}
