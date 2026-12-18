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

package de.splatgames.aether.xini.model;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one defining site by file, one-based line and code-point column.
 *
 * <p>The conditional flag states whether the definition came from a conditional branch. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniOrigin {

    /**
     * Defining file.
     */
    @NotNull
    private final XiniFile file;
    /**
     * One-based line.
     */
    private final int line;
    /**
     * One-based code-point column.
     */
    private final int column;
    /**
     * Whether a conditional branch contains the definition.
     */
    private final boolean conditional;

    /**
     * Stores one validated origin.
     *
     * @param file defining file
     * @param line one-based line
     * @param column one-based column
     * @param conditional conditional-branch flag
     */
    private XiniOrigin(@NotNull final XiniFile file, final int line, final int column, final boolean conditional) {
        this.file = file;
        this.line = line;
        this.column = column;
        this.conditional = conditional;
    }

    /**
     * Creates one defining-site descriptor.
     *
     * @param file defining file
     * @param line one-based line
     * @param column one-based column in code points
     * @param conditional whether a conditional branch contains the definition
     * @return a new immutable origin
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if a position is below one
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static XiniOrigin of(@NotNull final XiniFile file,
                                @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                @Range(from = 1, to = Integer.MAX_VALUE) final int column,
                                final boolean conditional) {
        Objects.requireNonNull(file, "file");
        if (line < 1) {
            throw new IllegalArgumentException("line must be at least 1: " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be at least 1: " + column);
        }
        return new XiniOrigin(file, line, column, conditional);
    }

    /**
     * Returns the defining file.
     *
     * @return the file descriptor
     */
    @NotNull
    public XiniFile file() { return this.file; }
    /**
     * Returns the one-based line.
     *
     * @return the line
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int line() { return this.line; }
    /**
     * Returns the one-based code-point column.
     *
     * @return the column
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int column() { return this.column; }
    /**
     * Reports whether a conditional branch contains the definition.
     *
     * @return the conditional flag
     */
    public boolean isConditional() { return this.conditional; }

    /**
     * Compares file, position and conditional flag.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniOrigin that && this.line == that.line
                && this.column == that.column && this.conditional == that.conditional
                && this.file.equals(that.file));
    }

    /**
     * Hashes file, position and conditional flag.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * (31 * this.file.hashCode() + this.line) + this.column) + (this.conditional ? 1 : 0);
    }

    /**
     * Returns the bounded file name and position without source text.
     *
     * @return a defining-site summary
     */
    @NotNull
    @Override
    public String toString() {
        final String name = this.file.name();
        final String bounded;
        if (name.length() <= 200) {
            bounded = name;
        } else {
            int start = name.length() - 200;
            if (Character.isLowSurrogate(name.charAt(start))) {
                start++;
            }
            bounded = "..." + name.substring(start);
        }
        return bounded + ':' + this.line + ':' + this.column;
    }
}
