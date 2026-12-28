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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Aggregates the finite syntax, load, script, and reporting limits of a facade loader.
 *
 * <p>There is no unlimited preset. Include and model limits apply while a configuration is loaded. Script limits apply
 * when a computed value is read or a top-level script function is invoked; each such top-level evaluation receives a
 * fresh script budget. {@link #withMaxErrors(int)} limits only the errors retained in the load report and does not stop
 * model loading. Warnings and notes retain the facade's fixed report limits.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeLimits :
 * final XiniLimits limits = XiniLimits.strict().withMaxKeys(500);
 * final XiniConfig config = Xini.loader().limits(limits).load(
 *         XiniSource.text("#xini 1\na = 1\nb = 2\nc = 3\n"));
 * return limits.maxKeys() + ":" + config.getInt("c");
 * }
 * <!-- @formatter:on -->
 *
 * <p>The modules of the standard library that a file includes with {@code xini:} count toward neither
 * {@link #maxFiles()} nor a byte limit: their text is fixed and part of XINI. Their include directives count toward
 * the include depth and the number of include requests like any other.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The two presets are shared immutable instances; every {@code with} method
 * returns a new value, even when the selected limit already has that value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniLimits {

    /**
     * Largest supported facade error-report limit.
     */
    public static final int MAX_ERRORS_CEILING = 100_000;

    /**
     * Error-report limit of the ordinary preset.
     */
    private static final int DEFAULT_MAX_ERRORS = 100;

    /**
     * Error-report limit of the strict preset.
     */
    private static final int STRICT_MAX_ERRORS = 10;

    /**
     * Shared ordinary preset.
     */
    @NotNull
    private static final XiniLimits DEFAULTS = new XiniLimits(SyntaxLimits.defaults(), LoadLimits.defaults(),
            ScriptLimits.defaults(), DEFAULT_MAX_ERRORS, true);

    /**
     * Shared strict preset.
     */
    @NotNull
    private static final XiniLimits STRICT = new XiniLimits(SyntaxLimits.strict(), LoadLimits.strict(),
            ScriptLimits.strict(), STRICT_MAX_ERRORS, false);

    /**
     * Lexer and parser limits.
     */
    @NotNull
    private final SyntaxLimits syntax;

    /**
     * Include, byte, key, and model-work limits.
     */
    @NotNull
    private final LoadLimits load;

    /**
     * Per-evaluation script limits.
     */
    @NotNull
    private final ScriptLimits script;

    /**
     * Maximum retained load errors.
     */
    private final int maxErrors;

    /**
     * Whether the file-system resolver follows links that remain below a granted root.
     */
    private final boolean followsLinks;

    /**
     * Stores one fully validated aggregate.
     *
     * @param syntax lexer and parser limits
     * @param load model loading limits
     * @param script script evaluation limits
     * @param maxErrors maximum retained errors
     * @param followsLinks whether links inside roots are followed
     */
    private XiniLimits(@NotNull final SyntaxLimits syntax, @NotNull final LoadLimits load,
                       @NotNull final ScriptLimits script, final int maxErrors, final boolean followsLinks) {
        this.syntax = syntax;
        this.load = load;
        this.script = script;
        this.maxErrors = maxErrors;
        this.followsLinks = followsLinks;
    }

    /**
     * Returns the ordinary finite preset.
     *
     * <p>It permits include depth 16, 256 files, 1,048,576 bytes per file, 16,777,216 total bytes, 100,000 keys,
     * 32 path segments, and retains 100 errors. Each top-level script evaluation permits 1,000,000 steps, call depth
     * 200, 16,777,216 allocation units, and five seconds. Symbolic links are followed only while their real target
     * remains inside a granted root.
     *
     * @return the shared ordinary preset
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the stricter finite preset.
     *
     * <p>It permits include depth 4, 32 files, 131,072 bytes per file, 2,097,152 total bytes, 10,000 keys, eight path
     * segments, and retains 10 errors. Each top-level script evaluation permits 100,000 steps, call depth 32,
     * 1,048,576 allocation units, and one second. Symbolic links are never followed.
     *
     * @return the shared strict preset
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLimits strict() {
        return STRICT;
    }

    /**
     * Returns the complete lexer and parser limit set.
     *
     * @return immutable syntax limits
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxLimits syntax() {
        return this.syntax;
    }

    /**
     * Returns the complete model loading limit set.
     *
     * @return immutable load limits
     */
    @NotNull
    @Contract(pure = true)
    public LoadLimits load() {
        return this.load;
    }

    /**
     * Returns the complete per-evaluation script limit set.
     *
     * @return immutable script limits
     */
    @NotNull
    @Contract(pure = true)
    public ScriptLimits script() {
        return this.script;
    }

    /**
     * Returns a copy with another complete syntax limit set.
     *
     * @param limits immutable syntax limits
     * @return a new aggregate retaining load, script, reporting, and link settings
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withSyntax(@NotNull final SyntaxLimits limits) {
        return new XiniLimits(Objects.requireNonNull(limits, "limits"), this.load, this.script, this.maxErrors,
                this.followsLinks);
    }

    /**
     * Returns a copy with another complete model loading limit set.
     *
     * @param limits immutable load limits
     * @return a new aggregate retaining syntax, script, reporting, and link settings
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withLoad(@NotNull final LoadLimits limits) {
        return new XiniLimits(this.syntax, Objects.requireNonNull(limits, "limits"), this.script, this.maxErrors,
                this.followsLinks);
    }

    /**
     * Returns a copy with another complete script limit set.
     *
     * @param limits immutable script limits
     * @return a new aggregate retaining syntax, load, reporting, and link settings
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withScript(@NotNull final ScriptLimits limits) {
        return new XiniLimits(this.syntax, this.load, Objects.requireNonNull(limits, "limits"), this.maxErrors,
                this.followsLinks);
    }

    /**
     * Returns a copy with another maximum include depth, counting the root at zero.
     *
     * @param depth depth from zero through {@value LoadLimits#MAX_INCLUDE_DEPTH_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code depth} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxIncludeDepth(
            @Range(from = 0, to = LoadLimits.MAX_INCLUDE_DEPTH_CEILING) final int depth) {
        return this.withLoad(this.load.withMaxIncludeDepth(depth));
    }

    /**
     * Returns a copy with another maximum file count, including the root.
     *
     * @param files count from one through {@value LoadLimits#MAX_FILES_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code files} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxFiles(@Range(from = 1, to = LoadLimits.MAX_FILES_CEILING) final int files) {
        return this.withLoad(this.load.withMaxFiles(files));
    }

    /**
     * Returns a copy with another encoded-byte limit for each file.
     *
     * @param bytes count from one through {@value LoadLimits#MAX_FILE_BYTES_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code bytes} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxFileBytes(
            @Range(from = 1, to = LoadLimits.MAX_FILE_BYTES_CEILING) final int bytes) {
        return this.withLoad(this.load.withMaxFileBytes(bytes));
    }

    /**
     * Returns a copy with another encoded-byte limit for the complete load graph.
     *
     * @param bytes positive total byte count
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code bytes} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxTotalBytes(@Range(from = 1, to = Long.MAX_VALUE) final long bytes) {
        return this.withLoad(this.load.withMaxTotalBytes(bytes));
    }

    /**
     * Returns a copy with another maximum distinct-key count.
     *
     * @param keys count from one through {@value LoadLimits#MAX_KEYS_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code keys} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxKeys(@Range(from = 1, to = LoadLimits.MAX_KEYS_CEILING) final int keys) {
        return this.withLoad(this.load.withMaxKeys(keys));
    }

    /**
     * Returns a copy with another maximum source path depth.
     *
     * @param depth count from one through {@value SyntaxLimits#MAX_PATH_DEPTH_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code depth} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxPathDepth(
            @Range(from = 1, to = SyntaxLimits.MAX_PATH_DEPTH_CEILING) final int depth) {
        return this.withSyntax(this.syntax.withMaxPathDepth(depth));
    }

    /**
     * Returns a copy with another cap on errors retained in a load report.
     *
     * <p>Loading and checking continue beyond this number. The result keeps the first errors in source order and adds
     * {@code XINI5010} when further errors were omitted.
     *
     * @param errors count from one through {@value #MAX_ERRORS_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code errors} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxErrors(@Range(from = 1, to = MAX_ERRORS_CEILING) final int errors) {
        if (errors < 1 || errors > MAX_ERRORS_CEILING) {
            throw new IllegalArgumentException("maxErrors must be in [1, 100000]: " + errors);
        }
        return new XiniLimits(this.syntax, this.load, this.script, errors, this.followsLinks);
    }

    /**
     * Returns a copy with another maximum script step count per top-level evaluation.
     *
     * @param steps positive finite step count
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code steps} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxScriptSteps(@Range(from = 1, to = Long.MAX_VALUE) final long steps) {
        return this.withScript(this.script.withMaxSteps(steps));
    }

    /**
     * Returns a copy with another maximum active guest-call depth.
     *
     * @param depth count from one through {@value ScriptLimits#MAX_CALL_DEPTH_CEILING}
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code depth} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxScriptCallDepth(
            @Range(from = 1, to = ScriptLimits.MAX_CALL_DEPTH_CEILING) final int depth) {
        return this.withScript(this.script.withMaxCallDepth(depth));
    }

    /**
     * Returns a copy with another maximum script allocation-unit count per top-level evaluation.
     *
     * @param units positive finite allocation-unit count
     * @return a new aggregate
     * @throws IllegalArgumentException if {@code units} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withMaxScriptAllocation(@Range(from = 1, to = Long.MAX_VALUE) final long units) {
        return this.withScript(this.script.withMaxAllocationUnits(units));
    }

    /**
     * Returns a copy with another elapsed-time backstop per top-level script evaluation.
     *
     * @param deadline duration from one nanosecond through one hour
     * @return a new aggregate
     * @throws NullPointerException if {@code deadline} is {@code null}
     * @throws IllegalArgumentException if {@code deadline} is zero, negative, or greater than one hour
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniLimits withScriptDeadline(@NotNull final Duration deadline) {
        return this.withScript(this.script.withDeadline(Objects.requireNonNull(deadline, "deadline")));
    }

    /**
     * Returns the maximum include depth, with the root at zero.
     *
     * @return configured include depth
     */
    public @Range(from = 0, to = LoadLimits.MAX_INCLUDE_DEPTH_CEILING) int maxIncludeDepth() {
        return this.load.maxIncludeDepth();
    }

    /**
     * Returns the maximum distinct file count, including the root.
     *
     * @return configured file count
     */
    public @Range(from = 1, to = LoadLimits.MAX_FILES_CEILING) int maxFiles() {
        return this.load.maxFiles();
    }

    /**
     * Returns the maximum encoded bytes in one file, including a byte-order mark.
     *
     * @return configured per-file byte count
     */
    public @Range(from = 1, to = LoadLimits.MAX_FILE_BYTES_CEILING) int maxFileBytes() {
        return this.load.maxFileBytes();
    }

    /**
     * Returns the maximum encoded bytes across the complete load graph.
     *
     * @return configured total byte count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxTotalBytes() {
        return this.load.maxTotalBytes();
    }

    /**
     * Returns the maximum distinct key count.
     *
     * @return configured key count
     */
    public @Range(from = 1, to = LoadLimits.MAX_KEYS_CEILING) int maxKeys() {
        return this.load.maxKeys();
    }

    /**
     * Returns the maximum number of path segments accepted in source.
     *
     * @return configured path depth
     */
    public @Range(from = 1, to = SyntaxLimits.MAX_PATH_DEPTH_CEILING) int maxPathDepth() {
        return this.syntax.maxPathDepth();
    }

    /**
     * Returns the maximum number of errors retained in a load report.
     *
     * @return configured reporting cap
     */
    public @Range(from = 1, to = MAX_ERRORS_CEILING) int maxErrors() {
        return this.maxErrors;
    }

    /**
     * Returns the maximum script steps per top-level evaluation.
     *
     * @return configured step count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxScriptSteps() {
        return this.script.maxSteps();
    }

    /**
     * Returns the maximum active guest-call depth.
     *
     * @return configured guest-call depth
     */
    public @Range(from = 1, to = ScriptLimits.MAX_CALL_DEPTH_CEILING) int maxScriptCallDepth() {
        return this.script.maxCallDepth();
    }

    /**
     * Returns the maximum script allocation units per top-level evaluation.
     *
     * @return configured allocation-unit count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxScriptAllocation() {
        return this.script.maxAllocationUnits();
    }

    /**
     * Returns the elapsed-time backstop per top-level script evaluation.
     *
     * @return configured positive finite deadline
     */
    @NotNull
    public Duration scriptDeadline() {
        return this.script.deadline();
    }

    /**
     * Reports whether links whose real targets remain inside granted roots are followed.
     *
     * @return {@code true} for the ordinary preset and copies derived from it
     */
    boolean followsSymbolicLinks() {
        return this.followsLinks;
    }

    /**
     * Compares all three layer limits, the reporting cap, and the link policy.
     *
     * @param other candidate value
     * @return whether every setting is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniLimits that
                && this.maxErrors == that.maxErrors && this.followsLinks == that.followsLinks
                && this.syntax.equals(that.syntax) && this.load.equals(that.load) && this.script.equals(that.script));
    }

    /**
     * Hashes all five aggregate parts structurally.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.syntax.hashCode();
        result = 31 * result + this.load.hashCode();
        result = 31 * result + this.script.hashCode();
        result = 31 * result + this.maxErrors;
        return 31 * result + Boolean.hashCode(this.followsLinks);
    }

    /**
     * Returns every finite setting without configuration or secret values.
     *
     * @return bounded aggregate summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniLimits[syntax=" + this.syntax + ", load=" + this.load + ", script=" + this.script
                + ", maxErrors=" + this.maxErrors + ", symbolicLinks="
                + (this.followsLinks ? "follow" : "never") + ']';
    }
}
