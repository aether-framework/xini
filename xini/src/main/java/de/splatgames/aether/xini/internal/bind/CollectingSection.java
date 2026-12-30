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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniMapper;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.bridge.SchemaTarget;
import de.splatgames.aether.xini.internal.failure.BindFailures;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.ReportPolicy;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.read.XiniLenient;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Delegates mapper reads and records independent facade failures instead of stopping at the first one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CollectingSection implements XiniSection, SchemaTarget {

    /**
     * Underlying immutable-operation view.
     */
    @NotNull
    private final ReadView delegate;

    /**
     * Shared failure recorder.
     */
    @NotNull
    private final Recorder recorder;

    /**
     * Shared collecting lenient view.
     */
    @NotNull
    private final XiniLenient lenient;

    /**
     * Creates one collecting view.
     *
     * @param delegate underlying view
     * @param recorder shared recorder
     */
    private CollectingSection(@NotNull final ReadView delegate, @NotNull final Recorder recorder) {
        this.delegate = delegate;
        this.recorder = recorder;
        this.lenient = new CollectingLenient(delegate.lenient(), recorder);
    }

    /**
     * Runs one mapper against a fresh collecting view.
     *
     * @param <T> mapped value type
     * @param delegate underlying view
     * @param mapper application mapper
     * @return successful value or captured facade failure
     */
    @NotNull
    public static <T> XiniResult<T> tryMap(@NotNull final ReadView delegate, @NotNull final XiniMapper<T> mapper) {
        final Recorder recorder = new Recorder(delegate.state());
        final CollectingSection collecting = new CollectingSection(delegate, recorder);
        T value = null;
        RuntimeException thrown = null;
        try {
            value = mapper.map(collecting);
        } catch (final MapperAbort failure) {
            thrown = failure;
        } catch (final XiniException failure) {
            if (recorder.isEmpty()) {
                return ReadResults.failed(failure);
            }
            thrown = failure;
        } catch (final RuntimeException failure) {
            if (recorder.isEmpty()) {
                throw failure;
            }
            thrown = failure;
        }
        if (!recorder.isEmpty()) {
            return ReadResults.failed(recorder.failure());
        }
        if (thrown != null) {
            throw thrown;
        }
        if (value == null) {
            final Failure failure = Failure.of(DiagnosticList.of(List.of(BindFailures.rejected(null, delegate.path(),
                    "the mapper refused it", "the mapper returned no value"))), delegate.state().plan());
            return ReadResults.failed(Exceptions.bind(failure, null));
        }
        return ReadResults.succeeded(value);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean has(@NotNull final String path) {
        return this.delegate.has(path);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean hasKey(@NotNull final String path) {
        return this.delegate.hasKey(path);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean hasSection(@NotNull final String path) {
        return this.delegate.hasSection(path);
    }

    /**
     * Delegates the question without collecting, because it never fails for an absent path.
     *
     * @param path delegated operation argument
     * @return delegated answer
     */
    @Override
    public boolean isComputed(@NotNull final String path) {
        return this.delegate.isComputed(path);
    }

    /**
     * Delegates the question without collecting, because it never fails for an absent path.
     *
     * @param path delegated operation argument
     * @return delegated answer
     */
    @Override
    public boolean isReadOnly(@NotNull final String path) {
        return this.delegate.isReadOnly(path);
    }

    /**
     * Delegates the question without collecting, because it never fails for an absent path.
     *
     * @param path delegated operation argument
     * @return delegated answer
     */
    @Override
    public boolean isVolatile(@NotNull final String path) {
        return this.delegate.isVolatile(path);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or an empty placeholder text
     */
    @NotNull
    @Override
    public ScriptText getScriptText(@NotNull final String path) {
        return this.collect(() -> this.delegate.getScriptText(path), () -> ScriptText.of("", "", 1, 1));
    }

    /**
     * Delegates without collecting, because a mapper has no placeholder for a function.
     *
     * @param path delegated operation argument
     * @return the delegate's handle
     */
    @NotNull
    @Override
    public XiniFunction function(@NotNull final String path) {
        return this.delegate.function(path);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or {@code null}
     */
    @Nullable
    @Override
    public ScriptText findScriptText(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findScriptText(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniPath path() {
        return this.delegate.path();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public String name() {
        return this.delegate.name();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean exists() {
        return this.delegate.exists();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @Override
    public boolean isEmpty() {
        return this.delegate.isEmpty();
    }

    /**
     * Delegates the live-modification query without exposing a value.
     *
     * @param path delegated operation argument
     * @return delegated modification flag
     */
    @Override
    public boolean isModified(@NotNull final String path) {
        return this.delegate.isModified(path);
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
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(@NotNull final String path) {
        return this.collect(() -> this.delegate.getQuantity(path), () -> quantityPlaceholder());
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
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniQuantity fallback) {
        return this.collect(() -> this.delegate.getQuantity(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public XiniQuantity findQuantity(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findQuantity(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public LocalDate getDate(@NotNull final String path) {
        return this.collect(() -> this.delegate.getDate(path), () -> LocalDate.EPOCH);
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
    public LocalDate getDate(@NotNull final String path, @NotNull final LocalDate fallback) {
        return this.collect(() -> this.delegate.getDate(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public LocalDate findDate(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findDate(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public LocalTime getTime(@NotNull final String path) {
        return this.collect(() -> this.delegate.getTime(path), () -> LocalTime.MIDNIGHT);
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
    public LocalTime getTime(@NotNull final String path, @NotNull final LocalTime fallback) {
        return this.collect(() -> this.delegate.getTime(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public LocalTime findTime(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findTime(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public LocalDateTime getDateTime(@NotNull final String path) {
        return this.collect(() -> this.delegate.getDateTime(path),
                () -> LocalDateTime.of(LocalDate.EPOCH, LocalTime.MIDNIGHT));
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
    public LocalDateTime getDateTime(@NotNull final String path, @NotNull final LocalDateTime fallback) {
        return this.collect(() -> this.delegate.getDateTime(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public LocalDateTime findDateTime(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findDateTime(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public OffsetDateTime getOffsetDateTime(@NotNull final String path) {
        return this.collect(() -> this.delegate.getOffsetDateTime(path),
                () -> OffsetDateTime.of(LocalDate.EPOCH, LocalTime.MIDNIGHT, ZoneOffset.UTC));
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
    public OffsetDateTime getOffsetDateTime(@NotNull final String path,
                                            @NotNull final OffsetDateTime fallback) {
        return this.collect(() -> this.delegate.getOffsetDateTime(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public OffsetDateTime findOffsetDateTime(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findOffsetDateTime(path));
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
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <V> delegated result type
     * @param path delegated operation argument
     * @param valueType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType) {
        return this.collect(() -> this.delegate.getMap(path, valueType), () -> Map.of());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <V> delegated result type
     * @param path delegated operation argument
     * @param valueType delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType,
                                     @NotNull final Map<String, ? extends V> fallback) {
        return this.collect(() -> this.delegate.getMap(path, valueType, fallback),
                () -> Collections.unmodifiableMap(new LinkedHashMap<>(fallback)));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <V> delegated result type
     * @param path delegated operation argument
     * @param valueType delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public <V> Map<String, V> findMap(@NotNull final String path, @NotNull final Class<V> valueType) {
        return this.collectNullable(() -> this.delegate.findMap(path, valueType));
    }

    /**
     * Delegates an explicit-codec read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param path delegated path
     * @param codec delegated codec
     * @return delegated value, or an abort placeholder after failure
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        return this.collect(() -> this.delegate.get(path, codec), () -> this.abort());
    }

    /**
     * Delegates an explicit-codec fallback read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param path delegated path
     * @param codec delegated codec
     * @param fallback delegated fallback
     * @return delegated value, or an abort placeholder after failure
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec,
                     @NotNull final T fallback) {
        return this.collect(() -> this.delegate.get(path, codec, fallback), () -> this.abort());
    }

    /**
     * Delegates an optional explicit-codec read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param path delegated path
     * @param codec delegated codec
     * @return delegated value, or an abort placeholder after failure
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        return this.collect(() -> this.delegate.find(path, codec), () -> this.abort());
    }

    /**
     * Delegates a typed-key read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param key delegated key
     * @return delegated value, key default or an abort placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final XiniKey<T> key) {
        return this.collect(() -> this.delegate.get(key), () -> this.keyPlaceholder(key));
    }

    /**
     * Delegates a typed-key fallback read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param key delegated key
     * @param fallback delegated fallback
     * @return delegated value, key default or an abort placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final XiniKey<T> key, @NotNull final T fallback) {
        return this.collect(() -> this.delegate.get(key, fallback), () -> this.keyPlaceholder(key));
    }

    /**
     * Delegates an optional typed-key read while collecting facade failures.
     *
     * @param <T> decoded value type
     * @param key delegated key
     * @return delegated value, key default or an abort placeholder
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final XiniKey<T> key) {
        return this.collect(() -> this.delegate.find(key), () -> this.keyPlaceholder(key));
    }

    /**
     * Delegates schema validation directly without recording or mapper abort semantics.
     *
     * @param schema facade schema object
     * @param handling facade unknown-key policy object
     * @return delegated validation result
     * @throws NullPointerException if {@code schema} or {@code handling} is {@code null}
     */
    @NotNull
    @Override
    public Object validateSchema(@NotNull final Object schema, @NotNull final Object handling) {
        return SchemaCheck.validate(this.delegate, this,
                (XiniSchema) Objects.requireNonNull(schema, "schema"),
                (UnknownKeys) Objects.requireNonNull(handling, "handling"));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final String path, @NotNull final Class<T> type) {
        return this.collect(() -> this.delegate.get(path, type), () -> this.placeholder(type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> XiniResult<T> tryGet(@NotNull final String path, @NotNull final Class<T> type) {
        return this.delegate.tryGet(path, type);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final String path, @NotNull final Class<T> type, @NotNull final T fallback) {
        return this.collect(() -> this.delegate.get(path, type, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final String path, @NotNull final Class<T> type) {
        return this.collectNullable(() -> this.delegate.find(path, type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        return this.collect(() -> this.delegate.get(path, type), () -> this.placeholder(type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @param fallback delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type, @NotNull final T fallback) {
        return this.collect(() -> this.delegate.get(path, type, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        return this.collectNullable(() -> this.delegate.find(path, type));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> T bind(@NotNull final Class<T> type) {
        return this.collect(() -> this.delegate.bind(type), () -> this.abort());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param type delegated operation argument
     * @param lookup delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final MethodHandles.Lookup lookup) {
        return this.collect(() -> this.delegate.bind(type, lookup), () -> this.abort());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param path delegated operation argument
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> T bind(@NotNull final String path, @NotNull final Class<T> type) {
        return this.collect(() -> this.delegate.bind(path, type), () -> this.abort());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param type delegated operation argument
     * @param options delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final BindOptions options) {
        return this.collect(() -> this.delegate.bind(type, options), () -> this.abort());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param type delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type) {
        return this.delegate.tryBind(type);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param type delegated operation argument
     * @param options delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type, @NotNull final BindOptions options) {
        return this.delegate.tryBind(type, options);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param mapper delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     * @throws NullPointerException if {@code mapper} or its result is {@code null}
     */
    @NotNull
    @Override
    public <T> T map(@NotNull final XiniMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return Objects.requireNonNull(mapper.map(this), "mapper returned null");
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param <T> delegated result type
     * @param mapper delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     * @throws NullPointerException if {@code mapper} is {@code null}
     * @throws RuntimeException if the mapper fails before any access failure is recorded
     */
    @NotNull
    @Override
    public <T> XiniResult<T> tryMap(@NotNull final XiniMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return tryMap(this.delegate, mapper);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniValue getValue(@NotNull final String path) {
        return this.collect(() -> this.delegate.getValue(path), () -> XiniValue.of(""));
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
    public XiniValue getValue(@NotNull final String path, @NotNull final XiniValue fallback) {
        return this.collect(() -> this.delegate.getValue(path, fallback), () -> fallback);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public XiniValue findValue(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findValue(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniEntry entry(@NotNull final String path) {
        return this.collect(() -> this.delegate.entry(path), () -> this.abort());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @Nullable
    @Override
    public XiniEntry findEntry(@NotNull final String path) {
        return this.collectNullable(() -> this.delegate.findEntry(path));
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniLenient lenient() {
        return this.lenient;
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniSection section(@NotNull final String path) {
        return new CollectingSection((ReadView) this.delegate.section(path), this.recorder);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniSection section(@NotNull final XiniPath path) {
        return new CollectingSection((ReadView) this.delegate.section(path), this.recorder);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param path delegated operation argument
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public XiniSection requireSection(@NotNull final String path) {
        try {
            return new CollectingSection((ReadView) this.delegate.requireSection(path), this.recorder);
        } catch (final XiniAccessException | XiniBindException failure) {
            this.recorder.record(failure);
            return new CollectingSection((ReadView) this.delegate.section(path), this.recorder);
        }
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public List<? extends XiniSection> sections() {
        final List<? extends XiniSection> children = this.delegate.sections();
        final List<XiniSection> result = new ArrayList<>(children.size());
        for (final XiniSection child : children) {
            result.add(new CollectingSection((ReadView) child, this.recorder));
        }
        return List.copyOf(result);
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public List<String> keys() {
        return this.delegate.keys();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public List<String> ownKeys() {
        return this.delegate.ownKeys();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public List<XiniEntry> entries() {
        return this.delegate.entries();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public List<XiniEntry> ownEntries() {
        return this.delegate.ownEntries();
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public Map<String, Object> toMap() {
        return this.collect(() -> this.delegate.toMap(), () -> Map.of());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @return delegated value or a type-correct collecting placeholder
     */
    @NotNull
    @Override
    public Map<String, Object> toTree() {
        return this.collect(() -> this.delegate.toTree(), () -> Map.of());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param computed how computed keys appear
     * @return delegated value or a type-correct collecting placeholder
     * @throws NullPointerException if {@code computed} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Override
    public Map<String, Object> toMap(@NotNull final XiniExport.Computed computed) {
        Objects.requireNonNull(computed, "computed");
        return this.collect(() -> this.delegate.toMap(computed), () -> Map.of());
    }

    /**
     * Delegates while collecting facade access failures for the active mapper.
     *
     * @param computed how computed keys appear
     * @return delegated value or a type-correct collecting placeholder
     * @throws NullPointerException if {@code computed} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Override
    public Map<String, Object> toTree(@NotNull final XiniExport.Computed computed) {
        Objects.requireNonNull(computed, "computed");
        return this.collect(() -> this.delegate.toTree(computed), () -> Map.of());
    }

    /**
     * Executes one required read and substitutes a placeholder after a recorded failure.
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
        } catch (final XiniAccessException | XiniBindException failure) {
            this.recorder.record(failure);
            return fallback.get();
        }
    }

    /**
     * Executes one nullable read and substitutes {@code null} after a recorded failure.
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
     * Returns zero of a type that no file declares, for a read that has no quantity to give.
     *
     * @return placeholder quantity
     */
    @NotNull
    private static XiniQuantity quantityPlaceholder() {
        return XiniQuantity.of(XiniType.quantity("Unknown", XiniType.sized(64, true),
                List.of(XiniUnit.of("unit", BigInteger.ONE))), 0L);
    }

    /**
     * Returns the fixed placeholder for one supported generic scalar class.
     *
     * @param <T> requested type
     * @param type runtime class
     * @return non-null placeholder
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private <T> T placeholder(@NotNull final Class<T> type) {
        final Object value;
        if (type == String.class) {
            value = "";
        } else if (type == Boolean.class || type == boolean.class) {
            value = false;
        } else if (type == Integer.class || type == int.class) {
            value = 0;
        } else if (type == Long.class || type == long.class) {
            value = 0L;
        } else if (type == Float.class || type == float.class) {
            value = 0.0F;
        } else if (type == Double.class || type == double.class) {
            value = 0.0D;
        } else if (type == Byte.class || type == byte.class) {
            value = (byte) 0;
        } else if (type == Short.class || type == short.class) {
            value = (short) 0;
        } else if (type == Character.class || type == char.class) {
            value = '\0';
        } else if (type == BigInteger.class) {
            value = BigInteger.ZERO;
        } else if (type == BigDecimal.class) {
            value = BigDecimal.ZERO;
        } else if (type == Duration.class) {
            value = Duration.ZERO;
        } else if (type == Period.class) {
            value = Period.ZERO;
        } else if (type == LocalDate.class) {
            value = LocalDate.EPOCH;
        } else if (type == LocalTime.class) {
            value = LocalTime.MIDNIGHT;
        } else if (type == LocalDateTime.class) {
            value = LocalDateTime.of(LocalDate.EPOCH, LocalTime.MIDNIGHT);
        } else if (type == OffsetDateTime.class) {
            value = OffsetDateTime.of(LocalDate.EPOCH, LocalTime.MIDNIGHT, ZoneOffset.UTC);
        } else if (type == Instant.class) {
            value = Instant.EPOCH;
        } else if (type == Path.class) {
            value = Path.of("");
        } else if (type == URI.class) {
            value = URI.create("");
        } else if (type == UUID.class) {
            value = new UUID(0L, 0L);
        } else if (type == XiniQuantity.class) {
            value = quantityPlaceholder();
        } else if (type.isEnum()) {
            final Object[] constants = type.getEnumConstants();
            if (constants == null || constants.length == 0) {
                return this.abort();
            }
            value = constants[0];
        } else {
            return this.abort();
        }
        return (T) value;
    }

    /**
     * Returns the first constant of a non-empty enum.
     *
     * @param <E> enum type
     * @param type enum class
     * @return first enum constant
     */
    @NotNull
    private <E extends Enum<E>> E enumPlaceholder(@NotNull final Class<E> type) {
        final E[] constants = type.getEnumConstants();
        return constants == null || constants.length == 0 ? this.abort() : constants[0];
    }

    /**
     * Returns a key's non-null default or aborts when no type-correct placeholder exists.
     *
     * @param <T> key value type
     * @param key typed key
     * @return configured non-null default
     */
    @NotNull
    private <T> T keyPlaceholder(@NotNull final XiniKey<T> key) {
        final T value = key.defaultValue();
        return value == null ? this.abort() : value;
    }

    /**
     * Aborts mapping when no type-correct placeholder exists.
     *
     * @param <T> unavailable result type
     * @return never returns
     * @throws MapperAbort always
     */
    @NotNull
    @SuppressWarnings("TypeParameterUnusedInFormals")
    private <T> T abort() {
        throw new MapperAbort();
    }

    /**
     * Accumulates live source diagnostics and their originating exceptions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Recorder {

        /**
         * Maximum individually recorded failures before aborting the mapper.
         */
        private static final int MAX_RECORDED = 101;

        /**
         * Captured rendering state.
         */
        @NotNull
        private final de.splatgames.aether.xini.internal.state.PublishedState state;

        /**
         * Recorded exception instances.
         */
        @NotNull
        private final List<XiniException> failures;

        /**
         * Raw source diagnostics from the exceptions.
         */
        @NotNull
        private final List<Diagnostic> diagnostics;

        /**
         * Creates an empty recorder.
         *
         * @param state captured state
         */
        Recorder(@NotNull final de.splatgames.aether.xini.internal.state.PublishedState state) {
            this.state = state;
            this.failures = new ArrayList<>();
            this.diagnostics = new ArrayList<>();
        }

        /**
         * Records one live facade exception and aborts beyond the finite bound.
         *
         * @param failure access or binding exception
         * @throws NullPointerException if {@code failure} is {@code null}
         * @throws MapperAbort if the finite recording bound has been reached
         */
        void record(@NotNull final XiniException failure) {
            Objects.requireNonNull(failure, "failure");
            if (this.failures.size() == MAX_RECORDED) {
                throw new MapperAbort();
            }
            this.failures.add(failure);
            for (final XiniDiagnostic diagnostic : failure.diagnostics()) {
                if (diagnostic instanceof final DiagnosticView view) {
                    final ShownDiagnostic shown = view.shown();
                    if (shown != null) {
                        this.diagnostics.add(shown.source());
                    }
                }
            }
        }

        /**
         * Reports whether no failure has been recorded.
         *
         * @return empty flag
         */
        boolean isEmpty() {
            return this.failures.isEmpty();
        }

        /**
         * Returns the sole original exception or one aggregate binding exception.
         *
         * @return captured failure
         */
        @NotNull
        XiniException failure() {
            if (this.failures.size() == 1) {
                return this.failures.getFirst();
            }
            final Failure failure = Failure.of(ReportPolicy.apply(this.diagnostics), this.state.plan());
            return Exceptions.bind(failure, null);
        }
    }

    /**
     * Stops a mapper without allocating a stack trace when no placeholder exists.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MapperAbort extends RuntimeException {

        /**
         * Serialization version for the stateless marker.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates one allocation-light abort marker.
         */
        MapperAbort() {
            super(null, null, false, false);
        }
    }
}
