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
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Describes one resolved key in the immutable state from which it was obtained.
 *
 * <p>The value follows the same level and script-mode rules as {@link XiniSection#getValue(String)}. Secret values stay
 * masked because an entry is an untyped view. A computed secret in effective text mode is an {@link XiniValue.Secret}
 * whose revealed value is an {@link XiniValue.Script}. Origins identify the winning definition and overridden
 * definitions without exposing their values.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeEntry :
 * final XiniEntry entry = Xini.parse("#xini 1\n[server]\nport = 8080\n").entry("server.port");
 * return List.of(entry.key(), entry.type().name(), Integer.toString(entry.origin().line()));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and thread safety</h2>
 * Instances are immutable and thread-safe. Equality and hashing use object identity: two views of the same path remain
 * distinct observations even when their contents are equal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniEntry {

    /**
     * Returns the absolute non-root path of the key.
     *
     * @return absolute key path
     */
    @NotNull
    @Contract(pure = true)
    XiniPath path();

    /**
     * Returns the last segment of {@link #path()}.
     *
     * @return decoded key name
     */
    @NotNull
    @Contract(pure = true)
    String key();

    /**
     * Returns the level-specific untyped value.
     *
     * <p>An undeclared INI value is classified on access and an INI key without an equals sign is empty text. A secret
     * remains masked. A computed key whose file runs its scripts is evaluated against the state this entry was taken
     * from, as a getter of that state evaluates it, and its result is returned, masked when it is secret. In effective
     * text mode a computed value is its script; a computed secret is an {@link XiniValue.Secret} whose revealed value
     * is an {@link XiniValue.Script}.
     *
     * @return immutable, possibly masked value
     * @throws XiniScriptDeniedException with {@code XINI5004} if the value is computed and its scripts neither run nor
     *                                  are shown as text
     * @throws XiniScriptFailedException if the script of the computed value fails
     * @throws XiniMissingKeyException with {@code XINI5000} if the script of the computed value evaluates to
     *                                 {@code None}
     */
    @NotNull
    XiniValue value();

    /**
     * Returns the declared type, including optionality, or the accessed value type when undeclared.
     *
     * <p>An undeclared computed value has placeholder type {@code string}.
     *
     * @return immutable XINI type
     */
    @NotNull
    @Contract(pure = true)
    XiniType type();

    /**
     * Reports whether the stored value is an unevaluated script, including a secret script.
     *
     * @return whether the key is computed
     */
    @Contract(pure = true)
    boolean isComputed();

    /**
     * Reports whether the entry differs from the loaded file graph.
     *
     * @return whether a pending or volatile change exists at this path
     */
    @Contract(pure = true)
    boolean isModified();

    /**
     * Returns the value from the loaded file graph before live changes.
     *
     * <p>The returned value remains secret-wrapped. An in-memory insertion and a loaded XINI declaration without a
     * value
     * return {@code null}; a live removal retains the prior file value.
     *
     * @return immutable masked file value, or {@code null} when no loaded value exists
     */
    @Nullable
    @Contract(pure = true)
    XiniValue fileValue();

    /**
     * Returns the winning defining site.
     *
     * @return winning origin
     */
    @NotNull
    @Contract(pure = true)
    XiniOrigin origin();

    /**
     * Returns overridden defining sites nearest first.
     *
     * @return immutable list, empty for a single definition
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<XiniOrigin> overridden();
}
