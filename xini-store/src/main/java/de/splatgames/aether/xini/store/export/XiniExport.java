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

package de.splatgames.aether.xini.store.export;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes what an export of a resolved configuration contains and how it is laid out.
 *
 * <p>An instance is a set of options and nothing else: it holds no value of any key. Both factories return the
 * defaults of their format, and every {@code with} method returns a changed copy. The options are applied by
 * {@link XiniExporter}, which is a pure function of one snapshot, one value supplier and one options value.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=revealSecrets :
 * final XiniExport options = XiniExport.json().withSecrets(XiniExport.Secrets.REVEAL);
 * return XiniExporter.export(snapshot, ExportValues.NONE, options, Cancellation.NONE).text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Defaults of both factories: {@link VolatileValues#FILE}, {@link Secrets#REDACT}, {@link Computed#EVALUATE},
 *       {@link Order#SOURCE}, origins off and {@link #DEFAULT_MAX_LENGTH} as the output limit. The indentation
 *       is 2 for JSON and 0 for flattened XINI.</li>
 *   <li>The value of a {@code secret} key reaches an export through {@link Secrets#REVEAL} only. There is no other
 *       option, system property or default that has this effect. Under {@link Secrets#REDACT} the key is written
 *       without its value: JSON writes the mask {@code ***}, flattened XINI the declared type and the bare placeholder
 *       {@code <redacted>}, which the loader refuses with {@code XINI1033}, so that the export never loads as a
 *       configuration with a value nobody wrote. Under {@link Secrets#OMIT} it is not written. An export made
 *       with {@code REVEAL} holds secret values and has to be treated as a secret by the caller.</li>
 *   <li>{@link Computed#SOURCE} exists for flattened XINI only: JSON has no way to carry a script. A key whose
 *       script takes something from files that the flattened file does not supply again, such as a {@code fn},
 *       {@code const}, {@code struct}, {@code enum}, a {@code local} key or an alias, cannot be written as source and
 *       is refused with {@code XINI4106}. So is a script that reads {@code xini.minor}, when the written header names
 *       another minor version, and a script whose {@code type_name()} names a type of a module, because the export
 *       writes no module name and the call would give another text. A script whose {@code type_name()} is about
 *       built-in types or about types of files without a module stays exportable. A script that names a built-in type
 *       without its path, as {@code List<int>}, is refused as well when the written file declares a unit type of that
 *       name. JSON has no comments either, so
 *       origin comments exist for flattened XINI only.</li>
 *   <li>JSON is laid out by the Aether Nodes JSON writer, which offers compact output and two-space indentation and
 *       nothing in between; {@link #withIndent(int)} accepts 0 and 2 for JSON and is not available for flattened
 *       XINI.</li>
 *   <li>The output limit counts characters of the whole text, the final line feed included. An export that would
 *       exceed it is refused with {@code XINI4105} before the text is built.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A {@code with} method that changes nothing returns the receiver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniExporter
 */
public final class XiniExport {

    /**
     * The default output limit in characters, the limit of the default Aether Nodes JSON reader, so that a default
     * JSON export can always be read back with default limits as far as its length is concerned.
     */
    public static final int DEFAULT_MAX_LENGTH = 67_108_864;

    /**
     * The format of the exported text.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Format {

        /**
         * A JSON document: sections are objects, keys are members, a quantity is the object of its amount and its
         * unit, as {@link ExportSink#json()} describes.
         */
        JSON,

        /**
         * A XINI file without includes, symbols, conditionals and overrides that loads to the same values.
         */
        FLAT_XINI
    }

    /**
     * Which value a {@code volatile} key contributes.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum VolatileValues {

        /**
         * The value written in the file.
         */
        FILE,

        /**
         * The value the value supplier holds in memory, or the file value where it holds none.
         */
        CURRENT
    }

    /**
     * What happens to the value of a {@code secret} key.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch. The default stays {@link #REDACT}, and a new constant never reveals more than
     * {@link #REDACT} unless its name says so.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Secrets {

        /**
         * The key is written without its value: JSON writes the mask {@code ***}, flattened XINI the placeholder
         * {@code <redacted>}, which no XINI file loads. This is the default.
         */
        REDACT,

        /**
         * The key is not written.
         */
        OMIT,

        /**
         * The key is written with its real value. The output then holds secret values and must be treated as a
         * secret.
         */
        REVEAL
    }

    /**
     * What happens to a computed key, a key whose value is a script.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Computed {

        /**
         * The key is written with the value the value supplier evaluated. Needs script mode {@code allow} for
         * every computed key that is not masked.
         */
        EVALUATE,

        /**
         * The key is written with its script text. Flattened XINI only; needs script mode {@code text} or
         * {@code allow}.
         *
         * <p>The contract: an export written with this option loads again with the same host and gives the same
         * values; every other export is refused. A key is written as source only when everything its script and its
         * declared type take from files is supplied again by the written file: a built-in, a host function or host
         * constant, a key that the export writes in the definition that the configuration uses, or a unit type that
         * the export writes under its own name. Unit types that only scripts name are declared in the written file.
         * Everything else a file declares is refused with {@code XINI4106}, naming the first thing in the order of the
         * script: a function, constant, structure or enumeration, a function of a section, a {@code local} key, a key
         * whose definition lost to another, an alias made by {@code use}, a name qualified with a module, a
         * preprocessor symbol, a unit type written under another name, a unit that a script writes without its type
         * while the written file holds a second unit type with it, a built-in type such as {@code List} that a
         * script writes without its path while the written file declares a unit with that name, and a host
         * function or a capability that a file declares with {@code extern}. The flattened file holds no
         * {@code script { extern ... }} block yet, so a project whose scripts call such functions cannot be exported
         * as source; export the values instead. A script that a file shows as text is written under
         * {@code #scripts text} when no script runs; next to scripts that run it is refused, so that no text starts to
         * run. The script of a {@code secret} key is refused without naming what it uses.
         */
        SOURCE,

        /**
         * The key is not written.
         */
        OMIT
    }

    /**
     * The order of keys and sections.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Order {

        /**
         * The order of the resolved snapshot: files in load order, keys in file order.
         */
        SOURCE,

        /**
         * Keys and sections sorted by path, segment by segment, by Unicode code point.
         */
        SORTED
    }

    /**
     * The output format.
     */
    @NotNull
    private final Format format;

    /**
     * Which value volatile keys contribute.
     */
    @NotNull
    private final VolatileValues volatileValues;

    /**
     * The secret policy.
     */
    @NotNull
    private final Secrets secrets;

    /**
     * The computed-key policy.
     */
    @NotNull
    private final Computed computed;

    /**
     * The output order.
     */
    @NotNull
    private final Order order;

    /**
     * The JSON indentation, 0 or 2; 0 for flattened XINI.
     */
    private final int indent;

    /**
     * Whether keys carry a comment naming their origin.
     */
    private final boolean origins;

    /**
     * The output limit in characters.
     */
    private final int maxLength;

    /**
     * Creates one options value.
     *
     * @param format the output format
     * @param volatileValues the volatile-value policy
     * @param secrets the secret policy
     * @param computed the computed-key policy
     * @param order the output order
     * @param indent the JSON indentation
     * @param origins whether origin comments are written
     * @param maxLength the output limit
     */
    private XiniExport(@NotNull final Format format, @NotNull final VolatileValues volatileValues,
                       @NotNull final Secrets secrets, @NotNull final Computed computed, @NotNull final Order order,
                       final int indent, final boolean origins, final int maxLength) {
        this.format = format;
        this.volatileValues = volatileValues;
        this.secrets = secrets;
        this.computed = computed;
        this.order = order;
        this.indent = indent;
        this.origins = origins;
        this.maxLength = maxLength;
    }

    /**
     * Returns the default options of a JSON export.
     *
     * @return JSON with two-space indentation, file values, redacted secrets and evaluated computed keys
     */
    @NotNull
    @Contract(pure = true)
    public static XiniExport json() {
        return new XiniExport(Format.JSON, VolatileValues.FILE, Secrets.REDACT, Computed.EVALUATE, Order.SOURCE, 2,
                false, DEFAULT_MAX_LENGTH);
    }

    /**
     * Returns the default options of a flattened-XINI export.
     *
     * @return flattened XINI without origin comments, with file values, redacted secrets and evaluated computed keys
     */
    @NotNull
    @Contract(pure = true)
    public static XiniExport flatXini() {
        return new XiniExport(Format.FLAT_XINI, VolatileValues.FILE, Secrets.REDACT, Computed.EVALUATE, Order.SOURCE,
                0, false, DEFAULT_MAX_LENGTH);
    }

    /**
     * Returns the output format.
     *
     * @return the format chosen by the factory
     */
    @NotNull
    @Contract(pure = true)
    public Format format() {
        return this.format;
    }

    /**
     * Returns which value a volatile key contributes.
     *
     * @return the volatile-value policy; {@link VolatileValues#FILE} by default
     */
    @NotNull
    @Contract(pure = true)
    public VolatileValues volatileValues() {
        return this.volatileValues;
    }

    /**
     * Returns what happens to the value of a secret key.
     *
     * @return the secret policy; {@link Secrets#REDACT} by default
     */
    @NotNull
    @Contract(pure = true)
    public Secrets secrets() {
        return this.secrets;
    }

    /**
     * Returns what happens to a computed key.
     *
     * @return the computed-key policy; {@link Computed#EVALUATE} by default
     */
    @NotNull
    @Contract(pure = true)
    public Computed computed() {
        return this.computed;
    }

    /**
     * Returns the order of keys and sections.
     *
     * @return the output order; {@link Order#SOURCE} by default
     */
    @NotNull
    @Contract(pure = true)
    public Order order() {
        return this.order;
    }

    /**
     * Returns the JSON indentation.
     *
     * @return 2 for indented JSON, 0 for compact JSON and for flattened XINI, where it has no meaning
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2) int indent() {
        return this.indent;
    }

    /**
     * Reports whether each key is followed by a comment naming the file and line it comes from.
     *
     * @return {@code true} for origin comments; always {@code false} for JSON
     */
    @Contract(pure = true)
    public boolean origins() {
        return this.origins;
    }

    /**
     * Returns the output limit.
     *
     * @return the largest number of characters of the exported text, the final line feed included; at least 1
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int maxLength() {
        return this.maxLength;
    }

    /**
     * Returns a copy that treats volatile keys as given.
     *
     * @param values the volatile-value policy
     * @return this instance when the policy is unchanged, otherwise a copy
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withVolatileValues(@NotNull final VolatileValues values) {
        Objects.requireNonNull(values, "values");
        if (values == this.volatileValues) {
            return this;
        }
        return new XiniExport(this.format, values, this.secrets, this.computed, this.order, this.indent,
                this.origins, this.maxLength);
    }

    /**
     * Returns a copy with another secret policy.
     *
     * <p>{@link Secrets#REVEAL} is the only way a secret value enters an export. The output of such an export holds
     * secret values; every other view of the export - its {@code toString}, its diagnostics - stays free of them.
     *
     * @param secrets the secret policy
     * @return this instance when the policy is unchanged, otherwise a copy
     * @throws NullPointerException if {@code secrets} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withSecrets(@NotNull final Secrets secrets) {
        Objects.requireNonNull(secrets, "secrets");
        if (secrets == this.secrets) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, secrets, this.computed, this.order, this.indent,
                this.origins, this.maxLength);
    }

    /**
     * Returns a copy with another computed-key policy.
     *
     * @param computed the computed-key policy
     * @return this instance when the policy is unchanged, otherwise a copy
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws IllegalArgumentException if {@code computed} is {@link Computed#SOURCE} and the format is JSON
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withComputed(@NotNull final Computed computed) {
        Objects.requireNonNull(computed, "computed");
        if (computed == Computed.SOURCE && this.format == Format.JSON) {
            throw new IllegalArgumentException("Computed.SOURCE exists for flattened XINI only");
        }
        if (computed == this.computed) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, this.secrets, computed, this.order, this.indent,
                this.origins, this.maxLength);
    }

    /**
     * Returns a copy with another output order.
     *
     * @param order the output order
     * @return this instance when the order is unchanged, otherwise a copy
     * @throws NullPointerException if {@code order} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withOrder(@NotNull final Order order) {
        Objects.requireNonNull(order, "order");
        if (order == this.order) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, this.secrets, this.computed, order, this.indent,
                this.origins, this.maxLength);
    }

    /**
     * Returns a copy with another JSON indentation.
     *
     * @param indent 0 for compact JSON or 2 for two spaces per level
     * @return this instance when the indentation is unchanged, otherwise a copy
     * @throws IllegalStateException if the format is flattened XINI
     * @throws IllegalArgumentException if {@code indent} is neither 0 nor 2
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withIndent(final int indent) {
        if (this.format != Format.JSON) {
            throw new IllegalStateException("the indentation exists for JSON only");
        }
        if (indent != 0 && indent != 2) {
            throw new IllegalArgumentException("the indentation must be 0 or 2, got " + indent);
        }
        if (indent == this.indent) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, this.secrets, this.computed, this.order, indent,
                this.origins, this.maxLength);
    }

    /**
     * Returns a copy that writes, or no longer writes, a comment naming the origin of each key.
     *
     * <p>The comment has the form {@code # name:line}, with the name of the file that holds the winning definition of
     * the key.
     *
     * @param origins whether origin comments are written
     * @return this instance when the flag is unchanged, otherwise a copy
     * @throws IllegalStateException if {@code origins} is {@code true} and the format is JSON, which has no comments
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withOrigins(final boolean origins) {
        if (origins && this.format == Format.JSON) {
            throw new IllegalStateException("JSON has no comments, so it has no origin comments");
        }
        if (origins == this.origins) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, this.secrets, this.computed, this.order, this.indent,
                origins, this.maxLength);
    }

    /**
     * Returns a copy with another output limit.
     *
     * @param maxLength the largest number of characters of the exported text, the final line feed included
     * @return this instance when the limit is unchanged, otherwise a copy
     * @throws IllegalArgumentException if {@code maxLength} is less than 1
     */
    @NotNull
    @Contract(pure = true)
    public XiniExport withMaxLength(@Range(from = 1, to = Integer.MAX_VALUE) final int maxLength) {
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be at least 1, got " + maxLength);
        }
        if (maxLength == this.maxLength) {
            return this;
        }
        return new XiniExport(this.format, this.volatileValues, this.secrets, this.computed, this.order,
                this.indent, this.origins, maxLength);
    }

    /**
     * Compares all options.
     *
     * @param other the object to compare with
     * @return {@code true} for an instance with the same format and options
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniExport that && this.format == that.format
                && this.volatileValues == that.volatileValues && this.secrets == that.secrets
                && this.computed == that.computed && this.order == that.order && this.indent == that.indent
                && this.origins == that.origins && this.maxLength == that.maxLength);
    }

    /**
     * Returns a hash code over all options.
     *
     * @return a hash code consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        int hash = this.format.ordinal();
        hash = 31 * hash + this.volatileValues.ordinal();
        hash = 31 * hash + this.secrets.ordinal();
        hash = 31 * hash + this.computed.ordinal();
        hash = 31 * hash + this.order.ordinal();
        hash = 31 * hash + this.indent;
        hash = 31 * hash + (this.origins ? 1 : 0);
        return 31 * hash + this.maxLength;
    }

    /**
     * Describes the options.
     *
     * @return all options in one line, for example {@code XiniExport[format=JSON, volatile=FILE, ...]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniExport[format=" + this.format + ", volatile=" + this.volatileValues + ", secrets=" + this.secrets
                + ", computed=" + this.computed + ", order=" + this.order + ", indent=" + this.indent
                + ", origins=" + this.origins + ", maxLength=" + this.maxLength + ']';
    }
}
