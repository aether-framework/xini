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
package de.splatgames.aether.xini.model.internal.access;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.query.LoadKey;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the model implementation the construction of resolved snapshots, which the public API does not show.
 *
 * <p>The root package keeps the snapshot constructors to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniResolvedSnapshot} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class SnapshotAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private SnapshotAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniResolvedSnapshot} is accepted, and only once.
     * XiniResolvedSnapshot registers it while it is initialized; an implementation from another package is refused and
     * changes nothing, so it can neither replace the implementation nor keep XiniResolvedSnapshot from initializing.
     *
     * <p>The check tells packages apart by name, which is all the class path offers: a class that another jar declares
     * in the same package passes it. It keeps a mistaken caller out and is no defence against code that shares the
     * class path.
     *
     * @param implementation implementation inside the public package
     * @throws NullPointerException if {@code implementation} is {@code null}
     * @throws IllegalArgumentException if {@code implementation} lies in another package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static synchronized void register(@NotNull final Calls implementation) {
        if (!Objects.requireNonNull(implementation, "implementation").getClass().getPackageName()
                .equals(XiniResolvedSnapshot.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniResolvedSnapshot registers this access");
        }
        if (SnapshotAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        SnapshotAccess.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
     * @throws IllegalStateException if the public type has registered no implementation, which happens only while
     *         its own initialization is still running on this thread
     */
    @NotNull
    private static Calls calls() {
        final Calls registered = SnapshotAccess.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniResolvedSnapshot.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = SnapshotAccess.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniResolvedSnapshot registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates a snapshot without written section headers.
     *
     * @param load load key
     * @param loaded whether the root was read
     * @param truncated whether a limit omitted entries
     * @param files files root first
     * @param entries resolved entries in first-definition order
     * @return a new immutable snapshot
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
     */
    @NotNull
    public static XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded,
            final boolean truncated, @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries) {
        return calls().snapshot(load, loaded, truncated, files, entries);
    }

    /**
     * Creates a snapshot with its written section headers.
     *
     * @param load load key
     * @param loaded whether the root was read
     * @param truncated whether a limit omitted entries
     * @param files files root first
     * @param entries resolved entries in first-definition order
     * @param sections written section headers in file and document order
     * @return a new immutable snapshot
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
     */
    @NotNull
    public static XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded,
            final boolean truncated, @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries,
            @NotNull final List<SectionDeclaration> sections) {
        return calls().snapshot(load, loaded, truncated, files, entries, sections);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
        /**
         * Creates a snapshot without written section headers.
         *
         * @param load load key
         * @param loaded whether the root was read
         * @param truncated whether a limit omitted entries
         * @param files files root first
         * @param entries resolved entries in first-definition order
         * @return a new immutable snapshot
         * @throws NullPointerException if an argument or element is {@code null}
         * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
         */
        @NotNull
        XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded, final boolean truncated,
                @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries);

        /**
         * Creates a snapshot with its written section headers.
         *
         * @param load load key
         * @param loaded whether the root was read
         * @param truncated whether a limit omitted entries
         * @param files files root first
         * @param entries resolved entries in first-definition order
         * @param sections written section headers in file and document order
         * @return a new immutable snapshot
         * @throws NullPointerException if an argument or element is {@code null}
         * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
         */
        @NotNull
        XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded, final boolean truncated,
                @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries,
                @NotNull final List<SectionDeclaration> sections);
    }
}
