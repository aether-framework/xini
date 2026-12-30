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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniMapper;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.ReadResults;
import de.splatgames.aether.xini.internal.bind.CodecReads;
import de.splatgames.aether.xini.internal.bind.CollectingSection;
import de.splatgames.aether.xini.internal.bind.RecordBinder;
import de.splatgames.aether.xini.internal.bind.RegisteredQuantityCodec;
import de.splatgames.aether.xini.internal.bind.SchemaCheck;
import de.splatgames.aether.xini.internal.bridge.SchemaTarget;
import de.splatgames.aether.xini.internal.call.FunctionCalls;
import de.splatgames.aether.xini.internal.call.ScriptQuestions;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.failure.SchemaFailures;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.read.SectionListing;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.internal.script.ComputedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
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
import org.jetbrains.annotations.CheckReturnValue;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements all section reads once over a published state supplied by a concrete view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public abstract class ReadView implements XiniSection, SchemaTarget {

    /**
     * Shared lenient view bound to this state source.
     */
    @NotNull
    private final XiniLenient lenient;

    /**
     * Absolute path represented by this view.
     */
    @NotNull
    private final XiniPath base;

    /**
     * Creates a read view and its shared lenient companion.
     *
     * @param base absolute path represented by the view
     * @throws NullPointerException if {@code base} is {@code null}
     */
    public ReadView(@NotNull final XiniPath base) {
        this.base = Objects.requireNonNull(base, "base");
        this.lenient = new LenientView(this);
    }

    /**
     * Returns the root state source to which subsection views are anchored.
     *
     * @return the root configuration or snapshot view
     */
    @NotNull
    public abstract ReadView root();

    /**
     * Returns the absolute path represented by this view.
     *
     * @return immutable absolute path
     */
    @NotNull
    public final XiniPath base() {
        return this.base;
    }

    /**
     * Returns the state used by the current operation.
     * @return one immutable published state
     */
    @NotNull
    public abstract PublishedState state();

    /**
     * Implements {@code has} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
    */
    @Override
    public final boolean has(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        return relative.isRoot() ? state.hasSection(this.base)
                : state.has(this.base.resolve(relative));
    }

    /**
     * Implements {@code hasKey} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
    */
    @Override
    public final boolean hasKey(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        return !relative.isRoot() && state.hasKey(this.base.resolve(relative));
    }

    /**
     * Implements {@code hasSection} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
    */
    @Override
    public final boolean hasSection(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        return state.hasSection(relative.isRoot() ? this.base : this.base.resolve(relative));
    }

    /**
     * Implements {@code isComputed} for this view.
     *
     * @param path dotted path relative to this view
     * @return whether a script defines the path
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     */
    @Override
    public final boolean isComputed(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return !relative.isRoot() && ScriptQuestions.isComputed(this.state(), this.base.resolve(relative));
    }

    /**
     * Implements {@code isReadOnly} for this view.
     *
     * @param path dotted path relative to this view
     * @return whether the existing path is read-only
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     */
    @Override
    public final boolean isReadOnly(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return ScriptQuestions.hasModifier(this.state(), relative.isRoot() ? this.base : this.base.resolve(relative),
                XiniModifier.READ_ONLY);
    }

    /**
     * Implements {@code isVolatile} for this view.
     *
     * @param path dotted path relative to this view
     * @return whether the existing path is volatile
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     */
    @Override
    public final boolean isVolatile(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return ScriptQuestions.hasModifier(this.state(), relative.isRoot() ? this.base : this.base.resolve(relative),
                XiniModifier.VOLATILE);
    }

    /**
     * Implements {@code getScriptText} for this view.
     *
     * @param path dotted path relative to this view
     * @return the source with its position
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniMissingKeyException if nothing is defined at the path
     * @throws XiniTypeException if the path holds data
     * @throws XiniScriptDeniedException if the defining file keeps no source
     */
    @NotNull
    @Override
    public final ScriptText getScriptText(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return Objects.requireNonNull(ScriptQuestions.text(this.state(), this.base,
                relative.isRoot() ? this.base : this.base.resolve(relative), true), "script text");
    }

    /**
     * Implements {@code function} for this view.
     *
     * @param path dotted path relative to this view
     * @return the handle
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniMissingKeyException if nothing is defined at the path
     * @throws XiniTypeException if the path defines no function
     * @throws XiniScriptDeniedException if the defining file does not run its scripts
     */
    @NotNull
    @Override
    public final XiniFunction function(@NotNull final String path) {
        return FunctionCalls.open(this, path);
    }

    /**
     * Implements {@code findScriptText} for this view.
     *
     * @param path dotted path relative to this view
     * @return the source with its position, or {@code null} for an absent path
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniTypeException if the path holds data
     * @throws XiniScriptDeniedException if the defining file keeps no source
     */
    @Nullable
    @Override
    public final ScriptText findScriptText(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return ScriptQuestions.text(this.state(), this.base,
                relative.isRoot() ? this.base : this.base.resolve(relative), false);
    }

    /**
     * Implements {@code getString} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final String getString(@NotNull final String path) {
        return required(path, "getString", JavaTarget.STRING, false);
    }

    /**
     * Implements {@code getString} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final String getString(@NotNull final String path, @NotNull final String fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(fallback, "fallback");
        final String value = scalar(XiniPath.parse(path), "getString", JavaTarget.STRING, false, false);
        return value == null ? fallback : value;
    }

    /**
     * Implements {@code findString} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final String findString(@NotNull final String path) {
        return optional(path, "findString", JavaTarget.STRING, false);
    }

    /**
     * Implements {@code getBoolean} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final boolean getBoolean(@NotNull final String path) {
        return required(path, "getBoolean", JavaTarget.BOOLEAN, false);
    }
    /**
     * Implements {@code getBoolean} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final boolean getBoolean(@NotNull final String path, final boolean fallback) {
        final Boolean value = optional(path, "getBoolean", JavaTarget.BOOLEAN, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findBoolean} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Boolean findBoolean(@NotNull final String path) {
        return optional(path, "findBoolean", JavaTarget.BOOLEAN, false);
    }
    /**
     * Implements {@code getInt} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final int getInt(@NotNull final String path) {
        return required(path, "getInt", JavaTarget.INT, false);
    }
    /**
     * Implements {@code getInt} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final int getInt(@NotNull final String path, final int fallback) {
        final Integer value = optional(path, "getInt", JavaTarget.INT, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findInt} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Integer findInt(@NotNull final String path) {
        return optional(path, "findInt", JavaTarget.INT, false);
    }
    /**
     * Implements {@code getLong} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final long getLong(@NotNull final String path) {
        return required(path, "getLong", JavaTarget.LONG, false);
    }
    /**
     * Implements {@code getLong} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final long getLong(@NotNull final String path, final long fallback) {
        final Long value = optional(path, "getLong", JavaTarget.LONG, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findLong} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Long findLong(@NotNull final String path) {
        return optional(path, "findLong", JavaTarget.LONG, false);
    }
    /**
     * Implements {@code getFloat} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final float getFloat(@NotNull final String path) {
        return required(path, "getFloat", JavaTarget.FLOAT, false);
    }
    /**
     * Implements {@code getFloat} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final float getFloat(@NotNull final String path, final float fallback) {
        final Float value = optional(path, "getFloat", JavaTarget.FLOAT, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findFloat} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Float findFloat(@NotNull final String path) {
        return optional(path, "findFloat", JavaTarget.FLOAT, false);
    }
    /**
     * Implements {@code getDouble} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final double getDouble(@NotNull final String path) {
        return required(path, "getDouble", JavaTarget.DOUBLE, false);
    }
    /**
     * Implements {@code getDouble} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final double getDouble(@NotNull final String path, final double fallback) {
        final Double value = optional(path, "getDouble", JavaTarget.DOUBLE, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findDouble} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Double findDouble(@NotNull final String path) {
        return optional(path, "findDouble", JavaTarget.DOUBLE, false);
    }
    /**
     * Implements {@code getBigInt} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final BigInteger getBigInt(@NotNull final String path) {
        return required(path, "getBigInt", JavaTarget.BIG_INT, false);
    }
    /**
     * Implements {@code getBigInt} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final BigInteger getBigInt(@NotNull final String path,
                                                         @NotNull final BigInteger fallback) {
        return referenceFallback(path, fallback, "getBigInt", JavaTarget.BIG_INT, false);
    }
    /**
     * Implements {@code findBigInt} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final BigInteger findBigInt(@NotNull final String path) {
        return optional(path, "findBigInt", JavaTarget.BIG_INT, false);
    }
    /**
     * Implements {@code getDecimal} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final BigDecimal getDecimal(@NotNull final String path) {
        return required(path, "getDecimal", JavaTarget.DECIMAL, false);
    }
    /**
     * Implements {@code getDecimal} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final BigDecimal getDecimal(@NotNull final String path,
                                                          @NotNull final BigDecimal fallback) {
        return referenceFallback(path, fallback, "getDecimal", JavaTarget.DECIMAL, false);
    }
    /**
     * Implements {@code findDecimal} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final BigDecimal findDecimal(@NotNull final String path) {
        return optional(path, "findDecimal", JavaTarget.DECIMAL, false);
    }
    /**
     * Implements {@code getDuration} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final Duration getDuration(@NotNull final String path) {
        return required(path, "getDuration", JavaTarget.DURATION, false);
    }
    /**
     * Implements {@code getDuration} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final Duration getDuration(@NotNull final String path,
                                                         @NotNull final Duration fallback) {
        return referenceFallback(path, fallback, "getDuration", JavaTarget.DURATION, false);
    }
    /**
     * Implements {@code findDuration} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Duration findDuration(@NotNull final String path) {
        return optional(path, "findDuration", JavaTarget.DURATION, false);
    }
    /**
     * Implements {@code getSize} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final long getSize(@NotNull final String path) {
        return required(path, "getSize", JavaTarget.SIZE, false);
    }
    /**
     * Implements {@code getSize} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Override
    public final long getSize(@NotNull final String path, final long fallback) {
        final Long value = optional(path, "getSize", JavaTarget.SIZE, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findSize} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final Long findSize(@NotNull final String path) {
        return optional(path, "findSize", JavaTarget.SIZE, false);
    }
    /**
     * Implements {@code getQuantity} for this view.
     *
     * @param path key path
     * @return present quantity
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     */
    @NotNull
    @Override
    public final XiniQuantity getQuantity(@NotNull final String path) {
        return required(path, "getQuantity", JavaTarget.QUANTITY, false);
    }

    /**
     * Implements {@code getQuantity} with a fallback for this view.
     *
     * @param path key path
     * @param fallback result for an absent key
     * @return present quantity or fallback
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     */
    @NotNull
    @Override
    public final XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniQuantity fallback) {
        return referenceFallback(path, fallback, "getQuantity", JavaTarget.QUANTITY, false);
    }

    /**
     * Implements {@code findQuantity} for this view.
     *
     * @param path key path
     * @return present quantity or null
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     */
    @Nullable
    @Override
    public final XiniQuantity findQuantity(@NotNull final String path) {
        return optional(path, "findQuantity", JavaTarget.QUANTITY, false);
    }

    /**
     * Implements {@code getDate} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalDate getDate(@NotNull final String path) {
        return required(path, "getDate", JavaTarget.DATE, false);
    }
    /**
     * Implements {@code getDate} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalDate getDate(@NotNull final String path,
                                                      @NotNull final LocalDate fallback) {
        return referenceFallback(path, fallback, "getDate", JavaTarget.DATE, false);
    }
    /**
     * Implements {@code findDate} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final LocalDate findDate(@NotNull final String path) {
        return optional(path, "findDate", JavaTarget.DATE, false);
    }
    /**
     * Implements {@code getTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalTime getTime(@NotNull final String path) {
        return required(path, "getTime", JavaTarget.TIME, false);
    }
    /**
     * Implements {@code getTime} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalTime getTime(@NotNull final String path,
                                                      @NotNull final LocalTime fallback) {
        return referenceFallback(path, fallback, "getTime", JavaTarget.TIME, false);
    }
    /**
     * Implements {@code findTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final LocalTime findTime(@NotNull final String path) {
        return optional(path, "findTime", JavaTarget.TIME, false);
    }
    /**
     * Implements {@code getDateTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalDateTime getDateTime(@NotNull final String path) {
        return required(path, "getDateTime", JavaTarget.DATE_TIME, false);
    }
    /**
     * Implements {@code getDateTime} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final LocalDateTime getDateTime(@NotNull final String path,
                                                              @NotNull final LocalDateTime fallback) {
        return referenceFallback(path, fallback, "getDateTime", JavaTarget.DATE_TIME, false);
    }
    /**
     * Implements {@code findDateTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final LocalDateTime findDateTime(@NotNull final String path) {
        return optional(path, "findDateTime", JavaTarget.DATE_TIME, false);
    }
    /**
     * Implements {@code getOffsetDateTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final OffsetDateTime getOffsetDateTime(@NotNull final String path) {
        return required(path, "getOffsetDateTime", JavaTarget.OFFSET_DATE_TIME, false);
    }
    /**
     * Implements {@code getOffsetDateTime} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final OffsetDateTime getOffsetDateTime(@NotNull final String path,
                                                                     @NotNull final OffsetDateTime fallback) {
        return referenceFallback(path, fallback, "getOffsetDateTime", JavaTarget.OFFSET_DATE_TIME, false);
    }
    /**
     * Implements {@code findOffsetDateTime} for this view.
     *
     * @param path operation argument
     * @return operation result

     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final OffsetDateTime findOffsetDateTime(@NotNull final String path) {
        return optional(path, "findOffsetDateTime", JavaTarget.OFFSET_DATE_TIME, false);
    }

    /**
     * Implements {@code getEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <E extends Enum<E>> E getEnum(@NotNull final String path,
                                                                  @NotNull final Class<E> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        return scalar(XiniPath.parse(path), "getEnum", enumTarget(type), false, true);
    }
    /**
     * Implements {@code getEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path}, {@code type} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <E extends Enum<E>> E getEnum(@NotNull final String path,
                                                                  @NotNull final Class<E> type,
                                                                  @NotNull final E fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fallback, "fallback");
        final E value = scalar(XiniPath.parse(path), "getEnum", enumTarget(type), false, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final <E extends Enum<E>> E findEnum(@NotNull final String path,
                                                                    @NotNull final Class<E> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        return scalar(XiniPath.parse(path), "findEnum", enumTarget(type), false, false);
    }

    /**
     * Implements {@code getList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code elementType} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Unmodifiable
    @Override
    public final <T> List<T> getList(@NotNull final String path,
                                                                      @NotNull final Class<T> elementType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        final XiniCodec<T> registered = this.registered(elementType);
        if (registered != null) {
            return this.get(path, XiniCodecs.listOf(registered));
        }
        return list(XiniPath.parse(path), "getList", target(elementType), false, true);
    }
    /**
     * Implements {@code getList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path}, {@code elementType} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Unmodifiable
    @Override
    public final <T> List<T> getList(@NotNull final String path,
                                                                      @NotNull final Class<T> elementType,
                                                                      @NotNull final List<? extends T> fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        Objects.requireNonNull(fallback, "fallback");
        final XiniCodec<T> registered = this.registered(elementType);
        final List<T> value = registered != null ? this.find(path, XiniCodecs.listOf(registered))
                : list(XiniPath.parse(path), "getList", target(elementType), false, false);
        return value == null ? copyListFallback(fallback) : value;
    }
    /**
     * Implements {@code findList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code elementType} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Unmodifiable
    @Override
    public final <T> List<T> findList(@NotNull final String path,
                                                                        @NotNull final Class<T> elementType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        final XiniCodec<T> registered = this.registered(elementType);
        if (registered != null) {
            return this.find(path, XiniCodecs.listOf(registered));
        }
        return list(XiniPath.parse(path), "findList", target(elementType), false, false);
    }

    /**
     * Implements {@code getMap} for this view.
     *
     * @param <V> operation result type
     * @param path operation argument
     * @param valueType operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code valueType} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Unmodifiable
    @Override
    public final <V> Map<String, V> getMap(@NotNull final String path,
                                                                            @NotNull final Class<V> valueType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(valueType, "valueType");
        final XiniCodec<V> registered = this.registered(valueType);
        if (registered != null) {
            return this.get(path, XiniCodecs.mapOf(registered));
        }
        return map(XiniPath.parse(path), "getMap", target(valueType), false, true);
    }
    /**
     * Implements {@code getMap} for this view.
     *
     * @param <V> operation result type
     * @param path operation argument
     * @param valueType operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path}, {@code valueType} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Unmodifiable
    @Override
    public final <V> Map<String, V> getMap(@NotNull final String path,
                                                                            @NotNull final Class<V> valueType,
                                                                            @NotNull final Map<String, ? extends V>
                                                                                    fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(valueType, "valueType");
        Objects.requireNonNull(fallback, "fallback");
        final XiniCodec<V> registered = this.registered(valueType);
        final Map<String, V> value = registered != null ? this.find(path, XiniCodecs.mapOf(registered))
                : map(XiniPath.parse(path), "getMap", target(valueType), false, false);
        return value == null ? copyMapFallback(fallback) : value;
    }
    /**
     * Implements {@code findMap} for this view.
     *
     * @param <V> operation result type
     * @param path operation argument
     * @param valueType operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code valueType} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Unmodifiable
    @Override
    public final <V> Map<String, V> findMap(@NotNull final String path,
                                                                              @NotNull final Class<V> valueType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(valueType, "valueType");
        final XiniCodec<V> registered = this.registered(valueType);
        if (registered != null) {
            return this.find(path, XiniCodecs.mapOf(registered));
        }
        return map(XiniPath.parse(path), "findMap", target(valueType), false, false);
    }

    /**
     * Decodes one required node through an explicit codec.
     *
     * @param <T> decoded value type
     * @param path relative dotted path
     * @param codec codec to invoke
     * @return decoded value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or too long
     * @throws XiniException if the node is absent, computed or rejected
     */
    @NotNull
    @Override
    public final <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(codec, "codec");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        return this.finishCodec(state, relative,
                CodecReads.decode(state, this.base, this.base.resolve(relative), codec, "get"), "get", true);
    }

    /**
     * Decodes one node or returns a fallback for absence.
     *
     * @param <T> decoded value type
     * @param path relative dotted path
     * @param codec codec to invoke
     * @param fallback absence fallback
     * @return decoded value or fallback
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or too long
     * @throws XiniException if the present node is computed or rejected
     */
    @NotNull
    @Override
    public final <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec,
                           @NotNull final T fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(fallback, "fallback");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        final T value = this.finishCodec(state, relative,
                CodecReads.decode(state, this.base, this.base.resolve(relative), codec, "get"), "get", false);
        return value == null ? fallback : value;
    }

    /**
     * Decodes one optional node through an explicit codec.
     *
     * @param <T> decoded value type
     * @param path relative dotted path
     * @param codec codec to invoke
     * @return decoded value, or {@code null} for absence
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or too long
     * @throws XiniException if the present node is computed or rejected
     */
    @Nullable
    @Override
    public final <T> T find(@NotNull final String path, @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(codec, "codec");
        final XiniPath relative = XiniPath.parse(path);
        final PublishedState state = this.state();
        return this.finishCodec(state, relative,
                CodecReads.decode(state, this.base, this.base.resolve(relative), codec, "find"), "find", false);
    }

    /**
     * Reads one typed key and applies its default only for absence.
     *
     * @param <T> decoded value type
     * @param key typed key
     * @return decoded value or key default
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniException if the key is absent without a default, computed or rejected
     */
    @NotNull
    @Override
    public final <T> T get(@NotNull final XiniKey<T> key) {
        Objects.requireNonNull(key, "key");
        final XiniPath absolute = this.base.resolve(key.path());
        final PublishedState state = this.state();
        final CodecReads.Decoded decoded = CodecReads.decode(state, this.base, absolute, key.codec(), "get");
        if (decoded instanceof CodecReads.Decoded.Absent && key.defaultValue() != null) {
            return key.defaultValue();
        }
        return this.finishKey(state, key, absolute, decoded, "get", true);
    }

    /**
     * Reads one typed key and uses an explicit fallback only for absence.
     *
     * @param <T> decoded value type
     * @param key typed key
     * @param fallback absence fallback
     * @return decoded value or explicit fallback
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniException if the present key is computed or rejected
     */
    @NotNull
    @Override
    public final <T> T get(@NotNull final XiniKey<T> key, @NotNull final T fallback) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fallback, "fallback");
        final XiniPath absolute = this.base.resolve(key.path());
        final PublishedState state = this.state();
        final CodecReads.Decoded decoded = CodecReads.decode(state, this.base, absolute, key.codec(), "get");
        return decoded instanceof CodecReads.Decoded.Absent
                ? fallback : this.finishKey(state, key, absolute, decoded, "get", false);
    }

    /**
     * Finds one typed key and applies its default for absence.
     *
     * @param <T> decoded value type
     * @param key typed key
     * @return decoded value, default or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniException if the present key is computed or rejected
     */
    @Nullable
    @Override
    public final <T> T find(@NotNull final XiniKey<T> key) {
        Objects.requireNonNull(key, "key");
        final XiniPath absolute = this.base.resolve(key.path());
        final PublishedState state = this.state();
        final CodecReads.Decoded decoded = CodecReads.decode(state, this.base, absolute, key.codec(), "find");
        return decoded instanceof CodecReads.Decoded.Absent
                ? key.defaultValue() : this.finishKey(state, key, absolute, decoded, "find", false);
    }

    /**
     * Validates this facade-created view through the internal carrier.
     *
     * @param schema schema object
     * @param handling unknown-key policy object
     * @return validation result
     * @throws NullPointerException if an argument is {@code null}
     * @throws ClassCastException if carrier values have the wrong type
     */
    @NotNull
    @Override
    public final Object validateSchema(@NotNull final Object schema, @NotNull final Object handling) {
        return SchemaCheck.validate(this, (XiniSchema) Objects.requireNonNull(schema, "schema"),
                (UnknownKeys) Objects.requireNonNull(handling, "handling"));
    }

    /**
     * Implements {@code get} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <T> T get(@NotNull final String path, @NotNull final Class<T> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            return this.get(path, registered);
        }
        if (type.isRecord()) {
            return this.bindRecord(XiniPath.parse(path), type);
        }
        return scalar(XiniPath.parse(path), "get", target(type), false, true);
    }

    /**
     * Implements {@code tryGet} by capturing only facade access failures.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return successful value or captured access failure
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}
     * @throws IllegalArgumentException if the path is malformed or the class is unsupported
     */
    @NotNull
    @CheckReturnValue
    @Override
    public final <T> XiniResult<T> tryGet(@NotNull final String path, @NotNull final Class<T> type) {
        try {
            return ReadResults.succeeded(this.get(path, type));
        } catch (final XiniAccessException | XiniBindException exception) {
            return ReadResults.failed(exception);
        }
    }

    /**
     * Implements {@code get} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path}, {@code type} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <T> T get(@NotNull final String path, @NotNull final Class<T> type,
                                              @NotNull final T fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fallback, "fallback");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            return this.get(path, registered, fallback);
        }
        final XiniPath parsed = XiniPath.parse(path);
        if (type.isRecord()) {
            return this.hasSection(parsed) ? this.bindRecord(parsed, type) : fallback;
        }
        final T value = scalar(parsed, "get", target(type), false, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code find} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final <T> T find(@NotNull final String path, @NotNull final Class<T> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            return this.find(path, registered);
        }
        final XiniPath parsed = XiniPath.parse(path);
        if (type.isRecord()) {
            return this.hasSection(parsed) ? this.bindRecord(parsed, type) : null;
        }
        return scalar(parsed, "find", target(type), false, false);
    }
    /**
     * Implements {@code get} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            return Objects.requireNonNull(this.registeredRead(path, registered, "get", true), "required value");
        }
        if (type.isRecord()) {
            return this.bindRecord(path, type);
        }
        return scalar(path, "get", target(type), false, true);
    }
    /**
     * Implements {@code get} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path}, {@code type} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type,
                                              @NotNull final T fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fallback, "fallback");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            final T value = this.registeredRead(path, registered, "get", false);
            return value == null ? fallback : value;
        }
        if (type.isRecord()) {
            return this.hasSection(path) ? this.bindRecord(path, type) : fallback;
        }
        final T value = scalar(path, "get", target(type), false, false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code find} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final <T> T find(@NotNull final XiniPath path, @NotNull final Class<T> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        final XiniCodec<T> registered = this.registered(type);
        if (registered != null) {
            return this.registeredRead(path, registered, "find", false);
        }
        if (type.isRecord()) {
            return this.hasSection(path) ? this.bindRecord(path, type) : null;
        }
        return scalar(path, "find", target(type), false, false);
    }

    /**
     * Binds this view with default public options.
     *
     * @param <T> record type
     * @param type exact record class
     * @return bound record
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws XiniBindException if binding fails;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    @Override
    public final <T extends Record> T bind(@NotNull final Class<T> type) {
        return this.bind(type, BindOptions.defaults());
    }

    /**
     * Binds this view with a caller lookup.
     *
     * @param <T> record type
     * @param type exact record class
     * @param lookup caller access lookup
     * @return bound record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if binding fails;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    @Override
    public final <T extends Record> T bind(@NotNull final Class<T> type,
                                           @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(lookup, "lookup");
        return this.bind(type, BindOptions.defaults().withLookup(lookup));
    }

    /**
     * Binds one relative subsection with default public options.
     *
     * @param <T> record type
     * @param path relative dotted path
     * @param type exact record class
     * @return bound record
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed
     * @throws XiniBindException if binding fails;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    @Override
    public final <T extends Record> T bind(@NotNull final String path, @NotNull final Class<T> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        return this.section(path).bind(type);
    }

    /**
     * Binds this view with explicit immutable options.
     *
     * @param <T> record type
     * @param type exact record class
     * @param options effective binding options
     * @return bound record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if binding fails;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    @Override
    public final <T extends Record> T bind(@NotNull final Class<T> type,
                                           @NotNull final BindOptions options) {
        return RecordBinder.bind(this, Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Tries to bind this view with default public options.
     *
     * @param <T> record type
     * @param type exact record class
     * @return success with warnings or captured failure
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Override
    public final <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type) {
        return this.tryBind(type, BindOptions.defaults());
    }

    /**
     * Tries to bind this view with explicit immutable options.
     *
     * @param <T> record type
     * @param type exact record class
     * @param options effective binding options
     * @return success with warnings or captured failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Override
    public final <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type,
                                                          @NotNull final BindOptions options) {
        return RecordBinder.tryBind(this, Objects.requireNonNull(type, "type"),
                Objects.requireNonNull(options, "options"));
    }

    /**
     * Maps this view directly and enforces the non-null mapper result contract.
     *
     * @param <T> mapped type
     * @param mapper application mapper
     * @return non-null mapped value
     * @throws NullPointerException if the mapper or its result is {@code null}
     */
    @NotNull
    @Override
    public final <T> T map(@NotNull final XiniMapper<T> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        this.state();
        return Objects.requireNonNull(mapper.map(this), "mapper returned null");
    }

    /**
     * Maps this view through a collecting facade wrapper.
     *
     * @param <T> mapped type
     * @param mapper application mapper
     * @return successful value or captured access failures
     * @throws NullPointerException if {@code mapper} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Override
    public final <T> XiniResult<T> tryMap(@NotNull final XiniMapper<T> mapper) {
        this.state();
        return CollectingSection.tryMap(this, Objects.requireNonNull(mapper, "mapper"));
    }

    /**
     * Implements {@code getValue} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final XiniValue getValue(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return untyped(XiniPath.parse(path), "getValue", true);
    }
    /**
     * Implements {@code getValue} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} or {@code fallback} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @NotNull
    @Override
    public final XiniValue getValue(@NotNull final String path,
                                                       @NotNull final XiniValue fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(fallback, "fallback");
        final XiniValue value = untyped(XiniPath.parse(path), "getValue", false);
        return value == null ? fallback : value;
    }
    /**
     * Implements {@code findValue} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
    */
    @Nullable
    @Override
    public final XiniValue findValue(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return untyped(XiniPath.parse(path), "findValue", false);
    }
    /**
     * Implements {@code entry} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
    */
    @NotNull
    @Override
    public final XiniEntry entry(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return entry(XiniPath.parse(path), true);
    }
    /**
     * Implements {@code findEntry} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if {@code path} is {@code null}

     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
    */
    @Nullable
    @Override
    public final XiniEntry findEntry(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return entry(XiniPath.parse(path), false);
    }

    /**
     * Returns the absolute path represented by this view.
     *
     * @return immutable absolute path
     */
    @NotNull
    @Override
    public final XiniPath path() {
        this.state();
        return this.base;
    }

    /**
     * Returns the decoded final path segment.
     *
     * @return final segment, or the empty string for the root view
     */
    @NotNull
    @Override
    public final String name() {
        this.state();
        return this.base.last();
    }

    /**
     * Reports section presence in one captured state.
     *
     * @return whether the view path is an existing section
     */
    @Override
    public final boolean exists() {
        final PublishedState state = this.state();
        return state.hasSection(this.base);
    }

    /**
     * Reports whether no getter-addressable entry lies below this view.
     *
     * @return whether the deep listing is empty
     */
    @Override
    public final boolean isEmpty() {
        final PublishedState state = this.state();
        return !SectionListing.hasListedEntry(state, this.base);
    }

    /**
     * Reports whether one relative path differs from the loaded snapshot.
     *
     * @param path relative dotted path
     * @return whether a pending or volatile change exists at the path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or resolves to this section
     */
    @Override
    public final boolean isModified(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        if (relative.isRoot()) {
            throw new IllegalArgumentException("a modified path must name a key below the section");
        }
        return this.state().isModified(this.base.resolve(relative));
    }

    /**
     * Resolves a dotted path relative to this view without performing a lookup.
     *
     * @param path dotted relative path
     * @return this view for the empty path, otherwise a subsection view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds the path limit
     */
    @NotNull
    @Override
    public XiniSection section(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return this.section(XiniPath.parse(path));
    }

    /**
     * Resolves a parsed path relative to this view without performing a lookup.
     *
     * @param path relative path
     * @return this view for the root path, otherwise a subsection view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the resolved path exceeds the path limit
     */
    @NotNull
    @Override
    public XiniSection section(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        this.state();
        if (path.isRoot()) {
            return this;
        }
        return this.view(this.base.resolve(path));
    }

    /**
     * Resolves and requires one existing section in one captured state.
     *
     * @param path dotted relative path
     * @return this view for an existing empty path, otherwise the required subsection view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds the path limit
     * @throws XiniMissingKeyException with {@code XINI5000} if the resolved path is not a section
     */
    @NotNull
    @Override
    public XiniSection requireSection(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        final XiniPath absolute = this.base.resolve(relative);
        final PublishedState state = this.state();
        if (state.hasSection(absolute)) {
            return relative.isRoot() ? this : this.view(absolute);
        }
        final Failure failure = AccessFailures.missingSection(state, this.base, absolute, "requireSection");
        throw Exceptions.missingKey(failure, absolute, null);
    }

    /**
     * Returns immediate child section views in first-appearance order.
     *
     * @return immutable child-view list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<? extends XiniSection> sections() {
        final PublishedState state = this.state();
        final List<XiniPath> children = state.childSections(this.base);
        final List<XiniSection> result = new java.util.ArrayList<>(children.size());
        for (final XiniPath child : children) {
            result.add(this.view(child));
        }
        return List.copyOf(result);
    }

    /**
     * Returns canonical relative paths of every listed entry.
     *
     * @return immutable deep key list in first-definition order
     */
    @NotNull
    @Unmodifiable
    @Override
    public final List<String> keys() {
        final PublishedState state = this.state();
        return SectionListing.of(state, this.base).keys(false);
    }

    /**
     * Returns canonical names of listed entries exactly one segment below this view.
     *
     * @return immutable direct-key list in first-definition order
     */
    @NotNull
    @Unmodifiable
    @Override
    public final List<String> ownKeys() {
        final PublishedState state = this.state();
        return SectionListing.of(state, this.base).keys(true);
    }

    /**
     * Returns immutable entry views for every listed entry.
     *
     * @return immutable deep entry list in first-definition order
     */
    @NotNull
    @Unmodifiable
    @Override
    public final List<XiniEntry> entries() {
        final PublishedState state = this.state();
        return entries(state, SectionListing.of(state, this.base), false);
    }

    /**
     * Returns immutable entry views exactly one segment below this view.
     *
     * @return immutable direct-entry list in first-definition order
     */
    @NotNull
    @Unmodifiable
    @Override
    public final List<XiniEntry> ownEntries() {
        final PublishedState state = this.state();
        return entries(state, SectionListing.of(state, this.base), true);
    }

    /**
     * Returns listed values keyed by canonical relative paths.
     *
     * @return unmodifiable flat map in first-definition order
     * @throws XiniScriptDeniedException with {@code XINI5004} if a listed computed key is denied
     * @throws XiniScriptFailedException if the script of a listed computed key fails
     */
    @NotNull
    @Unmodifiable
    @Override
    public final Map<String, Object> toMap() {
        final PublishedState state = this.state();
        final SectionListing listing = SectionListing.of(state, this.base);
        this.requireListingValues(state, listing, "toMap");
        return this.evaluated(state, listing, "toMap").flatMap();
    }

    /**
     * Returns listed values as nested maps keyed by canonical segment spellings.
     *
     * @return unmodifiable nested map in first-definition order
     * @throws XiniScriptDeniedException with {@code XINI5004} if a listed computed key is denied
     * @throws XiniScriptFailedException if the script of a listed computed key fails
     */
    @NotNull
    @Unmodifiable
    @Override
    public final Map<String, Object> toTree() {
        final PublishedState state = this.state();
        final SectionListing listing = SectionListing.of(state, this.base);
        this.requireListingValues(state, listing, "toTree");
        return this.evaluated(state, listing, "toTree").treeMap();
    }

    /**
     * Returns listed values keyed by canonical relative paths, with computed keys handled as the option says.
     *
     * @param computed how computed keys appear
     * @return unmodifiable flat map in first-definition order
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws XiniScriptDeniedException with {@code XINI5004} if a listed computed key is denied under
     *                                   {@code EVALUATE}, or keeps no script text under {@code SOURCE}
     * @throws XiniScriptFailedException if the script of a listed computed key fails under {@code EVALUATE}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Override
    public final Map<String, Object> toMap(@NotNull final XiniExport.Computed computed) {
        return this.listing(computed, "toMap").flatMap();
    }

    /**
     * Returns listed values as nested maps, with computed keys handled as the option says.
     *
     * @param computed how computed keys appear
     * @return unmodifiable nested map in first-definition order
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws XiniScriptDeniedException with {@code XINI5004} if a listed computed key is denied under
     *                                   {@code EVALUATE}, or keeps no script text under {@code SOURCE}
     * @throws XiniScriptFailedException if the script of a listed computed key fails under {@code EVALUATE}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Override
    public final Map<String, Object> toTree(@NotNull final XiniExport.Computed computed) {
        return this.listing(computed, "toTree").treeMap();
    }

    /**
     * Captures the listing of this view and prepares its computed reads for one option.
     *
     * <p>{@code OMIT} and {@code SOURCE} evaluate nothing; {@code SOURCE} is refused for a key whose file keeps no
     * script text, with the failure the listing without an option reports.
     *
     * @param computed how computed keys appear
     * @param operation listing operation name for the failure message
     * @return a listing whose values convert
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws XiniScriptDeniedException with {@code XINI5004} if a computed key has no value or text to show
     * @throws XiniScriptFailedException if the script of a listed computed key fails under {@code EVALUATE}
     * @since 0.2.0
     */
    @NotNull
    private SectionListing listing(@NotNull final XiniExport.Computed computed, @NotNull final String operation) {
        Objects.requireNonNull(computed, "computed");
        final PublishedState state = this.state();
        final SectionListing listing = SectionListing.of(state, this.base);
        return switch (computed) {
            case OMIT -> listing.withoutComputed();
            case SOURCE -> {
                this.requireListingValues(state, listing, operation + "(SOURCE)");
                yield listing.withSources(state.writesSecret());
            }
            case EVALUATE -> {
                this.requireListingValues(state, listing, operation + "(EVALUATE)");
                yield this.evaluated(state, listing, operation);
            }
        };
    }

    /**
     * Implements {@code lenient} for this view.
     *
     * @return operation result

    */
    @NotNull
    @Override
    public final XiniLenient lenient() {
        this.state();
        return this.lenient;
    }

    /**
     * Creates a subsection view anchored directly on the root state source.
     *
     * @param absolute non-root absolute section path
     * @return a new subsection view
     * @throws NullPointerException if {@code absolute} is {@code null}
     * @throws IllegalArgumentException if {@code absolute} is the root path
     */
    @NotNull
    public ReadView view(@NotNull final XiniPath absolute) {
        return new SectionView(this.root(), absolute);
    }

    /**
     * Builds entry views from one captured listing.
     *
     * @param state captured published state
     * @param listing classified section listing
     * @param own whether to retain only direct entries
     * @return immutable entry-view list
     */
    @NotNull
    private static List<XiniEntry> entries(@NotNull final PublishedState state,
                                           @NotNull final SectionListing listing, final boolean own) {
        final List<XiniEntry> result = new java.util.ArrayList<>(listing.reads().size());
        for (int index = 0; index < listing.reads().size(); index++) {
            if (!own || listing.relativePaths().get(index).length() == 1) {
                result.add(entryOf(state, listing.reads().get(index)));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Evaluates the computed keys of a listing whose scripts run, in listing order.
     *
     * <p>The first failure ends the conversion; keys after it are not evaluated. A key whose result is {@code None}
     * leaves the listing, as a key without a value does.
     *
     * @param state captured published state
     * @param listing classified section listing without denied keys
     * @param operation no-argument listing operation name
     * @return the listing over the evaluated reads
     * @throws XiniScriptFailedException if the script of a listed computed key fails
     */
    @NotNull
    private SectionListing evaluated(@NotNull final PublishedState state, @NotNull final SectionListing listing,
                                     @NotNull final String operation) {
        final List<EntryRead> reads = new java.util.ArrayList<>(listing.reads().size());
        for (final EntryRead read : listing.reads()) {
            reads.add(this.evaluated(state, read, operation));
        }
        return listing.withReads(reads);
    }

    /**
     * Throws one aggregated access failure when a listing contains denied computed keys.
     *
     * @param state captured published state
     * @param listing classified section listing
     * @param operation no-argument listing operation name
     * @throws XiniScriptDeniedException with one {@code XINI5004} diagnostic per denied key
     */
    private void requireListingValues(@NotNull final PublishedState state,
                                      @NotNull final SectionListing listing,
                                      @NotNull final String operation) {
        if (!listing.denied().isEmpty()) {
            final Failure failure = AccessFailures.scriptDeniedAll(
                    state, this.base, listing.denied(), operation);
            throw Exceptions.scriptDenied(failure, listing.denied().getFirst(),
                    AccessFailures.scriptMode(state, listing.denied().getFirst()));
        }
    }

    /**
     * Reads a required scalar after validating path text.
     * @param <T> result type
     * @param path path text
     * @param operation operation name
     * @param target target row
     * @param lenient lenient flag
     * @return converted value
     * @throws NullPointerException if a required argument is null
     */
    @NotNull
    private <T> T required(@NotNull final String path, @NotNull final String operation,
                           @NotNull final JavaTarget<T> target, final boolean lenient) {
        Objects.requireNonNull(path, "path");
        return scalar(XiniPath.parse(path), operation, target, lenient, true);
    }

    /**
     * Reads a nullable scalar after validating path text.
     * @param <T> result type
     * @param path path text
     * @param operation operation name
     * @param target target row
     * @param lenient lenient flag
     * @return value or null
     * @throws NullPointerException if a required argument is null
     */
    @Nullable
    private <T> T optional(@NotNull final String path, @NotNull final String operation,
                           @NotNull final JavaTarget<T> target, final boolean lenient) {
        Objects.requireNonNull(path, "path");
        return scalar(XiniPath.parse(path), operation, target, lenient, false);
    }

    /**
     * Reads a reference scalar and substitutes a fallback only for absence.
     * @param <T> result type
     * @param path path text
     * @param fallback fallback
     * @param operation operation name
     * @param target target row
     * @param lenient lenient flag
     * @return value or fallback
     * @throws NullPointerException if a required argument is null
     */
    @NotNull
    private <T> T referenceFallback(@NotNull final String path, @NotNull final T fallback,
                                    @NotNull final String operation, @NotNull final JavaTarget<T> target,
                                    final boolean lenient) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(fallback, "fallback");
        final T value = scalar(XiniPath.parse(path), operation, target, lenient, false);
        return value == null ? fallback : value;
    }

    /**
     * Turns one codec result into throwing getter behaviour.
     *
     * @param <T> decoded value type
     * @param state captured operation state
     * @param relative requested relative path
     * @param decoded classified codec result
     * @param operation getter operation name
     * @param required whether absence is an error
     * @return decoded value, or {@code null} for optional absence
     * @throws XiniException if the result represents a configuration failure
     */
    @Nullable
    @SuppressWarnings({"unchecked", "TypeParameterUnusedInFormals"})
    private <T> T finishCodec(@NotNull final PublishedState state, @NotNull final XiniPath relative,
                              @NotNull final CodecReads.Decoded decoded, @NotNull final String operation,
                              final boolean required) {
        final XiniPath absolute = this.base.resolve(relative);
        return switch (decoded) {
            case final CodecReads.Decoded.Value value -> (T) value.value();
            case final CodecReads.Decoded.Absent absent -> {
                if (!required) {
                    yield null;
                }
                final String suggestion = relative.isRoot()
                        ? null : AccessFailures.suggestion(state.snapshot(), absolute);
                final Failure failure = AccessFailures.missingKey(
                        state, this.base, absolute, operation, absent.sectionExists(), suggestion);
                throw Exceptions.missingKey(failure, absolute, suggestion);
            }
            case final CodecReads.Decoded.Computed ignored -> {
                final Failure failure = AccessFailures.scriptDenied(state, this.base, absolute, operation);
                throw Exceptions.scriptDenied(failure, absolute, AccessFailures.scriptMode(state, absolute));
            }
            case final CodecReads.Decoded.Failed failed -> throw failed.failure();
        };
    }

    /**
     * Turns one typed-key result into getter behaviour and runs ordered constraints.
     *
     * @param <T> decoded value type
     * @param state captured operation state
     * @param key typed key declaration
     * @param absolute resolved absolute path
     * @param decoded classified codec result
     * @param operation getter operation name
     * @param required whether absence is an error
     * @return decoded and checked value, or {@code null} for optional absence
     * @throws XiniException if the result represents a configuration failure
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private <T> T finishKey(@NotNull final PublishedState state, @NotNull final XiniKey<T> key,
                            @NotNull final XiniPath absolute, @NotNull final CodecReads.Decoded decoded,
                            @NotNull final String operation, final boolean required) {
        if (!(decoded instanceof final CodecReads.Decoded.Value value)) {
            return this.finishCodec(state, key.path(), decoded, operation, required);
        }
        final T result = (T) value.value();
        final String violation;
        try {
            violation = key.violation(result);
        } catch (final RuntimeException exception) {
            throw this.constraintFailure(state, absolute, value, "pass its checks",
                    "the check threw " + SchemaFailures.exceptionName(exception));
        }
        if (violation != null) {
            throw this.constraintFailure(state, absolute, value, violation, null);
        }
        return result;
    }

    /**
     * Builds one typed access exception for a failed key constraint.
     *
     * @param state captured operation state
     * @param absolute affected absolute path
     * @param value decoded source value and provenance
     * @param rule failed rule text
     * @param note safe additional note, or {@code null}
     * @return a new type exception
     */
    @NotNull
    private XiniTypeException constraintFailure(@NotNull final PublishedState state,
                                                @NotNull final XiniPath absolute,
                                                @NotNull final CodecReads.Decoded.Value value,
                                                @NotNull final String rule, @Nullable final String note) {
        Diagnostic diagnostic = SchemaFailures.violated(value.entry(), absolute, rule,
                SchemaCheck.shownValue(value.value(), value.secret()), value.secret());
        if (note != null) {
            diagnostic = diagnostic.toBuilder().note(note).build();
        }
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.type(failure, absolute, "must " + rule, "a value that does not satisfy it");
    }

    /**
     * Performs one scalar read against one captured state.
     * @param <T> result type
     * @param path parsed path
     * @param operation operation name
     * @param target target row
     * @param lenient lenient flag
     * @param required required flag
     * @return value or null
     */
    @Nullable
    final <T> T scalar(@NotNull final XiniPath path, @NotNull final String operation,
                       @NotNull final JavaTarget<T> target, final boolean lenient, final boolean required) {
        final PublishedState state = this.state();
        final XiniPath absolute = this.base.resolve(path);
        final EntryRead located = this.evaluated(state, this.locate(state, path, absolute), operation);
        ReadOutcome<T> outcome = TypedReads.read(located, target, TypedReads.Shape.SCALAR, lenient);
        if (state.strictStrings() && ("getString".equals(operation) || "findString".equals(operation))) {
            outcome = TypedReads.declaredStringOnly(located, outcome);
        }
        return finish(state, located, this.base, absolute, path, operation, outcome, required);
    }

    /**
     * Performs one list read against one captured state.
     * @param <T> element type
     * @param path parsed path
     * @param operation operation name
     * @param target element target
     * @param lenient lenient flag
     * @param required required flag
     * @return list or null
     */
    @Nullable
    final <T> List<T> list(@NotNull final XiniPath path, @NotNull final String operation,
                           @NotNull final JavaTarget<T> target, final boolean lenient, final boolean required) {
        final PublishedState state = this.state();
        final XiniPath absolute = this.base.resolve(path);
        final EntryRead located = this.evaluated(state, this.locate(state, path, absolute), operation);
        return finish(state, located, this.base, absolute, path, operation,
                TypedReads.list(located, target, lenient), required);
    }

    /**
     * Performs one map read against one captured state.
     * @param <T> value type
     * @param path parsed path
     * @param operation operation name
     * @param target value target
     * @param lenient lenient flag
     * @param required required flag
     * @return map or null
     */
    @Nullable
    private <T> Map<String, T> map(@NotNull final XiniPath path, @NotNull final String operation,
                                   @NotNull final JavaTarget<T> target, final boolean lenient,
                                   final boolean required) {
        final PublishedState state = this.state();
        final XiniPath absolute = this.base.resolve(path);
        final EntryRead located = this.evaluated(state, this.locate(state, path, absolute), operation);
        return finish(state, located, this.base, absolute, path, operation,
                TypedReads.map(located, target, lenient), required);
    }

    /**
     * Turns one internal outcome into facade behaviour.
     * @param <T> result type
     * @param state captured state
     * @param located located entry
     * @param base absolute path of the view
     * @param absolute requested absolute path
     * @param relative path argument relative to the view
     * @param operation operation name
     * @param outcome conversion outcome
     * @param required required flag
     * @return value or null
     * @throws NullPointerException if a required argument is null
     */
    @Nullable
    private static <T> T finish(@NotNull final PublishedState state, @NotNull final EntryRead located,
                                @NotNull final XiniPath base, @NotNull final XiniPath absolute,
                                @NotNull final XiniPath relative, @NotNull final String operation,
                                @NotNull final ReadOutcome<T> outcome, final boolean required) {
        return switch (outcome) {
            case ReadOutcome.Value<T> value -> value.value();
            case ReadOutcome.Absent<T> absent -> {
                if (!located.isComputedNone()) {
                    FunctionCalls.refuseValueRead(state, absolute);
                }
                if (!required) {
                    yield null;
                }
                if (located.isComputedNone()) {
                    throw Exceptions.missingKey(
                            AccessFailures.computedNone(state, base, absolute, operation), absolute, null);
                }
                final String suggestion = relative.isRoot()
                        ? null : AccessFailures.suggestion(state.snapshot(), absolute);
                final Failure failure = AccessFailures.missingKey(
                        state, base, absolute, operation, absent.section(), suggestion);
                throw Exceptions.missingKey(failure, absolute, suggestion);
            }
            case ReadOutcome.Computed<T> ignored -> {
                final Failure failure = AccessFailures.scriptDenied(state, base, absolute, operation);
                throw Exceptions.scriptDenied(failure, absolute, AccessFailures.scriptMode(state, absolute));
            }
            case ReadOutcome.Fault<T> fault -> {
                final Failure failure = AccessFailures.typeFault(
                        state, located.entry(), base, absolute, operation, fault);
                throw Exceptions.type(failure, absolute, fault.expected(), fault.found());
            }
        };
    }

    /**
     * Reads an untyped value while preserving masks.
     * @param path parsed path
     * @param operation operation name
     * @param required required flag
     * @return value or null
     * @throws NullPointerException if a required argument is null
     */
    @Nullable
    private XiniValue untyped(@NotNull final XiniPath path, @NotNull final String operation,
                              final boolean required) {
        final PublishedState state = this.state();
        final XiniPath absolute = this.base.resolve(path);
        final EntryRead located = this.evaluated(state, this.locate(state, path, absolute), operation);
        if (located.kind() == EntryRead.Kind.ABSENT) {
            if (!required) {
                return null;
            }
            if (located.isComputedNone()) {
                throw Exceptions.missingKey(
                        AccessFailures.computedNone(state, this.base, absolute, operation), absolute, null);
            }
            final String suggestion = path.isRoot()
                    ? null : AccessFailures.suggestion(state.snapshot(), absolute);
            final Failure failure = AccessFailures.missingKey(
                    state, this.base, absolute, operation, located.isSection(), suggestion);
            throw Exceptions.missingKey(failure, absolute, suggestion);
        }
        if (located.kind() == EntryRead.Kind.COMPUTED) {
            final ResolvedEntry entry = Objects.requireNonNull(located.entry(), "computed entry");
            if (entry.origin().file().scriptMode() == ScriptMode.TEXT) {
                return located.value();
            }
            final Failure failure = AccessFailures.scriptDenied(state, this.base, absolute, operation);
            throw Exceptions.scriptDenied(failure, absolute, AccessFailures.scriptMode(state, absolute));
        }
        return TypedReads.value(located);
    }

    /**
     * Builds an immutable entry for one captured state.
     * @param path parsed path
     * @param required required flag
     * @return entry or null
     * @throws NullPointerException if a required argument is null
     */
    @Nullable
    private XiniEntry entry(@NotNull final XiniPath path, final boolean required) {
        final PublishedState state = this.state();
        final XiniPath absolute = this.base.resolve(path);
        final EntryRead located = this.locate(state, path, absolute);
        if (located.kind() == EntryRead.Kind.ABSENT) {
            if (!required) {
                return null;
            }
            final String suggestion = path.isRoot()
                    ? null : AccessFailures.suggestion(state.snapshot(), absolute);
            final Failure failure = AccessFailures.missingKey(
                    state, this.base, absolute, "entry", located.isSection(), suggestion);
            throw Exceptions.missingKey(failure, absolute, suggestion);
        }
        return entryOf(state, located);
    }

    /**
     * Builds an immutable entry view from a listed or directly located read.
     *
     * @param state captured published state
     * @param read value or computed entry read
     * @return immutable entry view
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code read} is absent
     */
    @NotNull
    private static XiniEntry entryOf(@NotNull final PublishedState state, @NotNull final EntryRead read) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(read, "read");
        if (read.kind() == EntryRead.Kind.ABSENT) {
            throw new IllegalArgumentException("an absent read has no entry view");
        }
        final ResolvedEntry resolved = read.entry();
        final XiniValue value;
        if (ComputedReads.evaluates(state, read) || read.kind() == EntryRead.Kind.COMPUTED
                && Objects.requireNonNull(resolved, "computed entry").origin().file().scriptMode()
                != ScriptMode.TEXT) {
            value = null;
        } else {
            value = read.kind() == EntryRead.Kind.COMPUTED ? read.value() : TypedReads.value(read);
        }
        return new EntryView(state, read.path(), resolved, value, read.kind() == EntryRead.Kind.COMPUTED,
                ComputedReads.evaluates(state, read) ? read : null);
    }

    /**
     * Evaluates a located computed read of a file whose scripts run, and leaves every other read as it is.
     *
     * @param state captured published state
     * @param located located read
     * @param operation getter operation name
     * @return the located read, or the read of the evaluated value
     * @throws XiniScriptFailedException if the script of the key fails
     */
    @NotNull
    private EntryRead evaluated(@NotNull final PublishedState state, @NotNull final EntryRead located,
                                @NotNull final String operation) {
        return evaluate(state, this.base, located, operation);
    }

    /**
     * Evaluates a located computed read of a file whose scripts run, and leaves every other read as it is.
     *
     * <p>The views beside the getters share it: entries, codecs and nodes read a computed key as a getter does.
     *
     * @param state captured published state
     * @param base absolute path of the view that reads
     * @param located located read
     * @param operation accessor name
     * @return the located read, or the read of the evaluated value
     * @throws XiniScriptFailedException if the script of the key fails
     * @throws IllegalStateException if the calling thread evaluates this configuration already
     */
    @NotNull
    public static EntryRead evaluate(@NotNull final PublishedState state, @NotNull final XiniPath base,
                              @NotNull final EntryRead located, @NotNull final String operation) {
        return switch (ComputedReads.resolve(state, located)) {
            case final ComputedReads.Outcome.Read read -> read.read();
            case final ComputedReads.Outcome.Failed failed -> throw Exceptions.scriptFailed(
                    AccessFailures.scriptFailed(state, base, located.path(), operation, failed.failure()),
                    located.path(), failed.failure());
            case final ComputedReads.Outcome.Broken broken -> throw Exceptions.scriptBroken(
                    AccessFailures.scriptBroken(state, base, located.path(), operation, broken.diagnostic()),
                    located.path());
        };
    }

    /**
     * Locates a relative path while keeping the value at the view's own path outside the view.
     *
     * @param state captured published state
     * @param relative path relative to this view
     * @param absolute resolved absolute path
     * @return classified entry read
     */
    @NotNull
    private EntryRead locate(@NotNull final PublishedState state, @NotNull final XiniPath relative,
                             @NotNull final XiniPath absolute) {
        if (relative.isRoot()) {
            return EntryRead.absent(this.base, null, state.hasSection(this.base), false);
        }
        return state.read(absolute);
    }

    /**
     * Returns the codec of a record class that the loader registered for a quantity type.
     *
     * <p>A registered class is always read through its codec, never bound as a section, so a section of the record's
     * name fails as any other value that is no quantity of the type.
     *
     * @param <T> requested class
     * @param type requested class
     * @return codec, or {@code null} when the class is not registered
     */
    @Nullable
    private <T> XiniCodec<T> registered(@NotNull final Class<T> type) {
        return RegisteredQuantityCodec.find(this.state().quantityRecords(), type);
    }

    /**
     * Reads a registered record class at a parsed relative path through its codec.
     *
     * @param <T> requested class
     * @param relative relative path
     * @param codec codec of the registration
     * @param operation getter operation name
     * @param required whether absence is an error
     * @return decoded value, or {@code null} for optional absence
     * @throws XiniException if the node is absent and required, computed or rejected
     */
    @Nullable
    private <T> T registeredRead(@NotNull final XiniPath relative, @NotNull final XiniCodec<T> codec,
                                 @NotNull final String operation, final boolean required) {
        final PublishedState state = this.state();
        final CodecReads.Decoded decoded = CodecReads.decode(
                state, this.base, this.base.resolve(relative), codec, operation);
        return this.finishCodec(state, relative, decoded, operation, required);
    }

    /**
     * Reports whether a relative path names a section or has listed keys below it.
     *
     * @param relative relative path
     * @return section-presence flag
     */
    private boolean hasSection(@NotNull final XiniPath relative) {
        final PublishedState captured = this.state();
        final XiniPath absolute = this.base.resolve(relative);
        return captured.hasSection(absolute) || SectionListing.hasListedEntry(captured, absolute);
    }

    /**
     * Binds a generic-get record class at one relative path.
     *
     * @param <T> generic result type
     * @param relative relative path
     * @param type runtime record class
     * @return bound record cast to the requested class
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private <T> T bindRecord(@NotNull final XiniPath relative, @NotNull final Class<T> type) {
        final XiniSection target = this.section(relative);
        return type.cast(target.bind((Class) type));
    }

    /**
     * Resolves a supported Java class before any configuration lookup.
     * @param <T> result type
     * @param type requested class
     * @return target row
     * @throws IllegalArgumentException if unsupported
     */
    @NotNull
    public static <T> JavaTarget<T> target(@NotNull final Class<T> type) {
        final JavaTarget<T> target = JavaTarget.of(type);
        if (target == null) {
            throw new IllegalArgumentException("unsupported type: " + type.getName());
        }
        return target;
    }

    /**
     * Resolves a validated enum target.
     * @param <E> enum type
     * @param type enum class
     * @return enum target
     * @throws IllegalArgumentException if the class exposes no constants
     */
    @NotNull
    static <E extends Enum<E>> JavaTarget<E> enumTarget(@NotNull final Class<E> type) {
        final JavaTarget<E> target = target(type);
        if (type.getEnumConstants() == null) {
            throw new IllegalArgumentException("unsupported type: " + type.getName());
        }
        return target;
    }

    /**
     * Copies a list fallback and normalizes null-element failure to the parameter name.
     * @param <T> element type
     * @param fallback caller list
     * @return immutable copy
     * @throws NullPointerException if an element is null
     */
    @NotNull
    private static <T> List<T> copyListFallback(@NotNull final List<? extends T> fallback) {
        for (final T value : fallback) {
            if (value == null) {
                throw new NullPointerException("fallback");
            }
        }
        return List.copyOf(fallback);
    }

    /**
     * Copies a map fallback in iteration order and rejects null members by parameter name.
     * @param <T> value type
     * @param fallback caller map
     * @return immutable ordered copy
     * @throws NullPointerException if a key or value is null
     */
    @NotNull
    private static <T> Map<String, T> copyMapFallback(@NotNull final Map<String, ? extends T> fallback) {
        final LinkedHashMap<String, T> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, ? extends T> entry : fallback.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new NullPointerException("fallback");
            }
            copy.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }
}
