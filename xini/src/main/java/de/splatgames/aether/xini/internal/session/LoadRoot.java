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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/**
 * Describes a file-system, class-path, or in-memory root without opening it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadRoot {

    /**
     * Native path for a file root.
     */
    @Nullable
    private final Path file;

    /**
     * Normalized memory name for a memory root.
     */
    @Nullable
    private final String name;

    /**
     * Live byte supplier for a memory root.
     */
    @Nullable
    private final Function<? super String, byte @Nullable []> bytes;

    /**
     * Class-path member for a resource root.
     */
    @Nullable
    private final ClasspathMember resourceMember;

    /**
     * Forced language level, or null for detection.
     */
    @Nullable
    private final XiniLevel forcedLevel;

    /**
     * Whether the facade encoded the bytes as UTF-8.
     */
    private final boolean utf8;

    /**
     * Whether the root source supplies only its root bytes rather than an include resolver.
     */
    private final boolean rootOnly;

    /**
     * Host resolver that answers the root request, or null for every other root shape.
     */
    @Nullable
    private final ResourceResolver resolver;

    /**
     * Stores one validated root shape.
     *
     * @param file file root or null
     * @param name memory name or resource request
     * @param bytes memory bytes or null
     * @param resourceMember class-path member or null
     * @param forcedLevel forced level or null
     * @param utf8 whether the bytes are facade-produced UTF-8
     * @param rootOnly whether only the root request may resolve
     * @param resolver host resolver of the root or null
     */
    private LoadRoot(@Nullable final Path file, @Nullable final String name,
                     @Nullable final Function<? super String, byte @Nullable []> bytes,
                     @Nullable final ClasspathMember resourceMember, @Nullable final XiniLevel forcedLevel,
                     final boolean utf8, final boolean rootOnly, @Nullable final ResourceResolver resolver) {
        this.file = file;
        this.name = name;
        this.bytes = bytes;
        this.resourceMember = resourceMember;
        this.forcedLevel = forcedLevel;
        this.utf8 = utf8;
        this.rootOnly = rootOnly;
        this.resolver = resolver;
    }

    /**
     * Creates a file-system root descriptor.
     *
     * @param file path resolved when loading begins
     * @return a new immutable root
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LoadRoot file(@NotNull final Path file) {
        return new LoadRoot(Objects.requireNonNull(file, "file"), null, null, null, null, false, false, null);
    }

    /**
     * Creates an in-memory root decoded with loader settings.
     *
     * @param name normalized root name
     * @param bytes live byte supplier
     * @param forcedLevel forced level or null for detection
     * @return a new immutable root
     * @throws NullPointerException if {@code name} or {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static LoadRoot memory(@NotNull final String name,
                                  @NotNull final Function<? super String, byte @Nullable []> bytes,
                                  @Nullable final XiniLevel forcedLevel) {
        return new LoadRoot(null, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(bytes, "bytes"), null, forcedLevel, false, false, null);
    }

    /**
     * Creates an in-memory root whose bytes are known to be UTF-8.
     *
     * @param name normalized root name
     * @param bytes live byte supplier
     * @param forcedLevel forced level or null for detection
     * @return a new immutable root
     * @throws NullPointerException if {@code name} or {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static LoadRoot memoryUtf8(@NotNull final String name,
                                      @NotNull final Function<? super String, byte @Nullable []> bytes,
                                      @Nullable final XiniLevel forcedLevel) {
        return new LoadRoot(null, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(bytes, "bytes"), null, forcedLevel, true, false, null);
    }

    /**
     * Creates an in-memory root that supplies its own bytes but no include resolver.
     *
     * @param name normalized root name
     * @param bytes root byte supplier
     * @param forcedLevel forced level or null for detection
     * @return a new immutable root
     * @throws NullPointerException if {@code name} or {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static LoadRoot memoryRoot(@NotNull final String name,
                                      @NotNull final Function<? super String, byte @Nullable []> bytes,
                                      @Nullable final XiniLevel forcedLevel) {
        return new LoadRoot(null, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(bytes, "bytes"), null, forcedLevel, false, true, null);
    }

    /**
     * Creates a UTF-8 in-memory root that supplies its own bytes but no include resolver.
     *
     * @param name normalized root name
     * @param bytes root byte supplier
     * @param forcedLevel forced level or null for detection
     * @return a new immutable root
     * @throws NullPointerException if {@code name} or {@code bytes} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static LoadRoot memoryUtf8Root(@NotNull final String name,
                                          @NotNull final Function<? super String, byte @Nullable []> bytes,
                                          @Nullable final XiniLevel forcedLevel) {
        return new LoadRoot(null, Objects.requireNonNull(name, "name"),
                Objects.requireNonNull(bytes, "bytes"), null, forcedLevel, true, true, null);
    }

    /**
     * Creates a class-path resource root.
     *
     * @param member validated class-path member
     * @param request normalized name below the member root
     * @return a new immutable root
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LoadRoot resource(@NotNull final ClasspathMember member, @NotNull final String request) {
        return new LoadRoot(null, Objects.requireNonNull(request, "request"), null,
                Objects.requireNonNull(member, "member"), null, false, false, null);
    }

    /**
     * Creates a root that a host resolver answers.
     *
     * <p>The resolver resolves the request without a base, and the resource it names is the identity of the root. It
     * also stands first in the include chain, ahead of the loader's own resolvers.
     *
     * @param resolver the host resolver that answers the root request
     * @param request the root request
     * @return a new immutable root
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static LoadRoot resolved(@NotNull final ResourceResolver resolver, @NotNull final String request) {
        return new LoadRoot(null, Objects.requireNonNull(request, "request"), null, null, null, false, false,
                Objects.requireNonNull(resolver, "resolver"));
    }

    /**
     * Reports whether a host resolver answers this root.
     *
     * @return whether a host resolver is present
     */
    boolean isResolved() {
        return this.resolver != null;
    }

    /**
     * Returns the host resolver of this root.
     *
     * @return the resolver
     * @throws IllegalStateException if no host resolver answers this root
     */
    @NotNull
    ResourceResolver resolver() {
        if (this.resolver == null) {
            throw new IllegalStateException("the root has no host resolver");
        }
        return this.resolver;
    }

    /**
     * Reports whether this root names the file system.
     *
     * @return whether a file path is present
     */
    boolean isFile() {
        return this.file != null;
    }

    /**
     * Reports whether this root names a class-path resource.
     *
     * @return whether a class-path member is present
     */
    boolean isResource() {
        return this.resourceMember != null;
    }

    /**
     * Returns the class-path member of a resource root.
     *
     * @return the resource member
     * @throws IllegalStateException if this is not a resource root
     */
    @NotNull
    ClasspathMember resourceMember() {
        if (this.resourceMember == null) {
            throw new IllegalStateException("the root is not a class-path resource");
        }
        return this.resourceMember;
    }

    /**
     * Returns the file-system path.
     *
     * @return the file path
     * @throws IllegalStateException if this is a memory root
     */
    @NotNull
    Path file() {
        if (this.file == null) {
            throw new IllegalStateException("a memory root has no file path");
        }
        return this.file;
    }

    /**
     * Returns the normalized memory name or class-path request.
     *
     * @return the non-file root name
     * @throws IllegalStateException if this is a file root
     */
    @NotNull
    String name() {
        if (this.name == null) {
            throw new IllegalStateException("a file root has no memory name");
        }
        return this.name;
    }

    /**
     * Returns the live memory byte supplier.
     *
     * @return the byte supplier
     * @throws IllegalStateException if this is a file root
     */
    @NotNull
    Function<? super String, byte @Nullable []> bytes() {
        if (this.bytes == null) {
            throw new IllegalStateException("a file root has no byte supplier");
        }
        return this.bytes;
    }

    /**
     * Returns the forced language level.
     *
     * @return the forced level or null
     */
    @Nullable
    XiniLevel forcedLevel() {
        return this.forcedLevel;
    }

    /**
     * Reports whether the memory bytes must use UTF-8 independently of loader settings.
     *
     * @return the UTF-8 flag
     */
    boolean isUtf8() {
        return this.utf8;
    }

    /**
     * Reports whether this root supplies content without include-resolution authority.
     *
     * @return whether requests below the root must be denied
     */
    boolean isRootOnly() {
        return this.rootOnly;
    }
}
