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
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.bind.TypeTokenReads;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.read.XiniLenient;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.ApiStatus;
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
 * Provides presence tests and typed access over one configuration view.
 *
 * <h2>Paths</h2>
 * Every path argument is relative to the view on which the method is called. The root views supplied by
 * {@link XiniConfig} and {@link XiniSnapshot} have the root path, so their path arguments are the ordinary complete
 * paths. The empty path names the view itself; its own value is not part of a subsection and is read through the
 * parent.
 * At INI level a section header is one opaque segment unless the loader has an INI section separator. For example, the
 * INI header {@code [server.tls]} is reached with {@code section(XiniPath.of("server.tls"))}, not
 * {@code section("server.tls")}.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeStringTriad :
 * final XiniConfig config = Xini.parse("host = example.org\n");
 * return List.of(config.getString("host"), config.getString("port", "8080"),
 *         String.valueOf(config.findString("missing")));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Sections and listings</h2>
 * A section view is never {@code null}; {@link #exists()} distinguishes a missing section and {@link #isEmpty()}
 * distinguishes one with no readable entries. {@link #keys()}, {@link #entries()} and {@link #toMap()} are deep,
 * flattened views, while their {@code own} counterparts retain one-segment children. Listing order is the order of each
 * path's first definition. Keys use canonical dotted spelling, including quotes and escapes where a segment requires
 * them, so every listed key can be passed back to a getter on the same view.
 *
 * <p>A path may hold both a value and descendants. {@link #toTree()} then stores the value under {@code $value} before
 * the descendants. An actual path segment with that name is quoted and does not collide. Untyped listings keep secret
 * values masked. Key listings name computed keys in every script mode. Without an option, {@link #toMap()} and
 * {@link #toTree()} follow the effective script mode of the file: under {@code allow} they run the script of every
 * computed key, under {@code text} they give a {@link de.splatgames.aether.xini.model.value.ScriptText} object rather
 * than a string, and under {@code deny} they fail with {@code XINI5004}. Only {@link XiniExport.Computed#OMIT OMIT}
 * and {@link XiniExport.Computed#SOURCE SOURCE} guarantee that a listing runs no script.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeSections :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = \"0.0.0.0\"\nport = 8080\n"
 *         + "[server.tls]\nenabled = true\n[server.limits.upload]\nmax_bytes = 10485760L\n");
 * final XiniSection server = config.section("server");
 * final XiniSection database = config.section("database");
 * return List.of(server.getInt("port"), server.getBoolean("tls.enabled"), server.ownKeys(), server.keys(),
 *         server.sections().size(), database.exists(), database.getInt("pool", 4));
 * }
 * <!-- @formatter:on -->
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeSectionMaps :
 * final XiniConfig xini = Xini.parse("#xini 1\nlog = true\nlog.level = \"info\"\n");
 * final XiniConfig ini = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = a.pem\n"));
 * return List.of(xini.toMap(), xini.toTree(), ini.keys(),
 *         ini.section(XiniPath.of("server.tls")).getString("cert"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>The typed triad</h2>
 * A required {@code get} form throws {@link XiniMissingKeyException}; a fallback form returns its fallback only for
 * absence; a nullable {@code find} form returns {@code null} only for absence. A present value of another type throws
 * {@link XiniTypeException} in every form. An INI-level key without an equals sign is present as empty text, while a
 * XINI-level declaration without a value is absent.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeTypedTriad :
 * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\ntimeout = 30s\n");
 * return List.of(config.getInt("server.port"), config.getInt("server.backlog", 50),
 *         config.findDuration("server.timeout"));
 * }
 * <!-- @formatter:on -->
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeIniTypedAccess :
 * final XiniConfig config = Xini.load(XiniSource.text("app.ini", "port = 8080\ndebug = yes\n"));
 * final int port = config.getInt("port");
 * final boolean debug = config.lenient().getBoolean("debug");
 * return List.of(port, debug);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Conversion</h2>
 * Strict access preserves value kind and only performs value-preserving conversions within that kind. Undeclared
 * INI-level text is first classified by the literal grammar; declared XINI strings are never classified on access.
 * Quoted numeric text therefore needs {@link #lenient()}. Generic class access accepts primitive and boxed
 * {@link Boolean}, {@link Integer}, {@link Long}, {@link Float}, {@link Double}, {@link Short}, {@link Byte} and
 * {@link Character}; {@link String}; {@link java.math.BigInteger}; {@link java.math.BigDecimal};
 * {@link java.time.Duration}; {@link java.time.Period}; {@link java.time.LocalDate}; {@link java.time.LocalTime};
 * {@link java.time.LocalDateTime}; {@link java.time.OffsetDateTime}; {@link java.time.Instant};
 * {@link java.nio.file.Path}; {@link java.net.URI}; {@link java.util.UUID}; {@link XiniQuantity}; and enum classes. It
 * rejects records, {@link Object}, collection classes and {@link XiniValue} with {@link IllegalArgumentException}. The
 * {@link java.nio.file.Path} conversion uses the default file system.
 *
 * <p>Type failures report {@code XINI5001} for a different kind, {@code XINI5002} when a compatible value cannot be
 * represented, {@code XINI5003} when a lenient accessor cannot parse text, or {@code XINI5007} for an enum name that
 * does not match. The applicable codes depend on the requested target and whether the accessor is lenient.
 *
 * <h2>Lists, maps and enums</h2>
 * Lists and maps retain file order and return unmodifiable collections. Their element or value class must be a
 * supported scalar class. Strict enum access matches {@link Enum#name()} exactly.
 *
 * <h2>Secrets and computed values</h2>
 * Typed getters reveal a secret value. Every untyped view, including {@link #getValue(String)},
 * {@link XiniEntry#value()} and listings, remains masked. In effective text mode a computed secret is an
 * {@link XiniValue.Secret} whose payload is an {@link XiniValue.Script}; it is never a bare
 * script or script text. No failure message carries a configuration value. A typed getter never returns script source
 * and throws {@link XiniScriptDeniedException} with {@code XINI5004} for an unevaluated script value.
 *
 * <h2>Thread safety</h2>
 * Thread safety follows the root view. Snapshot section views are immutable and thread-safe. Configuration section
 * views are live and thread-safe; every call reads the configuration's current state exactly once.
 *
 * <h2>Performance</h2>
 * Path identity and subsection construction are linear in path depth. Presence is logarithmic in the state size times
 * path depth. A first non-root listing lazily builds an {@code O(n log n)} path index for the state; a listing of
 * {@code k} matching entries takes {@code O(log n * depth + k log k)}, and map construction additionally walks the
 * listed values. No cancellation overload is needed because these walks traverse a model already held in memory and are
 * bounded by the configured key limit, whose supported ceiling is 1,000,000 keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniSection {

    /**
     * Reports whether a path is an entry or existing section.
     * @param path dotted path relative to this view; empty for the view itself
     * @return whether either shape exists
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean has(@NotNull final String path);

    /**
     * Reports whether a path is an entry with a stored value.
     * @param path dotted path relative to this view; empty for the view itself
     * @return whether a valued entry exists
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean hasKey(@NotNull final String path);

    /**
     * Reports whether a path denotes an existing section.
     * @param path dotted path relative to this view; empty for the view itself
     * @return whether the section exists
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean hasSection(@NotNull final String path);

    /**
     * Reports whether a path is defined by a script in the current state.
     *
     * <p>A computed value {@code ${ ... }}, a function, a mutating function and a check answer {@code true}, whatever
     * the script mode of their file; a {@code ${NAME}} symbol reference is resolved at load time and is data. A
     * computed value whose script {@code replaceScript} replaced is data until {@code reset} restores it. An absent
     * path answers {@code false}.
     *
     * @param path dotted path relative to this view
     * @return whether a script defines the path
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean isComputed(@NotNull final String path);

    /**
     * Reports whether a path is {@code read-only}, by its own modifier or by its section or an ancestor section.
     *
     * <p>An absent path answers {@code false}; a key inserted below a {@code read-only} section answers {@code true}.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return whether the existing path is read-only
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean isReadOnly(@NotNull final String path);

    /**
     * Reports whether a path carries the {@code volatile} modifier, by itself or by its section or an ancestor section.
     *
     * <p>The answer names the modifier, not whether a value changes between reads. An absent path answers
     * {@code false}; a key inserted below a {@code volatile} section answers {@code true}.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return whether the existing path is volatile
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean isVolatile(@NotNull final String path);

    /**
     * Returns the source of the script that defines a path.
     *
     * <p>A computed value yields the text between its braces, a function, mutating function or check the text from
     * its keyword to the end of its body, each with the one-based line and column where it starts. The text is
     * available when the file runs under {@code text} or {@code allow}; the script does not run. The source of a
     * {@code secret} key, of a function or check that is secret, and of a check that names a secret key, is
     * {@code ***} at the position of the script, because a literal in it is as secret as the value.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeScriptText :
     * if (config.isComputed("limit")) {
     *     final ScriptText text = config.getScriptText("limit");
     *     return text.line() + ":" + text.column() + " " + text.source();
     * }
     * return config.getString("limit");
     * }
     * <!-- @formatter:on -->
     *
     * @param path dotted path relative to this view
     * @return the source with its position
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException if nothing is defined at the path ({@code XINI5000})
     * @throws XiniTypeException if the path holds data or a symbol reference ({@code XINI5008})
     * @throws XiniScriptDeniedException if the file runs under {@code deny} and keeps no source ({@code XINI5004})
     */
    @NotNull
    ScriptText getScriptText(@NotNull final String path);

    /**
     * Returns a handle that calls the {@code fn} or {@code mut fn} key at a path.
     *
     * <p>The handle of a live configuration calls the state current at each call; its parameter and result types
     * describe the function when the handle was made, and a call against a state in which the function is gone or has
     * another signature throws as opening it would. The handle of a snapshot calls the snapshot's state.
     *
     * @param path dotted path relative to this section
     * @return the handle
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniMissingKeyException if nothing is defined at the path ({@code XINI5000})
     * @throws XiniTypeException if the path defines no function ({@code XINI5005}), or if a parameter or the result has
     *                           a type that no configuration key can have, such as a function type or a tuple
     *                           ({@code XINI5006})
     * @throws XiniScriptDeniedException if the defining file does not run its scripts ({@code XINI5004})
     */
    @NotNull
    @ApiStatus.Experimental
    XiniFunction function(@NotNull final String path);

    /**
     * Returns the source of the script that defines a path, or {@code null} when nothing is defined there.
     *
     * @param path dotted path relative to this view
     * @return the source with its position, or {@code null} for an absent path
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException if the path holds data or a symbol reference ({@code XINI5008})
     * @throws XiniScriptDeniedException if the file runs under {@code deny} and keeps no source ({@code XINI5004})
     * @see #getScriptText(String)
     */
    @Nullable
    ScriptText findScriptText(@NotNull final String path);

    /**
     * Returns the absolute path represented by the view.
     *
     * @return the root path for a configuration or snapshot, otherwise the absolute subsection path
     */
    @NotNull
    @Contract(pure = true)
    XiniPath path();

    /**
     * Returns the decoded final segment of {@link #path()}.
     *
     * @return the unquoted section name, or the empty string for the root view
     */
    @NotNull
    @Contract(pure = true)
    String name();

    /**
     * Reports whether the view path denotes an existing section.
     *
     * <p>A header may name the path or a descendant, or an entry may lie strictly below it. A value stored exactly at
     * the view path does not by itself make the section exist. Every root view exists.
     *
     * @return whether the section exists in the state read by this call
     */
    boolean exists();

    /**
     * Reports whether the deep listing has no getter-addressable entries.
     *
     * <p>Headers and XINI declarations without values can make a section exist without making it non-empty.
     *
     * @return whether {@link #keys()} is empty, computed without building the key list
     */
    boolean isEmpty();

    /**
     * Reports whether a key has a pending or volatile change relative to the loaded file graph.
     *
     * <p>A path remains modified while its current live value differs from the loaded state, including an in-memory
     * insertion or removal. A successful reset or an exact reversal clears the flag. The check does not reveal a value.
     *
     * @param path dotted key path relative to this view
     * @return whether the path differs from the loaded state
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed, empty, or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    boolean isModified(@NotNull final String path);

    /**
     * Reads required text.
     *
     * <p>A scalar value, whatever its type, gives its canonical text: {@code "8080"} for an integer, {@code "30s"} for
     * a duration. A list or a map has no single text and is refused with {@code XINI5001}, as any other read of
     * the wrong type is. A section is no value; it is reported as a missing key. A loader with
     * {@link de.splatgames.aether.xini.load.XiniLoader.Builder#strictStrings()} also refuses, with
     * {@code XINI5001}, a key declared with another type than {@code string} or {@code string?}, here and in
     * {@link #findString(String)}.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return decoded string view
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001} for a list or a map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    String getString(@NotNull final String path);

    /**
     * Reads text or returns a fallback for absence.
     *
     * <p>The fallback answers an absent key only. A list or a map is refused with {@code XINI5001}, as in
     * {@link #getString(String)}, and the fallback is not used for it.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback fallback used only for absence
     * @return decoded string view or fallback
     * @throws NullPointerException if an argument is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001} for a list or a map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    String getString(@NotNull final String path, @NotNull final String fallback);

    /**
     * Finds text.
     *
     * <p>Only an absent key answers {@code null}. A list or a map has no single text and is refused with
     * {@code XINI5001}, as in {@link #getString(String)}.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return decoded string view, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001} for a list or a map
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    String findString(@NotNull final String path);

    /**
     * Reads a required boolean.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return boolean value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    boolean getBoolean(@NotNull final String path);

    /**
     * Reads a boolean or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return boolean value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    boolean getBoolean(@NotNull final String path, final boolean fallback);

    /**
     * Finds a boolean.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return boolean value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Boolean findBoolean(@NotNull final String path);

    /**
     * Reads a required integer.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return integer value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    int getInt(@NotNull final String path);

    /**
     * Reads a integer or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return integer value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    int getInt(@NotNull final String path, final int fallback);

    /**
     * Finds a integer.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return integer value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Integer findInt(@NotNull final String path);

    /**
     * Reads a required long.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return long value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getLong(@NotNull final String path);

    /**
     * Reads a long or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return long value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getLong(@NotNull final String path, final long fallback);

    /**
     * Finds a long.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return long value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Long findLong(@NotNull final String path);

    /**
     * Reads a required float.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return float value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    float getFloat(@NotNull final String path);

    /**
     * Reads a float or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return float value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    float getFloat(@NotNull final String path, final float fallback);

    /**
     * Finds a float.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return float value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Float findFloat(@NotNull final String path);

    /**
     * Reads a required double.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return double value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    double getDouble(@NotNull final String path);

    /**
     * Reads a double or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return double value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    double getDouble(@NotNull final String path, final double fallback);

    /**
     * Finds a double.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return double value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Double findDouble(@NotNull final String path);

    /**
     * Reads a required unbounded integer.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return unbounded integer value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigInteger getBigInt(@NotNull final String path);

    /**
     * Reads a unbounded integer or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return unbounded integer value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigInteger getBigInt(@NotNull final String path, @NotNull final BigInteger fallback);

    /**
     * Finds a unbounded integer.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return unbounded integer value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    BigInteger findBigInt(@NotNull final String path);

    /**
     * Reads a required decimal.
     *
     * <p>A {@code float} or {@code double} value gives the number as the file writes it, without its suffix, also
     * with more digits than the binary carrier holds. {@link #getDouble(String)} of the same key gives the carrier,
     * so the two can differ.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return decimal value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigDecimal getDecimal(@NotNull final String path);

    /**
     * Reads a decimal or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return decimal value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    BigDecimal getDecimal(@NotNull final String path, @NotNull final BigDecimal fallback);

    /**
     * Finds a decimal.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return decimal value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    BigDecimal findDecimal(@NotNull final String path);

    /**
     * Reads a required duration.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return duration value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    Duration getDuration(@NotNull final String path);

    /**
     * Reads a duration or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return duration value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    Duration getDuration(@NotNull final String path, @NotNull final Duration fallback);

    /**
     * Finds a duration.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return duration value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Duration findDuration(@NotNull final String path);

    /**
     * Reads a required byte size.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return byte size value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getSize(@NotNull final String path);

    /**
     * Reads a byte size or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return byte size value or fallback
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    long getSize(@NotNull final String path, final long fallback);

    /**
     * Finds a byte size.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return byte size value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    Long findSize(@NotNull final String path);

    /**
     * Reads a required quantity.
     *
     * <p>The value must be declared with a quantity type, as in {@code respawn: Ticks = 60t}. The result has the type
     * that its file declares, and its count is in the base unit of that type. Text is never read as a quantity here,
     * even if it looks like one; use
     * {@link XiniLenient#getQuantity(String, de.splatgames.aether.xini.model.type.XiniType)} for that.
     *
     * <p>If the text of such a key is a literal of a type that a loaded file declares, the message of the exception
     * shows the declaration to write. The message for a secret key never does.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityTriad :
     * final XiniConfig config = Xini.parse("""
     *         #xini 1
     *         unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
     *         respawn: Ticks = 1minute30sec
     *         """);
     * final XiniQuantity respawn = config.getQuantity("respawn");
     * final XiniQuantity grace = config.getQuantity("grace", respawn);
     * final XiniQuantity delay = config.findQuantity("delay");
     * return List.of(respawn.count(), respawn.type().name(), grace.equals(respawn), delay == null);
     * }
     * <!-- @formatter:on -->
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return quantity of the type that the file declares
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001} if the value is not a quantity
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniQuantity getQuantity(@NotNull final String path);

    /**
     * Reads a quantity or substitutes a fallback only for absence.
     *
     * <p>The type of the fallback is not compared with anything. It may differ from the type of the key.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback of any quantity type
     * @return quantity value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001} if the value is not a quantity
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniQuantity getQuantity(@NotNull final String path, @NotNull final XiniQuantity fallback);

    /**
     * Finds a quantity.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return quantity value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001} if the value is not a quantity
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    XiniQuantity findQuantity(@NotNull final String path);

    /**
     * Reads a required date.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return date value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalDate getDate(@NotNull final String path);

    /**
     * Reads a date or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return date value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalDate getDate(@NotNull final String path, @NotNull final LocalDate fallback);

    /**
     * Finds a date.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return date value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    LocalDate findDate(@NotNull final String path);

    /**
     * Reads a required time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return time value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalTime getTime(@NotNull final String path);

    /**
     * Reads a time or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return time value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalTime getTime(@NotNull final String path, @NotNull final LocalTime fallback);

    /**
     * Finds a time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return time value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    LocalTime findTime(@NotNull final String path);

    /**
     * Reads a required local date-time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return local date-time value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalDateTime getDateTime(@NotNull final String path);

    /**
     * Reads a local date-time or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return local date-time value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    LocalDateTime getDateTime(@NotNull final String path, @NotNull final LocalDateTime fallback);

    /**
     * Finds a local date-time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return local date-time value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    LocalDateTime findDateTime(@NotNull final String path);

    /**
     * Reads a required offset date-time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return offset date-time value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    OffsetDateTime getOffsetDateTime(@NotNull final String path);

    /**
     * Reads a offset date-time or substitutes a fallback only for absence.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return offset date-time value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    OffsetDateTime getOffsetDateTime(@NotNull final String path, @NotNull final OffsetDateTime fallback);

    /**
     * Finds a offset date-time.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return offset date-time value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    OffsetDateTime findOffsetDateTime(@NotNull final String path);

    /**
     * Reads a required enum constant using exact name matching.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeEnum :
     * final XiniConfig config = Xini.parse("#xini 1\nexact = FAST\nmode = read-only\n");
     * return List.of(config.getEnum("exact", Mode.class).name(),
     *         config.lenient().getEnum("mode", Mode.class).name());
     * }
     * <!-- @formatter:on -->
     *
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @return matched constant
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type);

    /**
     * Reads an enum constant or substitutes a fallback only for absence.
     *
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @param fallback absence fallback
     * @return matched constant or fallback
     * @throws NullPointerException if {@code path}, {@code type}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    <E extends Enum<E>> E getEnum(@NotNull final String path, @NotNull final Class<E> type,
                                  @NotNull final E fallback);

    /**
     * Finds an enum constant using exact name matching.
     *
     * @param <E> enum type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type enum class
     * @return matched constant, or null for absence
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    <E extends Enum<E>> E findEnum(@NotNull final String path, @NotNull final Class<E> type);

    /**
     * Reads a required unmodifiable list in file order.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeListAndMap :
     * final XiniConfig config = Xini.parse("#xini 1\nhosts = [\"a\", \"b\"]\nweights = {a = 1, b = 2}\n");
     * return List.of(config.getList("hosts", String.class), config.getMap("weights", Integer.class));
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType supported scalar element class
     * @return immutable ordered list
     * @throws NullPointerException if {@code path}, {@code elementType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code elementType} is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType);

    /**
     * Reads a list or substitutes an immutable copy of a fallback only for absence.
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType supported scalar element class
     * @param fallback absence fallback
     * @return immutable ordered list
     * @throws NullPointerException if {@code path}, {@code elementType}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code elementType} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <T> List<T> getList(@NotNull final String path, @NotNull final Class<T> elementType,
                        @NotNull final List<? extends T> fallback);

    /**
     * Finds an unmodifiable list in file order.
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param elementType supported scalar element class
     * @return immutable ordered list, or null for absence
     * @throws NullPointerException if {@code path}, {@code elementType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code elementType} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    @Unmodifiable
    <T> List<T> findList(@NotNull final String path, @NotNull final Class<T> elementType);

    /**
     * Reads a required unmodifiable map in file order.
     *
     * @param <V> map value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param valueType supported scalar value class
     * @return immutable ordered map
     * @throws NullPointerException if {@code path}, {@code valueType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code valueType} is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType);

    /**
     * Reads a map or substitutes an immutable copy of a fallback only for absence.
     *
     * @param <V> map value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param valueType supported scalar value class
     * @param fallback absence fallback
     * @return immutable ordered map
     * @throws NullPointerException if {@code path}, {@code valueType}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code valueType} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    @Unmodifiable
    <V> Map<String, V> getMap(@NotNull final String path, @NotNull final Class<V> valueType,
                              @NotNull final Map<String, ? extends V> fallback);

    /**
     * Finds an unmodifiable map in file order.
     *
     * @param <V> map value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param valueType supported scalar value class
     * @return immutable ordered map, or null for absence
     * @throws NullPointerException if {@code path}, {@code valueType} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code valueType} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @Nullable
    @Unmodifiable
    <V> Map<String, V> findMap(@NotNull final String path, @NotNull final Class<V> valueType);

    /**
     * Decodes a required value or section node with an explicit codec.
     *
     * @param <T> decoded value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param codec codec applied to the selected node
     * @return non-null decoded value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path is too long
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException if a built-in codec cannot convert the present value
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5055} if an application codec rejects the node
     * @throws XiniException if the codec raises another facade failure
     */
    @NotNull
    <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec);

    /**
     * Decodes a value or section node, substituting a fallback only for absence.
     *
     * @param <T> decoded value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param codec codec applied to the selected node
     * @param fallback non-null absence fallback
     * @return decoded value or fallback
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path is too long
     * @throws XiniTypeException if a built-in codec cannot convert the present value
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5055} if an application codec rejects the node
     * @throws XiniException if the codec raises another facade failure
     */
    @NotNull
    <T> T get(@NotNull final String path, @NotNull final XiniCodec<T> codec,
              @NotNull final T fallback);

    /**
     * Decodes an optional value or section node with an explicit codec.
     *
     * @param <T> decoded value type
     * @param path dotted path relative to this view; empty for the view itself
     * @param codec codec applied to the selected node
     * @return decoded value, or {@code null} for absence
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path is too long
     * @throws XiniTypeException if a built-in codec cannot convert the present value
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5055} if an application codec rejects the node
     * @throws XiniException if the codec raises another facade failure
     */
    @Nullable
    <T> T find(@NotNull final String path, @NotNull final XiniCodec<T> codec);

    /**
     * Reads a typed key, using its application default only when the key is absent.
     *
     * <p>The key path is relative to this view. A decoded value is checked against the key's ordered constraints.
     *
     * @param <T> decoded value type
     * @param key typed key declaration
     * @return decoded value or configured key default
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniMissingKeyException with {@code XINI5000} when absent without a default
     * @throws XiniTypeException if decoding or a key constraint fails
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException if an application codec rejects the node
     * @throws XiniException if the key's codec raises another facade failure
     */
    @NotNull
    <T> T get(@NotNull final XiniKey<T> key);

    /**
     * Reads a typed key, substituting the explicit fallback only for absence.
     *
     * <p>The explicit fallback takes precedence over any default configured on the key and is not checked by key
     * constraints.
     *
     * @param <T> decoded value type
     * @param key typed key declaration
     * @param fallback non-null absence fallback
     * @return decoded value or explicit fallback
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniTypeException if decoding or a key constraint fails
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException if an application codec rejects the node
     * @throws XiniException if the key's codec raises another facade failure
     */
    @NotNull
    <T> T get(@NotNull final XiniKey<T> key, @NotNull final T fallback);

    /**
     * Finds a typed key, returning its application default for absence.
     *
     * @param <T> decoded value type
     * @param key typed key declaration
     * @return decoded value, key default, or {@code null} for absence without a default
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if the resolved path is too long
     * @throws XiniTypeException if decoding or a key constraint fails
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException if an application codec rejects the node
     * @throws XiniException if the key's codec raises another facade failure
     */
    @Nullable
    <T> T find(@NotNull final XiniKey<T> key);

    /**
     * Reads a required value as a supported Java scalar or record class.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeGenericGet :
     * final XiniConfig config = Xini.parse("#xini 1\nretry = 5\nstarted = 2026-01-02T03:04:05Z\n");
     * return List.of(config.get("retry", Short.class), config.get("started", java.time.Instant.class));
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type supported scalar or record class
     * @return converted value
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @NotNull
    <T> T get(@NotNull final String path, @NotNull final Class<T> type);

    /**
     * Reads a required value while capturing configuration access failures as diagnostics.
     *
     * <p>Null arguments, a malformed path and an unsupported class remain programming errors and are thrown directly.
     * A failed result retains the same concrete {@link XiniAccessException} that the throwing form would raise.
     *
     * @param <T> result type
     * @param path absolute path
     * @param type supported scalar or record class
     * @return successful value or captured access failure
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or {@code type} is unsupported
     */
    @NotNull
    @CheckReturnValue
    <T> XiniResult<T> tryGet(@NotNull final String path, @NotNull final Class<T> type);

    /**
     * Reads a value or substitutes a fallback only for absence.
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type supported scalar or record class
     * @param fallback absence fallback
     * @return converted value or fallback
     * @throws NullPointerException if {@code path}, {@code type}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @NotNull
    <T> T get(@NotNull final String path, @NotNull final Class<T> type,
              @NotNull final T fallback);

    /**
     * Finds a value as a supported Java scalar or record class.
     *
     * @param <T> result or element type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type supported scalar or record class
     * @return converted value, or null for absence
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @Nullable
    <T> T find(@NotNull final String path, @NotNull final Class<T> type);

    /**
     * Reads a required value as the generic type a token captures, for example a list of lists.
     *
     * <p>A token over a plain class reads exactly as {@link #get(String, Class)}. A collection type reads every element
     * with the rules of the flat getters; an element that does not match is {@code XINI5001} naming the element's
     * path, for example {@code s.matrix[1][0]}, and an element of a {@code secret} key is masked there as everywhere.
     * A token whose outermost type is {@code Optional} returns {@code Optional.empty()} for an absent value instead of
     * failing. The accepted types are listed on {@link XiniTypeToken}.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=readTypeToken :
     * final XiniConfig config = Xini.parse("#xini 1\n[s]\nmatrix: List<List<int>> = [[1], [2, 3]]\n");
     * final List<List<Integer>> matrix = config.get("s.matrix",
     *         new XiniTypeToken<List<List<Integer>>>() { });
     * return matrix;
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> captured type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type token of the requested type
     * @return converted value
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed, or no getter reads the innermost class
     * @throws XiniMissingKeyException with {@code XINI5000} for absence, unless the outermost type is
     *                                 {@code Optional}
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or {@code XINI5007}, as
     *                           applicable to the value or one of its elements
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @since 0.2.0
     */
    @NotNull
    default <T> T get(@NotNull final String path, @NotNull final XiniTypeToken<T> type) {
        return Objects.requireNonNull(TypeTokenReads.read(this, path, type, true), "read");
    }

    /**
     * Finds a value as the generic type a token captures.
     *
     * <p>Reads as {@link #get(String, XiniTypeToken)} and returns {@code null} for an absent value; a token whose
     * outermost type is {@code Optional} returns {@code Optional.empty()} instead.
     *
     * @param <T> captured type
     * @param path dotted path relative to this view; empty for the view itself
     * @param type token of the requested type
     * @return converted value, or {@code null} for absence
     * @throws NullPointerException if {@code path} or {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed, or no getter reads the innermost class
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or {@code XINI5007}, as
     *                           applicable to the value or one of its elements
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @since 0.2.0
     */
    @Nullable
    default <T> T find(@NotNull final String path, @NotNull final XiniTypeToken<T> type) {
        return TypeTokenReads.read(this, path, type, false);
    }

    /**
     * Reads a required value as a supported Java scalar or record class.
     *
     * @param <T> result or element type
     * @param path path relative to this view
     * @param type supported scalar or record class
     * @return converted value
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if the resolved path exceeds {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @NotNull
    <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type);

    /**
     * Reads a value or substitutes a fallback only for absence.
     *
     * @param <T> result or element type
     * @param path path relative to this view
     * @param type supported scalar or record class
     * @param fallback absence fallback
     * @return converted value or fallback
     * @throws NullPointerException if {@code path}, {@code type}, {@code fallback} is null
     * @throws IllegalArgumentException if the resolved path exceeds {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @NotNull
    <T> T get(@NotNull final XiniPath path, @NotNull final Class<T> type,
              @NotNull final T fallback);

    /**
     * Finds a value as a supported Java scalar or record class.
     *
     * @param <T> result or element type
     * @param path path relative to this view
     * @param type supported scalar or record class
     * @return converted value, or null for absence
     * @throws NullPointerException if {@code path}, {@code type} is null
     * @throws IllegalArgumentException if the resolved path exceeds {@link XiniPath#MAX_LENGTH} segments
     * @throws IllegalArgumentException if {@code type} is unsupported
     * @throws XiniTypeException with {@code XINI5001}, {@code XINI5002}, {@code XINI5003}, or
     *                           {@code XINI5007}, as applicable to the requested target and accessor
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value
     * @throws XiniScriptFailedException if the script of a computed value fails
     * @throws XiniBindException with {@code XINI5053} and the other binding codes when {@code type} is a record and
     *                           its section does not fit it; unknown keys are errors, as with {@link #bind(Class)}
     */
    @Nullable
    <T> T find(@NotNull final XiniPath path, @NotNull final Class<T> type);

    /**
     * Binds this section to a public record with default options.
     *
     * <p>With the defaults a key or child section that no component binds is the error {@code XINI5053}, so a
     * misspelt key fails here. Pass {@link BindOptions#ignoreUnknownKeys()} where the section also holds keys for
     * someone else.
     *
     * @param <T> record type
     * @param type exact record class
     * @return constructed record
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws XiniBindException if any component cannot be bound or a key is not bound by any component;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    <T extends Record> T bind(@NotNull final Class<T> type);

    /**
     * Binds this section to a record reachable by the caller's lookup.
     *
     * <p>Unknown keys are errors, as with {@link #bind(Class)}; {@link #bind(Class, BindOptions)} with
     * {@code BindOptions.defaults().withLookup(lookup).ignoreUnknownKeys()} relaxes that.
     *
     * @param <T> record type
     * @param type exact record class
     * @param lookup lookup able to reach the canonical constructor and nested records
     * @return constructed record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if any component cannot be bound or a key is not bound by any component;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final MethodHandles.Lookup lookup);

    /**
     * Binds a subsection to a public record with default options.
     *
     * <p>Unknown keys are errors, as with {@link #bind(Class)}; {@link #bind(String, Class, BindOptions)} relaxes that.
     *
     * @param <T> record type
     * @param path dotted path relative to this view
     * @param type exact record class
     * @return constructed record
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed
     * @throws XiniBindException if the subsection or any component cannot be bound or a key is not bound by any
     *         component;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    <T extends Record> T bind(@NotNull final String path, @NotNull final Class<T> type);

    /**
     * Binds this section with explicit immutable options.
     *
     * <p>The options decide how a key that no component binds is reported: as the error {@code XINI5053} with
     * {@link BindOptions#defaults()}, as a warning that a throwing bind drops with
     * {@link BindOptions#warnUnknownKeys()}, or not at all with {@link BindOptions#ignoreUnknownKeys()}.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=bindRecord :
     * final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 25565\n"
     *         + "max_players = 100\n[server.tls]\nenabled = true\ncert = server.pem\n");
     * final Server server = config.bind("server", Server.class);
     * return server;
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> record type
     * @param type exact record class
     * @param options lookup, naming, unknown-key and codec options
     * @return constructed record
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniBindException if any component cannot be bound or, unless the options relax it, a key is not bound
     *         by any component;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     */
    @NotNull
    <T extends Record> T bind(@NotNull final Class<T> type, @NotNull final BindOptions options);

    /**
     * Binds a subsection with explicit immutable options, as {@code section(path).bind(type, options)} does.
     *
     * <p>With {@link BindOptions#defaults()} a key that no component binds is the error {@code XINI5053};
     * {@link BindOptions#ignoreUnknownKeys()} and {@link BindOptions#warnUnknownKeys()} relax that.
     *
     * @param <T> record type
     * @param path dotted path relative to this view
     * @param type exact record class
     * @param options lookup, naming, unknown-key and codec options
     * @return constructed record
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed
     * @throws XiniBindException if the subsection or any component cannot be bound or, unless the options relax it, a
     *         key is not bound by any component;
     *         a computed component whose script fails or exceeds a limit ends here too, with the code of the
     *         script failure such as {@code XINI3011} and not as a {@link XiniScriptFailedException}
     * @since 0.2.0
     */
    @NotNull
    default <T extends Record> T bind(@NotNull final String path, @NotNull final Class<T> type,
                                      @NotNull final BindOptions options) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(options, "options");
        return this.section(path).bind(type, options);
    }

    /**
     * Tries to bind this section with default options.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=bindTry :
     * final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\n");
     * final XiniResult<Server> result = config.section("server").tryBind(Server.class);
     * return result.codes();
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> record type
     * @param type exact record class
     * @return success with possible warnings, or a captured binding failure; with the defaults a key that no
     *         component binds is a failure with {@code XINI5053}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type);

    /**
     * Tries to bind this section with explicit options.
     *
     * <p>With {@link BindOptions#defaults()} a key that no component binds makes the result a failure with
     * {@code XINI5053}; with {@link BindOptions#warnUnknownKeys()} the result succeeds and holds the warnings.
     *
     * @param <T> record type
     * @param type exact record class
     * @param options lookup, naming, unknown-key and codec options
     * @return success with possible warnings, or a captured binding failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    <T extends Record> XiniResult<T> tryBind(@NotNull final Class<T> type,
                                             @NotNull final BindOptions options);

    /**
     * Maps this section without reflective record discovery.
     *
     * @param <T> mapped value type
     * @param mapper application mapper
     * @return non-null mapped value
     * @throws NullPointerException if {@code mapper} or its result is {@code null}
     * @throws XiniException if a getter used by the mapper fails
     */
    @NotNull
    <T> T map(@NotNull final XiniMapper<T> mapper);

    /**
     * Maps this section while collecting independent facade access failures.
     *
     * @param <T> mapped value type
     * @param mapper application mapper
     * @return mapped value or captured access or binding failure; a null mapper result is {@code XINI5055}
     * @throws NullPointerException if {@code mapper} is {@code null}
     * @throws RuntimeException if the mapper fails for a reason unrelated to recorded XINI access failures
     */
    @NotNull
    @CheckReturnValue
    <T> XiniResult<T> tryMap(@NotNull final XiniMapper<T> mapper);

    /**
     * Reads a required untyped value while preserving secret masking.
     *
     * <p>A computed secret in effective text mode is an {@link XiniValue.Secret} whose revealed value is an
     * {@link XiniValue.Script}, never a bare script.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return accessed immutable value
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value unless its defining file uses
     *                                 effective text mode
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniValue getValue(@NotNull final String path);

    /**
     * Reads an untyped value or substitutes a fallback only for absence.
     *
     * <p>A computed secret in effective text mode is an {@link XiniValue.Secret} whose revealed value is an
     * {@link XiniValue.Script}, never a bare script.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @param fallback absence fallback
     * @return accessed immutable value or fallback
     * @throws NullPointerException if {@code path}, {@code fallback} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value unless its defining file uses
     *                                 effective text mode
     * @throws XiniScriptFailedException if the script of a computed value fails
     */
    @NotNull
    XiniValue getValue(@NotNull final String path, @NotNull final XiniValue fallback);

    /**
     * Finds an untyped value while preserving secret masking.
     *
     * <p>A computed secret in effective text mode is an {@link XiniValue.Secret} whose revealed value is an
     * {@link XiniValue.Script}, never a bare script.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return accessed immutable value, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniScriptDeniedException with {@code XINI5004} for a computed value unless its defining file uses
     *                                 effective text mode
     */
    @Nullable
    XiniValue findValue(@NotNull final String path);

    /**
     * Returns a required immutable entry view.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return immutable entry view
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} for absence
     */
    @NotNull
    XiniEntry entry(@NotNull final String path);

    /**
     * Finds an immutable entry view.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return immutable entry view, or null for absence
     * @throws NullPointerException if {@code path} is null
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    @Nullable
    XiniEntry findEntry(@NotNull final String path);
    /**
     * Returns the shared lenient view over the same state source.
     * @return non-null shared lenient view
     */
    @NotNull
    @Contract(pure = true)
    XiniLenient lenient();

    /**
     * Returns a view whose path is resolved relative to this view.
     *
     * <p>The result is never {@code null} and performs no lookup. An empty path returns this view. A missing section is
     * represented by a view whose {@link #exists()} is {@code false}.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return this view or a subsection view anchored on the same root view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     */
    @NotNull
    XiniSection section(@NotNull final String path);

    /**
     * Returns a view whose parsed path is resolved relative to this view.
     *
     * <p>The result is never {@code null} and performs no lookup. The root path returns this view.
     *
     * @param path path relative to this view
     * @return this view or a subsection view anchored on the same root view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the resolved path exceeds {@link XiniPath#MAX_LENGTH} segments
     */
    @NotNull
    XiniSection section(@NotNull final XiniPath path);

    /**
     * Returns an existing section view whose path is resolved relative to this view.
     *
     * @param path dotted path relative to this view; empty for the view itself
     * @return the existing view
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is malformed or the resolved path exceeds
     *                                  {@link XiniPath#MAX_LENGTH} segments
     * @throws XiniMissingKeyException with {@code XINI5000} if no header names the resolved path or a descendant and no
     *                                 key lies below it
     */
    @NotNull
    XiniSection requireSection(@NotNull final String path);

    /**
     * Returns existing sections exactly one segment below this view.
     *
     * <p>Children follow the first header or entry that makes each child exist. Empty sections and sections that
     * contain only declarations without values are included. A configuration returns live child views; a snapshot
     * returns immutable child views.
     *
     * @return immutable child-view list in first-appearance order
     */
    @NotNull
    @Unmodifiable
    List<? extends XiniSection> sections();

    /**
     * Returns canonical relative paths of every getter-addressable entry below this view.
     *
     * <p>The listing is deep and flattened. It includes computed keys and INI keys without an equals sign, and excludes
     * XINI declarations without values. Quoted segments preserve opaque INI names and make every returned string
     * accepted by this view's getters. Keys follow the first definition of each path.
     *
     * @return immutable deep key list in first-definition order
     */
    @NotNull
    @Unmodifiable
    List<String> keys();

    /**
     * Returns canonical names of getter-addressable entries exactly one segment below this view.
     *
     * @return immutable direct-key list in first-definition order
     */
    @NotNull
    @Unmodifiable
    List<String> ownKeys();

    /**
     * Returns immutable views of every getter-addressable entry below this view.
     *
     * <p>Paths are absolute and entries follow {@link #keys()}. Secret values remain masked. A computed entry is always
     * listed and listing evaluates no script. When its file runs its scripts, its {@link XiniEntry#value()} evaluates
     * the key against the state the entry was taken from; in effective text mode it returns an
     * {@link XiniValue.Script}, or an {@link XiniValue.Secret} whose revealed value is that script when the key is
     * secret. Otherwise it throws {@link XiniScriptDeniedException} with {@code XINI5004}.
     *
     * @return immutable deep entry list in first-definition order
     */
    @NotNull
    @Unmodifiable
    List<XiniEntry> entries();

    /**
     * Returns immutable views of getter-addressable entries exactly one segment below this view.
     *
     * @return immutable direct-entry list in first-definition order
     */
    @NotNull
    @Unmodifiable
    List<XiniEntry> ownEntries();

    /**
     * Returns a flat map from canonical relative paths to plain values.
     *
     * <p>Values use their closest immutable Java representation. Secret values remain masked
     * {@link XiniValue.Secret} objects. A computed key whose file runs its scripts is evaluated, in listing order, and
     * maps to its result; a secret result stays a masked {@link XiniValue.Secret}, and a key whose result is
     * {@code None} is left out as a key without a value. A non-secret computed value in text mode is a
     * {@link de.splatgames.aether.xini.model.value.ScriptText}, never a string; a secret computed value remains its
     * masked {@link XiniValue.Secret} whose revealed value is an {@link XiniValue.Script}. An undeclared INI-level
     * value is the text the file holds, as an INI file maps every key to a string; only typed getters classify it.
     *
     * @return unmodifiable insertion-ordered flat map in the order of {@link #keys()}
     * @throws XiniScriptDeniedException with {@code XINI5004} and one diagnostic per computed key when any listed
     *                                  computed key is denied; no partial map is returned and no script is evaluated
     * @throws XiniScriptFailedException with the failure of the first computed key in listing order whose script
     *                                   fails; no partial map is returned
     */
    @NotNull
    @Unmodifiable
    Map<String, Object> toMap();

    /**
     * Returns a tree of nested maps from canonical segment spellings to plain values.
     *
     * <p>Only sections that contain a listed key appear. When a path is both a value and a section, its nested map
     * stores the path's value first under the unquoted key {@code $value}. An inline-table value is instead wrapped
     * under the unquoted key {@code $map}, preserving its distinction from a section map; an actual segment with either
     * name is quoted and remains distinct. Secret and computed values follow {@link #toMap()}.
     *
     * <p>A section {@code [s.limits]} with the key {@code a} and a key {@code limits = {a = 1}} in section {@code s}
     * therefore give two trees, {@code {s={limits={a=1}}}} and {@code {s={limits={$map={a=1}}}}}:
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeTreeMapWrapper :
     * final XiniConfig section = Xini.parse("#xini 1\n[s.limits]\na = 1\n");
     * final XiniConfig value = Xini.parse("#xini 1\n[s]\nlimits = {a = 1}\n");
     * return List.of(section.toTree(), value.toTree());
     * }
     * <!-- @formatter:on -->
     *
     * @return unmodifiable nested insertion-ordered map
     * @throws XiniScriptDeniedException with {@code XINI5004} and one diagnostic per computed key when any listed
     *                                  computed key is denied; no partial map is returned and no script is evaluated
     * @throws XiniScriptFailedException with the failure of the first computed key in listing order whose script
     *                                   fails; no partial map is returned
     */
    @NotNull
    @Unmodifiable
    Map<String, Object> toTree();

    /**
     * Returns a flat map from canonical relative paths to plain values, with computed keys handled as the option says.
     *
     * <p>Every key that is not computed maps as in {@link #toMap()}. A computed key follows the option:
     * <ul>
     *   <li>{@link XiniExport.Computed#EVALUATE EVALUATE} is {@link #toMap()} itself, with its failures.</li>
     *   <li>{@link XiniExport.Computed#OMIT OMIT} leaves every computed key out and evaluates nothing, in every
     *       script mode; a section that holds only computed keys gives an empty map.</li>
     *   <li>{@link XiniExport.Computed#SOURCE SOURCE} maps a computed key to its script as a {@code String} written
     *       as in the file, {@code ${ ... }}, and evaluates nothing. It needs script mode {@code text} or
     *       {@code allow} in the file of every listed computed key.</li>
     * </ul>
     * A {@code secret} computed key stays a masked {@link XiniValue.Secret}, whose {@code toString()} is {@code ***},
     * under {@code EVALUATE} and {@code SOURCE}; neither its value nor its script leaves through this view. Under
     * {@code SOURCE}, once a file of the load writes {@code secret} anywhere, before a key, a function or a field,
     * every computed key of a file whose effective script mode is not {@code allow} is masked the same way, because
     * such a script was never checked for what it reads. Under {@code EVALUATE} in script mode {@code text}, any
     * other computed key is a {@link de.splatgames.aether.xini.model.value.ScriptText} holding its script as the file
     * writes it.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=facadeComputedListings :
     * final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.text("app.xini",
     *         "#xini 1\n#scripts text\nbase: int = 2\nd: int = ${ self.base * 2 }\n"));
     * return List.of(config.toMap(XiniExport.Computed.OMIT), config.toMap(XiniExport.Computed.SOURCE));
     * }
     * <!-- @formatter:on -->
     *
     * @param computed how computed keys appear
     * @return unmodifiable insertion-ordered flat map in the order of {@link #keys()}, without left-out keys
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws XiniScriptDeniedException with {@code XINI5004} and one diagnostic per computed key, under
     *                                   {@code EVALUATE} when a listed computed key is denied and under {@code SOURCE}
     *                                   when the file of a listed computed key runs under script mode {@code deny};
     *                                   no partial map is returned
     * @throws XiniScriptFailedException under {@code EVALUATE}, as {@link #toMap()} throws it
     * @throws UnsupportedOperationException if an implementation outside this library supports only
     *                                       {@code EVALUATE}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    default Map<String, Object> toMap(@NotNull final XiniExport.Computed computed) {
        if (Objects.requireNonNull(computed, "computed") == XiniExport.Computed.EVALUATE) {
            return this.toMap();
        }
        throw new UnsupportedOperationException("this section view supports only Computed.EVALUATE");
    }

    /**
     * Returns a tree of nested maps, with computed keys handled as the option says.
     *
     * <p>The tree has the shape of {@link #toTree()}, built from the values that {@link #toMap(XiniExport.Computed)}
     * gives for the same option: a key that the option leaves out is not in the tree, and a section that only such
     * keys made appear is not in it either. A script under {@code SOURCE} is a {@code String}, never wrapped under
     * {@code $map}, and is masked under the same rule as in {@link #toMap(XiniExport.Computed)}.
     *
     * @param computed how computed keys appear
     * @return unmodifiable nested insertion-ordered map
     * @throws NullPointerException if {@code computed} is {@code null}
     * @throws XiniScriptDeniedException as {@link #toMap(XiniExport.Computed)} throws it
     * @throws XiniScriptFailedException under {@code EVALUATE}, as {@link #toTree()} throws it
     * @throws UnsupportedOperationException if an implementation outside this library supports only
     *                                       {@code EVALUATE}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    default Map<String, Object> toTree(@NotNull final XiniExport.Computed computed) {
        if (Objects.requireNonNull(computed, "computed") == XiniExport.Computed.EVALUATE) {
            return this.toTree();
        }
        throw new UnsupportedOperationException("this section view supports only Computed.EVALUATE");
    }
}
