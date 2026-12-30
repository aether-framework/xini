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

package de.splatgames.aether.xini.edit;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import org.jetbrains.annotations.Nullable;
import java.util.List;

/**
 * Answers the calls of {@link EditResults} with the members its package keeps to itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditResultCalls implements EditResults.Calls {

    /**
     * Creates the stateless implementation.
     */
    EditResultCalls() {
        // Nothing to prepare.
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
    @Override
    public XiniEditResult edited(@NotNull final List<XiniPath> changedPaths,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return XiniEditResult.success(changedPaths, diagnostics, plan);
    }

    /**
     * Creates a successful result without diagnostics.
     *
     * @param changedPaths absolute changed paths, empty when no state was published
     * @param plan safe rendering plan
     * @return a new successful result
     */
    @NotNull
    @Override
    public XiniEditResult edited(@NotNull final List<XiniPath> changedPaths, @NotNull final RenderPlan plan) {
        return XiniEditResult.success(changedPaths, plan);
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
    @Override
    public XiniSaveResult saved(@NotNull final List<XiniSaveResult.FileOutcome> files,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final RenderPlan plan) {
        return XiniSaveResult.success(files, diagnostics, plan);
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
    @Override
    public XiniSaveResult withDropped(@NotNull final XiniSaveResult source,
            @NotNull final List<XiniPath> paths,
            @NotNull final List<Diagnostic> reports) {
        return source.withDropped(paths, reports);
    }

    /**
     * Creates a failed edit result that keeps the exception.
     *
     * @param failure captured exception
     * @return a new failed result
     * @since 0.2.0
     */
    @NotNull
    @Override
    public XiniEditResult editFailed(@NotNull final XiniException failure) {
        return XiniEditResult.failed(failure);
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
    @Override
    public XiniSaveResult saveFailed(@NotNull final XiniSaveException failure,
            @NotNull final List<XiniSaveResult.FileOutcome> files) {
        return XiniSaveResult.failed(failure, files);
    }

    /**
     * Returns the exception of a failed save.
     *
     * @param result result to ask
     * @return the exception, or {@code null} after a successful save
     * @since 0.2.0
     */
    @Override
    public @Nullable XiniSaveException failure(@NotNull final XiniSaveResult result) {
        return result.saveFailure();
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
    @Override
    public XiniSaveResult.FileOutcome fileOutcome(@NotNull final XiniFile file,
            @NotNull final XiniSaveResult.Status status, @NotNull final List<XiniSaveResult.Edit> edits,
            @NotNull final List<XiniPath> paths, @NotNull final String beforeHash, @Nullable final String afterHash) {
        return XiniSaveResult.FileOutcome.of(file, status, edits, paths, beforeHash, afterHash);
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
    @Override
    public XiniSaveResult.Edit edit(final int offset, final int length, final int line,
            @NotNull final String replacement) {
        return XiniSaveResult.Edit.of(offset, length, line, replacement);
    }
}
