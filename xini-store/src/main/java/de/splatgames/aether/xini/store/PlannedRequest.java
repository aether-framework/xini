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

import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Implements the immutable value-free request retained by a write policy.
 *
 * <p>Files and verdicts share their root-first index; construction validates that each verdict describes a source.
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlannedRequest implements XiniWriteRequest {

    /**
     * Requested operation.
     */
    @NotNull
    private final Kind kind;
    /**
     * Requested key path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Winning definition's file.
     */
    @Nullable
    private final XiniFileImage definingFile;
    /**
     * All active defining files.
     */
    @NotNull
    private final List<XiniFileImage> definingFiles;
    /**
     * Default target.
     */
    @Nullable
    private final XiniFileImage defaultTarget;
    /**
     * Graph files in public order.
     */
    @NotNull
    private final List<XiniFileImage> files;
    /**
     * Source verdict parallel to files.
     */
    @NotNull
    private final List<XiniWritability> verdicts;
    /**
     * Effective modifiers.
     */
    @NotNull
    private final Set<XiniModifier> modifiers;

    /**
     * Creates one complete policy request.
     *
     * @param kind requested operation
     * @param path non-root key path
     * @param definingFile winner's file, or {@code null}
     * @param definingFiles active definitions in descending precedence
     * @param defaultTarget default target, or {@code null}
     * @param files graph files in root-first order
     * @param verdicts source verdict parallel to {@code files}
     * @param modifiers effective modifiers
     * @throws NullPointerException if a required argument or collection element is {@code null}
     * @throws IllegalArgumentException if sizes or source verdicts are invalid
     */
    PlannedRequest(@NotNull final Kind kind, @NotNull final XiniPath path,
                   @Nullable final XiniFileImage definingFile,
                   @NotNull final List<XiniFileImage> definingFiles,
                   @Nullable final XiniFileImage defaultTarget,
                   @NotNull final List<XiniFileImage> files,
                   @NotNull final List<XiniWritability> verdicts,
                   @NotNull final Set<XiniModifier> modifiers) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.path = Objects.requireNonNull(path, "path");
        this.definingFile = definingFile;
        this.definingFiles = List.copyOf(Objects.requireNonNull(definingFiles, "definingFiles"));
        this.defaultTarget = defaultTarget;
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.verdicts = List.copyOf(Objects.requireNonNull(verdicts, "verdicts"));
        this.modifiers = Set.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        if (this.files.size() != this.verdicts.size()) {
            throw new IllegalArgumentException("files and verdicts must have equal sizes");
        }
        for (final XiniWritability verdict : this.verdicts) {
            if (!verdict.isSourceVerdict()) {
                throw new IllegalArgumentException("a file verdict must describe a source");
            }
        }
    }

    /**
     * Returns the requested operation.
     *
     * @return operation kind
     */
    @NotNull
    @Override
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the requested path.
     *
     * @return non-root absolute path
     */
    @NotNull
    @Override
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the winning definition's file.
     *
     * @return defining file, or {@code null} for an insertion
     */
    @Nullable
    @Override
    public XiniFileImage definingFile() {
        return this.definingFile;
    }

    /**
     * Returns all active defining files.
     *
     * @return immutable files in descending precedence
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniFileImage> definingFiles() {
        return this.definingFiles;
    }

    /**
     * Returns the default target.
     *
     * @return default file, or {@code null}
     */
    @Nullable
    @Override
    public XiniFileImage defaultTarget() {
        return this.defaultTarget;
    }

    /**
     * Returns all graph files.
     *
     * @return immutable files in root-first order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniFileImage> files() {
        return this.files;
    }

    /**
     * Returns the cached source verdict for one file.
     *
     * @param file graph file to inspect
     * @return source verdict
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is outside the graph
     */
    @NotNull
    @Override
    public XiniWritability writability(@NotNull final XiniFileImage file) {
        Objects.requireNonNull(file, "file");
        for (int index = 0; index < this.files.size(); index++) {
            if (this.files.get(index).resource().equals(file.resource())) {
                return this.verdicts.get(index);
            }
        }
        throw new IllegalArgumentException("file is outside the load graph");
    }

    /**
     * Returns effective modifiers.
     *
     * @return immutable modifier set
     */
    @NotNull
    @Unmodifiable
    @Override
    public Set<XiniModifier> modifiers() {
        return this.modifiers;
    }

    /**
     * Returns a bounded value-free request summary.
     *
     * @return kind, path and defining or default target
     */
    @NotNull
    @Override
    public String toString() {
        final XiniFileImage named = this.definingFile == null ? this.defaultTarget : this.definingFile;
        final String suffix = named == null ? "" : " in " + EditPlanner.fileDisplay(named.resource());
        return "XiniWriteRequest[" + this.kind + ' ' + Bounded.path(this.path.toString()) + suffix + ']';
    }
}
