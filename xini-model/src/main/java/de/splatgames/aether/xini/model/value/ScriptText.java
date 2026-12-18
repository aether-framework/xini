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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Retains unevaluated script source and its one-based starting location.
 *
 * <p>A complete computed site retains the character sequence between its delimiters exactly as written when its
 * effective mode retains script text. The source is empty when that mode withholds text, when recovery found no closing
 * delimiter, or when the complete body itself is empty. {@link #toString()} deliberately reports only the file,
 * location and UTF-16 length; it never exposes source that may contain private literals.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptSource :
 * final ScriptText script = ScriptText.of(" self.cores * 2 ", "app.xini", 7, 16);
 * return List.of(script.toString(), script.source());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. All operations are constant-time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniValue.Script
 */
public final class ScriptText {

    /**
     * Multiplicative constant used by deterministic hashes.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Exact source text.
     */
    @NotNull
    private final String source;
    /**
     * Display name of the defining file.
     */
    @NotNull
    private final String file;
    /**
     * One-based source line.
     */
    private final int line;
    /**
     * One-based source column in code points.
     */
    private final int column;
    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Stores checked script source and location.
     *
     * @param source exact source text
     * @param file non-empty file display name
     * @param line one-based line
     * @param column one-based code-point column
     */
    private ScriptText(@NotNull final String source, @NotNull final String file, final int line, final int column) {
        this.source = source;
        this.file = file;
        this.line = line;
        this.column = column;
        this.hash = finish(mix(mix(mix(mix(1, source.hashCode()), file.hashCode()), line), column));
    }

    /**
     * Creates retained script source at a source location.
     *
     * @param source the exact text, including blanks
     * @param file the non-empty file display name
     * @param line the one-based starting line
     * @param column the one-based starting column counted in code points
     * @return a new retained script source
     * @throws NullPointerException if {@code source} or {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is empty or a location coordinate is less than one
     */
    @NotNull
    @Contract(value = "null, _, _, _ -> fail; _, null, _, _ -> fail; _, _, _, _ -> new", pure = true)
    public static ScriptText of(@NotNull final String source, @NotNull final String file,
                                @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                @Range(from = 1, to = Integer.MAX_VALUE) final int column) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(file, "file");
        if (file.isEmpty()) {
            throw new IllegalArgumentException("file is empty");
        }
        if (line < 1) {
            throw new IllegalArgumentException("line must be at least 1, got " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be at least 1, got " + column);
        }
        return new ScriptText(source, file, line, column);
    }

    /**
     * Returns retained script text, or no text for an unterminated or withheld computed site.
     *
     * @return the untrimmed source, or an empty string when source is unavailable
     */
    @NotNull
    @Contract(pure = true)
    public String source() {
        return this.source;
    }

    /**
     * Returns the display name of the defining file.
     *
     * @return the non-empty file display name
     */
    @NotNull
    @Contract(pure = true)
    public String file() {
        return this.file;
    }

    /**
     * Returns the one-based starting line.
     *
     * @return the line number
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int line() {
        return this.line;
    }

    /**
     * Returns the one-based starting column counted in code points.
     *
     * @return the column number
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int column() {
        return this.column;
    }

    /**
     * Compares source text and all location fields.
     *
     * @param other the value to compare
     * @return {@code true} for equal source and location
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof ScriptText script
                && this.line == script.line && this.column == script.column
                && this.source.equals(script.source) && this.file.equals(script.file));
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a bounded location description without exposing the script source.
     *
     * @return the file, line, column and source length
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptText[" + preview(this.file) + ":" + this.line + ":" + this.column + ", "
                + this.source.length() + " chars]";
    }

    /**
     * Produces a bounded display-name rendering without splitting a surrogate pair.
     *
     * @param text the text to abbreviate
     * @return at most 64 UTF-16 units, followed by an ellipsis when abbreviated
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Adds one field hash to the deterministic fold.
     *
     * @param hash the accumulated hash
     * @param value the field hash
     * @return the mixed value
     */
    private static int mix(final int hash, final int value) {
        return (hash ^ value) * HASH_MULTIPLIER;
    }

    /**
     * Avalanches the deterministic fold.
     *
     * @param hash the accumulated hash
     * @return the final hash
     */
    private static int finish(final int hash) {
        return hash ^ (hash >>> 15);
    }
}
