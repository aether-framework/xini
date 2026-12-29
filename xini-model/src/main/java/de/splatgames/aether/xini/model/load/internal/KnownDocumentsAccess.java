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
package de.splatgames.aether.xini.model.load.internal;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.xini.model.load.KnownDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the load implementation the reuse of documents between two loads, which the public API does not show.
 *
 * <p>The package {@code load} keeps the lookup and the replacement of known documents to itself. It registers its own
 * implementation of {@link Calls} when {@link KnownDocuments} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class KnownDocumentsAccess {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private KnownDocumentsAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link KnownDocuments} is accepted, and only once. KnownDocuments
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep KnownDocuments from initializing.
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
                .equals(KnownDocuments.class.getPackageName())) {
            throw new IllegalArgumentException("only KnownDocuments registers this access");
        }
        if (KnownDocumentsAccess.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        KnownDocumentsAccess.calls = implementation;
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
        final Calls registered = KnownDocumentsAccess.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(KnownDocuments.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = KnownDocumentsAccess.calls;
        if (initialized == null) {
            throw new IllegalStateException("KnownDocuments registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Finds the document that a parse would give.
     *
     * @param known documents of the previous load
     * @param image content of the file
     * @param unit source unit of the file in the new graph
     * @param options options that the file would be parsed with
     * @return the document with {@code unit} as its unit, or {@code null} when the file has to be parsed
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static XiniDocument find(@NotNull final KnownDocuments known, @NotNull final XiniFileImage image,
            @NotNull final SourceUnit unit, @NotNull final XiniLoadOptions options) {
        return calls().find(known, image, unit, options);
    }

    /**
     * Keeps the documents of a finished graph and drops all others.
     *
     * @param known documents to update
     * @param next loaded documents of the graph
     * @throws NullPointerException if {@code next} or an element is {@code null}
     */
    public static void replace(@NotNull final KnownDocuments known, @NotNull final List<XiniDocument> next) {
        calls().replace(known, next);
    }

    /**
     * Members of the public package that the bridge reaches.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public interface Calls {
        /**
         * Finds the document that a parse would give.
         *
         * @param known documents of the previous load
         * @param image content of the file
         * @param unit source unit of the file in the new graph
         * @param options options that the file would be parsed with
         * @return the document with {@code unit} as its unit, or {@code null} when the file has to be parsed
         * @throws NullPointerException if an argument is {@code null}
         */
        @Nullable
        XiniDocument find(@NotNull final KnownDocuments known, @NotNull final XiniFileImage image,
                @NotNull final SourceUnit unit, @NotNull final XiniLoadOptions options);

        /**
         * Keeps the documents of a finished graph and drops all others.
         *
         * @param known documents to update
         * @param next loaded documents of the graph
         * @throws NullPointerException if {@code next} or an element is {@code null}
         */
        void replace(@NotNull final KnownDocuments known, @NotNull final List<XiniDocument> next);
    }
}
