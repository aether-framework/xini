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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Describes one state of a configuration as data, so that an executor in another process can rebuild it.
 *
 * <p>An image holds the files of the load in load order, the root last (the order of the source graph: an included
 * file before the file that includes it), with their texts and effective script modes; the live values that differ
 * from those files and the keys a live change removed; the quantity types the files declare; the computed keys of the
 * state; the declared type of each key; and the loader settings that decide what the files mean, as named text the
 * runtime does not read. A remote executor loads the files, makes the changes and the removals part of the loaded
 * state, and answers against the result; the host validates every answer against the declared types and computed
 * keys of the same image.
 *
 * <p>A program hands out the image of its state through {@link ScriptProgram#image()}. One state has one image, so
 * an executor may cache answers per image and compare images by identity: equality is identity.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The computed keys and the removed keys are in path order. The changes keep the order they were given in,
 *   because the listings of a section name keys the files do not define in that order. The value of a secret key is
 *   wrapped in {@link XiniValue.Secret}; no change holds a script value.</li>
 *   <li>The declared types are asked lazily; the function is called at most once per key and its answer is kept.</li>
 *   <li>{@link #toString()} names counts only, never a path, a text or a value.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe, provided the function of declared types is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ImageFile
 * @see ScriptProgram#image()
 */
@ApiStatus.Experimental
public final class StateImage {

    /**
     * Files of the load in load order, the root last.
     */
    @NotNull
    private final @Unmodifiable List<ImageFile> files;

    /**
     * Live values that differ from the files, in the order of the changes.
     */
    @NotNull
    private final @Unmodifiable SequencedMap<XiniPath, XiniValue> changes;

    /**
     * Keys a live change removed, in path order.
     */
    @NotNull
    private final @Unmodifiable Set<XiniPath> removed;

    /**
     * Quantity types declared by the files, in load order.
     */
    @NotNull
    private final @Unmodifiable List<QuantityTypes> quantityTypes;

    /**
     * Every computed key of the state, in path order.
     */
    @NotNull
    private final @Unmodifiable Set<XiniPath> computedKeys;

    /**
     * Answers the declared type of a key, or {@code null} for an undeclared key.
     */
    @NotNull
    private final Function<XiniPath, XiniType> declaredTypes;

    /**
     * Loader settings that decide what the files mean, by name, in name order.
     */
    @NotNull
    private final @Unmodifiable SequencedMap<String, String> settings;

    /**
     * Declared types asked so far; a key without a declaration maps to {@link #UNDECLARED}.
     */
    @NotNull
    private final Map<XiniPath, Object> asked = Collections.synchronizedMap(new TreeMap<>());

    /**
     * Marks a key whose declared type was asked and is absent.
     */
    @NotNull
    private static final Object UNDECLARED = new Object();

    /**
     * Stores validated copies.
     *
     * @param files files in load order
     * @param changes changes in their own order
     * @param removed removed keys in path order
     * @param quantityTypes quantity types in load order
     * @param computedKeys computed keys in path order
     * @param declaredTypes declared types of keys
     * @param settings loader settings in name order
     */
    private StateImage(@NotNull final List<ImageFile> files, @NotNull final SequencedMap<XiniPath, XiniValue> changes,
                       @NotNull final Set<XiniPath> removed,
                       @NotNull final List<QuantityTypes> quantityTypes, @NotNull final Set<XiniPath> computedKeys,
                       @NotNull final Function<XiniPath, XiniType> declaredTypes,
                       @NotNull final SequencedMap<String, String> settings) {
        this.files = files;
        this.changes = changes;
        this.removed = removed;
        this.quantityTypes = quantityTypes;
        this.computedKeys = computedKeys;
        this.declaredTypes = declaredTypes;
        this.settings = settings;
    }

    /**
     * Creates the image of one state without loader settings.
     *
     * @param files files of the load in load order, root last, each resource once
     * @param changes live values that differ from the files, in the order of the changes, secret ones wrapped
     * @param quantityTypes quantity types the files declare, in load order
     * @param computedKeys computed keys of the state
     * @param declaredTypes answers the declared type of a key, {@code null} for an undeclared key
     * @return a new image whose {@link #settings()} are empty
     * @throws NullPointerException if an argument, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if a resource occurs twice, a change names the root or holds a script value, or
     *                                  a computed key is the root
     */
    @NotNull
    @Contract("_, _, _, _, _ -> new")
    public static StateImage of(@NotNull final List<ImageFile> files, @NotNull final Map<XiniPath, XiniValue> changes,
                                @NotNull final List<QuantityTypes> quantityTypes,
                                @NotNull final Set<XiniPath> computedKeys,
                                @NotNull final Function<XiniPath, XiniType> declaredTypes) {
        return of(files, changes, quantityTypes, computedKeys, declaredTypes, Map.of());
    }

    /**
     * Creates the image of one state.
     *
     * @param files files of the load in load order, root last, each resource once
     * @param changes live values that differ from the files, in the order of the changes, secret ones wrapped
     * @param quantityTypes quantity types the files declare, in load order
     * @param computedKeys computed keys of the state
     * @param declaredTypes answers the declared type of a key, {@code null} for an undeclared key
     * @param settings loader settings that decide what the files mean, by name; the runtime does not read them
     * @return a new image without removed keys
     * @throws NullPointerException if an argument, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if a resource occurs twice, a change names the root or holds a script value, or
     *                                  a computed key is the root
     */
    @NotNull
    @Contract("_, _, _, _, _, _ -> new")
    public static StateImage of(@NotNull final List<ImageFile> files, @NotNull final Map<XiniPath, XiniValue> changes,
                                @NotNull final List<QuantityTypes> quantityTypes,
                                @NotNull final Set<XiniPath> computedKeys,
                                @NotNull final Function<XiniPath, XiniType> declaredTypes,
                                @NotNull final Map<String, String> settings) {
        return of(files, changes, Set.of(), quantityTypes, computedKeys, declaredTypes, settings);
    }

    /**
     * Creates the image of one state.
     *
     * @param files files of the load in load order, root last, each resource once
     * @param changes live values that differ from the files, in the order of the changes, secret ones wrapped
     * @param removed keys a live change removed; a key is never both changed and removed
     * @param quantityTypes quantity types the files declare, in load order
     * @param computedKeys computed keys of the state
     * @param declaredTypes answers the declared type of a key, {@code null} for an undeclared key
     * @param settings loader settings that decide what the files mean, by name; the runtime does not read them
     * @return a new image
     * @throws NullPointerException if an argument, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if a resource occurs twice, a change or a removal names the root, a change
     *                                  holds a script value, a key is both changed and removed, or a computed key is
     *                                  the root
     */
    @NotNull
    @Contract("_, _, _, _, _, _, _ -> new")
    public static StateImage of(@NotNull final List<ImageFile> files, @NotNull final Map<XiniPath, XiniValue> changes,
                                @NotNull final Set<XiniPath> removed,
                                @NotNull final List<QuantityTypes> quantityTypes,
                                @NotNull final Set<XiniPath> computedKeys,
                                @NotNull final Function<XiniPath, XiniType> declaredTypes,
                                @NotNull final Map<String, String> settings) {
        Objects.requireNonNull(removed, "removed");
        final TreeSet<XiniPath> removedCopy = new TreeSet<>();
        for (final XiniPath key : removed) {
            if (Objects.requireNonNull(key, "removed key").isRoot()) {
                throw new IllegalArgumentException("a removal never names the root");
            }
            removedCopy.add(key);
        }
        Objects.requireNonNull(settings, "settings");
        final TreeMap<String, String> settingCopy = new TreeMap<>();
        for (final Map.Entry<String, String> setting : settings.entrySet()) {
            settingCopy.put(Objects.requireNonNull(setting.getKey(), "setting name"),
                    Objects.requireNonNull(setting.getValue(), "setting value"));
        }
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(quantityTypes, "quantityTypes");
        Objects.requireNonNull(computedKeys, "computedKeys");
        Objects.requireNonNull(declaredTypes, "declaredTypes");
        final List<ImageFile> fileCopy = List.copyOf(files);
        final Set<Object> resources = new HashSet<>(fileCopy.size());
        for (final ImageFile file : fileCopy) {
            if (!resources.add(file.resource())) {
                throw new IllegalArgumentException("a file occurs twice in a state image");
            }
        }
        final LinkedHashMap<XiniPath, XiniValue> changeCopy = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, XiniValue> change : changes.entrySet()) {
            final XiniPath path = Objects.requireNonNull(change.getKey(), "change path");
            final XiniValue value = Objects.requireNonNull(change.getValue(), "change value");
            if (path.isRoot()) {
                throw new IllegalArgumentException("a change never names the root");
            }
            if (SecretPayloads.unmask(value) instanceof XiniValue.Script) {
                throw new IllegalArgumentException("a change holds a data value");
            }
            if (removedCopy.contains(path)) {
                throw new IllegalArgumentException("a key is never both changed and removed");
            }
            changeCopy.put(path, value);
        }
        final TreeSet<XiniPath> computedCopy = new TreeSet<>();
        for (final XiniPath key : computedKeys) {
            if (Objects.requireNonNull(key, "computed key").isRoot()) {
                throw new IllegalArgumentException("a computed key is never the root");
            }
            computedCopy.add(key);
        }
        return new StateImage(fileCopy, Collections.unmodifiableSequencedMap(changeCopy),
                Collections.unmodifiableSequencedSet(new LinkedHashSet<>(removedCopy)),
                List.copyOf(quantityTypes), Collections.unmodifiableSequencedSet(new LinkedHashSet<>(computedCopy)),
                declaredTypes, Collections.unmodifiableSequencedMap(settingCopy));
    }

    /**
     * Returns the files of the load.
     *
     * @return immutable files in load order, the root last
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ImageFile> files() {
        return this.files;
    }

    /**
     * Returns the live values that differ from the files.
     *
     * @return immutable changes in the order they were made; the value of a secret key is wrapped
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<XiniPath, XiniValue> changes() {
        return this.changes;
    }

    /**
     * Returns the keys a live change removed.
     *
     * <p>A remote executor removes them from its own load of the files before it answers, so that a script reads them
     * as absent, as it does in the host.
     *
     * @return immutable keys in path order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<XiniPath> removed() {
        return this.removed;
    }

    /**
     * Returns the quantity types the files declare.
     *
     * @return immutable quantity types in load order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<QuantityTypes> quantityTypes() {
        return this.quantityTypes;
    }

    /**
     * Returns every computed key of the state.
     *
     * @return immutable keys in path order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<XiniPath> computedKeys() {
        return this.computedKeys;
    }

    /**
     * Returns the loader settings that decide what the files mean.
     *
     * <p>The facade writes them and reads them back in another process; their names and texts are not a public format.
     *
     * @return immutable settings by name, in name order; empty when the image was made without them
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<String, String> settings() {
        return this.settings;
    }

    /**
     * Returns the declared type of a key.
     *
     * @param key absolute path of a key
     * @return the type its declaration names, or {@code null} if the key has no declared type
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    public XiniType declaredType(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        final Object known = this.asked.get(key);
        if (known != null) {
            return known == UNDECLARED ? null : (XiniType) known;
        }
        final XiniType type = this.declaredTypes.apply(key);
        this.asked.put(key, type == null ? UNDECLARED : type);
        return type;
    }

    /**
     * Names the counts of files, changes and computed keys only.
     *
     * @return for example {@code StateImage[files=2, changes=1, computed=7]}
     */
    @NotNull
    @Override
    public String toString() {
        return "StateImage[files=" + this.files.size() + ", changes=" + this.changes.size() + ", computed="
                + this.computedKeys.size() + ']';
    }
}
