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

package de.splatgames.aether.xini.internal.read;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a literal string value, an absent entry or a denied computation without exposing payloads in summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StringRead {

    /**
     * Closed outcomes of an internal string read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * A literal value is available.
         */
        VALUE,
        /**
         * No valued entry exists.
         */
        ABSENT,
        /**
         * The value requires script execution.
         */
        COMPUTED
    }

    /**
     * Outcome kind.
     */
    @NotNull
    private final Kind kind;

    /**
     * Literal text only for the value branch.
     */
    @Nullable
    private final String text;

    /**
     * Whether an absent path names a section.
     */
    private final boolean section;

    /**
     * Stores one validated read result.
     *
     * @param kind outcome kind
     * @param text value text or null
     * @param section section flag for absence
     */
    private StringRead(@NotNull final Kind kind, @Nullable final String text, final boolean section) {
        this.kind = kind;
        this.text = text;
        this.section = section;
    }

    /**
     * Creates a literal value result.
     *
     * @param text real typed-getter text
     * @return a new value result
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static StringRead value(@NotNull final String text) {
        return new StringRead(Kind.VALUE, Objects.requireNonNull(text, "text"), false);
    }

    /**
     * Creates an absent result.
     *
     * @param section whether the path names a section
     * @return a new absent result
     */
    @NotNull
    public static StringRead absent(final boolean section) {
        return new StringRead(Kind.ABSENT, null, section);
    }

    /**
     * Creates a computed result.
     *
     * @return a new computed result
     */
    @NotNull
    public static StringRead computed() {
        return new StringRead(Kind.COMPUTED, null, false);
    }

    /**
     * Returns the outcome kind.
     *
     * @return the non-null kind
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns literal text from the value branch.
     *
     * @return the literal or revealed text
     * @throws IllegalStateException unless {@link #kind()} is {@link Kind#VALUE}
     */
    @NotNull
    public String text() {
        if (this.text == null) {
            throw new IllegalStateException("only a value string read has text");
        }
        return this.text;
    }

    /**
     * Reports whether an absent path names a section.
     *
     * @return the section flag, meaningful for {@link Kind#ABSENT}
     */
    public boolean isSection() {
        return this.section;
    }

    /**
     * Returns the outcome kind without value text.
     *
     * @return a non-secret result summary
     */
    @NotNull
    @Override
    public String toString() {
        return "StringRead[" + this.kind + ']';
    }
}
