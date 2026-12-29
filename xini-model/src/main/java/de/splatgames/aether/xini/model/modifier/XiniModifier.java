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

package de.splatgames.aether.xini.model.modifier;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies one contextual modifier accepted before a XINI declaration.
 *
 * <p>Each modifier belongs to exactly one semantic class: protective, override-control, or definition. Constants are
 * ordered in language-reference order.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=modifierKeyword :
 * final String keyword = XiniModifier.READ_ONLY.keyword();
 * return keyword.equals("read-only") && XiniModifier.READ_ONLY.isProtective();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModifierSet
 */
public enum XiniModifier {

    /**
     * Prevents changes through the configuration API after loading.
     */
    READ_ONLY("read-only", Category.PROTECTIVE),
    /**
     * Marks an in-memory overlay that the save path does not persist.
     */
    VOLATILE("volatile", Category.PROTECTIVE),
    /**
     * Marks a value whose untyped views are masked.
     */
    SECRET("secret", Category.PROTECTIVE),
    /**
     * Closes a definition to overrides.
     */
    FINAL("final", Category.OVERRIDE_CONTROL),
    /**
     * Opens a definition to permitted overrides.
     */
    OPEN("open", Category.OVERRIDE_CONTROL),
    /**
     * Declares that a definition overrides another definition.
     */
    OVERRIDE("override", Category.DEFINITION),
    /**
     * Marks a definition as deprecated with an optional readable message.
     */
    DEPRECATED("deprecated", Category.PROTECTIVE),
    /**
     * Declares a typed requirement without a value of its own.
     */
    REQUIRED("required", Category.DEFINITION),
    /**
     * Restricts a definition to its declaring file.
     */
    LOCAL("local", Category.DEFINITION);

    /**
     * Contextual source spelling without an argument list.
     */
    @NotNull
    private final String keyword;
    /**
     * Semantic class of the modifier.
     */
    @NotNull
    private final Category category;

    /**
     * Stores one language modifier.
     *
     * @param keyword source spelling without arguments
     * @param category semantic class
     */
    XiniModifier(@NotNull final String keyword, @NotNull final Category category) {
        this.keyword = keyword;
        this.category = category;
    }

    /**
     * Returns the contextual source spelling without an argument list.
     *
     * @return stable lower-case spelling
     */
    @NotNull
    @Contract(pure = true)
    public String keyword() {
        return this.keyword;
    }

    /**
     * Reports whether the modifier protects a path across definitions.
     *
     * @return {@code true} for {@code read-only}, {@code volatile}, {@code secret}, and {@code deprecated}
     */
    @Contract(pure = true)
    public boolean isProtective() {
        return this.category == Category.PROTECTIVE;
    }

    /**
     * Reports whether the modifier controls whether a definition may be overridden.
     *
     * @return {@code true} for {@code open} and {@code final}
     */
    @Contract(pure = true)
    public boolean isOverrideControl() {
        return this.category == Category.OVERRIDE_CONTROL;
    }

    /**
     * Reports whether the modifier states a condition of the definition that writes it.
     *
     * @return {@code true} for {@code override}, {@code required}, and {@code local}
     */
    @Contract(pure = true)
    public boolean isDefinition() {
        return this.category == Category.DEFINITION;
    }

    /**
     * Divides modifiers into the three disjoint semantic classes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Category {
        /**
         * A protective property that unites across definitions.
         */
        PROTECTIVE,
        /**
         * A rule controlling overrides.
         */
        OVERRIDE_CONTROL,
        /**
         * A condition written by one definition.
         */
        DEFINITION
    }
}
