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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Reports per-file outcomes and diagnostics from one executed save plan.
 *
 * <p>Planning failures and phase-A conflicts produce results without writes. After writing starts, a failure or
 * cancellation leaves already written files visible and marks later files not attempted. Callers can therefore use
 * {@link #written()} as the authoritative ordered list of loaded files whose contents were replaced.
 *
 * <p>Instances and returned collections are immutable and thread-safe. No result exposes file bytes or unmasked secret
 * replacement text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class SaveResult {

    /**
     * File results in plan order.
     */
    @NotNull
    private final List<FileResult> files;

    /**
     * Loaded resource identities replaced in write order.
     */
    @NotNull
    private final List<ResourceId> written;

    /**
     * Ordered result diagnostics.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Whether cancellation stopped execution after writing began.
     */
    private final boolean cancelled;

    /**
     * Stores one complete immutable outcome.
     *
     * @param files file results in plan order
     * @param written loaded resources replaced in write order
     * @param diagnostics per-file diagnostics, completion diagnostic and plan notes
     * @param cancelled whether cancellation stopped the operation
     * @throws NullPointerException if a list or list element is {@code null}
     */
    SaveResult(@NotNull final List<FileResult> files, @NotNull final List<ResourceId> written,
               @NotNull final List<Diagnostic> diagnostics, final boolean cancelled) {
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.written = List.copyOf(Objects.requireNonNull(written, "written"));
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.cancelled = cancelled;
    }

    /**
     * Reports whether this operation successfully wrote any target.
     *
     * <p>For {@code saveTo}, the target is not a loaded resource and therefore does not appear in {@link #written()},
     * but a successful file result still counts as a change.
     *
     * @return whether a file has a written status
     */
    @Contract(pure = true)
    public boolean changed() {
        for (final FileResult file : this.files) {
            if (file.status == Status.WRITTEN || file.status == Status.WRITTEN_IN_PLACE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether execution completed without cancellation or an error-severity diagnostic.
     *
     * @return success flag
     */
    @Contract(pure = true)
    public boolean isSuccess() {
        if (this.cancelled) {
            return false;
        }
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (diagnostic.severity().isError()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether cancellation stopped execution after at least one write attempt began.
     *
     * @return cancellation flag
     */
    @Contract(pure = true)
    public boolean isCancelled() {
        return this.cancelled;
    }

    /**
     * Returns per-file outcomes in plan order.
     *
     * @return unmodifiable file-result list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FileResult> files() {
        return this.files;
    }

    /**
     * Returns loaded resources whose contents were replaced, in write order.
     *
     * @return unmodifiable written-resource list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<ResourceId> written() {
        return this.written;
    }

    /**
     * Returns per-file diagnostics, an optional incomplete-save diagnostic and plan notes.
     *
     * @return unmodifiable ordered diagnostic list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns bounded counts without paths, edits, text or bytes.
     *
     * @return deterministic result summary
     */
    @NotNull
    @Override
    public String toString() {
        int errors = 0;
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (diagnostic.severity().isError()) {
                errors++;
            }
        }
        return "SaveResult[" + this.files.size() + " files, " + this.written.size()
                + " written, " + errors + " errors]";
    }

    /**
     * Classifies one file's save outcome.
     *
     * <p>Constants are immutable and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Status {
        /**
         * Planned bytes were installed by atomic replacement.
         */
        WRITTEN,
        /**
         * Planned bytes were written through explicitly enabled non-atomic fallback.
         */
        WRITTEN_IN_PLACE,
        /**
         * Planned and loaded bytes were identical, so no file operation was performed.
         */
        UNCHANGED,
        /**
         * The current file differs from or is missing relative to the loaded image.
         */
        CONFLICT,
        /**
         * Planning, probing or writing failed for this file.
         */
        FAILED,
        /**
         * Execution stopped before this file was attempted.
         */
        NOT_ATTEMPTED
    }

    /**
     * Reports the outcome for one planned file.
     *
     * <p>Instances and returned collections are immutable and thread-safe. Hashes are content fingerprints and expose
     * no configuration values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class FileResult {

        /**
         * Loaded resource identity.
         */
        @NotNull
        private final ResourceId resource;

        /**
         * Save status.
         */
        @NotNull
        private final Status status;

        /**
         * Real written target, or {@code null} when nothing was written.
         */
        @Nullable
        private final Path target;

        /**
         * Public masked edits.
         */
        @NotNull
        private final List<SavePlan.Edit> edits;

        /**
         * Changed model paths.
         */
        @NotNull
        private final List<XiniPath> paths;

        /**
         * Loaded-byte digest.
         */
        @NotNull
        private final String beforeHash;

        /**
         * Written or unchanged digest.
         */
        @Nullable
        private final String afterHash;

        /**
         * Conflicting current digest, or {@code null} when absent or unavailable.
         */
        @Nullable
        private final String currentHash;

        /**
         * Written or unchanged image.
         */
        @Nullable
        private final XiniFileImage image;

        /**
         * File-level diagnostics.
         */
        @NotNull
        private final List<Diagnostic> diagnostics;

        /**
         * Stores one complete file outcome.
         *
         * @param resource loaded resource identity
         * @param status outcome status
         * @param target real written target, or {@code null}
         * @param edits public masked edits
         * @param paths changed model paths
         * @param beforeHash loaded digest
         * @param afterHash written or unchanged digest, or {@code null}
         * @param currentHash conflicting current digest, or {@code null}
         * @param image written or unchanged image, or {@code null}
         * @param diagnostics file-level diagnostics
         * @throws NullPointerException if a required argument or list element is {@code null}
         */
        FileResult(@NotNull final ResourceId resource, @NotNull final Status status, @Nullable final Path target,
                   @NotNull final List<SavePlan.Edit> edits, @NotNull final List<XiniPath> paths,
                   @NotNull final String beforeHash, @Nullable final String afterHash,
                   @Nullable final String currentHash, @Nullable final XiniFileImage image,
                   @NotNull final List<Diagnostic> diagnostics) {
            this.resource = Objects.requireNonNull(resource, "resource");
            this.status = Objects.requireNonNull(status, "status");
            this.target = target;
            this.edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
            this.paths = List.copyOf(Objects.requireNonNull(paths, "paths"));
            this.beforeHash = Objects.requireNonNull(beforeHash, "beforeHash");
            this.afterHash = afterHash;
            this.currentHash = currentHash;
            this.image = image;
            this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        }

        /**
         * Returns the loaded resource identity represented by the plan.
         *
         * @return resource identity
         */
        @NotNull
        @Contract(pure = true)
        public ResourceId resource() {
            return this.resource;
        }

        /**
         * Returns this file's outcome status.
         *
         * @return status
         */
        @NotNull
        @Contract(pure = true)
        public Status status() {
            return this.status;
        }

        /**
         * Returns the real path reported by a successful writer.
         *
         * @return written target, or {@code null} when nothing was written
         */
        @Nullable
        @Contract(pure = true)
        public Path target() {
            return this.target;
        }

        /**
         * Returns the plan's public masked edits.
         *
         * @return unmodifiable edit list
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public List<SavePlan.Edit> edits() {
            return this.edits;
        }

        /**
         * Returns changed model paths in pending-log order.
         *
         * @return unmodifiable path list
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public List<XiniPath> paths() {
            return this.paths;
        }

        /**
         * Returns the loaded bytes' lower-case SHA-256 digest.
         *
         * @return loaded digest
         */
        @NotNull
        @Contract(pure = true)
        public String beforeHash() {
            return this.beforeHash;
        }

        /**
         * Returns the written digest, or the loaded digest when unchanged.
         *
         * @return resulting digest, or {@code null} after conflict or failure
         */
        @Nullable
        @Contract(pure = true)
        public String afterHash() {
            return this.afterHash;
        }

        /**
         * Returns the current digest observed for a changed on-disk file.
         *
         * @return current digest, or {@code null} when absent, unobserved or over the probe limit
         */
        @Nullable
        @Contract(pure = true)
        public String currentHash() {
            return this.currentHash;
        }

        /**
         * Returns the resulting file image when written or unchanged.
         *
         * @return resulting image, or {@code null} after conflict, failure or no attempt
         */
        @Nullable
        @Contract(pure = true)
        public XiniFileImage image() {
            return this.image;
        }

        /**
         * Returns file-level diagnostics.
         *
         * @return unmodifiable diagnostic list
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public List<Diagnostic> diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns resource and status without paths, edits, images or values.
         *
         * @return deterministic file-result summary
         */
        @NotNull
        @Override
        public String toString() {
            return "FileResult[" + this.resource + ' ' + this.status + ']';
        }
    }
}
