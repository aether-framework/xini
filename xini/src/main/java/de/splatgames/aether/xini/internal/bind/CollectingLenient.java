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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.read.XiniLenient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Delegates lenient mapper reads into a shared collecting recorder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CollectingLenient implements XiniLenient {

    /**
     * Underlying lenient view.
     */
    @NotNull
    private final XiniLenient delegate;

    /**
     * Shared mapper failure recorder.
     */
    @NotNull
    private final CollectingSection.Recorder recorder;

    /**
     * Creates one collecting lenient view.
     *
     * @param delegate underlying lenient view
     * @param recorder shared recorder
     * @throws NullPointerException if an argument is {@code null}
     */
    CollectingLenient(@NotNull final XiniLenient delegate,
                      @NotNull final CollectingSection.Recorder recorder) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.recorder = Objects.requireNonNull(recorder, "recorder");
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public String getString(@NotNull final String path) {
        return this.collect(() -> this.delegate.getString(path), () -> "");
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public String getString(@NotNull final String path, @NotNull final String fallback) {
        return this.collect(() -> this.delegate.getString(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public String findString(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findString(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean getBoolean(@NotNull final String path) {
        return this.collect(() -> this.delegate.getBoolean(path), () -> false);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean getBoolean(@NotNull final String path, final boolean fallback) {
        return this.collect(() -> this.delegate.getBoolean(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Boolean findBoolean(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findBoolean(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public int getInt(@NotNull final String path) {
        return this.collect(() -> this.delegate.getInt(path), () -> 0);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public int getInt(@NotNull final String path, final int fallback) {
        return this.collect(() -> this.delegate.getInt(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Integer findInt(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findInt(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public long getLong(@NotNull final String path) {
        return this.collect(() -> this.delegate.getLong(path), () -> 0L);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public long getLong(@NotNull final String path, final long fallback) {
        return this.collect(() -> this.delegate.getLong(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Long findLong(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findLong(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public float getFloat(@NotNull final String path) {
        return this.collect(() -> this.delegate.getFloat(path), () -> 0.0F);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public float getFloat(@NotNull final String path, final float fallback) {
        return this.collect(() -> this.delegate.getFloat(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Float findFloat(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findFloat(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public double getDouble(@NotNull final String path) {
        return this.collect(() -> this.delegate.getDouble(path), () -> 0.0D);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public double getDouble(@NotNull final String path, final double fallback) {
        return this.collect(() -> this.delegate.getDouble(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Double findDouble(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findDouble(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public BigInteger getBigInt(@NotNull final String path) {
        return this.collect(() -> this.delegate.getBigInt(path), () -> BigInteger.ZERO);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public BigInteger getBigInt(@NotNull final String path, @NotNull final BigInteger fallback) {
        return this.collect(() -> this.delegate.getBigInt(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public BigInteger findBigInt(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findBigInt(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public BigDecimal getDecimal(@NotNull final String path) {
        return this.collect(() -> this.delegate.getDecimal(path), () -> BigDecimal.ZERO);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public BigDecimal getDecimal(@NotNull final String path, @NotNull final BigDecimal fallback) {
        return this.collect(() -> this.delegate.getDecimal(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public BigDecimal findDecimal(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findDecimal(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public Duration getDuration(@NotNull final String path) {
        return this.collect(() -> this.delegate.getDuration(path), () -> Duration.ZERO);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public Duration getDuration(@NotNull final String path, @NotNull final Duration fallback) {
        return this.collect(() -> this.delegate.getDuration(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Duration findDuration(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findDuration(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public long getSize(@NotNull final String path) {
        return this.collect(() -> this.delegate.getSize(path), () -> 0L);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public long getSize(@NotNull final String path, final long fallback) {
        return this.collect(() -> this.delegate.getSize(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public Long findSize(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findSize(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param quantityType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType) {
        return this.collect(() -> this.delegate.getQuantity(path, quantityType),
                () -> XiniQuantity.of(quantityType, 0L));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param quantityType delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType,
                                    @NotNull final XiniQuantity fallback) {
        return this.collect(() -> this.delegate.getQuantity(path, quantityType, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @param quantityType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public XiniQuantity findQuantity(@NotNull final String path, @NotNull final XiniType quantityType) {
        return this.collectNullable(() -> this.delegate.findQuantity(path, quantityType));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <E> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type) {
        return this.collect(() -> this.delegate.getEnum(path, type), () -> this.enumPlaceholder(type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <E> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type,
                                         @NotNull final E fallback) {
        return this.collect(() -> this.delegate.getEnum(path, type, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <E> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public <E extends Enum<E>> E findEnum(@NotNull final String path, @NotNull final Class<E> type) {
        return this.collectNullable(() -> this.delegate.findEnum(path, type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param elementType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType) {
        return this.collect(() -> this.delegate.getList(path, elementType), () -> List.of());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param elementType delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType,
                                @NotNull final List<? extends T> fallback) {
        return this.collect(() -> this.delegate.getList(path, elementType, fallback),
                () -> List.copyOf(fallback));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param elementType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public <T> List<T> findList(@NotNull final String path, @NotNull final Class<T> elementType) {
        return this.collectNullable(() -> this.delegate.findList(path, elementType));
    }

    /**
     * Executes one read and substitutes a placeholder after a recorded failure.
     *
     * @param <T> result type
     * @param action delegated operation
     * @param fallback placeholder supplier
     * @return delegated value or placeholder
     */
    @Nullable
    private <T> T collect(@NotNull final Supplier<? extends T> action,
                          @NotNull final Supplier<? extends T> fallback) {
        try {
            return action.get();
        } catch (final XiniAccessException failure) {
            this.recorder.record(failure);
            return fallback.get();
        }
    }

    /**
     * Executes one nullable read and substitutes {@code null} after a failure.
     *
     * @param <T> result type
     * @param action delegated operation
     * @return delegated value or {@code null}
     */
    @Nullable
    private <T> T collectNullable(@NotNull final Supplier<? extends T> action) {
        return this.collect(action, () -> null);
    }

    /**
     * Returns the first constant of a non-empty enum.
     *
     * @param <E> enum type
     * @param type enum class
     * @return first constant
     * @throws IllegalStateException if the enum declares no constants
     */
    @NotNull
    private <E extends Enum<E>> E enumPlaceholder(@NotNull final Class<E> type) {
        final E[] constants = type.getEnumConstants();
        if (constants == null || constants.length == 0) {
            throw new IllegalStateException("an empty enum has no collecting placeholder");
        }
        return constants[0];
    }
}
