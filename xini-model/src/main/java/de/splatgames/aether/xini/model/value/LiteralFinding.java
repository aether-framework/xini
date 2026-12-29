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

package de.splatgames.aether.xini.model.value;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries one lint observation from context-free literal classification.
 *
 * <p>The kind names correspond to the diagnostics {@code XINI1020}, {@code XINI1022}, {@code XINI1023},
 * {@code XINI1024}, {@code XINI1026}, {@code XINI1028} and {@code XINI0028}. A later entry analysis binds an
 * observation to its diagnostic and lint level. It must not bind classified text or a derived detail when the key is
 * secret.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=classifyFindings :
 * final ClassifiedLiteral literal = LiteralClassifier.classify("10mb");
 * final LiteralFinding finding = literal.findings().getFirst();
 * return List.of(literal.isText(), finding.kind(), finding.subject(), finding.detail());
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe. {@link #toString()} omits the subject and detail because either may be
 * derived from source text.
 *
 * @param kind the lint observation kind
 * @param subject fixed words that fill the diagnostic's subject placeholder, or {@code null}
 * @param detail a bounded suggested spelling or derived value, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record LiteralFinding(@NotNull Kind kind, @Nullable String subject, @Nullable String detail) {

    /**
     * Validates the exact subject and detail presence required by the kind.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if subject or detail presence does not match {@code kind}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiteralFinding {
        Objects.requireNonNull(kind, "kind");
        final boolean needsSubject = switch (kind) {
            case NUMBER_OUT_OF_RANGE, NEAR_LITERAL, INVALID_DATE_TIME, FRACTIONAL_BASE_UNIT -> true;
            case LOWERCASE_LONG_SUFFIX, DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, COMMENT_LIKE_VALUE, DECIMAL_KILOBYTE -> false;
        };
        final boolean needsDetail = switch (kind) {
            case DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, NEAR_LITERAL, COMMENT_LIKE_VALUE -> true;
            case NUMBER_OUT_OF_RANGE, LOWERCASE_LONG_SUFFIX, INVALID_DATE_TIME, FRACTIONAL_BASE_UNIT,
                 DECIMAL_KILOBYTE -> false;
        };
        if (needsSubject && subject == null) {
            throw new IllegalArgumentException(kind + " needs a subject");
        }
        if (!needsSubject && subject != null) {
            throw new IllegalArgumentException(kind + " takes no subject");
        }
        if (needsDetail && detail == null) {
            throw new IllegalArgumentException(kind + " needs a detail");
        }
        if (!needsDetail && detail != null) {
            throw new IllegalArgumentException(kind + " takes no detail");
        }
    }

    /**
     * Returns a source-independent summary without subject or detail words.
     *
     * @return the finding kind only
     */
    @NotNull
    @Override
    public String toString() {
        return "LiteralFinding[kind=" + this.kind + "]";
    }

    /**
     * Names context-free observations that a later model pass may raise as lints.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * A numeric grammar matched but its value lies outside the inference range.
         */
        NUMBER_OUT_OF_RANGE,
        /**
         * A fixed long literal uses the easily misread lower-case suffix.
         */
        LOWERCASE_LONG_SUFFIX,
        /**
         * A decimal integer with a double suffix resembles the unsupported day unit.
         */
        DOUBLE_SUFFIX_LOOKS_LIKE_UNIT,
        /**
         * Text becomes a valid literal after ASCII case correction.
         */
        NEAR_LITERAL,
        /**
         * A date or time grammar matched but one field is invalid.
         */
        INVALID_DATE_TIME,
        /**
         * A unit fraction cannot be represented as a whole base-unit count.
         */
        FRACTIONAL_BASE_UNIT,
        /**
         * A bare value starts like an inline comment after its delimiter.
         */
        COMMENT_LIKE_VALUE,
        /**
         * A size is written in {@code KB}, which is 1000 bytes and easily taken for 1024.
         *
         * @since 0.2.0
         */
        DECIMAL_KILOBYTE
    }
}
