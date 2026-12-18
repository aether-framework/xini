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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.List;

/**
 * Provides explicit narrow text conversion over a configuration section.
 *
 * <p>Every successful strict read also succeeds here with an equal result. Additional accepted forms are common INI
 * spellings: ASCII-case-insensitive booleans, signed numbers with decimal leading zeros, case-insensitive units, and
 * enum names with ASCII case folding and hyphen-to-underscore matching. An exact enum name wins before leading and
 * trailing ASCII spaces and tabs are stripped; otherwise a folded match must be unique. Text is never split into a
 * list, and duration, size and quantity values require a unit. A conversion failure still throws and is never replaced
 * by a fallback.
 *
 * <p>The integer accessors read a quantity as its count in base units: {@code getInt}, {@code getLong} and
 * {@code getBigInt} give {@code 1200} for {@code 1minute} if a minute has 1200 base units, and report
 * {@code XINI5002} if the count does not fit. No other accessor converts a quantity to a number, and text such as
 * {@code 40t} is not an integer.
 *
 * <p>A computed key whose file runs its scripts is evaluated as a strict getter evaluates it, and the lenient
 * conversion reads the text of its result: a script that yields the text {@code "8080"} reads as the integer
 * {@code 8080}.
 *
 * <h2>Paths</h2>
 * Every path is relative to the {@link XiniSection} that produced this view. The empty path names the section itself
 * and therefore does not read a value stored at the section's absolute path; that value remains accessible through the
 * parent section.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeLenient :
 * final XiniLenient values = Xini.load(XiniSource.text("app.ini",
 *         "zip = 007\nport = \"8080\"\nflag = On\ntimeout = 30S\n")).lenient();
 * return List.of(values.getInt("zip"), values.getInt("port"), values.getBoolean("flag"),
 *         values.getDuration("timeout"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Thread safety follows the section that created the view. The view is shared by that section and reads the same state
 * source on every call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniLenient {

    /**
     * Reads required text identically to strict access.
     *
     * <p>A scalar value gives its canonical text. A list or a map is refused with {@code XINI5001}; the
     * lenient view does not convert composites to text.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return decoded string view
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    String getString(@NotNull final String path);

    /**
     * Reads text or an absence fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return decoded string view or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    String getString(@NotNull final String path, @NotNull final String fallback);

    /**
     * Finds text.
     * @param path dotted path relative to this view; empty for the view itself
     * @return decoded string view or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    String findString(@NotNull final String path);

    /**
     * Reads a required lenient boolean.
     * @param path dotted path relative to this view; empty for the view itself
     * @return boolean value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    boolean getBoolean(@NotNull final String path);

    /**
     * Reads a lenient boolean or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    boolean getBoolean(@NotNull final String path, final boolean fallback);

    /**
     * Finds a lenient boolean.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Boolean findBoolean(@NotNull final String path);

    /**
     * Reads a required lenient integer.
     * @param path dotted path relative to this view; empty for the view itself
     * @return integer value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    int getInt(@NotNull final String path);

    /**
     * Reads a lenient integer or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    int getInt(@NotNull final String path, final int fallback);

    /**
     * Finds a lenient integer.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Integer findInt(@NotNull final String path);

    /**
     * Reads a required lenient long.
     * @param path dotted path relative to this view; empty for the view itself
     * @return long value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getLong(@NotNull final String path);

    /**
     * Reads a lenient long or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getLong(@NotNull final String path, final long fallback);

    /**
     * Finds a lenient long.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Long findLong(@NotNull final String path);

    /**
     * Reads a required lenient float.
     * @param path dotted path relative to this view; empty for the view itself
     * @return float value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    float getFloat(@NotNull final String path);

    /**
     * Reads a lenient float or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    float getFloat(@NotNull final String path, final float fallback);

    /**
     * Finds a lenient float.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Float findFloat(@NotNull final String path);

    /**
     * Reads a required lenient double.
     * @param path dotted path relative to this view; empty for the view itself
     * @return double value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    double getDouble(@NotNull final String path);

    /**
     * Reads a lenient double or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    double getDouble(@NotNull final String path, final double fallback);

    /**
     * Finds a lenient double.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Double findDouble(@NotNull final String path);

    /**
     * Reads a required lenient unbounded integer.
     * @param path dotted path relative to this view; empty for the view itself
     * @return exact integer
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigInteger getBigInt(@NotNull final String path);

    /**
     * Reads a lenient unbounded integer or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigInteger getBigInt(@NotNull final String path, @NotNull final BigInteger fallback);

    /**
     * Finds a lenient unbounded integer.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    BigInteger findBigInt(@NotNull final String path);

    /**
     * Reads a required lenient decimal.
     * @param path dotted path relative to this view; empty for the view itself
     * @return exact decimal
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigDecimal getDecimal(@NotNull final String path);

    /**
     * Reads a lenient decimal or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigDecimal getDecimal(@NotNull final String path, @NotNull final BigDecimal fallback);

    /**
     * Finds a lenient decimal.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    BigDecimal findDecimal(@NotNull final String path);

    /**
     * Reads a required lenient duration with a unit.
     * @param path dotted path relative to this view; empty for the view itself
     * @return duration
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    Duration getDuration(@NotNull final String path);

    /**
     * Reads a lenient duration or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    Duration getDuration(@NotNull final String path, @NotNull final Duration fallback);

    /**
     * Finds a lenient duration.
     * @param path dotted path relative to this view; empty for the view itself
     * @return value or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Duration findDuration(@NotNull final String path);

    /**
     * Reads a required lenient byte size with a unit.
     * @param path dotted path relative to this view; empty for the view itself
     * @return byte count
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getSize(@NotNull final String path);

    /**
     * Reads a lenient byte size or fallback.
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return byte count or fallback
     * @throws NullPointerException if a reference argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getSize(@NotNull final String path, final long fallback);

    /**
     * Finds a lenient byte size.
     * @param path dotted path relative to this view; empty for the view itself
     * @return byte count or null
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Long findSize(@NotNull final String path);

    /**
     * Reads a required quantity, parsing text as a literal of the given type.
     *
     * <p>The type comes from the caller, because text such as {@code 40t} does not name one. Types that the loaded
     * files declare are found with {@link XiniSnapshot#findQuantityType(String)}. Unit names match regardless of ASCII
     * case, and every amount needs a unit, so a plain number is refused. A value that already has a quantity type
     * equal to the given one is returned as it is; a quantity of another type is read by its text.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityLenient :
     * final XiniConfig config = Xini.parse("""
     *         #xini 1
     *         unit Ticks: long { t = 1, sec = 20t }
     *         delay = 40T
     *         """);
     * final XiniType ticks = config.snapshot().findQuantityType("Ticks");
     * return config.lenient().getQuantity("delay", ticks).count();
     * }
     * <!-- @formatter:on -->
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param quantityType type of the result; an optional type stands for its non-optional form
     * @return quantity of the given type
     * @throws NullPointerException if {@code path}, {@code quantityType} is null
     * @throws IllegalArgumentException if {@code quantityType} is not a quantity type, {@code path} is malformed or
     *                                  the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5003} if the text is not a literal of the type, {@code XINI5002} if
     *                           the count lies outside its base type, or {@code XINI5001} for a list or map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType);

    /**
     * Reads a lenient quantity or fallback.
     *
     * <p>The type of the fallback is not compared with the given type.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param quantityType type of the result; an optional type stands for its non-optional form
     * @param fallback absence fallback of any quantity type
     * @return quantity of the given type, or fallback
     * @throws NullPointerException if {@code path}, {@code quantityType}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code quantityType} is not a quantity type, {@code path} is malformed or
     *                                  the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5003} if the text is not a literal of the type, {@code XINI5002} if
     *                           the count lies outside its base type, or {@code XINI5001} for a list or map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniType quantityType,
                             @NotNull final XiniQuantity fallback);

    /**
     * Finds a lenient quantity.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param quantityType type of the result; an optional type stands for its non-optional form
     * @return quantity of the given type, or null
     * @throws NullPointerException if {@code path}, {@code quantityType} is null
     * @throws IllegalArgumentException if {@code quantityType} is not a quantity type, {@code path} is malformed or
     *                                  the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5003} if the text is not a literal of the type, {@code XINI5002} if
     *                           the count lies outside its base type, or {@code XINI5001} for a list or map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    XiniQuantity findQuantity(@NotNull final String path, @NotNull final XiniType quantityType);

    /**
     * Reads a required lenient enum.
     *
     * <p>An exact constant name wins. Otherwise this accessor strips leading and trailing ASCII spaces and tabs,
     * folds ASCII case, treats hyphens as underscores, and requires exactly one matching constant.
     *
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @return matched constant
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type);

    /**
     * Reads a lenient enum or fallback.
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @param fallback absence fallback
     * @return value or fallback
     * @throws NullPointerException if {@code path}, {@code type}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type,
                                  @NotNull final E fallback);

    /**
     * Finds a lenient enum.
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @return value or null
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    <E extends Enum<E>> E findEnum(@NotNull final String path, @NotNull final Class<E> type);

    /**
     * Reads a required list with lenient element conversion.
     * @param <T> element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType scalar element class
     * @return immutable ordered list
     * @throws NullPointerException if {@code path}, {@code elementType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType);

    /**
     * Reads a list or copied fallback.
     * @param <T> element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType scalar element class
     * @param fallback absence fallback
     * @return immutable ordered list
     * @throws NullPointerException if {@code path}, {@code elementType}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType,
                        @NotNull final List<? extends T> fallback);

    /**
     * Finds a list with lenient element conversion.
     * @param <T> element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType scalar element class
     * @return immutable ordered list or null
     * @throws NullPointerException if {@code path}, {@code elementType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link de.splatgames.aether.xini.model.path.XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the present value cannot be converted
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value whose scripts do not run
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    @Unmodifiable
    <T> List<T> findList(@NotNull final String path, @NotNull final Class<T> elementType);
}
