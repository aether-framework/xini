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
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import org.jetbrains.annotations.Nullable;
import java.lang.invoke.MethodHandles;
import java.util.List;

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
     * @param implementation implementation inside the public package
     * @throws IllegalStateException if an implementation is registered already
     */
    public static void register(@NotNull final Calls implementation) {
        if (EditResults.calls != null) {
            throw new IllegalStateException("access is registered already");
        }
        EditResults.calls = implementation;
    }

    /**
     * Returns the registered implementation, after initializing the public package if necessary.
     *
     * @return registered implementation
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
        return EditResults.calls;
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
     */
    public static @Nullable XiniSaveException failure(@NotNull final XiniSaveResult result) {
        return calls().failure(result);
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
         */
        @NotNull
        XiniEditResult editFailed(@NotNull final XiniException failure);

        /**
         * Creates a failed save result that keeps the exception.
         *
         * @param failure captured save exception
         * @param files outcomes in load order
         * @return a new failed result
         */
        @NotNull
        XiniSaveResult saveFailed(@NotNull final XiniSaveException failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files);

        /**
         * Returns the exception of a failed save.
         *
         * @param result result to ask
         * @return the exception, or {@code null} after a successful save
         */
        @Nullable XiniSaveException failure(@NotNull final XiniSaveResult result);
    }
}
