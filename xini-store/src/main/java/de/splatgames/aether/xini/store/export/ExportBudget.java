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

package de.splatgames.aether.xini.store.export;

import org.jetbrains.annotations.NotNull;

/**
 * Charges the characters of an export against its limit before they are produced.
 *
 * <p>The JSON writer of the framework has no accessor for its current length, so the JSON sink charges an upper bound
 * for every name, scalar and container in a first pass and creates the writer only when the total fits. The flattened
 * sink charges the exact length of each line before it appends the line. A charge that passes the limit aborts the
 * export with a stackless {@link Exceeded}, which the sink turns into the result {@code XINI4105}; no partial text
 * exists at that point.
 *
 * <p>An instance is confined to one export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportBudget {

    /**
     * Characters of the escape of a control character, a lone surrogate or a quote in a JSON string, at most.
     */
    private static final int MAX_ESCAPE = 6;

    /**
     * The limit in characters.
     */
    private final long limit;

    /**
     * Characters charged so far.
     */
    private long charged;

    /**
     * Creates a budget.
     *
     * @param limit the limit in characters; at least 1
     */
    ExportBudget(final long limit) {
        this.limit = limit;
    }

    /**
     * Charges characters.
     *
     * @param amount the number of characters about to be produced; not negative
     * @throws Exceeded if the total passes the limit
     */
    void charge(final long amount) {
        this.charged += amount;
        if (this.charged > this.limit) {
            throw new Exceeded();
        }
    }

    /**
     * Refuses when a number of characters could not be charged any more, without charging them.
     *
     * @param amount the number of characters that the text will hold at least; not negative
     * @throws Exceeded if the total would pass the limit
     */
    void require(final long amount) {
        if (this.charged + amount > this.limit) {
            throw new Exceeded();
        }
    }

    /**
     * Returns an upper bound of the characters of a text written as a JSON string, quotes included.
     *
     * <p>The five controls with a short escape ({@code \b \f \n \r \t}), quotes and backslashes count as two
     * characters, the other controls and lone surrogates as six ({@code \}{@code u} and four digits), everything else
     * as one. A pair of surrogates counts as two. The bound is exact for the writer of the framework.
     *
     * @param text the text
     * @return the upper bound of its JSON string form
     */
    static long jsonStringLength(@NotNull final String text) {
        long length = 2;
        final int size = text.length();
        for (int index = 0; index < size; index++) {
            final char unit = text.charAt(index);
            if (unit == '\b' || unit == '\f' || unit == '\n' || unit == '\r' || unit == '\t') {
                length += 2;
            } else if (unit < 0x20) {
                length += MAX_ESCAPE;
            } else if (unit == '"' || unit == '\\') {
                length += 2;
            } else if (Character.isHighSurrogate(unit) && index + 1 < size
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                length += 2;
                index++;
            } else if (Character.isSurrogate(unit)) {
                length += MAX_ESCAPE;
            } else {
                length++;
            }
        }
        return length;
    }

    /**
     * The stackless abort raised when a charge passes the limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Exceeded extends RuntimeException {

        /**
         * Serialization version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the abort without a message and without a stack trace.
         */
        private Exceeded() {
            super(null, null, false, false);
        }
    }
}
