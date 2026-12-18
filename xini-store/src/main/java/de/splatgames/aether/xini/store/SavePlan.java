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
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.io.FileFingerprint;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Describes all verified byte images and public text edits of one prospective save.
 *
 * <p>A plan is produced only by {@link XiniStore}. Planning parses every changed file again, proves byte-preserving
 * encoding and resolves the complete model against the prospective images before exposing writable bytes. File plans
 * follow dependency post-order, with the root last. The separate {@link #root()} is always present so that
 * {@link XiniStore#saveTo(SavePlan, Path, XiniSaveOptions,
 * de.splatgames.aether.nodes.control.Cancellation)} can write a clean root to another target.
 *
 * <p>Instances and their returned lists are immutable and thread-safe. An edit for a secret definition exposes
 * {@code ***} rather than replacement text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class SavePlan {

    /**
     * Root load identity used to resolve the plan.
     */
    @NotNull
    private final LoadKey load;

    /**
     * Immutable pending-change log represented by this plan.
     */
    @NotNull
    private final ChangeLog log;

    /**
     * Dirty file plans in write order.
     */
    @NotNull
    private final List<FilePlan> files;

    /**
     * Root file plan, shared with {@link #files} when dirty.
     */
    @NotNull
    private final FilePlan root;

    /**
     * Dirty-file errors followed by pending-change notes.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Maximum current-file bytes read during conflict probing.
     */
    private final int maxFileBytes;

    /**
     * Whether a dirty file diagnostic has error severity.
     */
    private final boolean hasErrors;

    /**
     * Stores a complete internally verified plan.
     *
     * @param load root load identity
     * @param log represented immutable change log
     * @param files dirty file plans in write order
     * @param root root plan
     * @param diagnostics dirty-file errors followed by change notes
     * @param maxFileBytes maximum conflict-probe byte count
     * @param hasErrors whether dirty-file diagnostics contain an error
     * @throws NullPointerException if a required argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code maxFileBytes} is not positive
     */
    SavePlan(@NotNull final LoadKey load, @NotNull final ChangeLog log, @NotNull final List<FilePlan> files,
             @NotNull final FilePlan root, @NotNull final List<Diagnostic> diagnostics,
             final int maxFileBytes, final boolean hasErrors) {
        this.load = Objects.requireNonNull(load, "load");
        this.log = Objects.requireNonNull(log, "log");
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.root = Objects.requireNonNull(root, "root");
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (maxFileBytes < 1) {
            throw new IllegalArgumentException("maxFileBytes must be positive");
        }
        this.maxFileBytes = maxFileBytes;
        this.hasErrors = hasErrors;
    }

    /**
     * Returns the load identity this plan belongs to.
     *
     * @return root load identity
     */
    @NotNull
    @Contract(pure = true)
    public LoadKey load() {
        return this.load;
    }

    /**
     * Returns the immutable pending changes represented by this plan.
     *
     * @return original change log
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog log() {
        return this.log;
    }

    /**
     * Returns dirty files in dependency post-order, with the root last when dirty.
     *
     * @return unmodifiable dirty-file plans
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FilePlan> files() {
        return this.files;
    }

    /**
     * Returns the root plan, including when the root is clean.
     *
     * @return root file plan
     */
    @NotNull
    @Contract(pure = true)
    public FilePlan root() {
        return this.root;
    }

    /**
     * Returns dirty-file errors followed by pending-change notes in log order.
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
     * Reports whether a dirty file has an error or bug diagnostic.
     *
     * <p>Problems in a separate clean root plan do not block saving dirty include files, but do block
     * {@link XiniStore#saveTo(SavePlan, Path, XiniSaveOptions,
     * de.splatgames.aether.nodes.control.Cancellation)}.
     *
     * @return whether saving this plan is blocked before I/O
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.hasErrors;
    }

    /**
     * Returns the finite conflict-probe byte bound copied from the load.
     *
     * @return maximum current-file bytes read completely
     */
    @Contract(pure = true)
    int maxFileBytes() {
        return this.maxFileBytes;
    }

    /**
     * Reports whether no loaded file is dirty.
     *
     * @return whether {@link #files()} is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.files.isEmpty();
    }

    /**
     * Returns bounded counts without paths, text or bytes.
     *
     * @return deterministic plan summary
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
        return "SavePlan[" + this.files.size() + " files, " + this.log.changes().size()
                + " changes, " + errors + " errors]";
    }

    /**
     * Describes one loaded file before and after verified editing.
     *
     * <p>The planned byte array is retained by ownership and never exposed publicly. Instances and returned collections
     * are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class FilePlan {

        /**
         * Loaded resource identity.
         */
        @NotNull
        private final ResourceId resource;

        /**
         * Source id used by diagnostics for this loaded revision.
         */
        @NotNull
        private final SourceId sourceId;

        /**
         * Loaded byte image.
         */
        @NotNull
        private final XiniFileImage before;

        /**
         * Planned image, or {@code null} when verification failed.
         */
        @Nullable
        private final XiniFileImage after;

        /**
         * Store path, or {@code null} when unavailable.
         */
        @Nullable
        private final Path path;

        /**
         * Public edits in ascending source order.
         */
        @NotNull
        private final List<Edit> edits;

        /**
         * Changed model paths in log order.
         */
        @NotNull
        private final List<XiniPath> paths;

        /**
         * Whether the file belongs to the dirty-file list.
         */
        private final boolean dirty;

        /**
         * Loaded-byte fingerprint.
         */
        @NotNull
        private final FileFingerprint expected;

        /**
         * Planned-byte fingerprint, or {@code null} after an error.
         */
        @Nullable
        private final FileFingerprint planned;

        /**
         * File-level diagnostics.
         */
        @NotNull
        private final List<Diagnostic> diagnostics;

        /**
         * Owned planned bytes, or {@code null} after an error.
         */
        private final byte @Nullable [] bytes;

        /**
         * Stores one immutable file plan.
         *
         * @param resource loaded resource identity
         * @param sourceId source id of the loaded revision
         * @param before loaded image
         * @param after planned image, or {@code null}
         * @param path store path, or {@code null}
         * @param edits public edits
         * @param paths changed model paths
         * @param dirty whether the file is dirty
         * @param bytes owned planned bytes, or {@code null}
         * @param diagnostics file-level diagnostics
         * @throws NullPointerException if a required argument or list element is {@code null}
         * @throws IllegalArgumentException if {@code after} and {@code bytes} are not both present or both absent
         */
        FilePlan(@NotNull final ResourceId resource, @NotNull final SourceId sourceId,
                 @NotNull final XiniFileImage before, @Nullable final XiniFileImage after, @Nullable final Path path,
                 @NotNull final List<Edit> edits,
                 @NotNull final List<XiniPath> paths, final boolean dirty, @Nullable final byte[] bytes,
                 @NotNull final List<Diagnostic> diagnostics) {
            this.resource = Objects.requireNonNull(resource, "resource");
            this.sourceId = Objects.requireNonNull(sourceId, "sourceId");
            this.before = Objects.requireNonNull(before, "before");
            this.after = after;
            this.path = path;
            this.edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
            this.paths = List.copyOf(Objects.requireNonNull(paths, "paths"));
            this.dirty = dirty;
            this.expected = new FileFingerprint(before.size(), before.contentHash().hex());
            this.planned = bytes == null ? null : FileFingerprint.of(bytes);
            this.bytes = bytes;
            this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
            if ((after == null) != (bytes == null)) {
                throw new IllegalArgumentException("after and bytes must be absent together");
            }
        }

        /**
         * Returns the loaded resource identity.
         *
         * @return resource identity
         */
        @NotNull
        @Contract(pure = true)
        public ResourceId resource() {
            return this.resource;
        }

        /**
         * Returns the loaded revision's source id for file-level diagnostics.
         *
         * @return source id
         */
        @NotNull
        @Contract(pure = true)
        SourceId sourceId() {
            return this.sourceId;
        }

        /**
         * Returns the loaded byte image.
         *
         * @return image before editing
         */
        @NotNull
        @Contract(pure = true)
        public XiniFileImage before() {
            return this.before;
        }

        /**
         * Returns the verified planned image.
         *
         * @return image after editing, or {@code null} when this file has an error
         */
        @Nullable
        @Contract(pure = true)
        public XiniFileImage after() {
            return this.after;
        }

        /**
         * Returns the store path selected while planning.
         *
         * @return path, or {@code null} when this resource has no path in the store
         */
        @Nullable
        @Contract(pure = true)
        public Path path() {
            return this.path;
        }

        /**
         * Returns edits in ascending old-text offset order.
         *
         * @return unmodifiable masked edit preview
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public List<Edit> edits() {
            return this.edits;
        }

        /**
         * Returns changed model paths in pending-log order.
         *
         * @return unmodifiable model path list
         */
        @NotNull
        @Unmodifiable
        @Contract(pure = true)
        public List<XiniPath> paths() {
            return this.paths;
        }

        /**
         * Reports whether this file is part of {@link SavePlan#files()}.
         *
         * @return dirty-file flag
         */
        @Contract(pure = true)
        public boolean isDirty() {
            return this.dirty;
        }

        /**
         * Reports whether verified planned bytes differ from the loaded bytes.
         *
         * @return whether a write would change loaded content
         */
        @Contract(pure = true)
        public boolean isChanged() {
            return this.planned != null && !this.expected.equals(this.planned);
        }

        /**
         * Returns the loaded-byte fingerprint used for conflict detection.
         *
         * @return expected loaded fingerprint
         */
        @NotNull
        @Contract(pure = true)
        public FileFingerprint expected() {
            return this.expected;
        }

        /**
         * Returns the verified planned-byte fingerprint.
         *
         * @return planned fingerprint, or {@code null} when this file has an error
         */
        @Nullable
        @Contract(pure = true)
        public FileFingerprint planned() {
            return this.planned;
        }

        /**
         * Returns file-level planning diagnostics.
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
         * Returns owned verified bytes to the store execution path.
         *
         * @return planned bytes without a copy
         * @throws IllegalStateException if planning this file failed
         */
        byte @NotNull [] bytes() {
            if (this.bytes == null) {
                throw new IllegalStateException("the file plan has no verified bytes");
            }
            return this.bytes;
        }

        /**
         * Returns resource identity and edit count without text or bytes.
         *
         * @return deterministic file-plan summary
         */
        @NotNull
        @Override
        public String toString() {
            return "FilePlan[" + this.resource + ", " + this.edits.size() + " edits]";
        }
    }

    /**
     * Describes one public source-text edit in coordinates of the loaded text.
     *
     * <p>A masked edit has replacement text {@code ***}. Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class Edit {

        /**
         * Inclusive UTF-16 source offset.
         */
        private final int offset;

        /**
         * Replaced UTF-16 length.
         */
        private final int length;

        /**
         * One-based old-text source line.
         */
        private final int line;

        /**
         * Replacement text or the mask marker.
         */
        @NotNull
        private final String replacement;

        /**
         * Whether replacement text was masked.
         */
        private final boolean masked;

        /**
         * Stores one validated public edit.
         *
         * @param offset inclusive UTF-16 offset
         * @param length replaced UTF-16 length
         * @param line one-based source line
         * @param replacement replacement or mask marker
         * @param masked whether replacement is masked
         * @throws NullPointerException if {@code replacement} is {@code null}
         * @throws IllegalArgumentException if a coordinate is invalid or a masked edit lacks the mask marker
         */
        Edit(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
             @Range(from = 0, to = Integer.MAX_VALUE) final int length,
             @Range(from = 1, to = Integer.MAX_VALUE) final int line,
             @NotNull final String replacement, final boolean masked) {
            if (offset < 0 || length < 0 || line < 1) {
                throw new IllegalArgumentException("edit coordinates must be nonnegative and line must be positive");
            }
            this.offset = offset;
            this.length = length;
            this.line = line;
            this.replacement = Objects.requireNonNull(replacement, "replacement");
            this.masked = masked;
            if (masked && !"***".equals(replacement)) {
                throw new IllegalArgumentException("a masked edit must use the mask marker");
            }
        }

        /**
         * Returns the inclusive UTF-16 start in {@link FilePlan#before()} text.
         *
         * @return nonnegative old-text offset
         */
        @Contract(pure = true)
        public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
            return this.offset;
        }

        /**
         * Returns the number of old UTF-16 code units replaced.
         *
         * @return nonnegative replaced length
         */
        @Contract(pure = true)
        public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
            return this.length;
        }

        /**
         * Returns the one-based line containing {@link #offset()} in the loaded text.
         *
         * @return positive source line
         */
        @Contract(pure = true)
        public @Range(from = 1, to = Integer.MAX_VALUE) int line() {
            return this.line;
        }

        /**
         * Returns replacement text or the secret mask marker.
         *
         * @return replacement text, or {@code ***} when {@link #isMasked()} is true
         */
        @NotNull
        @Contract(pure = true)
        public String replacement() {
            return this.replacement;
        }

        /**
         * Reports whether replacement text was hidden because the edit touches a secret definition.
         *
         * @return masking flag
         */
        @Contract(pure = true)
        public boolean isMasked() {
            return this.masked;
        }

        /**
         * Compares coordinates, public replacement and masking state.
         *
         * @param other candidate value
         * @return structural equality
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Edit that && this.offset == that.offset
                    && this.length == that.length && this.line == that.line && this.masked == that.masked
                    && this.replacement.equals(that.replacement));
        }

        /**
         * Hashes every structural field.
         *
         * @return structural hash
         */
        @Override
        public int hashCode() {
            int result = this.offset;
            result = 31 * result + this.length;
            result = 31 * result + this.line;
            result = 31 * result + this.replacement.hashCode();
            return 31 * result + Boolean.hashCode(this.masked);
        }

        /**
         * Returns coordinates without replacement text.
         *
         * @return value-free edit summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Edit[" + this.offset + ".." + (this.offset + this.length) + ", line " + this.line + ']';
        }
    }
}
