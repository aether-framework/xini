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

import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Stores one validated class-path resolver member without retaining a load-specific decoder.
 *
 * <p>Anchor classes and explicit class loaders are compared by identity because their resource namespaces can differ
 * even when their class or implementation names agree. The prefix is normalized exactly once at construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ClasspathMember {

    /**
     * Zero-byte decoder used only to delegate member validation to the model.
     */
    @NotNull
    private static final SourceLoader PROBE_DECODER = XiniResolvers.decoder(StandardCharsets.UTF_8, 0);

    /**
     * Anchor class, or null for an explicit loader member.
     */
    @Nullable
    private final Class<?> anchor;

    /**
     * Explicit loader, or null for an anchor member.
     */
    @Nullable
    private final ClassLoader loader;

    /**
     * Normalized explicit-loader prefix, empty for an anchor member.
     */
    @NotNull
    private final String prefix;

    /**
     * Stores one validated member shape.
     *
     * @param anchor anchor class or null
     * @param loader explicit loader or null
     * @param prefix normalized prefix
     */
    private ClasspathMember(@Nullable final Class<?> anchor, @Nullable final ClassLoader loader,
                            @NotNull final String prefix) {
        this.anchor = anchor;
        this.loader = loader;
        this.prefix = prefix;
    }

    /**
     * Creates a member rooted at an anchor class's package.
     *
     * @param anchor class or interface used for resource lookup
     * @return a new validated member
     * @throws NullPointerException if {@code anchor} is {@code null}
     * @throws IllegalArgumentException if {@code anchor} is primitive or an array
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ClasspathMember anchor(@NotNull final Class<?> anchor) {
        XiniResolvers.classpath(Objects.requireNonNull(anchor, "anchor"), PROBE_DECODER);
        return new ClasspathMember(anchor, null, "");
    }

    /**
     * Creates a member rooted below an explicit class loader prefix.
     *
     * @param loader class loader used for resource lookup
     * @param prefix slash-separated root prefix
     * @return a new validated member
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code prefix} is malformed
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ClasspathMember loader(@NotNull final ClassLoader loader, @NotNull final String prefix) {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(prefix, "prefix");
        XiniResolvers.classpath(loader, prefix, PROBE_DECODER);
        return new ClasspathMember(null, loader, normalizePrefix(prefix));
    }

    /**
     * Creates the resolver member for one load-specific decoder.
     *
     * @param decoder decoder carrying the configured charset and byte limit
     * @return a new class-path resolver
     * @throws NullPointerException if {@code decoder} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ResourceResolver resolver(@NotNull final SourceLoader decoder) {
        Objects.requireNonNull(decoder, "decoder");
        if (this.anchor != null) {
            return XiniResolvers.classpath(this.anchor, decoder);
        }
        return XiniResolvers.classpath(Objects.requireNonNull(this.loader, "loader"), this.prefix, decoder);
    }

    /**
     * Returns the canonical class-path prefix used for source summaries.
     *
     * @return package path or explicit loader prefix without surrounding slashes
     */
    @NotNull
    @Contract(pure = true)
    public String prefix() {
        if (this.anchor != null) {
            return this.anchor.getPackageName().replace('.', '/');
        }
        return this.prefix;
    }

    /**
     * Removes the one optional leading and trailing slash accepted by the model.
     *
     * @param prefix already validated prefix
     * @return normalized prefix
     */
    @NotNull
    private static String normalizePrefix(@NotNull final String prefix) {
        String normalized = prefix;
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.endsWith("/") && !normalized.isEmpty()) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * Compares member kind, owner identity, and normalized prefix.
     *
     * @param other candidate value
     * @return whether both values identify the same resolver member
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ClasspathMember that
                && this.anchor == that.anchor && this.loader == that.loader && this.prefix.equals(that.prefix));
    }

    /**
     * Hashes stable member metadata without an identity hash.
     *
     * @return deterministic hash consistent with equality
     */
    @Override
    public int hashCode() {
        final int owner = this.anchor == null ? 1 : this.anchor.getName().hashCode();
        return 31 * owner + this.prefix.hashCode();
    }

    /**
     * Returns member kind and prefix without rendering a class-loader object.
     *
     * @return bounded member summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ClasspathMember[" + (this.anchor == null ? "loader" : "anchor") + ", prefix=" + this.prefix() + ']';
    }
}
