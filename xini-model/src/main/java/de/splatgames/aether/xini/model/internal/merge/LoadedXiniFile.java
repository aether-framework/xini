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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Implements the public file descriptor while retaining its model-only canonical identity.
 *
 * <p>The type never exposes source text and its display form is bounded. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadedXiniFile implements XiniFile {

    /**
     * Canonical model identity.
     */
    @NotNull
    private final ResourceId resource;
    /**
     * Diagnostic display name.
     */
    @NotNull
    private final String name;
    /**
     * Optional native file path.
     */
    @Nullable
    private final Path path;
    /**
     * Whether this is the load root.
     */
    private final boolean root;
    /**
     * Detected language level.
     */
    @NotNull
    private final XiniLevel level;
    /**
     * Minor version of the language, zero at INI level.
     *
     * @since 0.2.0
     */
    private final int versionMinor;
    /**
     * Script mode requested by this file.
     */
    @NotNull
    private final ScriptMode requestedScriptMode;
    /**
     * Script mode effective for this file.
     */
    @NotNull
    private final ScriptMode scriptMode;
    /**
     * Exact valid module name, or {@code null} when unnamed.
     */
    @Nullable
    private final String module;
    /**
     * Lower-case content digest.
     */
    @NotNull
    private final String contentHash;
    /**
     * Includers nearest first.
     */
    @NotNull
    private final List<XiniFile> includedFrom;
    /**
     * Canonical identities of includers in the same order.
     */
    @NotNull
    private final List<ResourceId> includerResources;
    /**
     * Cached structural hash independent of recursive descriptors.
     */
    private final int hash;

    /**
     * Creates a file descriptor from one loaded image.
     *
     * @param image loaded image
     * @param root whether the image is the root
     * @param level detected language level
     * @param versionMinor minor version of the language, zero at INI level
     * @param requestedScriptMode mode requested by the file
     * @param scriptMode mode effective for the file
     * @param module exact valid module name, or {@code null}
     * @param includedFrom files that include it, nearest first
     * @throws NullPointerException if {@code image}, {@code level}, either mode, {@code includedFrom}, or an includer
     *         is {@code null}
     * @throws IllegalArgumentException if an includer is not a loaded descriptor
     */
    public LoadedXiniFile(@NotNull final XiniFileImage image, final boolean root, @NotNull final XiniLevel level,
                   final int versionMinor, @NotNull final ScriptMode requestedScriptMode,
                   @NotNull final ScriptMode scriptMode, @Nullable final String module,
                   @NotNull final List<XiniFile> includedFrom) {
        Objects.requireNonNull(image, "image");
        this.resource = image.resource();
        this.name = image.text().name();
        this.path = image.origin() == OriginKind.FILE ? image.resource().toPath() : null;
        this.root = root;
        this.level = Objects.requireNonNull(level, "level");
        this.versionMinor = versionMinor;
        this.requestedScriptMode = Objects.requireNonNull(requestedScriptMode, "requestedScriptMode");
        this.scriptMode = Objects.requireNonNull(scriptMode, "scriptMode");
        this.module = module;
        this.contentHash = image.contentHash().hex();
        this.includedFrom = List.copyOf(Objects.requireNonNull(includedFrom, "includedFrom"));
        final java.util.ArrayList<ResourceId> resources = new java.util.ArrayList<>(this.includedFrom.size());
        for (final XiniFile includer : this.includedFrom) {
            if (!(includer instanceof final LoadedXiniFile loaded)) {
                throw new IllegalArgumentException("includedFrom must contain loaded file descriptors");
            }
            resources.add(loaded.resource);
        }
        this.includerResources = List.copyOf(resources);
        this.hash = this.computeHash();
    }

    /**
     * Returns the retained canonical identity for snapshot membership.
     *
     * @return the resource identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId resource() { return this.resource; }

    /**
     * Returns the diagnostic display name.
     *
     * @return the retained source name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Returns the representable native path of a file-system image.
     *
     * @return the native path, or {@code null}
     */
    @Nullable
    @Override
    public Path path() {
        return this.path;
    }

    /**
     * Reports whether this descriptor is first in its load.
     *
     * @return the root flag
     */
    @Override
    public boolean isRoot() {
        return this.root;
    }

    /**
     * Returns the detected language level.
     *
     * @return the retained level
     */
    @NotNull
    @Override
    public XiniLevel level() {
        return this.level;
    }

    /**
     * Returns the minor version of the language.
     *
     * @return the retained minor version
     * @since 0.2.0
     */
    @Override
    public int versionMinor() {
        return this.versionMinor;
    }

    /**
     * Returns the exact valid module name declared by this file.
     *
     * @return the retained name, or {@code null} when unnamed
     */
    @Nullable
    @Override
    public String module() {
        return this.module;
    }

    /**
     * Returns the mode requested by this file.
     *
     * @return the retained request or silent {@code deny} default
     */
    @NotNull
    @Override
    public ScriptMode requestedScriptMode() {
        return this.requestedScriptMode;
    }

    /**
     * Returns the effective mode for this file.
     *
     * @return the retained effective mode
     */
    @NotNull
    @Override
    public ScriptMode scriptMode() {
        return this.scriptMode;
    }

    /**
     * Returns the lower-case content digest.
     *
     * @return the retained digest
     */
    @NotNull
    @Override
    public String contentHash() {
        return this.contentHash;
    }

    /**
     * Returns includers nearest first.
     *
     * @return the immutable includer list
     */
    @NotNull
    @Override
    public @Unmodifiable List<XiniFile> includedFrom() {
        return this.includedFrom;
    }

    /**
     * Compares every public fact and the retained canonical identity.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LoadedXiniFile that
                && this.root == that.root && this.resource.equals(that.resource) && this.name.equals(that.name)
                && Objects.equals(this.path, that.path) && this.level == that.level
                && this.versionMinor == that.versionMinor
                && this.requestedScriptMode == that.requestedScriptMode && this.scriptMode == that.scriptMode
                && Objects.equals(this.module, that.module) && this.contentHash.equals(that.contentHash)
                && this.includerResources.equals(that.includerResources));
    }

    /**
     * Hashes identity and content to distinguish files normally held together.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Computes the structural hash once without walking recursive descriptors.
     *
     * @return deterministic hash of own facts and includer identities
     */
    private int computeHash() {
        int result = this.resource.hashCode();
        result = 31 * result + this.name.hashCode();
        result = 31 * result + Objects.hashCode(this.path);
        result = 31 * result + Boolean.hashCode(this.root);
        result = 31 * result + this.level.name().hashCode();
        result = 31 * result + this.versionMinor;
        result = 31 * result + this.requestedScriptMode.name().hashCode();
        result = 31 * result + this.scriptMode.name().hashCode();
        result = 31 * result + Objects.hashCode(this.module);
        result = 31 * result + this.contentHash.hashCode();
        return 31 * result + this.includerResources.hashCode();
    }

    /**
     * Returns a bounded display name without source text.
     *
     * @return the bounded name
     */
    @NotNull
    @Override
    public String toString() {
        if (this.name.length() <= 60) {
            return this.name;
        }
        int end = 60;
        if (Character.isHighSurrogate(this.name.charAt(end - 1))) {
            end--;
        }
        return this.name.substring(0, end) + "...";
    }
}
