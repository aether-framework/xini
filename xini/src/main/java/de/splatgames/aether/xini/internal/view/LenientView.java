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

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.read.XiniLenient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Implements the shared explicit lenient view of one section.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LenientView implements XiniLenient {

    /**
     * Owning strict view and state source.
     */
    @NotNull
    private final ReadView owner;

    /**
     * Creates a lenient view.
     * @param owner owning strict view
     * @throws NullPointerException if {@code owner} is null
     */
    LenientView(@NotNull final ReadView owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    /**
     * Implements {@code getString} for this view.
     *
     * @param path operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public String getString(@NotNull final String path) {
        return required(path, "lenient().getString", JavaTarget.STRING);
    }

    /**
     * Implements {@code getString} for this view.
     *
     * @param path operation argument
     * @param fallback operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public String getString(@NotNull final String path, @NotNull final String fallback) {
        return fallback(path, fallback, "lenient().getString", JavaTarget.STRING);
    }

    /**
     * Implements {@code findString} for this view.
     *
     * @param path operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public String findString(@NotNull final String path) {
        return optional(path, "lenient().findString", JavaTarget.STRING);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public boolean getBoolean(@NotNull final String path) {
        return required(path, "lenient().getBoolean", JavaTarget.BOOLEAN);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public boolean getBoolean(@NotNull final String path, final boolean fallback) {
        final Boolean value = optional(path, "lenient().getBoolean", JavaTarget.BOOLEAN);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Boolean findBoolean(@NotNull final String path) {
        return optional(path, "lenient().findBoolean", JavaTarget.BOOLEAN);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public int getInt(@NotNull final String path) {
        return required(path, "lenient().getInt", JavaTarget.INT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public int getInt(@NotNull final String path, final int fallback) {
        final Integer value = optional(path, "lenient().getInt", JavaTarget.INT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Integer findInt(@NotNull final String path) {
        return optional(path, "lenient().findInt", JavaTarget.INT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public long getLong(@NotNull final String path) {
        return required(path, "lenient().getLong", JavaTarget.LONG);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public long getLong(@NotNull final String path, final long fallback) {
        final Long value = optional(path, "lenient().getLong", JavaTarget.LONG);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Long findLong(@NotNull final String path) {
        return optional(path, "lenient().findLong", JavaTarget.LONG);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public float getFloat(@NotNull final String path) {
        return required(path, "lenient().getFloat", JavaTarget.FLOAT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public float getFloat(@NotNull final String path, final float fallback) {
        final Float value = optional(path, "lenient().getFloat", JavaTarget.FLOAT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Float findFloat(@NotNull final String path) {
        return optional(path, "lenient().findFloat", JavaTarget.FLOAT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public double getDouble(@NotNull final String path) {
        return required(path, "lenient().getDouble", JavaTarget.DOUBLE);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public double getDouble(@NotNull final String path, final double fallback) {
        final Double value = optional(path, "lenient().getDouble", JavaTarget.DOUBLE);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Double findDouble(@NotNull final String path) {
        return optional(path, "lenient().findDouble", JavaTarget.DOUBLE);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public BigInteger getBigInt(@NotNull final String path) {
        return required(path, "lenient().getBigInt", JavaTarget.BIG_INT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public BigInteger getBigInt(@NotNull final String path, @NotNull final BigInteger fallback) {
        return fallback(path, fallback, "lenient().getBigInt", JavaTarget.BIG_INT);
    }

    /**
     * Implements {@code findBigInt} for this view.
     *
     * @param path operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public BigInteger findBigInt(@NotNull final String path) {
        return optional(path, "lenient().findBigInt", JavaTarget.BIG_INT);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public BigDecimal getDecimal(@NotNull final String path) {
        return required(path, "lenient().getDecimal", JavaTarget.DECIMAL);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public BigDecimal getDecimal(@NotNull final String path, @NotNull final BigDecimal fallback) {
        return fallback(path, fallback, "lenient().getDecimal", JavaTarget.DECIMAL);
    }

    /**
     * Implements {@code findDecimal} for this view.
     *
     * @param path operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public BigDecimal findDecimal(@NotNull final String path) {
        return optional(path, "lenient().findDecimal", JavaTarget.DECIMAL);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public Duration getDuration(@NotNull final String path) {
        return required(path, "lenient().getDuration", JavaTarget.DURATION);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public Duration getDuration(@NotNull final String path, @NotNull final Duration fallback) {
        return fallback(path, fallback, "lenient().getDuration", JavaTarget.DURATION);
    }

    /**
     * Implements {@code findDuration} for this view.
     *
     * @param path operation argument
     * @return operation result
 
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Duration findDuration(@NotNull final String path) {
        return optional(path, "lenient().findDuration", JavaTarget.DURATION);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public long getSize(@NotNull final String path) {
        return required(path, "lenient().getSize", JavaTarget.SIZE);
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
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Override
    public long getSize(@NotNull final String path, final long fallback) {
        final Long value = optional(path, "lenient().getSize", JavaTarget.SIZE);
        return value == null ? fallback : value;
    }

    /**
     * Implements {@code findSize} for this view.
     *
     * @param path operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public Long findSize(@NotNull final String path) {
        return optional(path, "lenient().findSize", JavaTarget.SIZE);
    }

    /**
     * Implements {@code getQuantity} for this view.
     *
     * @param path key path
     * @param quantityType type of the result
     * @return present quantity
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or the type is no quantity type
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType) {
        Objects.requireNonNull(path, "path");
        final JavaTarget<XiniQuantity> target = JavaTarget.quantity(quantityType);
        return required(path, "lenient().getQuantity", target);
    }

    /**
     * Implements {@code getQuantity} with a fallback for this view.
     *
     * @param path key path
     * @param quantityType type of the result
     * @param fallback result for an absent key
     * @return present quantity or fallback
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or the type is no quantity type
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType,
                                    @NotNull final XiniQuantity fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(quantityType, "quantityType");
        Objects.requireNonNull(fallback, "fallback");
        final JavaTarget<XiniQuantity> target = JavaTarget.quantity(quantityType);
        return fallback(path, fallback, "lenient().getQuantity", target);
    }

    /**
     * Implements {@code findQuantity} for this view.
     *
     * @param path key path
     * @param quantityType type of the result
     * @return present quantity or null
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or the type is no quantity type
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    @Override
    public XiniQuantity findQuantity(@NotNull final String path, @NotNull final XiniType quantityType) {
        Objects.requireNonNull(path, "path");
        final JavaTarget<XiniQuantity> target = JavaTarget.quantity(quantityType);
        return optional(path, "lenient().findQuantity", target);
    }

    /**
     * Implements {@code getEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        return this.owner.scalar(XiniPath.parse(path), "lenient().getEnum", ReadView.enumTarget(type), true, true);
    }

    /**
     * Implements {@code getEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Override
    public <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type,
                                         @NotNull final E fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(fallback, "fallback");
        final E value = this.owner.scalar(
                XiniPath.parse(path), "lenient().getEnum", ReadView.enumTarget(type), true, false);
        return value == null ? fallback : value;
    }

    /**
     * Implements {@code findEnum} for this view.
     *
     * @param <E> operation result type
     * @param path operation argument
     * @param type operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Override
    public <E extends Enum<E>> E findEnum(@NotNull final String path, @NotNull final Class<E> type) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        return this.owner.scalar(
                XiniPath.parse(path), "lenient().findEnum", ReadView.enumTarget(type), true, false);
    }

    /**
     * Implements {@code getList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Unmodifiable
    @Override
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        return this.owner.list(
                XiniPath.parse(path), "lenient().getList", ReadView.target(elementType), true, true);
    }

    /**
     * Implements {@code getList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @param fallback operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @NotNull
    @Unmodifiable
    @Override
    public <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType,
                               @NotNull final List<? extends T> fallback) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        Objects.requireNonNull(fallback, "fallback");
        final List<T> value = this.owner.list(
                XiniPath.parse(path), "lenient().getList", ReadView.target(elementType), true, false);
        if (value != null) {
            return value;
        }
        for (final T element : fallback) {
            if (element == null) {
                throw new NullPointerException("fallback");
            }
        }
        return List.copyOf(fallback);
    }

    /**
     * Implements {@code findList} for this view.
     *
     * @param <T> operation result type
     * @param path operation argument
     * @param elementType operation argument
     * @return operation result
     * @throws NullPointerException if a required argument is null
 
     * @throws IllegalArgumentException if the path is malformed or a class is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
    */
    @Nullable
    @Unmodifiable
    @Override
    public <T> List<T> findList(@NotNull final String path, @NotNull final Class<T> elementType) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(elementType, "elementType");
        return this.owner.list(
                XiniPath.parse(path), "lenient().findList", ReadView.target(elementType), true, false);
    }

    /**
     * Reads a required scalar.
     * @param <T> result type
     * @param path path text
     * @param operation operation name
     * @param target target row
     * @return converted value
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if the path is malformed or the target is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    private <T> T required(@NotNull final String path, @NotNull final String operation,
                           @NotNull final JavaTarget<T> target) {
        Objects.requireNonNull(path, "path");
        return this.owner.scalar(XiniPath.parse(path), operation, target, true, true);
    }

    /**
     * Reads an optional scalar.
     * @param <T> result type
     * @param path path text
     * @param operation operation name
     * @param target target row
     * @return converted value or null
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if the path is malformed or the target is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    private <T> T optional(@NotNull final String path, @NotNull final String operation,
                           @NotNull final JavaTarget<T> target) {
        Objects.requireNonNull(path, "path");
        return this.owner.scalar(XiniPath.parse(path), operation, target, true, false);
    }

    /**
     * Reads a scalar with an absence fallback.
     * @param <T> result type
     * @param path path text
     * @param fallback fallback value
     * @param operation operation name
     * @param target target row
     * @return converted value or fallback
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if the path is malformed or the target is unsupported
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    private <T> T fallback(@NotNull final String path, @NotNull final T fallback,
                           @NotNull final String operation, @NotNull final JavaTarget<T> target) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(fallback, "fallback");
        final T value = this.owner.scalar(XiniPath.parse(path), operation, target, true, false);
        return value == null ? fallback : value;
    }
}
