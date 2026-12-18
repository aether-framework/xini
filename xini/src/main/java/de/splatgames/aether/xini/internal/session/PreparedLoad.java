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

import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.query.LoadKey;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds what a load and an audit share before their first query: the load identity and the options, or the failure
 * of a root that cannot be opened.
 *
 * <p>Both entry points build the resolver chain, look the root up, overlay the host symbols and assemble the options
 * through {@link LoadSession#prepare}, so an audit sees exactly the files, roots, limits and symbols a load of the same
 * loader would see, and an unreadable root fails in both with the same diagnostic.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PreparedLoad {

    /**
     * Load identity of a found root, or {@code null} after a failure.
     */
    @Nullable
    private final LoadKey key;

    /**
     * Options of the load, or {@code null} after a failure.
     */
    @Nullable
    private final XiniLoadOptions options;

    /**
     * Failure of an unreadable root, or {@code null} when the root was found.
     */
    @Nullable
    private final Failure failure;

    /**
     * Stores exactly one of the two states.
     *
     * @param key load identity, or {@code null} after a failure
     * @param options load options, or {@code null} after a failure
     * @param failure root failure, or {@code null} when the root was found
     */
    private PreparedLoad(@Nullable final LoadKey key, @Nullable final XiniLoadOptions options,
                         @Nullable final Failure failure) {
        this.key = key;
        this.options = options;
        this.failure = failure;
    }

    /**
     * Creates the state of a found root.
     *
     * @param key load identity of the root
     * @param options options of the load
     * @return a prepared load without failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static PreparedLoad ready(@NotNull final LoadKey key, @NotNull final XiniLoadOptions options) {
        return new PreparedLoad(Objects.requireNonNull(key, "key"), Objects.requireNonNull(options, "options"), null);
    }

    /**
     * Creates the state of a root that cannot be opened.
     *
     * @param failure the locationless root failure
     * @return a failed preparation
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static PreparedLoad failed(@NotNull final Failure failure) {
        return new PreparedLoad(null, null, Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether the root was found.
     *
     * @return whether a key and options exist
     */
    @Contract(pure = true)
    public boolean isReady() {
        return this.failure == null;
    }

    /**
     * Returns the load identity of the found root.
     *
     * @return the key
     * @throws IllegalStateException if the root failed
     */
    @NotNull
    @Contract(pure = true)
    public LoadKey key() {
        if (this.key == null) {
            throw new IllegalStateException("a failed preparation has no key");
        }
        return this.key;
    }

    /**
     * Returns the options of the load.
     *
     * @return the options
     * @throws IllegalStateException if the root failed
     */
    @NotNull
    @Contract(pure = true)
    public XiniLoadOptions options() {
        if (this.options == null) {
            throw new IllegalStateException("a failed preparation has no options");
        }
        return this.options;
    }

    /**
     * Returns the failure of the root.
     *
     * @return the failure
     * @throws IllegalStateException if the root was found
     */
    @NotNull
    @Contract(pure = true)
    public Failure failure() {
        if (this.failure == null) {
            throw new IllegalStateException("a ready preparation has no failure");
        }
        return this.failure;
    }
}
