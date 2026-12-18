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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Classifies complete computed-value bodies that contain exactly one symbol name.
 *
 * <p>The helper reads raw source text so comments, line terminators, non-ASCII characters and other script syntax never
 * acquire symbol-reference meaning through token recovery. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SymbolReferences {

    /**
     * Number of inspected UTF-16 units between cooperative cancellation polls.
     */
    static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     */
    private SymbolReferences() {
        throw new AssertionError("no instances");
    }

    /**
     * Classifies one computed value against the symbols visible at its source position.
     *
     * @param computed computed-value syntax
     * @param text complete source text containing the syntax
     * @param symbols symbols visible at the value site
     * @param cancellation cooperative token
     * @return reference and canonical value, an undefined-name candidate, or an unclassified script result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Classification classify(@NotNull final ComputedValueView computed, @NotNull final String text,
                                   @NotNull final XiniSymbols symbols, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(computed, "computed");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(cancellation, "cancellation");
        final SyntaxToken open = computed.open();
        final SyntaxToken close = computed.close();
        if (open == null || close == null) {
            return new Classification(null, null, null);
        }
        final int start = open.range().end();
        final int end = close.range().start();
        int index = start;
        int inspected = 0;
        while (index < end && isHorizontalSpace(text.charAt(index))) {
            if ((inspected & (POLL_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            index++;
        }
        final int nameStart = index;
        while (index < end && isNameCharacter(text.charAt(index))) {
            if ((inspected & (POLL_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            index++;
        }
        final int nameEnd = index;
        while (index < end && isHorizontalSpace(text.charAt(index))) {
            if ((inspected & (POLL_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            index++;
        }
        if (nameStart == nameEnd || index != end) {
            return new Classification(null, null, null);
        }
        final String name = text.substring(nameStart, nameEnd);
        if (!XiniSymbols.isValidName(name)) {
            return new Classification(null, null, null);
        }
        final Span nameSpan = Span.of(computed.syntax().span().unit(), nameStart, nameEnd);
        final SymbolValue found = symbols.find(name);
        if (found == null) {
            return new Classification(null, null, nameSpan);
        }
        final SymbolValue.Constant constant = switch (found) {
            case final SymbolValue.Constant value -> value;
        };
        final SymbolReference reference = new SymbolReference(
                name, Objects.requireNonNull(symbols.originOf(name), "symbol origin"), found.type(), nameSpan);
        return new Classification(reference, valueOf(constant), null);
    }

    /**
     * Converts one condition-language constant to its canonical literal model value.
     *
     * @param constant symbol constant
     * @return immutable value carrying canonical literal source text
     * @throws NullPointerException if {@code constant} is {@code null}
     */
    @NotNull
    static XiniValue valueOf(@NotNull final SymbolValue.Constant constant) {
        Objects.requireNonNull(constant, "constant");
        return switch (constant.type()) {
            case BOOL -> new XiniValue.Bool(constant.booleanValue(), Boolean.toString(constant.booleanValue()));
            case LONG -> {
                final long value = constant.longValue();
                final XiniType type = value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE
                        ? XiniType.INT : XiniType.LONG;
                yield new XiniValue.Int(BigInteger.valueOf(value), type, true, Long.toString(value));
            }
            case STRING -> new XiniValue.Text(constant.stringValue(), XiniType.STRING, constant.literal());
        };
    }

    /**
     * Reports whether one UTF-16 unit is insignificant around a symbol name.
     *
     * @param character candidate unit
     * @return whether the unit is an ASCII space or tab
     */
    private static boolean isHorizontalSpace(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether one UTF-16 unit belongs to the maximal symbol-name candidate.
     *
     * @param character candidate unit
     * @return whether the unit is an ASCII letter, digit, underscore or dot
     */
    private static boolean isNameCharacter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9') || character == '_' || character == '.';
    }

    /**
     * Carries the mutually exclusive outcomes of one computed-body classification.
     *
     * @param reference defined symbol reference, or {@code null}
     * @param value canonical value paired with {@code reference}, or {@code null}
     * @param undefinedName exact valid name span when the symbol was absent, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Classification(@Nullable SymbolReference reference, @Nullable XiniValue value,
                          @Nullable Span undefinedName) {
    }
}
