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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Map-backed configuration view of one file, {@code app.xini}, built key by key; every change returns a new view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapView implements ConfigurationView {

    /**
     * File of every entry.
     */
    @NotNull
    static final ResourceId FILE = ResourceId.virtual("app.xini");

    /**
     * Entries by path, in the order they were added.
     */
    @NotNull
    private final Map<XiniPath, Entry> entries;

    /**
     * Keys whose file cannot be written, owned by the view.
     */
    @NotNull
    private final Set<XiniPath> unwritable;

    /**
     * Creates an empty view.
     */
    MapView() {
        this(new LinkedHashMap<>(), new HashSet<>());
    }

    /**
     * Creates a view of entries.
     *
     * @param entries entries, owned by the view
     * @param unwritable keys that refuse a write, owned by the view
     */
    private MapView(@NotNull final Map<XiniPath, Entry> entries, @NotNull final Set<XiniPath> unwritable) {
        this.entries = entries;
        this.unwritable = unwritable;
    }

    /**
     * Returns a view in which a key refuses a write, as a key of a file that cannot be written does.
     *
     * @param name dotted path
     * @return the new view
     */
    @NotNull
    MapView unwritable(@NotNull final String name) {
        final Set<XiniPath> copy = new HashSet<>(this.unwritable);
        copy.add(XiniPath.parse(name));
        return new MapView(this.entries, copy);
    }

    /**
     * Returns a view with a data key.
     *
     * @param name dotted path
     * @param value value
     * @return the new view
     */
    @NotNull
    MapView data(@NotNull final String name, @Nullable final XiniValue value) {
        return this.with(name, KeyFacts.Form.DATA, false, true, value);
    }

    /**
     * Returns a view with a data key defined in a given file, as a key of a loaded program is.
     *
     * @param name dotted path
     * @param value value
     * @param file the defining file
     * @return the new view
     */
    @NotNull
    MapView data(@NotNull final String name, @NotNull final XiniValue value, @NotNull final ResourceId file) {
        final Map<XiniPath, Entry> copy = new LinkedHashMap<>(this.entries);
        final XiniPath path = XiniPath.parse(name);
        copy.put(path, new Entry(path, file, KeyFacts.Form.DATA, false, true, value));
        return new MapView(copy, this.unwritable);
    }

    /**
     * Returns a view with a secret data key.
     *
     * @param name dotted path
     * @param value value
     * @return the new view
     */
    @NotNull
    MapView secretData(@NotNull final String name, @NotNull final XiniValue value) {
        return this.with(name, KeyFacts.Form.DATA, true, true, value);
    }

    /**
     * Returns a view with a computed key.
     *
     * @param name dotted path
     * @return the new view
     */
    @NotNull
    MapView computed(@NotNull final String name) {
        return this.with(name, KeyFacts.Form.COMPUTED, false, true, null);
    }

    /**
     * Returns a view with a secret computed key.
     *
     * @param name dotted path
     * @return the new view
     */
    @NotNull
    MapView secretComputed(@NotNull final String name) {
        return this.with(name, KeyFacts.Form.COMPUTED, true, true, null);
    }

    /**
     * Returns a view with a computed key of a file whose scripts do not run.
     *
     * @param name dotted path
     * @return the new view
     */
    @NotNull
    MapView denied(@NotNull final String name) {
        return this.with(name, KeyFacts.Form.COMPUTED, false, false, null);
    }

    /**
     * Returns a view without a key.
     *
     * @param name dotted path
     * @return the new view
     */
    @NotNull
    MapView without(@NotNull final String name) {
        final Map<XiniPath, Entry> copy = new LinkedHashMap<>(this.entries);
        copy.remove(XiniPath.parse(name));
        return new MapView(copy, this.unwritable);
    }

    /**
     * Returns a view with one entry added or replaced.
     *
     * @param name dotted path
     * @param form form
     * @param secret whether the key is secret
     * @param runs whether scripts of its file run
     * @param value data value, or {@code null}
     * @return the new view
     */
    @NotNull
    private MapView with(@NotNull final String name, @NotNull final KeyFacts.Form form, final boolean secret,
                         final boolean runs, @Nullable final XiniValue value) {
        final Map<XiniPath, Entry> copy = new LinkedHashMap<>(this.entries);
        final XiniPath path = XiniPath.parse(name);
        copy.put(path, new Entry(path, FILE, form, secret, runs, value));
        return new MapView(copy, this.unwritable);
    }

    /**
     * Returns the entry of a path.
     *
     * @param path path
     * @return the entry, or {@code null}
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path) {
        return this.entries.get(path);
    }

    /**
     * Returns the entry of a path if it belongs to the file.
     *
     * @param path path
     * @param definingFile file
     * @return the entry, or {@code null}
     */
    @Nullable
    @Override
    public Entry entry(@NotNull final XiniPath path, @NotNull final ResourceId definingFile) {
        final Entry entry = this.entries.get(path);
        return entry != null && entry.file().equals(definingFile) ? entry : null;
    }

    /**
     * Returns the last segments of the keys directly in a section.
     *
     * @param section section path
     * @return names in insertion order
     */
    @NotNull
    @Override
    public List<String> keys(@NotNull final XiniPath section) {
        final List<String> names = new ArrayList<>();
        for (final XiniPath path : this.entries.keySet()) {
            if (path.parent().equals(section)) {
                names.add(path.last());
            }
        }
        return List.copyOf(names);
    }

    /**
     * Returns the last segments of the sections directly below a section.
     *
     * @param section section path
     * @return names in insertion order
     */
    @NotNull
    @Override
    public List<String> sections(@NotNull final XiniPath section) {
        final List<String> names = new ArrayList<>();
        for (final XiniPath path : this.entries.keySet()) {
            final XiniPath parent = path.parent();
            if (!parent.isRoot() && parent.parent().equals(section) && !names.contains(parent.last())) {
                names.add(parent.last());
            }
        }
        return List.copyOf(names);
    }

    /**
     * Accepts a write of every key the map holds that was not made {@linkplain #unwritable(String) unwritable}.
     *
     * @param key absolute key
     * @return {@code true} if the map holds the key and it accepts a write
     */
    @Override
    public boolean acceptsWrite(@NotNull final XiniPath key) {
        return this.entries.containsKey(key) && !this.unwritable.contains(key);
    }

    /**
     * Reports whether a key lies below the path.
     *
     * @param path path
     * @return {@code true} if one does
     */
    @Override
    public boolean isSection(@NotNull final XiniPath path) {
        for (final XiniPath key : this.entries.keySet()) {
            if (!key.equals(path) && key.startsWith(path)) {
                return true;
            }
        }
        return false;
    }
}
