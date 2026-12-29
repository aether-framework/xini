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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Adds serialized live writes to a configuration section.
 *
 * <p>Every write resolves its path relative to this view, plans against the loaded file graph, and atomically publishes
 * either one immutable state or no state. Readers never take the writer lock. A persistent change remains pending until
 * a later save or {@link XiniConfig#discardChanges()}, while a {@code volatile} key changes only the in-memory overlay.
 * Read-only, type, source, policy, encoding, and representation refusals report stable diagnostics and publish nothing.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=liveSet :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nvolatile label = local\n"
 *         + "read-only maximum = 100\n");
 * config.set("server.port", 9090);
 * config.set("server.label", "preview");
 * final String refusal;
 * try {
 *     config.set("server.maximum", 200);
 *     throw new AssertionError("read-only write succeeded");
 * } catch (final XiniReadOnlyException failure) {
 *     refusal = failure.code();
 * }
 * return List.of(config.getInt("server.port"), config.getString("server.label"),
 *         config.isModified("server.port"), config.hasUnsavedChanges(), refusal);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Concurrency</h2>
 * Live configuration views are thread-safe. Writes on all views of one configuration are serialized; reads capture one
 * publication and do not observe a partial transaction. An application callback passed to {@link XiniConfig#edit} is
 * responsible for returning in bounded time because it holds the writer lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniLiveSection extends XiniSection {

    /**
     * Sets one relative key to text.
     *
     * @param path relative dotted key path
     * @param value text value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path or value shape is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, @NotNull final String value);

    /**
     * Sets one relative key to a boolean.
     *
     * @param path relative dotted key path
     * @param value boolean value
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, final boolean value);

    /**
     * Sets one relative key to the one-character text of a {@code char}.
     *
     * <p>The value is written as {@link #set(String, String)} writes {@code String.valueOf(value)}. It is never
     * converted to its numeric code: an integer key refuses it like any other text. For the code, pass
     * {@code (int) value}. A lone surrogate is refused and nothing is stored.
     *
     * @param path relative dotted key path
     * @param value character
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path or value shape is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     * @since 0.2.0
     */
    @Blocking
    default void set(@NotNull final String path, final char value) {
        this.set(path, String.valueOf(value));
    }

    /**
     * Sets one relative key to an integer.
     *
     * @param path relative dotted key path
     * @param value integer value
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, final int value);

    /**
     * Sets one relative key to a long integer.
     *
     * @param path relative dotted key path
     * @param value long value
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, final long value);

    /**
     * Sets one relative key to a single-precision real number.
     *
     * @param path relative dotted key path
     * @param value float value
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, final float value);

    /**
     * Sets one relative key to a double-precision real number.
     *
     * @param path relative dotted key path
     * @param value double value
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, final double value);

    /**
     * Sets one relative key from a supported Java carrier.
     *
     * <p>Supported values are non-script XINI model values; strings, booleans, characters, {@code Byte}, {@code Short},
     * {@code Integer}, {@code Long}, {@code BigInteger}, {@code Float}, {@code Double}, {@code BigDecimal}, durations,
     * periods, quantities, {@code LocalDate}, {@code LocalTime}, {@code LocalDateTime}, {@code OffsetDateTime}, enums,
     * homogeneous lists, and string-keyed homogeneous maps.
     * Conversion is iterative, rejects cycles, and applies the configured bounds before publication.
     *
     * <p>A record registered with {@link XiniLoader.Builder#quantity(String, Class)} is also supported, alone or inside
     * a list or map. It is written as a quantity whose type is, in this order: the type the key declares at that
     * position, without its optional flag, if it is a quantity type of the registered name; else the type of the key's
     * current value there, by the same test; else the first declared type of that name, as {@link
     * XiniSnapshot#findQuantityType(String)} finds it. A record of a type no file declares is refused with {@code
     * XINI4001} for a present key and {@code XINI4012} for a new one, and a count outside the base type of the chosen
     * type with {@code XINI5002}. A quantity equal to the current value changes nothing. Otherwise the count is written
     * in the units of the old literal: with whole amounts when they spell it, so {@code 1minute30sec} set to two
     * minutes becomes {@code 2minute}; else as one amount in the largest of them in which the amount is at least one
     * and has at most three fraction digits, or as many as the old literal had, so {@code 1.5kg} set to 2,500 grams
     * becomes {@code 2.5kg}; else in the largest unit that holds it exactly, and zero in the base unit. A record whose
     * class is not registered is an illegal argument.
     *
     * @param path relative dotted key path
     * @param value supported Java carrier
     * @throws NullPointerException if an argument or composite member is {@code null}
     * @throws IllegalArgumentException if the path, carrier, cycle, depth, homogeneity, or node count is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final String path, @NotNull final Object value);

    /**
     * Sets one key using a parsed path relative to this view.
     *
     * @param path relative parsed key path
     * @param value supported Java carrier
     * @throws NullPointerException if an argument or composite member is {@code null}
     * @throws IllegalArgumentException if the path is root or the carrier shape is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException if the value does not fit the key type
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    void set(@NotNull final XiniPath path, @NotNull final Object value);

    /**
     * Sets the key of a schema declaration, with its path relative to this view, after checking the value against the
     * declaration.
     *
     * <p>Before anything changes, the value is checked against the key's rules ({@link XiniKey#check}) in their order;
     * the first rule it fails, or a rule that throws, refuses the call with {@code XINI5062}. The value is then encoded
     * with the key's codec and written as {@link #set(XiniPath, Object)} writes it, a quantity record included. The
     * written value must read back through the key's codec, so that a later load with the schema accepts it; if it does
     * not, as for a codec whose writer and reader disagree, the call is refused with {@code XINI5061} and nothing
     * changes. A codec that throws while it writes is {@code XINI5061} too, as the codec of
     * {@link XiniKey#ofQuantity(String, String)} does for a quantity of another type name: the exception's message is
     * shown as the reason and the exception is its cause, except for a {@code secret} key, which keeps both back.
     * A codec that writes keys sets each of them as a key of its own below the key's path, nested keys included, in
     * one transaction, so a section path takes the keys and never gains a map value beside it; keys of the section
     * that the codec does not write stay as they are. A path that holds a plain value takes no keys and is
     * {@code XINI4001}. A value of another type than the key in the file
     * is {@code XINI4001}, as for every set. No refusal shows the value: messages name the key, its rule and type
     * names, and a {@code secret} key stays secret. Inside {@link XiniConfig#edit} the call joins the transaction, and
     * a refusal leaves the transaction's earlier changes as they are.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=liveSetKey :
     * final XiniKey<Integer> port = XiniKey.ofInt("server.port")
     *         .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
     * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
     * config.set(port, 9090);
     * String refusal = "";
     * try {
     *     config.set(port, 70_000);
     * } catch (final XiniTypeException failure) {
     *     refusal = failure.code();
     * }
     * return List.of(config.get(port), refusal);
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> Java type of the key
     * @param key typed key declaration; its path is relative to this view
     * @param value value of the key's Java type
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniTypeException with {@code XINI5062} for a failed rule, {@code XINI5061} for a value its codec
     *                           refuses to write, or that the key would not read back, or {@code XINI4001},
     *                           {@code XINI5002} if the value does not fit the key type, or the codec writes keys
     *                           and the key holds a plain value
     * @throws XiniWriteException if another write constraint refuses the change
     */
    @Blocking
    <T> void set(@NotNull final XiniKey<T> key, @NotNull final T value);

    /**
     * Tries to set one relative key and captures only XINI failures.
     *
     * @param path relative dotted key path
     * @param value supported Java carrier
     * @return successful publication result or captured XINI failure
     * @throws NullPointerException if an argument or composite member is {@code null}
     * @throws IllegalArgumentException if the path or carrier shape is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     */
    @NotNull
    @CheckReturnValue
    @Blocking
    XiniEditResult trySet(@NotNull final String path, @NotNull final Object value);

    /**
     * Removes one relative key.
     *
     * @param path relative dotted key path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniWriteException if another write constraint refuses the removal
     */
    @Blocking
    void remove(@NotNull final String path);

    /**
     * Clears the pending and volatile change at one relative key.
     *
     * <p>Reset restores the loaded-file value. A read-only key cannot be reset.
     *
     * @param path relative dotted key path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a transaction is unavailable
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     */
    @Blocking
    void reset(@NotNull final String path);

    /**
     * Replaces a computed expression with one supported Java value.
     *
     * @param path relative dotted key path
     * @param value supported Java carrier
     * @throws NullPointerException if an argument or composite member is {@code null}
     * @throws IllegalArgumentException if the path or carrier shape is invalid
     * @throws IllegalStateException if a live-state limit is exhausted or a transaction is unavailable
     * @throws XiniMissingKeyException if the key is absent
     * @throws XiniTypeException if the key is not computed or the value does not fit its type
     * @throws XiniReadOnlyException if the key or an enclosing section is read-only
     * @throws XiniWriteException if another write constraint refuses the replacement
     */
    @Blocking
    void replaceScript(@NotNull final String path, @NotNull final Object value);

    /**
     * Returns the current write verdict for one relative key.
     *
     * @param path relative dotted key path
     * @return current planner verdict; an absent writable path returns {@link XiniWritability#WRITABLE}
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or empty
     * @throws IllegalStateException if a transaction is unavailable
     */
    @NotNull
    @Blocking
    XiniWritability writability(@NotNull final String path);

    /**
     * Returns a live subsection view at one relative dotted path.
     *
     * @param path relative dotted section path
     * @return this view for the empty path, otherwise a live subsection
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or exceeds the path limit
     */
    @NotNull
    @Override
    XiniLiveSection section(@NotNull final String path);

    /**
     * Returns a live subsection view at one relative parsed path.
     *
     * @param path relative section path
     * @return this view for root, otherwise a live subsection
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the resolved path exceeds the path limit
     */
    @NotNull
    @Override
    XiniLiveSection section(@NotNull final XiniPath path);

    /**
     * Returns immediate live child section views.
     *
     * @return immutable child views in deterministic order
     */
    @NotNull
    @Unmodifiable
    @Override
    List<? extends XiniLiveSection> sections();
}
