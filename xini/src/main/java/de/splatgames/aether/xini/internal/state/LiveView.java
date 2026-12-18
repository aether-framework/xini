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

package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Data of a published state with live changes, as the memo cells of that state read it.
 *
 * <p>The loaded files answer every path that no live change touches. A key that {@code set} or a volatile overlay
 * changed is a data key with its new value and keeps the file and the secrecy of its loaded definition; a key that was
 * removed is no key; a key that was inserted is a data key of the file it was planned into. A computed key whose script
 * was replaced is therefore data until it is reset. Section listings drop removed keys and append inserted ones in the
 * order of the live changes, as the facade lists them.
 *
 * <h2>Thread safety</h2>
 * Immutable and safe for the concurrent reads of several runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveView implements ConfigurationView {

    /**
     * Data of the loaded files without live changes.
     */
    @NotNull
    private final ConfigurationView base;

    /**
     * Reads of the published state, live changes included.
     */
    @NotNull
    private final LiveReads reads;

    /**
     * Live changes of the published state.
     */
    @NotNull
    private final LiveLayer layer;

    /**
     * Creates the view of one published state.
     *
     * @param base data of the loaded files without live changes
     * @param reads reads of the published state
     * @param layer live changes of the published state
     * @throws NullPointerException if an argument is {@code null}
     */
    public LiveView(@NotNull final ConfigurationView base, @NotNull final LiveReads reads,
            @NotNull final LiveLayer layer) {
        this.base = Objects.requireNonNull(base, "base");
        this.reads = Objects.requireNonNull(reads, "reads");
        this.layer = Objects.requireNonNull(layer, "layer");
    }

    /**
     * Returns the live changes this view lays over the loaded files.
     *
     * @return the live layer of the published state
     */
    @NotNull
    public LiveLayer layer() {
        return this.layer;
    }

    /**
     * Returns the winning definition of a key, with its live value.
     *
     * @param path absolute path
     * @return the entry, or {@code null} if no key has this path in the published state
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path) {
        final Entry loaded = this.base.entry(path);
        return this.layer.contains(path) ? this.live(path, loaded) : loaded;
    }

    /**
     * Returns one file's definition of a key, with its live value when the live change belongs to that file.
     *
     * @param path absolute path
     * @param definingFile file whose definition is asked for
     * @return the entry, or {@code null} if the file defines no key with this path in the published state
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path, @NotNull final ResourceId definingFile) {
        final Entry own = this.base.entry(path, definingFile);
        if (!this.layer.contains(path)) {
            return own;
        }
        final Entry loaded = this.base.entry(path);
        if (loaded != null && !loaded.file().equals(definingFile)) {
            return own;
        }
        final Entry changed = this.live(path, loaded);
        return changed == null || changed.file().equals(definingFile) ? changed : own;
    }

    /**
     * Returns the names of the keys of a section in the published state.
     *
     * @param section absolute path of a section
     * @return loaded names without removed keys, then inserted names in the order of the live changes
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> keys(@NotNull final XiniPath section) {
        Objects.requireNonNull(section, "section");
        final List<String> loaded = this.base.keys(section);
        final Set<String> names = new LinkedHashSet<>();
        for (final String name : loaded) {
            final XiniPath key = section.child(name);
            if (!this.layer.contains(key) || this.reads.hasKey(key)) {
                names.add(name);
            }
        }
        for (final XiniPath changed : this.layer.paths()) {
            if (section.equals(changed.parent()) && this.reads.hasKey(changed)) {
                names.add(changed.last());
            }
        }
        return names.size() == loaded.size() && names.containsAll(loaded) ? loaded : List.copyOf(names);
    }

    /**
     * Returns the names of the sections directly below a section in the published state.
     *
     * @param section absolute path of a section
     * @return last segments in loaded order, then the sections that only inserted keys create
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> sections(@NotNull final XiniPath section) {
        final List<XiniPath> children = this.reads.childSections(section);
        final List<String> names = new ArrayList<>(children.size());
        for (final XiniPath child : children) {
            names.add(child.last());
        }
        return List.copyOf(names);
    }

    /**
     * Reports whether a key of the published state accepts a write, as the loaded files answer it.
     *
     * <p>A key that a live change removed accepts none, and so does a key that a live change inserted, because the
     * loaded files do not know it; both fail closed.
     *
     * @param key absolute key
     * @return {@code true} if the key exists in the published state and the loaded files accept a write of it
     */
    @Override
    public boolean acceptsWrite(@NotNull final XiniPath key) {
        return this.entry(key) != null && this.base.acceptsWrite(key);
    }

    /**
     * Reports whether a path names a section in the published state.
     *
     * @param path absolute path
     * @return {@code true} if a loaded section or a visible key below the path exists
     */
    @Override
    public boolean isSection(@NotNull final XiniPath path) {
        return this.reads.hasSection(path);
    }

    /**
     * Describes a key that a live change touches.
     *
     * @param path absolute path of the key
     * @param loaded its winning loaded definition, or {@code null} for an inserted key
     * @return the data entry with the live value, or {@code null} if the key has no value in the published state
     */
    @Nullable
    private Entry live(@NotNull final XiniPath path, @Nullable final Entry loaded) {
        final EntryRead read = this.reads.read(path);
        if (read.kind() != EntryRead.Kind.VALUE) {
            return read.kind() == EntryRead.Kind.COMPUTED ? loaded : null;
        }
        final XiniValue shown = read.value();
        final XiniValue value = SecretPayloads.unmask(shown);
        if (value instanceof XiniValue.Script) {
            return loaded;
        }
        final boolean secret = shown instanceof XiniValue.Secret || loaded != null && loaded.secret();
        final ResourceId file = loaded != null ? loaded.file()
                : this.reads.resource(this.reads.origin(path).file());
        return new Entry(path, file, KeyFacts.Form.DATA, secret, true, value);
    }

    /**
     * Describes the view without any value.
     *
     * @return the number of live changes
     */
    @NotNull
    @Override
    public String toString() {
        return "LiveView[changes=" + this.layer.paths().size() + ']';
    }
}
