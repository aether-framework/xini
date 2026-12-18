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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable ordered list of runtime carriers with cached structural metadata.
 *
 * <p>The charged factory validates the configured length before copying. Java equality is iterative and uses Java
 * floating-point object equality; script equality is provided separately by {@link Values#equal(ExecutionContext,
 * Object, Object)}. String forms reveal only the element count.
 *
 * <p>{@link #with(ExecutionContext, long, Object)} and {@link #plus(ExecutionContext, int, Object)} return changed
 * copies. They are cheap for a list of any size because copy and original share what is equal in both.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=runtimeList :
 * final XiniType type = XiniType.listOf(XiniType.INT);
 * final XiniValue model = new XiniValue.ListValue(
 *         List.of(XiniValue.of(1), XiniValue.of(2), XiniValue.of(3)), type, null);
 * final XiniList list = (XiniList) Values.fromModel(model, type, VariantTypes.NONE);
 * return list.size() + " " + list.weight();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances own their storage, are immutable and are safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniList {

    /**
     * Shared uncharged empty carrier.
     */
    @NotNull
    private static final XiniList EMPTY = new XiniList(Elements.of(new Object[0], null));

    /**
     * Elements, which are the list view as well.
     */
    @NotNull
    private final Elements elements;

    /**
     * Creates the carrier of stored elements.
     *
     * @param elements element storage
     */
    private XiniList(@NotNull final Elements elements) {
        this.elements = elements;
    }

    /**
     * Returns the shared uncharged empty list carrier.
     *
     * <p>An empty list literal still uses {@link #of(ExecutionContext, int, List)} and therefore charges its one
     * container allocation unit.
     *
     * @return the shared empty carrier
     */
    @NotNull
    @Contract(pure = true)
    public static XiniList empty() {
        return EMPTY;
    }

    /**
     * Validates, charges and copies a list of carriers.
     *
     * @param context active execution context
     * @param maxLength configured list-length limit
     * @param elements source elements
     * @return a new immutable carrier, including for an empty source
     * @throws NullPointerException if {@code context}, {@code elements} or an element is {@code null}
     * @throws IllegalArgumentException if the limit is invalid or the source changes size while copied
     * @throws XiniTrap with {@code XINI3013} when the source exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniList of(@NotNull final ExecutionContext context, final int maxLength,
                              @NotNull final List<?> elements) {
        Objects.requireNonNull(elements, "elements");
        final int size = elements.size();
        Charges.list(context, size, maxLength);
        context.checkpoint();
        return new XiniList(Elements.of(copy(elements, size, "elements", context), context));
    }

    /**
     * Copies elements whose list the caller has already charged.
     *
     * <p>Nothing is charged here. The factory exists for functions that must charge before they compute the elements,
     * which they do with {@link Charges#list(ExecutionContext, long, int)}.
     *
     * @param context active execution context, polled for cancellation
     * @param elements elements in order
     * @return an immutable list carrier
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if the size of {@code elements} changes while it is copied
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public static XiniList ofCharged(@NotNull final ExecutionContext context, @NotNull final List<?> elements) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(elements, "elements");
        context.checkpoint();
        return new XiniList(Elements.of(copy(elements, elements.size(), "elements", context), context));
    }

    /**
     * Validates, charges and builds a list of pairs.
     *
     * <p>The pairs are tuples of two fields. The list charges one unit and four per pair: one for the element and three
     * for the tuple. Everything is charged before the first pair exists.
     *
     * @param context active execution context
     * @param maxLength configured list length limit
     * @param firsts first fields in order
     * @param seconds second fields in order
     * @return an immutable list carrier
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if the lists differ in size or the limit is outside its supported range
     * @throws XiniTrap with {@code XINI3013} if the number of pairs exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public static XiniList pairs(@NotNull final ExecutionContext context, final int maxLength,
                                 @NotNull final List<?> firsts, @NotNull final List<?> seconds) {
        Objects.requireNonNull(firsts, "firsts");
        Objects.requireNonNull(seconds, "seconds");
        final int size = firsts.size();
        if (seconds.size() != size) {
            throw new IllegalArgumentException("a pair needs two fields, but there are " + size + " first and "
                    + seconds.size() + " second ones");
        }
        Charges.list(context, size, maxLength);
        context.allocate(Charges.compositeUnits(2L) * size);
        final Object[] pairs = new Object[size];
        for (int index = 0; index < size; index++) {
            Elements.poll(context, index);
            pairs[index] = XiniVariant.adopt(XiniVariant.Family.TUPLE, null, 0, "", new Object[]{
                    Objects.requireNonNull(firsts.get(index), "first"),
                    Objects.requireNonNull(seconds.get(index), "second")});
        }
        return new XiniList(Elements.of(pairs, context));
    }

    /**
     * Adopts storage produced by the model boundary without charging or copying.
     *
     * @param owned exclusively owned element storage
     * @return an immutable list carrier
     * @throws NullPointerException if the array or an element is {@code null}
     */
    @NotNull
    static XiniList adopt(@NotNull final Object[] owned) {
        Objects.requireNonNull(owned, "owned");
        for (int index = 0; index < owned.length; index++) {
            Objects.requireNonNull(owned[index], "owned[" + index + "]");
        }
        return owned.length == 0 ? EMPTY : new XiniList(Elements.of(owned, null));
    }

    /**
     * Returns the number of elements.
     *
     * @return the list size
     */
    @Contract(pure = true)
    public int size() {
        return this.elements.size();
    }

    /**
     * Reports whether the list has no elements.
     *
     * @return {@code true} exactly for an empty list
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.elements.isEmpty();
    }

    /**
     * Returns an element for trusted Java-side indexing.
     *
     * @param index zero-based index
     * @return the stored carrier
     * @throws IndexOutOfBoundsException if {@code index} is outside the list
     */
    @NotNull
    @Contract(pure = true)
    public Object get(final int index) {
        return this.elements.get(index);
    }

    /**
     * Returns an element for script indexing or raises a language trap.
     *
     * @param context active context used to capture an index trap
     * @param index zero-based script index
     * @return the stored carrier
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws XiniTrap with {@code XINI3004} if {@code index} is outside the list
     */
    @NotNull
    public Object at(@NotNull final ExecutionContext context, final long index) {
        Objects.requireNonNull(context, "context");
        requireIndex(context, index);
        return this.elements.get((int) index);
    }

    /**
     * Returns a list in which one element is replaced, or raises a language trap.
     *
     * <p>This list does not change. The copy shares its storage with this list except for one path of the storage tree,
     * so the cost grows with the logarithm of the size and is bounded by the same constant for every list. Nothing is
     * charged: the caller charges the change with {@link Charges#change(ExecutionContext, List)} first.
     *
     * @param context active context used to capture an index trap
     * @param index zero-based script index
     * @param value new element
     * @return the changed copy
     * @throws NullPointerException if {@code context} or {@code value} is {@code null}
     * @throws XiniTrap with {@code XINI3004} if {@code index} is outside the list
     */
    @NotNull
    public XiniList with(@NotNull final ExecutionContext context, final long index, @NotNull final Object value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(value, "value");
        requireIndex(context, index);
        return new XiniList(this.elements.with((int) index, value));
    }

    /**
     * Returns a list with one more element at its end.
     *
     * <p>This list does not change. Cost, sharing and charging are those of
     * {@link #with(ExecutionContext, long, Object)}.
     *
     * @param context active context used to capture a length trap
     * @param maxLength configured list-length limit
     * @param value new last element
     * @return the longer copy
     * @throws NullPointerException if {@code context} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the limit is invalid
     * @throws XiniTrap with {@code XINI3013} if the copy would exceed {@code maxLength}
     */
    @NotNull
    public XiniList plus(@NotNull final ExecutionContext context, final int maxLength, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Charges.requireList(context, this.elements.size() + 1L, maxLength);
        return new XiniList(this.elements.plus(value));
    }

    /**
     * Returns a list with one more element at a position, or raises a language trap.
     *
     * <p>This list does not change. The copy shares the elements in front of the position with this list, except for
     * at most 31 of them, and copies the elements behind it once; so the cost grows with the number of elements behind
     * the position. A position equal to the size appends. Nothing is charged: the caller charges the change with
     * {@link Charges#change(ExecutionContext, List, long)} first.
     *
     * @param context active context used to capture a trap and polled for cancellation
     * @param maxLength configured list-length limit
     * @param index zero-based position of the new element, from zero to the size
     * @param value new element
     * @return the longer copy
     * @throws NullPointerException if {@code context} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the limit is invalid
     * @throws XiniTrap with {@code XINI3004} if {@code index} is negative or greater than the size, or with
     *         {@code XINI3013} if the copy would exceed {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public XiniList inserted(@NotNull final ExecutionContext context, final int maxLength, final long index,
                             @NotNull final Object value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(value, "value");
        if (index < 0L || index > this.elements.size()) {
            throw XiniTrap.of(context, XiniRuntimeCodes.INDEX_OUT_OF_RANGE,
                    Arg.number("index", index), Arg.number("length", this.elements.size()));
        }
        Charges.requireList(context, this.elements.size() + 1L, maxLength);
        return new XiniList(this.elements.spliced((int) index, value, context));
    }

    /**
     * Returns a list without the element at a position, or raises a language trap.
     *
     * <p>This list does not change. Cost and sharing are those of
     * {@link #inserted(ExecutionContext, int, long, Object)}. Nothing is charged.
     *
     * @param context active context used to capture a trap and polled for cancellation
     * @param index zero-based position of the element
     * @return the shorter copy
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws XiniTrap with {@code XINI3004} if {@code index} is outside the list
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public XiniList removed(@NotNull final ExecutionContext context, final long index) {
        Objects.requireNonNull(context, "context");
        this.requireIndex(context, index);
        return new XiniList(this.elements.spliced((int) index, null, context));
    }

    /**
     * Returns an unmodifiable view in element order.
     *
     * <p>The view is obtained in constant time. It keeps showing the elements of this list when a changed copy is made.
     *
     * @return the immutable element view
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Object> asList() {
        return this.elements;
    }

    /**
     * Returns the saturated expanded node count.
     *
     * @return one plus the expanded weights of all elements
     */
    @Contract(pure = true)
    public long weight() {
        return this.elements.compositeWeight();
    }

    /**
     * Returns the maximum carrier nesting depth.
     *
     * @return one plus the deepest element, or one for an empty list
     */
    @Contract(pure = true)
    public int depth() {
        return this.elements.compositeDepth();
    }

    /**
     * Compares ordered elements without recursion.
     *
     * @param other value to compare
     * @return {@code true} for an equal ordered carrier structure
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniList that
                && this.elements.size() == that.elements.size() && this.hashCode() == that.hashCode()
                && Walk.javaEqual(this, that));
    }

    /**
     * Returns the deterministic structural hash in constant time.
     *
     * @return list hash
     */
    @Override
    public int hashCode() {
        return Hashes.finish(Hashes.mix(0x41A7_3D21, this.elements.structuralHash()), this.elements.size());
    }

    /**
     * Returns a payload-free structural summary.
     *
     * @return the exact form {@code XiniList[size=n]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniList[size=" + this.elements.size() + ']';
    }

    /**
     * Raises a language trap for a script index outside the list.
     *
     * @param context active context used to capture the trap
     * @param index zero-based script index, compared before it is narrowed
     * @throws XiniTrap with {@code XINI3004} if {@code index} is outside the list
     */
    private void requireIndex(@NotNull final ExecutionContext context, final long index) {
        if (index < 0L || index >= this.elements.size()) {
            throw XiniTrap.of(context, XiniRuntimeCodes.INDEX_OUT_OF_RANGE,
                    Arg.number("index", index), Arg.number("length", this.elements.size()));
        }
    }

    /**
     * Copies one list through exactly one iterator traversal.
     *
     * @param source source list
     * @param expectedSize size observed before charging
     * @param name parameter name for null failures
     * @param context active context for cancellation polling, or {@code null} for trusted boundary data
     * @return exact-size owned storage
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if the iterator yields a different number of elements
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static Object[] copy(@NotNull final List<?> source, final int expectedSize, @NotNull final String name,
                         @Nullable final ExecutionContext context) {
        final Object[] copied = new Object[expectedSize];
        int index = 0;
        for (final Object element : source) {
            Elements.poll(context, index);
            if (index >= expectedSize) {
                throw new IllegalArgumentException(name + " changed while copied");
            }
            copied[index] = Objects.requireNonNull(element, name + '[' + index + ']');
            index++;
        }
        if (index != expectedSize) {
            throw new IllegalArgumentException(name + " changed while copied");
        }
        return copied;
    }
}
