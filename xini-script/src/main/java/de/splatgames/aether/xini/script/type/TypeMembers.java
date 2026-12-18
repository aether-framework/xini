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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Supplies declaration members to structural type rules.
 *
 * <p>Implementations are pure and deterministic. The rules call the methods only for an atom whose
 * {@link CheckType#isDeclared()} is true. Member order is declaration order; enum payloads contribute their fields in
 * variant order and tuple variants contribute their fields separately.
 *
 * <p>Implementations define their own thread-safety policy. The two constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.OverrideOnly
public interface TypeMembers {

    /**
     * Provider that recognizes no declarations.
     */
    @NotNull
    @SuppressWarnings("NotJavadoc")
    TypeMembers NONE = new TypeMembers() {
        /**
         * Treats every name as unknown.
         *
         * @param declared declaration atom
         * @return {@code null}
         * @throws NullPointerException if {@code declared} is {@code null}
         */
        @Nullable
        @Override
        public List<CheckType> members(@NotNull final CheckType declared) {
            Objects.requireNonNull(declared, "declared");
            return null;
        }

        /**
         * Reports that an unknown name is not a plain enum.
         *
         * @param declared declaration atom
         * @return {@code false}
         * @throws NullPointerException if {@code declared} is {@code null}
         */
        @Override
        public boolean isPlainEnum(@NotNull final CheckType declared) {
            Objects.requireNonNull(declared, "declared");
            return false;
        }

        /**
         * Returns the provider's diagnostic name.
         *
         * @return {@code TypeMembers.NONE}
         */
        @NotNull
        @Override
        public String toString() {
            return "TypeMembers.NONE";
        }
    };

    /**
     * Provider that treats every declaration as an opaque data type.
     */
    @NotNull
    @SuppressWarnings("NotJavadoc")
    TypeMembers OPAQUE = new TypeMembers() {
        /**
         * Treats every name as a declaration without visible members.
         *
         * @param declared declaration atom
         * @return the empty list
         * @throws NullPointerException if {@code declared} is {@code null}
         */
        @NotNull
        @Override
        public @Unmodifiable List<CheckType> members(@NotNull final CheckType declared) {
            Objects.requireNonNull(declared, "declared");
            return List.of();
        }

        /**
         * Reports that opaque declarations are not known plain enums.
         *
         * @param declared declaration atom
         * @return {@code false}
         * @throws NullPointerException if {@code declared} is {@code null}
         */
        @Override
        public boolean isPlainEnum(@NotNull final CheckType declared) {
            Objects.requireNonNull(declared, "declared");
            return false;
        }

        /**
         * Returns the provider's diagnostic name.
         *
         * @return {@code TypeMembers.OPAQUE}
         */
        @NotNull
        @Override
        public String toString() {
            return "TypeMembers.OPAQUE";
        }
    };

    /**
     * Returns field and payload types of a declared struct or enum.
     *
     * @param declared declared atom
     * @return immutable declaration-order members, an empty list for a plain enum, or {@code null} for an unknown name
     * @throws NullPointerException if {@code declared} is {@code null}
     */
    @Nullable
    @Unmodifiable
    List<CheckType> members(@NotNull final CheckType declared);

    /**
     * Reports whether a declared type is an enum without payload fields.
     *
     * @param declared declared atom
     * @return whether the declaration is a plain enum
     * @throws NullPointerException if {@code declared} is {@code null}
     */
    boolean isPlainEnum(@NotNull final CheckType declared);
}
