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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniMapper;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.read.XiniLenient;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.XiniKey;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Hand-written foreign section fixture that delegates without implementing XINI internal carriers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ForeignSection implements XiniSection {

    /**
     * Real section receiving every public operation.
     */
    @NotNull
    private final XiniSection delegate;

    /**
     * Creates one foreign wrapper.
     *
     * @param delegate real section
     */
    public ForeignSection(@NotNull final XiniSection delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Delegates {@code has} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean has(@NotNull final String path) {
        return this.delegate.has(path);
    }

    /**
     * Delegates {@code isModified} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean isModified(@NotNull final String path) {
        return this.delegate.isModified(path);
    }

    /**
     * Delegates {@code hasKey} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean hasKey(@NotNull final String path) {
        return this.delegate.hasKey(path);
    }

    /**
     * Delegates {@code hasSection} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean hasSection(@NotNull final String path) {
        return this.delegate.hasSection(path);
    }

    /**
     * Delegates {@code isComputed} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean isComputed(@NotNull final String path) {
        return this.delegate.isComputed(path);
    }

    /**
     * Delegates {@code isReadOnly} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean isReadOnly(@NotNull final String path) {
        return this.delegate.isReadOnly(path);
    }

    /**
     * Delegates {@code isVolatile} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean isVolatile(@NotNull final String path) {
        return this.delegate.isVolatile(path);
    }

    /**
     * Delegates {@code getScriptText} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @NotNull
    @Override
    public ScriptText getScriptText(@NotNull final String path) {
        return this.delegate.getScriptText(path);
    }

    /**
     * Delegates {@code function} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @NotNull
    @Override
    public XiniFunction function(@NotNull final String path) {
        return this.delegate.function(path);
    }

    /**
     * Delegates {@code findScriptText} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Nullable
    @Override
    public ScriptText findScriptText(@NotNull final String path) {
        return this.delegate.findScriptText(path);
    }

    /**
     * Delegates {@code path} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public XiniPath path() {
        return this.delegate.path();
    }

    /**
     * Delegates {@code name} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.delegate.name();
    }

    /**
     * Delegates {@code exists} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    public boolean exists() {
        return this.delegate.exists();
    }

    /**
     * Delegates {@code isEmpty} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    public boolean isEmpty() {
        return this.delegate.isEmpty();
    }

    /**
     * Delegates {@code getString} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public String getString(@NotNull final String path) {
        return this.delegate.getString(path);
    }

    /**
     * Delegates {@code getString} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public String getString(@NotNull final String path, @NotNull final String fallback) {
        return this.delegate.getString(path, fallback);
    }

    /**
     * Delegates {@code findString} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public String findString(@NotNull final String path) {
        return this.delegate.findString(path);
    }

    /**
     * Delegates {@code getBoolean} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public boolean getBoolean(@NotNull final String path) {
        return this.delegate.getBoolean(path);
    }

    /**
     * Delegates {@code getBoolean} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public boolean getBoolean(@NotNull final String path, final boolean fallback) {
        return this.delegate.getBoolean(path, fallback);
    }

    /**
     * Delegates {@code findBoolean} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Boolean findBoolean(@NotNull final String path) {
        return this.delegate.findBoolean(path);
    }

    /**
     * Delegates {@code getInt} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public int getInt(@NotNull final String path) {
        return this.delegate.getInt(path);
    }

    /**
     * Delegates {@code getInt} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public int getInt(@NotNull final String path, final int fallback) {
        return this.delegate.getInt(path, fallback);
    }

    /**
     * Delegates {@code findInt} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Integer findInt(@NotNull final String path) {
        return this.delegate.findInt(path);
    }

    /**
     * Delegates {@code getLong} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public long getLong(@NotNull final String path) {
        return this.delegate.getLong(path);
    }

    /**
     * Delegates {@code getLong} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public long getLong(@NotNull final String path, final long fallback) {
        return this.delegate.getLong(path, fallback);
    }

    /**
     * Delegates {@code findLong} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Long findLong(@NotNull final String path) {
        return this.delegate.findLong(path);
    }

    /**
     * Delegates {@code getFloat} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public float getFloat(@NotNull final String path) {
        return this.delegate.getFloat(path);
    }

    /**
     * Delegates {@code getFloat} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public float getFloat(@NotNull final String path, final float fallback) {
        return this.delegate.getFloat(path, fallback);
    }

    /**
     * Delegates {@code findFloat} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Float findFloat(@NotNull final String path) {
        return this.delegate.findFloat(path);
    }

    /**
     * Delegates {@code getDouble} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public double getDouble(@NotNull final String path) {
        return this.delegate.getDouble(path);
    }

    /**
     * Delegates {@code getDouble} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public double getDouble(@NotNull final String path, final double fallback) {
        return this.delegate.getDouble(path, fallback);
    }

    /**
     * Delegates {@code findDouble} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Double findDouble(@NotNull final String path) {
        return this.delegate.findDouble(path);
    }

    /**
     * Delegates {@code getBigInt} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public BigInteger getBigInt(@NotNull final String path) {
        return this.delegate.getBigInt(path);
    }

    /**
     * Delegates {@code getBigInt} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public BigInteger getBigInt(@NotNull final String path, @NotNull final BigInteger fallback) {
        return this.delegate.getBigInt(path, fallback);
    }

    /**
     * Delegates {@code findBigInt} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public BigInteger findBigInt(@NotNull final String path) {
        return this.delegate.findBigInt(path);
    }

    /**
     * Delegates {@code getDecimal} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public BigDecimal getDecimal(@NotNull final String path) {
        return this.delegate.getDecimal(path);
    }

    /**
     * Delegates {@code getDecimal} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public BigDecimal getDecimal(@NotNull final String path, @NotNull final BigDecimal fallback) {
        return this.delegate.getDecimal(path, fallback);
    }

    /**
     * Delegates {@code findDecimal} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public BigDecimal findDecimal(@NotNull final String path) {
        return this.delegate.findDecimal(path);
    }

    /**
     * Delegates {@code getDuration} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public Duration getDuration(@NotNull final String path) {
        return this.delegate.getDuration(path);
    }

    /**
     * Delegates {@code getDuration} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public Duration getDuration(@NotNull final String path, @NotNull final Duration fallback) {
        return this.delegate.getDuration(path, fallback);
    }

    /**
     * Delegates {@code findDuration} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Duration findDuration(@NotNull final String path) {
        return this.delegate.findDuration(path);
    }

    /**
     * Delegates {@code getSize} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    public long getSize(@NotNull final String path) {
        return this.delegate.getSize(path);
    }

    /**
     * Delegates {@code getSize} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    public long getSize(@NotNull final String path, final long fallback) {
        return this.delegate.getSize(path, fallback);
    }

    /**
     * Delegates {@code findSize} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public Long findSize(@NotNull final String path) {
        return this.delegate.findSize(path);
    }

    /**
     * Delegates {@code getQuantity} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniQuantity getQuantity(@NotNull final String path) {
        return this.delegate.getQuantity(path);
    }

    /**
     * Delegates {@code getQuantity} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniQuantity fallback) {
        return this.delegate.getQuantity(path, fallback);
    }

    /**
     * Delegates {@code findQuantity} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public XiniQuantity findQuantity(@NotNull final String path) {
        return this.delegate.findQuantity(path);
    }

    /**
     * Delegates {@code getDate} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalDate getDate(@NotNull final String path) {
        return this.delegate.getDate(path);
    }

    /**
     * Delegates {@code getDate} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalDate getDate(@NotNull final String path, @NotNull final LocalDate fallback) {
        return this.delegate.getDate(path, fallback);
    }

    /**
     * Delegates {@code findDate} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public LocalDate findDate(@NotNull final String path) {
        return this.delegate.findDate(path);
    }

    /**
     * Delegates {@code getTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalTime getTime(@NotNull final String path) {
        return this.delegate.getTime(path);
    }

    /**
     * Delegates {@code getTime} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalTime getTime(@NotNull final String path, @NotNull final LocalTime fallback) {
        return this.delegate.getTime(path, fallback);
    }

    /**
     * Delegates {@code findTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public LocalTime findTime(@NotNull final String path) {
        return this.delegate.findTime(path);
    }

    /**
     * Delegates {@code getDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalDateTime getDateTime(@NotNull final String path) {
        return this.delegate.getDateTime(path);
    }

    /**
     * Delegates {@code getDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public LocalDateTime getDateTime(@NotNull final String path, @NotNull final LocalDateTime fallback) {
        return this.delegate.getDateTime(path, fallback);
    }

    /**
     * Delegates {@code findDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public LocalDateTime findDateTime(@NotNull final String path) {
        return this.delegate.findDateTime(path);
    }

    /**
     * Delegates {@code getOffsetDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public OffsetDateTime getOffsetDateTime(@NotNull final String path) {
        return this.delegate.getOffsetDateTime(path);
    }

    /**
     * Delegates {@code getOffsetDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public OffsetDateTime getOffsetDateTime(@NotNull final String path, @NotNull final OffsetDateTime fallback) {
        return this.delegate.getOffsetDateTime(path, fallback);
    }

    /**
     * Delegates {@code findOffsetDateTime} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public OffsetDateTime findOffsetDateTime(@NotNull final String path) {
        return this.delegate.findOffsetDateTime(path);
    }

    /**
     * Delegates {@code getEnum} to the wrapped section.
     *
     * @param <E> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type) {
        return this.delegate.getEnum(path, type);
    }

    /**
     * Delegates {@code getEnum} to the wrapped section.
     *
     * @param <E> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type,
                                         @NotNull final E fallback) {
        return this.delegate.getEnum(path, type, fallback);
    }

    /**
     * Delegates {@code findEnum} to the wrapped section.
     *
     * @param <E> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public <E extends Enum<E>> E findEnum(@NotNull final String path, @NotNull final Class<E> type) {
        return this.delegate.findEnum(path, type);
    }

    /**
     * Delegates {@code getList} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param elementType delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType) {
        return this.delegate.getList(path, elementType);
    }

    /**
     * Delegates {@code getList} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param elementType delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType,
                                @NotNull final List<? extends T> fallback) {
        return this.delegate.getList(path, elementType, fallback);
    }

    /**
     * Delegates {@code findList} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param elementType delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    @Unmodifiable
    public <T> List<T> findList(@NotNull final String path, @NotNull final Class<T> elementType) {
        return this.delegate.findList(path, elementType);
    }

    /**
     * Delegates {@code getMap} to the wrapped section.
     *
     * @param <V> delegated application type
     * @param path delegated argument
     * @param valueType delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType) {
        return this.delegate.getMap(path, valueType);
    }

    /**
     * Delegates {@code getMap} to the wrapped section.
     *
     * @param <V> delegated application type
     * @param path delegated argument
     * @param valueType delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType,
                                     @NotNull final Map<String, ? extends V> fallback) {
        return this.delegate.getMap(path, valueType, fallback);
    }

    /**
     * Delegates {@code findMap} to the wrapped section.
     *
     * @param <V> delegated application type
     * @param path delegated argument
     * @param valueType delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    @Unmodifiable
    public <V> Map<String, V> findMap(@NotNull final String path, @NotNull final Class<V> valueType) {
        return this.delegate.findMap(path, valueType);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param codec delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        return this.delegate.get(path, codec);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param codec delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec, @NotNull final T fallback) {
        return this.delegate.get(path, codec, fallback);
    }

    /**
     * Delegates {@code find} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param codec delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public <T> T find(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        return this.delegate.find(path, codec);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param key delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final XiniKey<T> key) {
        return this.delegate.get(key);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param key delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final XiniKey<T> key, @NotNull final T fallback) {
        return this.delegate.get(key, fallback);
    }

    /**
     * Delegates {@code find} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param key delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public <T> T find(@NotNull final XiniKey<T> key) {
        return this.delegate.find(key);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final String path, @NotNull final Class<T> type) {
        return this.delegate.get(path, type);
    }

    /**
     * Delegates {@code tryGet} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @CheckReturnValue
    public <T> XiniResult<T> tryGet(@NotNull final String path, @NotNull final Class<T> type) {
        return this.delegate.tryGet(path, type);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final String path, @NotNull final Class<T> type, @NotNull final T fallback) {
        return this.delegate.get(path, type, fallback);
    }

    /**
     * Delegates {@code find} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public <T> T find(@NotNull final String path, @NotNull final Class<T> type) {
        return this.delegate.find(path, type);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        return this.delegate.get(path, type);
    }

    /**
     * Delegates {@code get} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type, @NotNull final T fallback) {
        return this.delegate.get(path, type, fallback);
    }

    /**
     * Delegates {@code find} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public <T> T find(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        return this.delegate.find(path, type);
    }

    /**
     * Delegates {@code bind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T extends Record> T bind(@NotNull final Class<T> type) {
        return this.delegate.bind(type);
    }

    /**
     * Delegates {@code bind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param type delegated argument
     * @param lookup delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final MethodHandles.Lookup lookup) {
        return this.delegate.bind(type, lookup);
    }

    /**
     * Delegates {@code bind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param path delegated argument
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T extends Record> T bind(@NotNull final String path, @NotNull final Class<T> type) {
        return this.delegate.bind(path, type);
    }

    /**
     * Delegates {@code bind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param type delegated argument
     * @param options delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final BindOptions options) {
        return this.delegate.bind(type, options);
    }

    /**
     * Delegates {@code tryBind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param type delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @CheckReturnValue
    public <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type) {
        return this.delegate.tryBind(type);
    }

    /**
     * Delegates {@code tryBind} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param type delegated argument
     * @param options delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @CheckReturnValue
    public <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type, @NotNull final BindOptions options) {
        return this.delegate.tryBind(type, options);
    }

    /**
     * Delegates {@code map} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param mapper delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public <T> T map(@NotNull final XiniMapper<T> mapper) {
        return this.delegate.map(mapper);
    }

    /**
     * Delegates {@code tryMap} to the wrapped section.
     *
     * @param <T> delegated application type
     * @param mapper delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    @CheckReturnValue
    public <T> XiniResult<T> tryMap(@NotNull final XiniMapper<T> mapper) {
        return this.delegate.tryMap(mapper);
    }

    /**
     * Delegates {@code getValue} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniValue getValue(@NotNull final String path) {
        return this.delegate.getValue(path);
    }

    /**
     * Delegates {@code getValue} to the wrapped section.
     *
     * @param path delegated argument
     * @param fallback delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniValue getValue(@NotNull final String path, @NotNull final XiniValue fallback) {
        return this.delegate.getValue(path, fallback);
    }

    /**
     * Delegates {@code findValue} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public XiniValue findValue(@NotNull final String path) {
        return this.delegate.findValue(path);
    }

    /**
     * Delegates {@code entry} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniEntry entry(@NotNull final String path) {
        return this.delegate.entry(path);
    }

    /**
     * Delegates {@code findEntry} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @Nullable
    public XiniEntry findEntry(@NotNull final String path) {
        return this.delegate.findEntry(path);
    }

    /**
     * Delegates {@code lenient} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public XiniLenient lenient() {
        return this.delegate.lenient();
    }

    /**
     * Delegates {@code section} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniSection section(@NotNull final String path) {
        return this.delegate.section(path);
    }

    /**
     * Delegates {@code section} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniSection section(@NotNull final XiniPath path) {
        return this.delegate.section(path);
    }

    /**
     * Delegates {@code requireSection} to the wrapped section.
     *
     * @param path delegated argument
     * @return delegated result
     */
    @Override
    @NotNull
    public XiniSection requireSection(@NotNull final String path) {
        return this.delegate.requireSection(path);
    }

    /**
     * Delegates {@code sections} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public List<? extends XiniSection> sections() {
        return this.delegate.sections();
    }

    /**
     * Delegates {@code keys} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public List<String> keys() {
        return this.delegate.keys();
    }

    /**
     * Delegates {@code ownKeys} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public List<String> ownKeys() {
        return this.delegate.ownKeys();
    }

    /**
     * Delegates {@code entries} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public List<XiniEntry> entries() {
        return this.delegate.entries();
    }

    /**
     * Delegates {@code ownEntries} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public List<XiniEntry> ownEntries() {
        return this.delegate.ownEntries();
    }

    /**
     * Delegates {@code toMap} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public Map<String, Object> toMap() {
        return this.delegate.toMap();
    }

    /**
     * Delegates {@code toTree} to the wrapped section.
     *
     * @return delegated result
     */
    @Override
    @NotNull
    @Unmodifiable
    public Map<String, Object> toTree() {
        return this.delegate.toTree();
    }
}
