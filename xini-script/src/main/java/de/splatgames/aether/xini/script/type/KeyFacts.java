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

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one definition of a configuration key as a script sees it.
 *
 * <p>The facts contain no value, no literal and no source position. They stay equal when the value changes within its
 * type, so a script that reads the key does not have to be checked again.
 *
 * @param file the file that holds the definition
 * @param form what the definition is
 * @param type the type of a read: the declared type, else the type of the written value; the function type for a
 *             function; {@link CheckType#ERROR} if the type is unknown and an earlier diagnostic explains why
 * @param declared whether the path has a type annotation, or is a function, whose types are always written
 * @param secret whether any definition of the path is secret, refused and withheld ones included
 * @param runs whether a script in the defining file may run; {@code true} for plain data
 * @param deprecated the message of {@code deprecated}, empty if it was written without a readable one, or
 *                   {@code null} if the key is not deprecated
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record KeyFacts(@NotNull ResourceId file, @NotNull Form form, @NotNull CheckType type, boolean declared,
                       boolean secret, boolean runs, @Nullable String deprecated) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code file}, {@code form} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} contains an inference variable
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyFacts {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(type, "type");
        if (!type.isResolved()) {
            throw new IllegalArgumentException("a key type has no inference variables");
        }
    }

    /**
     * Compares the components.
     *
     * @param other the other object
     * @return {@code true} for equal components
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final KeyFacts that && this.file.equals(that.file)
                && this.form == that.form && this.type.equals(that.type) && this.declared == that.declared
                && this.secret == that.secret && this.runs == that.runs
                && Objects.equals(this.deprecated, that.deprecated);
    }

    /**
     * Hashes the components without the identity hash of the form.
     *
     * @return a hash that is stable between runs
     */
    @SuppressWarnings("EnumOrdinal")
    @Override
    public int hashCode() {
        int result = this.file.hashCode();
        result = 31 * result + this.form.ordinal();
        result = 31 * result + this.type.hashCode();
        result = 31 * result + Boolean.hashCode(this.declared);
        result = 31 * result + Boolean.hashCode(this.secret);
        result = 31 * result + Boolean.hashCode(this.runs);
        return 31 * result + Objects.hashCode(this.deprecated);
    }

    /**
     * Classifies a definition.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * A written value.
         */
        DATA,
        /**
         * A value computed by a script.
         */
        COMPUTED,
        /**
         * A function without effects on the configuration.
         */
        FUNCTION,
        /**
         * A function that may change keys.
         */
        MUT_FUNCTION
    }
}
