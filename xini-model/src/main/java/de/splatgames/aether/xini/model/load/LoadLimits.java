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

package de.splatgames.aether.xini.model.load;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Defines finite resource bounds for one model load.
 *
 * <p>No value means unlimited. The root file has include depth zero, file counts include the root, and byte limits
 * count encoded bytes including a byte-order mark. The default and strict presets are immutable shared values.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=loadLimits :
 *         final int maximumKeys = LoadLimits.defaults().withMaxKeys(1_000).maxKeys();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * <p>The modules of the standard library that a file includes with {@code xini:} count toward neither
 * {@link #maxFiles()} nor a byte limit nor {@link #maxIncludeDepth()}: their text is fixed and part of XINI. An include
 * directive that names one still counts toward the number of include requests, which bounds the work of a load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadLimits {

    /**
     * Maximum supported include depth.
     */
    public static final int MAX_INCLUDE_DEPTH_CEILING = 1_024;
    /**
     * Maximum supported file count.
     */
    public static final int MAX_FILES_CEILING = 65_536;
    /**
     * Maximum byte limit accepted by the model decoder.
     */
    public static final int MAX_FILE_BYTES_CEILING = 2_147_483_639;
    /**
     * Maximum key count below the query engine dependency ceiling.
     */
    public static final int MAX_KEYS_CEILING = 1_000_000;
    /**
     * Maximum supported header-symbol count.
     */
    public static final int MAX_HEADER_SYMBOLS_CEILING = 65_536;
    /**
     * Maximum supported include-request count.
     */
    public static final int MAX_INCLUDE_REQUESTS_CEILING = 1_000_000;

    /**
     * Shared ordinary preset.
     */
    @NotNull
    private static final LoadLimits DEFAULTS = new LoadLimits(
            16, 256, 1_048_576, 16_777_216L, 100_000, 1_024, 10_000, 10_000_000L);
    /**
     * Shared stricter preset.
     */
    @NotNull
    private static final LoadLimits STRICT = new LoadLimits(
            4, 32, 131_072, 2_097_152L, 10_000, 128, 1_000, 1_000_000L);

    /**
     * Maximum include depth.
     */
    private final int maxIncludeDepth;
    /**
     * Maximum number of files.
     */
    private final int maxFiles;
    /**
     * Maximum encoded bytes in one file.
     */
    private final int maxFileBytes;
    /**
     * Maximum encoded bytes in the load.
     */
    private final long maxTotalBytes;
    /**
     * Maximum distinct key count.
     */
    private final int maxKeys;
    /**
     * Maximum header-symbol count.
     */
    private final int maxHeaderSymbols;
    /**
     * Maximum include-request count.
     */
    private final int maxIncludeRequests;
    /**
     * Maximum model work steps.
     */
    private final long maxLoadSteps;

    /**
     * Stores a fully validated limit set.
     *
     * @param maxIncludeDepth maximum include depth
     * @param maxFiles maximum file count
     * @param maxFileBytes maximum bytes per file
     * @param maxTotalBytes maximum bytes per load
     * @param maxKeys maximum distinct key count
     * @param maxHeaderSymbols maximum header-symbol count
     * @param maxIncludeRequests maximum include-request count
     * @param maxLoadSteps maximum work-step count
     */
    private LoadLimits(final int maxIncludeDepth, final int maxFiles, final int maxFileBytes,
                       final long maxTotalBytes, final int maxKeys, final int maxHeaderSymbols,
                       final int maxIncludeRequests, final long maxLoadSteps) {
        this.maxIncludeDepth = maxIncludeDepth;
        this.maxFiles = maxFiles;
        this.maxFileBytes = maxFileBytes;
        this.maxTotalBytes = maxTotalBytes;
        this.maxKeys = maxKeys;
        this.maxHeaderSymbols = maxHeaderSymbols;
        this.maxIncludeRequests = maxIncludeRequests;
        this.maxLoadSteps = maxLoadSteps;
    }

    /**
     * Returns the ordinary finite limits.
     *
     * @return the shared default preset
     */
    @NotNull
    @Contract(pure = true)
    public static LoadLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the stricter finite limits.
     *
     * @return the shared strict preset
     */
    @NotNull
    @Contract(pure = true)
    public static LoadLimits strict() {
        return STRICT;
    }

    /**
     * Returns the maximum include depth, with the root at zero.
     *
     * @return the maximum include depth
     */
    public @Range(from = 0, to = MAX_INCLUDE_DEPTH_CEILING) int maxIncludeDepth() {
        return this.maxIncludeDepth;
    }

    /**
     * Returns the maximum number of distinct files including the root.
     *
     * @return the maximum file count
     */
    public @Range(from = 1, to = MAX_FILES_CEILING) int maxFiles() {
        return this.maxFiles;
    }

    /**
     * Returns the maximum encoded bytes in one file including its mark.
     *
     * @return the maximum bytes per file
     */
    public @Range(from = 1, to = MAX_FILE_BYTES_CEILING) int maxFileBytes() {
        return this.maxFileBytes;
    }

    /**
     * Returns the maximum encoded bytes across all files.
     *
     * @return the maximum total bytes
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxTotalBytes() {
        return this.maxTotalBytes;
    }

    /**
     * Returns the maximum distinct key paths in one load.
     *
     * @return the maximum key count
     */
    public @Range(from = 1, to = MAX_KEYS_CEILING) int maxKeys() {
        return this.maxKeys;
    }

    /**
     * Returns the maximum symbols defined by headers.
     *
     * @return the maximum header-symbol count
     */
    public @Range(from = 1, to = MAX_HEADER_SYMBOLS_CEILING) int maxHeaderSymbols() {
        return this.maxHeaderSymbols;
    }

    /**
     * Returns the maximum include requests processed by one load.
     *
     * <p>Every processed directive counts, including cached, skipped and failed requests. The request after the limit
     * is not resolved.
     *
     * @return the maximum include-request count
     */
    public @Range(from = 1, to = MAX_INCLUDE_REQUESTS_CEILING) int maxIncludeRequests() {
        return this.maxIncludeRequests;
    }

    /**
     * Returns the maximum model work steps.
     *
     * @return the maximum load-step count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxLoadSteps() {
        return this.maxLoadSteps;
    }

    /**
     * Returns a copy with another include-depth limit.
     * @param max the limit in {@code [0, 1024]}
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxIncludeDepth(
            @Range(from = 0, to = MAX_INCLUDE_DEPTH_CEILING) final int max) {
        requireRange("maxIncludeDepth", max, 0, MAX_INCLUDE_DEPTH_CEILING);
        return new LoadLimits(max, this.maxFiles, this.maxFileBytes, this.maxTotalBytes, this.maxKeys,
                this.maxHeaderSymbols, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another file-count limit.
     *
     * @param max the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxFiles(@Range(from = 1, to = MAX_FILES_CEILING) final int max) {
        requireRange("maxFiles", max, 1, MAX_FILES_CEILING);
        return new LoadLimits(this.maxIncludeDepth, max, this.maxFileBytes, this.maxTotalBytes, this.maxKeys,
                this.maxHeaderSymbols, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another per-file byte limit.
     *
     * <p>This limit is checked after the file has been read. What bounds the read itself is the byte limit of the
     * decoder of the resolver, see {@code XiniResolvers.decoder}; give it the same value, or a larger file is held in
     * memory before it is refused.
     *
     * @param max the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxFileBytes(@Range(from = 1, to = MAX_FILE_BYTES_CEILING) final int max) {
        requireRange("maxFileBytes", max, 1, MAX_FILE_BYTES_CEILING);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, max, this.maxTotalBytes, this.maxKeys,
                this.maxHeaderSymbols, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another total-byte limit.
     *
     * <p>Once one file does not fit into what is left, every later file of the load is refused without being read,
     * also a small one that would fit. The outcome does not depend on the sizes of later files.
     *
     * @param max the positive limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxTotalBytes(@Range(from = 1, to = Long.MAX_VALUE) final long max) {
        requireRange("maxTotalBytes", max, 1, Long.MAX_VALUE);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, this.maxFileBytes, max, this.maxKeys,
                this.maxHeaderSymbols, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another key limit.
     *
     * @param max the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxKeys(@Range(from = 1, to = MAX_KEYS_CEILING) final int max) {
        requireRange("maxKeys", max, 1, MAX_KEYS_CEILING);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, this.maxFileBytes, this.maxTotalBytes, max,
                this.maxHeaderSymbols, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another symbol limit.
     *
     * @param max the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxHeaderSymbols(
            @Range(from = 1, to = MAX_HEADER_SYMBOLS_CEILING) final int max) {
        requireRange("maxHeaderSymbols", max, 1, MAX_HEADER_SYMBOLS_CEILING);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, this.maxFileBytes, this.maxTotalBytes, this.maxKeys,
                max, this.maxIncludeRequests, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another include-request limit.
     *
     * @param max the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxIncludeRequests(
            @Range(from = 1, to = MAX_INCLUDE_REQUESTS_CEILING) final int max) {
        requireRange("maxIncludeRequests", max, 1, MAX_INCLUDE_REQUESTS_CEILING);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, this.maxFileBytes, this.maxTotalBytes, this.maxKeys,
                this.maxHeaderSymbols, max, this.maxLoadSteps);
    }

    /**
     * Returns a copy with another work-step limit.
     *
     * @param max the positive limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code max} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public LoadLimits withMaxLoadSteps(@Range(from = 1, to = Long.MAX_VALUE) final long max) {
        requireRange("maxLoadSteps", max, 1, Long.MAX_VALUE);
        return new LoadLimits(this.maxIncludeDepth, this.maxFiles, this.maxFileBytes, this.maxTotalBytes, this.maxKeys,
                this.maxHeaderSymbols, this.maxIncludeRequests, max);
    }

    /**
     * Validates one inclusive integer range.
     *
     * @param name limit name
     * @param value candidate
     * @param minimum lower bound
     * @param maximum upper bound
     * @throws IllegalArgumentException if the value is outside the range
     */
    private static void requireRange(@NotNull final String name, final long value, final long minimum,
                                     final long maximum) {
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be in [" + minimum + ", " + maximum + "]: " + value);
        }
    }

    /**
     * Compares all eight finite limits.
     *
     * @param other value to compare
     * @return whether all limits are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LoadLimits that
                && this.maxIncludeDepth == that.maxIncludeDepth && this.maxFiles == that.maxFiles
                && this.maxFileBytes == that.maxFileBytes && this.maxTotalBytes == that.maxTotalBytes
                && this.maxKeys == that.maxKeys && this.maxHeaderSymbols == that.maxHeaderSymbols
                && this.maxIncludeRequests == that.maxIncludeRequests && this.maxLoadSteps == that.maxLoadSteps);
    }

    /**
     * Hashes the eight finite limits in accessor order.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.maxIncludeDepth;
        result = 31 * result + this.maxFiles;
        result = 31 * result + this.maxFileBytes;
        result = 31 * result + Long.hashCode(this.maxTotalBytes);
        result = 31 * result + this.maxKeys;
        result = 31 * result + this.maxHeaderSymbols;
        result = 31 * result + this.maxIncludeRequests;
        return 31 * result + Long.hashCode(this.maxLoadSteps);
    }

    /**
     * Returns every configured limit without source content.
     *
     * @return a bounded limit summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadLimits[includeDepth=" + this.maxIncludeDepth + ", files=" + this.maxFiles + ", fileBytes="
                + this.maxFileBytes + ", totalBytes=" + this.maxTotalBytes + ", keys=" + this.maxKeys
                + ", headerSymbols=" + this.maxHeaderSymbols + ", includeRequests=" + this.maxIncludeRequests
                + ", loadSteps=" + this.maxLoadSteps + ']';
    }
}
