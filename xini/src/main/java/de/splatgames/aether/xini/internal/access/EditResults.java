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

package de.splatgames.aether.xini.internal.access;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import org.jetbrains.annotations.Nullable;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Gives the implementation access to the results of edits and saves whose creation the public API does not show.
 *
 * <p>The package {@code edit} keeps those members to itself. It registers its own implementation of {@link Calls}
 * when {@link XiniEditResult} is initialized, which the first call here makes sure of.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EditResults {

    /**
     * Implementation registered by the public package, or {@code null} before its first use.
     */
    private static volatile Calls calls;

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private EditResults() {
        throw new AssertionError("no instances");
    }

    /**
     * Accepts the implementation of the public package.
     *
     * <p>Only an implementation from the package of {@link XiniEditResult} is accepted, and only once. XiniEditResult
     * registers it while it is initialized; an implementation from another package is refused and changes nothing, so
     * it can neither replace the implementation nor keep XiniEditResult from initializing.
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
                .equals(XiniEditResult.class.getPackageName())) {
            throw new IllegalArgumentException("only XiniEditResult registers this access");
        }
        if (EditResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        EditResults.calls = implementation;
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
        final Calls registered = EditResults.calls;
        if (registered != null) {
            return registered;
        }
        try {
            MethodHandles.lookup().ensureInitialized(XiniEditResult.class);
        } catch (final IllegalAccessException exception) {
            throw new AssertionError(exception);
        }
        final Calls initialized = EditResults.calls;
        if (initialized == null) {
            throw new IllegalStateException("XiniEditResult registered no access; it is still initializing");
        }
        return initialized;
    }

    /**
     * Creates a successful result from safe planner diagnostics.
     *
     * @param changedPaths absolute changed paths, empty when no state was published
     * @param diagnostics warning and note diagnostics in planning order
     * @param plan safe rendering plan
     * @return a new successful result
     */
    @NotNull
    public static XiniEditResult edited(@NotNull final List<XiniPath> changedPaths,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return calls().edited(changedPaths, diagnostics, plan);
    }

    /**
     * Creates a successful result without diagnostics.
     *
     * @param changedPaths absolute changed paths, empty when no state was published
     * @param plan safe rendering plan
     * @return a new successful result
     */
    @NotNull
    public static XiniEditResult edited(@NotNull final List<XiniPath> changedPaths, @NotNull final RenderPlan plan) {
        return calls().edited(changedPaths, plan);
    }

    /**
     * Creates a successful result.
     *
     * @param files outcomes in load order
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan
     * @return a new successful result
     */
    @NotNull
    public static XiniSaveResult saved(@NotNull final List<XiniSaveResult.FileOutcome> files,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return calls().saved(files, diagnostics, plan);
    }

    /**
     * Returns this result with the changes a merging save left out.
     *
     * @param source result, exception or files to ask
     * @param paths the unsaved changes that no longer applied
     * @param reports one warning for each of them
     * @return this result if nothing was dropped, otherwise a copy that lists the changes and their warnings
     */
    @NotNull
    public static XiniSaveResult withDropped(@NotNull final XiniSaveResult source,
            @NotNull final List<XiniPath> paths,
            @NotNull final List<Diagnostic> reports) {
        return calls().withDropped(source, paths, reports);
    }

    /**
     * Creates a failed edit result that keeps the exception.
     *
     * @param failure captured exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    public static XiniEditResult editFailed(@NotNull final XiniException failure) {
        return calls().editFailed(failure);
    }

    /**
     * Creates a failed save result that keeps the exception.
     *
     * @param failure captured save exception
     * @param files outcomes in load order
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    public static XiniSaveResult saveFailed(@NotNull final XiniSaveException failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files) {
        return calls().saveFailed(failure, files);
    }

    /**
     * Returns the exception of a failed save.
     *
     * @param result result to ask
     * @return the exception, or {@code null} after a successful save
     * @since 0.2.0
     */
    public static @Nullable XiniSaveException failure(@NotNull final XiniSaveResult result) {
        return calls().failure(result);
    }

    /**
     * Creates the outcome of one file of a save.
     *
     * @param file file as it was loaded
     * @param status what happened
     * @param edits edits in source order
     * @param paths keys with a change in this file
     * @param beforeHash hash of the loaded bytes
     * @param afterHash hash of the new bytes or null
     * @return the new outcome
     * @since 0.2.0
     */
    @NotNull
    public static XiniSaveResult.FileOutcome fileOutcome(@NotNull final XiniFile file,
            @NotNull final XiniSaveResult.Status status, @NotNull final List<XiniSaveResult.Edit> edits,
            @NotNull final List<XiniPath> paths, @NotNull final String beforeHash, @Nullable final String afterHash) {
        return calls().fileOutcome(file, status, edits, paths, beforeHash, afterHash);
    }

    /**
     * Creates one text edit of a save.
     *
     * @param offset first replaced character
     * @param length number of replaced characters
     * @param line one-based line
     * @param replacement new text or mask
     * @return the new edit
     * @since 0.2.0
     */
    @NotNull
    public static XiniSaveResult.Edit edit(final int offset, final int length, final int line,
            @NotNull final String replacement) {
        return calls().edit(offset, length, line, replacement);
    }

    /**
     * Members that the public package keeps to itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Calls {

        /**
         * Creates a successful result from safe planner diagnostics.
         *
         * @param changedPaths absolute changed paths, empty when no state was published
         * @param diagnostics warning and note diagnostics in planning order
         * @param plan safe rendering plan
         * @return a new successful result
         */
        @NotNull
        XiniEditResult edited(@NotNull final List<XiniPath> changedPaths,
                @NotNull final List<Diagnostic> diagnostics,
                @NotNull final RenderPlan plan);

        /**
         * Creates a successful result without diagnostics.
         *
         * @param changedPaths absolute changed paths, empty when no state was published
         * @param plan safe rendering plan
         * @return a new successful result
         */
        @NotNull
        XiniEditResult edited(@NotNull final List<XiniPath> changedPaths, @NotNull final RenderPlan plan);

        /**
         * Creates a successful result.
         *
         * @param files outcomes in load order
         * @param diagnostics warning and note diagnostics in report order
         * @param plan safe rendering plan
         * @return a new successful result
         */
        @NotNull
        XiniSaveResult saved(@NotNull final List<XiniSaveResult.FileOutcome> files,
                @NotNull final List<Diagnostic> diagnostics,
                @NotNull final RenderPlan plan);

        /**
         * Returns this result with the changes a merging save left out.
         *
         * @param source result, exception or files to ask
         * @param paths the unsaved changes that no longer applied
         * @param reports one warning for each of them
         * @return this result if nothing was dropped, otherwise a copy that lists the changes and their warnings
         */
        @NotNull
        XiniSaveResult withDropped(@NotNull final XiniSaveResult source,
                @NotNull final List<XiniPath> paths,
                @NotNull final List<Diagnostic> reports);

        /**
         * Creates a failed edit result that keeps the exception.
         *
         * @param failure captured exception
         * @return a new failed result
         * @since 0.2.0
         */
        @NotNull
        XiniEditResult editFailed(@NotNull final XiniException failure);

        /**
         * Creates a failed save result that keeps the exception.
         *
         * @param failure captured save exception
         * @param files outcomes in load order
         * @return a new failed result
         * @since 0.2.0
         */
        @NotNull
        XiniSaveResult saveFailed(@NotNull final XiniSaveException failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files);

        /**
         * Returns the exception of a failed save.
         *
         * @param result result to ask
         * @return the exception, or {@code null} after a successful save
         * @since 0.2.0
         */
        @Nullable XiniSaveException failure(@NotNull final XiniSaveResult result);

        /**
         * Creates the outcome of one file of a save.
         *
         * @param file file as it was loaded
         * @param status what happened
         * @param edits edits in source order
         * @param paths keys with a change in this file
         * @param beforeHash hash of the loaded bytes
         * @param afterHash hash of the new bytes or null
         * @return the new outcome
         * @since 0.2.0
         */
        @NotNull
        XiniSaveResult.FileOutcome fileOutcome(@NotNull final XiniFile file,
                @NotNull final XiniSaveResult.Status status, @NotNull final List<XiniSaveResult.Edit> edits,
                @NotNull final List<XiniPath> paths, @NotNull final String beforeHash,
                @Nullable final String afterHash);

        /**
         * Creates one text edit of a save.
         *
         * @param offset first replaced character
         * @param length number of replaced characters
         * @param line one-based line
         * @param replacement new text or mask
         * @return the new edit
         * @since 0.2.0
         */
        @NotNull
        XiniSaveResult.Edit edit(final int offset, final int length, final int line, @NotNull final String replacement);
    }
}
