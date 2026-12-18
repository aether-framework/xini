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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reports that a present value cannot be returned as the requested Java type.
 *
 * <p>The exception represents {@code XINI5001}, {@code XINI5002}, {@code XINI5003} and {@code XINI5007}; a write
 * whose value does not fit the key raises it with {@code XINI4001}, a {@code replaceScript} on a key that is not
 * computed with {@code XINI5008}, and a typed key with {@code XINI5061} or {@code XINI5062}. The expected and found
 * properties are XINI type names at the failing position, with these exceptions:
 * <ul>
 *   <li>{@code XINI5062}: the rule and the fixed phrase {@code a value that does not satisfy it};</li>
 *   <li>{@code XINI5008}: {@code computed value} and the type name of the stored value;</li>
 *   <li>{@code XINI5061} when the key's codec refused to write the value: {@code a value its codec writes} and
 *   {@code a value its codec refused};</li>
 *   <li>{@code XINI5061} when a written value would not read back: the type names of the failed read, or
 *   {@code a value its codec accepts} and {@code value} if the codec itself refused to read it.</li>
 * </ul>
 * Messages contain no configuration value, including when the stored key is secret.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeTypeError :
 * try {
 *     Xini.parse("#xini 1\nport = \"8080\"\n").getInt("port");
 *     return "unexpected";
 * } catch (final XiniTypeException exception) {
 *     return exception.code() + ": " + exception.expected() + " from " + exception.found();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniTypeException extends XiniAccessException {

    /**
     * Serialization version for the initial representation.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Requested type name.
     */
    @NotNull
    private final String expected;
    /**
     * Stored type name.
     */
    @NotNull
    private final String found;

    /**
     * Creates one type exception from a rendered failure.
     *
     * @param failure rendered failure
     * @param path requested path
     * @param expected requested type name
     * @param found stored type name
     * @return a new type exception
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniTypeException of(@NotNull final Failure failure, @NotNull final XiniPath path,
                                @NotNull final String expected, @NotNull final String found) {
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(found, "found");
        return new XiniTypeException(failure, path, Bounded.head(expected), Bounded.head(found));
    }

    /**
     * Stores one failed typed read.
     *
     * @param failure complete safe failure
     * @param path requested path
     * @param expected requested type name
     * @param found stored type name
     */
    private XiniTypeException(@NotNull final Failure failure, @NotNull final XiniPath path,
                              @NotNull final String expected, @NotNull final String found) {
        super(failure, path);
        this.expected = expected;
        this.found = found;
    }

    /**
     * Returns the XINI name of the requested type at the failure.
     *
     * @return requested type name
     */
    @NotNull
    public String expected() {
        return this.expected;
    }

    /**
     * Returns the XINI name of the stored type at the failure.
     *
     * @return stored type name
     */
    @NotNull
    public String found() {
        return this.found;
    }
}
