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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the first finding of a structural type rule.
 *
 * <p>The offender is absent only for acceptance. Poison is deliberately non-reportable because the diagnostic that
 * introduced the error term is sufficient. An enclosing type is retained only for an optional nested inside a list,
 * map or declaration, allowing a raising site to produce a precise phrase without walking the type again.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param reason finding category
 * @param offender sub-type at which checking stopped, absent only for acceptance
 * @param enclosing nearest list, map or declaration around an inner optional
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeRules
 */
public record TypeVerdict(@NotNull Reason reason, @Nullable CheckType offender, @Nullable CheckType enclosing) {

    /**
     * Categorizes accepted, suppressed and reportable outcomes.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {
        /**
         * The type satisfies the rule.
         */
        ACCEPTED,
        /**
         * An earlier error poisoned the type.
         */
        POISONED,
        /**
         * An inference variable remains.
         */
        UNRESOLVED,
        /**
         * A structural size, nesting or traversal-work bound was exceeded.
         */
        TOO_LARGE,
        /**
         * Unit is forbidden in the position.
         */
        UNIT,
        /**
         * Never is forbidden in the position.
         */
        NEVER,
        /**
         * A section reference is forbidden.
         */
        SECTION,
        /**
         * A dynamic value is forbidden.
         */
        DYNAMIC_VALUE,
        /**
         * A function type is forbidden.
         */
        FUNCTION,
        /**
         * A result is forbidden in a nested position.
         */
        RESULT,
        /**
         * A tuple is forbidden.
         */
        TUPLE,
        /**
         * An optional directly contains another optional.
         */
        NESTED_OPTIONAL,
        /**
         * An optional occurs below a storable container.
         */
        INNER_OPTIONAL,
        /**
         * The type cannot serve as a map key.
         */
        MAP_KEY,
        /**
         * A storable map has a non-string key.
         */
        MAP_KEY_NOT_STRING,
        /**
         * A result has an optional error type.
         */
        OPTIONAL_ERROR
    }

    /**
     * Shared accepted outcome.
     */
    @NotNull
    public static final TypeVerdict ACCEPTED = new TypeVerdict(Reason.ACCEPTED, null, null);

    /**
     * Validates the relation between reason, offender and enclosing context.
     *
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if offender presence or enclosing context contradicts the reason
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeVerdict {
        Objects.requireNonNull(reason, "reason");
        if ((reason == Reason.ACCEPTED) != (offender == null)) {
            throw new IllegalArgumentException("offender is null exactly for ACCEPTED");
        }
        if (enclosing != null && reason != Reason.INNER_OPTIONAL) {
            throw new IllegalArgumentException("enclosing is permitted only for INNER_OPTIONAL");
        }
    }

    /**
     * Reports whether the type satisfies the rule.
     *
     * @return whether the reason is {@link Reason#ACCEPTED}
     */
    public boolean isAccepted() {
        return this.reason == Reason.ACCEPTED;
    }

    /**
     * Reports whether a raising site should emit a diagnostic.
     *
     * @return {@code false} for acceptance and poison, otherwise {@code true}
     */
    public boolean isReportable() {
        return this.reason != Reason.ACCEPTED && this.reason != Reason.POISONED;
    }

    /**
     * Returns the literal subject phrase used by boundary and storage diagnostics.
     *
     * @return phrase without trailing whitespace, empty for acceptance and poison
     */
    @NotNull
    public String phrase() {
        final String name = this.offender == null ? "" : this.offender.name();
        return switch (this.reason) {
            case ACCEPTED, POISONED -> "";
            case UNRESOLVED -> "a type that is not inferred";
            case TOO_LARGE -> "a type that exceeds a structural limit";
            case UNIT -> "`()`";
            case NEVER -> "`never`";
            case SECTION -> "a `Section`";
            case DYNAMIC_VALUE -> "a `Value`";
            case FUNCTION -> "a function type";
            case RESULT -> "a `Result`";
            case TUPLE -> "a tuple";
            case NESTED_OPTIONAL -> "a nested optional";
            case INNER_OPTIONAL -> innerOptionalPhrase();
            case MAP_KEY -> "the map key `" + name + "`";
            case MAP_KEY_NOT_STRING -> "a map with keys of type `" + name + "`";
            case OPTIONAL_ERROR -> "an optional error type";
        };
    }

    /**
     * Names the nearest container of an inner optional.
     *
     * @return precise container phrase
     */
    @NotNull
    private String innerOptionalPhrase() {
        if (this.enclosing == null) {
            return "an optional inside a type";
        }
        return switch (this.enclosing.form()) {
            case LIST -> "an optional inside a list";
            case MAP -> "an optional inside a map";
            case ATOM -> "an optional inside `" + this.enclosing.name() + "`";
            default -> "an optional inside a type";
        };
    }
}
