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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes what a save wrote, or what a preview would write, file by file.
 *
 * <p>Only files with unsaved changes are listed, in the order they were loaded. A save that fails after its first file
 * reports the written files as {@link Status#WRITTEN} together with the error; the changes of the other files stay
 * pending. A failed result retains the exact {@link XiniSaveException} that the throwing operation raises.
 *
 * <p>Edits show the replacement text of ordinary keys. The replacement of a secret key is {@code ***}, and no
 * rendering, diagnostic or string representation holds a configuration value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniConfig#trySave()
 * @see XiniConfig#previewSave()
 */
public final class XiniSaveResult {

    /**
     * Captured failure, or null on success.
     */
    @Nullable
    private final XiniSaveException failure;

    /**
     * Public diagnostics on either branch.
     */
    @NotNull
    private final @Unmodifiable List<XiniDiagnostic> diagnostics;

    /**
     * One code for every diagnostic.
     */
    @NotNull
    private final @Unmodifiable List<String> codes;

    /**
     * Safe live rendering plan, or null for a deserialized failure.
     */
    @Nullable
    private final RenderPlan plan;

    /**
     * Whether retained diagnostic blocks use human-layout separation.
     */
    private final boolean humanBlocks;

    /**
     * Outcomes in load order.
     */
    @NotNull
    private final @Unmodifiable List<FileOutcome> files;

    /**
     * Unsaved changes of the merge that no longer applied to the files found.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> dropped;

    /**
     * Stores one fully projected result.
     *
     * @param failure captured failure or null
     * @param diagnostics public diagnostics
     * @param plan live rendering plan or null
     * @param humanBlocks whether blocks use human separation
     * @param files outcomes in load order
     * @param dropped changes a merge left out
     * @throws NullPointerException if a collection or one of its elements is {@code null}
     */
    private XiniSaveResult(@Nullable final XiniSaveException failure,
                           @NotNull final List<XiniDiagnostic> diagnostics, @Nullable final RenderPlan plan,
                           final boolean humanBlocks, @NotNull final List<FileOutcome> files,
                           @NotNull final List<XiniPath> dropped) {
        this.failure = failure;
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.plan = plan;
        this.humanBlocks = humanBlocks;
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.dropped = List.copyOf(Objects.requireNonNull(dropped, "dropped"));
        final List<String> identifiers = new ArrayList<>(this.diagnostics.size());
        for (final XiniDiagnostic diagnostic : this.diagnostics) {
            identifiers.add(diagnostic.code());
        }
        this.codes = List.copyOf(identifiers);
    }

    /**
     * Creates a successful result.
     *
     * @param files outcomes in load order
     * @param diagnostics warning and note diagnostics in report order
     * @param plan safe rendering plan
     * @return a new successful result
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if {@code diagnostics} contains an error
     */
    @NotNull
    static XiniSaveResult success(@NotNull final List<FileOutcome> files,
                                  @NotNull final List<Diagnostic> diagnostics, @NotNull final RenderPlan plan) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(plan, "plan");
        final DiagnosticList list = DiagnosticList.of(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (list.hasErrors()) {
            throw new IllegalArgumentException("a successful save cannot contain an error");
        }
        return new XiniSaveResult(null, DiagnosticView.views(plan.show(list)), plan,
                plan.mode() == RenderPlan.Mode.HUMAN, files, List.of());
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured save failure
     * @param files outcomes in load order
     * @return a new failed result
     * @throws NullPointerException if an argument or element is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static XiniSaveResult failure(@NotNull final XiniSaveException failure,
                                  @NotNull final List<FileOutcome> files) {
        return failed(failure, files);
    }

    /**
     * Creates a failed result retaining the exact exception.
     *
     * @param failure captured save failure
     * @param files outcomes in load order
     * @return a new failed result
     * @throws NullPointerException if an argument or element is {@code null}
     */
    @NotNull
    static XiniSaveResult failed(@NotNull final XiniSaveException failure,
                                  @NotNull final List<FileOutcome> files) {
        final XiniSaveException checked = Objects.requireNonNull(failure, "failure");
        return new XiniSaveResult(checked, checked.diagnostics(), Exceptions.plan(checked),
                Exceptions.humanBlocks(checked), files, List.of());
    }

    /**
     * Returns this result with the changes a merging save left out.
     *
     * @param paths the unsaved changes that no longer applied
     * @param reports one warning for each of them
     * @return this result if nothing was dropped, otherwise a copy that lists the changes and their warnings
     * @throws NullPointerException if an argument is {@code null} or holds {@code null}
     */
    @NotNull
    XiniSaveResult withDropped(@NotNull final List<XiniPath> paths, @NotNull final List<Diagnostic> reports) {
        Objects.requireNonNull(reports, "reports");
        if (Objects.requireNonNull(paths, "paths").isEmpty()) {
            return this;
        }
        final List<XiniDiagnostic> all = new ArrayList<>(this.diagnostics);
        if (this.plan != null) {
            all.addAll(DiagnosticView.views(this.plan.show(DiagnosticList.of(reports))));
        }
        return new XiniSaveResult(this.failure, all, this.plan, this.humanBlocks, this.files, paths);
    }

    /**
     * Returns the unsaved changes that a merging save left out.
     *
     * <p>A save with the conflict mode {@link de.splatgames.aether.xini.store.XiniSaveOptions.Conflict#MERGE} applies
     * the unsaved changes to the files another program changed, and runs the checks of those files on the result. A
     * change that a failed check reads is dropped with {@code XINI4062}; the save goes on with the others.
     *
     * @return immutable absolute paths in first-change order, empty if nothing was dropped
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> droppedChanges() {
        return this.dropped;
    }

    /**
     * Reports whether the save failed, completely or for some files.
     *
     * @return {@code true} on failure; warnings and notes do not count as errors
     */
    public boolean hasErrors() {
        return this.failure != null;
    }

    /**
     * Returns the exception of a failed save.
     *
     * @return exception thrown by {@link #orThrow()}, or null after a successful save
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @Nullable
    public XiniSaveException failure() {
        return this.saveFailure();
    }

    /**
     * Returns the exception of a failed save.
     *
     * @return exception thrown by {@link #orThrow()}, or null after a successful save
     */
    @Nullable
    XiniSaveException saveFailure() {
        return this.failure;
    }

    /**
     * Returns every diagnostic produced by the operation.
     *
     * @return immutable diagnostics in report order
     */
    @NotNull
    @Unmodifiable
    public List<XiniDiagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns one code for every diagnostic.
     *
     * @return immutable code sequence, including duplicate identifiers
     */
    @NotNull
    @Unmodifiable
    public List<String> codes() {
        return this.codes;
    }

    /**
     * Renders diagnostics with deterministic plain options.
     *
     * @return safe rendering, or an empty string without diagnostics
     */
    @NotNull
    public String render() {
        return this.render(XiniRender.plain());
    }

    /**
     * Renders a bounded diagnostic prefix with the requested presentation.
     *
     * @param options immutable rendering options
     * @return safe rendering, or an empty string without diagnostics
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    public String render(@NotNull final XiniRender options) {
        final String rendered = DiagnosticView.render(this.diagnostics, this.plan, this.humanBlocks,
                Objects.requireNonNull(options, "options"));
        if (rendered.length() <= Failure.MAX_MESSAGE_LENGTH) {
            return rendered;
        }
        final int end = Failure.MAX_MESSAGE_LENGTH - 4;
        final int safeEnd = end > 0 && Character.isHighSurrogate(rendered.charAt(end - 1)) ? end - 1 : end;
        return rendered.substring(0, safeEnd) + " ...";
    }

    /**
     * Reports whether at least one file was written, on disk or in memory.
     *
     * @return {@code true} also when a later file failed; always {@code false} for a preview
     */
    public boolean changed() {
        for (final FileOutcome file : this.files) {
            if (file.isWritten()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the outcome of every file with unsaved changes.
     *
     * @return immutable outcomes in load order, empty when nothing was pending
     */
    @NotNull
    @Unmodifiable
    public List<FileOutcome> files() {
        return this.files;
    }

    /**
     * Returns the disk files that were written.
     *
     * <p>In-memory files appear in {@link #files()} only. Where a loaded path is a symbolic link, this is the path of
     * the file behind it.
     *
     * @return immutable absolute paths in load order
     */
    @NotNull
    @Unmodifiable
    public List<Path> writtenFiles() {
        final List<Path> written = new ArrayList<>(this.files.size());
        for (final FileOutcome file : this.files) {
            final Path path = file.file().path();
            if (file.isWritten() && path != null) {
                written.add(path);
            }
        }
        return List.copyOf(written);
    }

    /**
     * Rethrows the captured exception or returns after success.
     *
     * @throws XiniSaveException the exact captured failure instance
     */
    public void orThrow() {
        if (this.failure != null) {
            throw this.failure;
        }
    }

    /**
     * Returns file counts or the failure code without paths and values.
     *
     * @return a bounded value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        int written = 0;
        for (final FileOutcome file : this.files) {
            if (file.isWritten()) {
                written++;
            }
        }
        final String counts = this.files.size() + (this.files.size() == 1 ? " file, " : " files, ")
                + written + " written]";
        return "XiniSaveResult[" + (this.failure == null ? "" : this.failure.code() + ", ") + counts;
    }

    /**
     * Names what happened to one file.
     *
     * <p>Later versions may add constants, so a {@code switch} over them needs a default branch.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Status {

        /**
         * The file was replaced completely and atomically.
         */
        WRITTEN,

        /**
         * The file was rewritten in place because the platform could not replace it atomically.
         */
        WRITTEN_IN_PLACE,

        /**
         * The changes give exactly the bytes that were loaded, so nothing had to be written.
         */
        UNCHANGED,

        /**
         * The file is no longer the one that was loaded; it was not touched.
         */
        CONFLICT,

        /**
         * The file could not be written; the diagnostics say why, and whether its content was touched.
         */
        FAILED,

        /**
         * The save ended before this file, or the result is a preview; the file was not touched.
         */
        NOT_ATTEMPTED
    }

    /**
     * Describes the outcome of one file.
     *
     * <h2>Thread safety</h2>
     * Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class FileOutcome {

        /**
         * File as it was loaded.
         */
        @NotNull
        private final XiniFile file;

        /**
         * What happened to the file.
         */
        @NotNull
        private final Status status;

        /**
         * Edits in source order.
         */
        @NotNull
        private final @Unmodifiable List<Edit> edits;

        /**
         * Keys with a change in this file.
         */
        @NotNull
        private final @Unmodifiable List<XiniPath> paths;

        /**
         * Hash of the loaded bytes.
         */
        @NotNull
        private final String beforeHash;

        /**
         * Hash of the new bytes, or null.
         */
        @Nullable
        private final String afterHash;

        /**
         * Stores one outcome.
         *
         * @param file file as it was loaded
         * @param status what happened
         * @param edits edits in source order
         * @param paths keys with a change in this file
         * @param beforeHash hash of the loaded bytes
         * @param afterHash hash of the new bytes or null
         * @throws NullPointerException if an argument other than {@code afterHash} is {@code null}
         * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
         */
        @ApiStatus.Internal
        @Deprecated(since = "0.2.0", forRemoval = true)
        public FileOutcome(@NotNull final XiniFile file, @NotNull final Status status, @NotNull final List<Edit> edits,
                    @NotNull final List<XiniPath> paths, @NotNull final String beforeHash,
                    @Nullable final String afterHash) {
            this.file = Objects.requireNonNull(file, "file");
            this.status = Objects.requireNonNull(status, "status");
            this.edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
            this.paths = List.copyOf(Objects.requireNonNull(paths, "paths"));
            this.beforeHash = Objects.requireNonNull(beforeHash, "beforeHash");
            this.afterHash = afterHash;
        }

        /**
         * Creates one outcome for the save path of XINI.
         *
         * @param file file as it was loaded
         * @param status what happened
         * @param edits edits in source order
         * @param paths keys with a change in this file
         * @param beforeHash hash of the loaded bytes
         * @param afterHash hash of the new bytes or null
         * @return the new outcome
         * @throws NullPointerException if an argument other than {@code afterHash} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        static FileOutcome of(@NotNull final XiniFile file, @NotNull final Status status,
                @NotNull final List<Edit> edits, @NotNull final List<XiniPath> paths,
                @NotNull final String beforeHash, @Nullable final String afterHash) {
            return new FileOutcome(file, status, edits, paths, beforeHash, afterHash);
        }

        /**
         * Returns the file as it was loaded.
         *
         * @return the loaded file
         */
        @NotNull
        public XiniFile file() {
            return this.file;
        }

        /**
         * Returns what happened to the file.
         *
         * @return the outcome
         */
        @NotNull
        public Status status() {
            return this.status;
        }

        /**
         * Returns the text edits of this file, whether they were written or not.
         *
         * @return immutable edits in source order; the coordinates are those of the loaded text
         */
        @NotNull
        @Unmodifiable
        public List<Edit> edits() {
            return this.edits;
        }

        /**
         * Returns the keys whose changes belong to this file.
         *
         * @return immutable absolute paths in first-change order
         */
        @NotNull
        @Unmodifiable
        public List<XiniPath> paths() {
            return this.paths;
        }

        /**
         * Returns the hash of the bytes that were loaded.
         *
         * @return lower-case hexadecimal SHA-256 hash
         */
        @NotNull
        public String beforeHash() {
            return this.beforeHash;
        }

        /**
         * Returns the hash of the new bytes.
         *
         * <p>For a preview this is the hash a save would produce.
         *
         * @return lower-case hexadecimal SHA-256 hash, or {@code null} when a save did not write the file
         */
        @Nullable
        public String afterHash() {
            return this.afterHash;
        }

        /**
         * Reports whether new bytes are in place.
         *
         * @return whether the file was written
         */
        private boolean isWritten() {
            return this.status == Status.WRITTEN || this.status == Status.WRITTEN_IN_PLACE;
        }

        /**
         * Returns the status and counts without paths and values.
         *
         * @return a bounded value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "FileOutcome[" + this.status + ", " + this.edits.size()
                    + (this.edits.size() == 1 ? " edit]" : " edits]");
        }
    }

    /**
     * Describes the replacement of one range of the loaded text.
     *
     * <h2>Thread safety</h2>
     * Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Edit {

        /**
         * First replaced character.
         */
        private final int offset;

        /**
         * Number of replaced characters.
         */
        private final int length;

        /**
         * One-based line of the first replaced character.
         */
        private final int line;

        /**
         * New text, or the mask of a secret key.
         */
        @NotNull
        private final String replacement;

        /**
         * Stores one edit.
         *
         * @param offset first replaced character
         * @param length number of replaced characters
         * @param line one-based line
         * @param replacement new text or mask
         * @throws NullPointerException if {@code replacement} is {@code null}
         * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
         */
        @ApiStatus.Internal
        @Deprecated(since = "0.2.0", forRemoval = true)
        public Edit(final int offset, final int length, final int line, @NotNull final String replacement) {
            this.offset = offset;
            this.length = length;
            this.line = line;
            this.replacement = Objects.requireNonNull(replacement, "replacement");
        }

        /**
         * Creates one edit for the save path of XINI.
         *
         * @param offset first replaced character
         * @param length number of replaced characters
         * @param line one-based line
         * @param replacement new text or mask
         * @return the new edit
         * @throws NullPointerException if {@code replacement} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        static Edit of(final int offset, final int length, final int line, @NotNull final String replacement) {
            return new Edit(offset, length, line, replacement);
        }

        /**
         * Returns the first replaced character of the loaded text.
         *
         * @return zero-based offset in UTF-16 code units
         */
        public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
            return this.offset;
        }

        /**
         * Returns how many characters are replaced.
         *
         * @return length in UTF-16 code units, zero for an insertion
         */
        public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
            return this.length;
        }

        /**
         * Returns the line of the loaded text at which the edit starts.
         *
         * @return one-based line
         */
        public @Range(from = 1, to = Integer.MAX_VALUE) int line() {
            return this.line;
        }

        /**
         * Returns the new text.
         *
         * @return replacement, empty for a removal and {@code ***} where it belongs to a secret key
         */
        @NotNull
        public String replacement() {
            return this.replacement;
        }

        /**
         * Returns the position without the replacement text.
         *
         * @return a bounded value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Edit[line " + this.line + ", offset " + this.offset + ", length " + this.length + ']';
        }
    }
}
