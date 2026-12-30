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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.script.ComputedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Classifies and shapes the entries listed below one section path.
 *
 * <p>The listing retains first-definition order, excludes declarations that getters treat as absent, and never
 * evaluates a script itself. A caller that converts values first replaces every computed read whose scripts run with
 * the read of its result through {@link #withReads(List)}. Flat and tree maps use insertion-ordered unmodifiable
 * maps. Secret values remain masked model values.
 * Instances are immutable and thread-safe after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SectionListing {

    /**
     * Reserved tree key that stores the value of a path which is also a section.
     */
    public static final String VALUE_KEY = "$value";

    /**
     * Reserved tree key that wraps an inline-table value.
     *
     * <p>The wrapper distinguishes a map-valued leaf from a structural section map. Path segments with this decoded
     * name render quoted, so they remain distinct from this unquoted marker.
     */
    public static final String MAP_VALUE_KEY = "$map";

    /**
     * Listed value and computed reads in first-definition order.
     */
    @NotNull
    private final @Unmodifiable List<EntryRead> reads;

    /**
     * Paths relative to the listed section, parallel to {@link #reads}.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> relativePaths;

    /**
     * Absolute computed paths that cannot expose a value in their effective mode.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> denied;

    /**
     * Whether a listed computed read still waits for its evaluation.
     */
    private final boolean pending;

    /**
     * Whether a computed read converts to its script text as a string rather than to its value.
     *
     * @since 0.2.0
     */
    private final boolean sources;

    /**
     * Whether the load declares something secret, which a script that was not analysed may read.
     *
     * @since 0.2.0
     */
    private final boolean secretsWritten;

    /**
     * Stores one complete classified listing.
     *
     * @param reads listed reads
     * @param relativePaths relative paths parallel to the reads
     * @param denied denied absolute paths
     * @param pending whether a listed computed read still waits for its evaluation
     * @param sources whether a computed read converts to its script text as a string
     * @param secretsWritten whether the load declares something secret
     */
    private SectionListing(@NotNull final List<EntryRead> reads,
                           @NotNull final List<XiniPath> relativePaths,
                           @NotNull final List<XiniPath> denied, final boolean pending, final boolean sources,
                           final boolean secretsWritten) {
        this.reads = List.copyOf(reads);
        this.relativePaths = List.copyOf(relativePaths);
        this.denied = List.copyOf(denied);
        this.pending = pending;
        this.sources = sources;
        this.secretsWritten = secretsWritten;
    }

    /**
     * Builds the listing below an absolute section path.
     *
     * <p>Loaded entries retain snapshot order. Visible in-memory insertions follow in first-change order.
     *
     * @param state published state to list
     * @param base absolute section path
     * @return a new immutable listing
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static SectionListing of(@NotNull final PublishedState state, @NotNull final XiniPath base) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        final List<EntryRead> entries = state.entriesBelow(base);
        final List<EntryRead> reads = new ArrayList<>(entries.size());
        final List<XiniPath> relativePaths = new ArrayList<>(entries.size());
        final List<XiniPath> denied = new ArrayList<>();
        boolean pending = false;
        for (final EntryRead read : entries) {
            if (read.kind() == EntryRead.Kind.ABSENT) {
                continue;
            }
            final XiniPath relative = Objects.requireNonNull(read.path().relativeTo(base), "relative path");
            if (relative.isRoot()) {
                continue;
            }
            reads.add(read);
            relativePaths.add(relative);
            if (ComputedReads.evaluates(state, read)) {
                pending = true;
            } else if (read.kind() == EntryRead.Kind.COMPUTED && Objects.requireNonNull(read.entry(),
                    "computed entry").origin().file().scriptMode() != ScriptMode.TEXT) {
                denied.add(read.path());
            }
        }
        return new SectionListing(reads, relativePaths, denied, pending, false, false);
    }

    /**
     * Returns this listing with its reads replaced by the reads a caller evaluated.
     *
     * <p>The replacement for each listed read is the read itself or the read of its evaluated result. A replacement
     * that is absent stands for a computed key whose result is {@code None}; it is left out together with its path,
     * as a key without a value is. The returned listing has no computed read that waits for evaluation, so its values
     * can be converted.
     *
     * @param replacements one read per listed read, in listing order
     * @return a new listing over the replacements
     * @throws NullPointerException if {@code replacements} or an element is {@code null}
     * @throws IllegalArgumentException if the number of replacements differs from the number of listed reads
     */
    @NotNull
    public SectionListing withReads(@NotNull final List<EntryRead> replacements) {
        Objects.requireNonNull(replacements, "replacements");
        if (replacements.size() != this.reads.size()) {
            throw new IllegalArgumentException("one replacement per listed read is required");
        }
        final List<EntryRead> kept = new ArrayList<>(replacements.size());
        final List<XiniPath> paths = new ArrayList<>(replacements.size());
        for (int index = 0; index < replacements.size(); index++) {
            final EntryRead replacement = Objects.requireNonNull(replacements.get(index), "replacement");
            if (replacement.kind() != EntryRead.Kind.ABSENT) {
                kept.add(replacement);
                paths.add(this.relativePaths.get(index));
            }
        }
        return new SectionListing(kept, paths, this.denied, false, false, false);
    }

    /**
     * Returns this listing without its computed reads, so that it converts without evaluating or denying anything.
     *
     * <p>A section that only computed keys made exist drops out of the tree with them: the tree is built from the
     * kept paths alone.
     *
     * @return a new listing over the reads that are not computed
     * @since 0.2.0
     */
    @NotNull
    public SectionListing withoutComputed() {
        final List<EntryRead> kept = new ArrayList<>(this.reads.size());
        final List<XiniPath> paths = new ArrayList<>(this.reads.size());
        for (int index = 0; index < this.reads.size(); index++) {
            if (this.reads.get(index).kind() != EntryRead.Kind.COMPUTED) {
                kept.add(this.reads.get(index));
                paths.add(this.relativePaths.get(index));
            }
        }
        return new SectionListing(kept, paths, List.of(), false, false, false);
    }

    /**
     * Returns this listing with every computed read shown as its script text instead of its value.
     *
     * <p>Nothing is evaluated. The script of a computed read becomes a {@code String} written as in the file,
     * {@code ${ ... }}; a secret computed read stays its masked value, because its script is as secret as its result.
     * A script that reads a secret is secret as well. A file whose scripts run is refused at load unless such a key
     * is declared {@code secret}; a file under script mode {@code text} is not analysed, so each of its scripts
     * becomes a masked value once the load declares anything secret.
     *
     * @param secretsWritten whether a file of the load writes {@code secret}
     * @return a new listing that converts computed reads to their script text
     * @throws IllegalStateException if {@link #denied()} is non-empty: script mode {@code deny} keeps no script text
     * @since 0.2.0
     */
    @NotNull
    public SectionListing withSources(final boolean secretsWritten) {
        if (!this.denied.isEmpty()) {
            throw new IllegalStateException("computed keys under script mode deny keep no script text");
        }
        return new SectionListing(this.reads, this.relativePaths, List.of(), false, true, secretsWritten);
    }

    /**
     * Reports whether the section has at least one entry that a getter can address.
     *
     * <p>The walk stops at the first value or computed entry and allocates no listing collections.
     *
     * @param state published state to inspect
     * @param base absolute section path
     * @return whether one listed entry exists strictly below {@code base}
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean hasListedEntry(@NotNull final PublishedState state, @NotNull final XiniPath base) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        for (final EntryRead read : state.entriesBelow(base)) {
            if (read.kind() != EntryRead.Kind.ABSENT) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the listed classified reads.
     *
     * @return the same immutable list in first-definition order
     */
    @NotNull
    public @Unmodifiable List<EntryRead> reads() {
        return this.reads;
    }

    /**
     * Returns listed paths relative to the section.
     *
     * @return the same immutable list parallel to {@link #reads()}
     */
    @NotNull
    public @Unmodifiable List<XiniPath> relativePaths() {
        return this.relativePaths;
    }

    /**
     * Returns canonical relative key spellings.
     *
     * @param own whether to retain only one-segment paths
     * @return immutable key spellings in listing order
     */
    @NotNull
    public @Unmodifiable List<String> keys(final boolean own) {
        final List<String> result = new ArrayList<>(this.relativePaths.size());
        for (final XiniPath relative : this.relativePaths) {
            if (!own || relative.length() == 1) {
                result.add(relative.toString());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns computed paths whose defining file neither is in effective text mode nor runs its scripts.
     *
     * @return the same immutable absolute-path list in listing order
     */
    @NotNull
    public @Unmodifiable List<XiniPath> denied() {
        return this.denied;
    }

    /**
     * Converts listed values to a flat insertion-ordered map.
     *
     * @return an unmodifiable map keyed by canonical relative paths
     * @throws IllegalStateException if {@link #denied()} is non-empty or a computed read waits for its evaluation
     */
    @NotNull
    public @Unmodifiable Map<String, Object> flatMap() {
        this.requireReadable();
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < this.reads.size(); index++) {
            result.put(this.relativePaths.get(index).toString(), this.plainValue(this.reads.get(index)));
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Converts listed values to nested insertion-ordered maps.
     *
     * <p>A path that is both a value and a prefix stores its value under {@link #VALUE_KEY}, before its child keys. A
     * map-valued leaf is wrapped under {@link #MAP_VALUE_KEY}, keeping it distinct from a structural child map.
     * The walk is iterative and bounded by the sum of listed path depths.
     *
     * @return an unmodifiable nested map keyed by canonical segment spellings
     * @throws IllegalStateException if {@link #denied()} is non-empty or a computed read waits for its evaluation
     */
    @NotNull
    public @Unmodifiable Map<String, Object> treeMap() {
        this.requireReadable();
        final Node root = new Node();
        for (int index = 0; index < this.reads.size(); index++) {
            final XiniPath relative = this.relativePaths.get(index);
            final Object value = treeValue(this.plainValue(this.reads.get(index)));
            Node node = root;
            for (int segment = 0; segment < relative.length() - 1; segment++) {
                final String key = segmentKey(relative.segments().get(segment));
                node = child(node, key);
            }
            final String key = segmentKey(relative.last());
            final Node child = node.children.get(key);
            if (child == null) {
                node.content.put(key, value);
            } else {
                child.content.putFirst(VALUE_KEY, value);
            }
        }
        return root.view;
    }

    /**
     * Rejects map conversion when at least one computed key has no visible value.
     *
     * @throws IllegalStateException if a denied path is present or a computed read waits for its evaluation
     */
    private void requireReadable() {
        if (!this.denied.isEmpty()) {
            throw new IllegalStateException("computed keys outside text mode have no listing value");
        }
        if (this.pending) {
            throw new IllegalStateException("computed keys whose scripts run are converted after their evaluation");
        }
    }

    /**
     * Converts one listed read without revealing a secret or executing a script.
     *
     * <p>An undeclared INI-level value stays the text the file holds, as the export shows it: an INI file maps
     * every section and key to a string, so a listing does not classify it as a number or a flag.
     *
     * <p>A computed read is its script text object, or under {@link #withSources(boolean)} its script written as in
     * the file; a secret computed read stays masked either way, and so does a script that may read a secret.
     *
     * @param read value or text-mode computed read
     * @return immutable Java carrier, masked secret, script text object or script string
     * @throws IllegalStateException if the read is absent
     */
    @NotNull
    private Object plainValue(@NotNull final EntryRead read) {
        return switch (read.kind()) {
            case VALUE -> read.isIniLevel() && read.declaredType() == null
                    ? read.value().toJava() : TypedReads.value(read).toJava();
            case COMPUTED -> {
                final XiniValue value = read.value();
                if (value instanceof XiniValue.Secret) {
                    yield value;
                }
                if (this.sources && this.secretsWritten && Objects.requireNonNull(read.entry(), "computed entry")
                        .origin().file().scriptMode() != ScriptMode.ALLOW) {
                    yield XiniValue.secret(value);
                }
                final ScriptText script = ((XiniValue.Script) value).script();
                yield this.sources ? "${" + script.source() + "}" : script;
            }
            case ABSENT -> throw new IllegalStateException("an absent entry cannot be listed");
        };
    }

    /**
     * Wraps an inline-table leaf so it cannot be mistaken for a structural section map.
     *
     * <p>Only a direct map value needs the wrapper: lists, scalars and model values already have a distinct carrier.
     * The stored map is the same immutable map that {@link #flatMap()} exposes for the corresponding key.
     *
     * @param value plain listing value
     * @return the value, or an immutable single-marker map for an inline-table value
     */
    @NotNull
    private static Object treeValue(@NotNull final Object value) {
        if (value instanceof Map<?, ?>) {
            return Collections.singletonMap(MAP_VALUE_KEY, value);
        }
        return value;
    }

    /**
     * Returns or creates one structural child node, preserving an existing leaf as its first value.
     *
     * @param parent mutable parent node
     * @param key canonical segment spelling
     * @return existing or new child node
     */
    @NotNull
    private static Node child(@NotNull final Node parent, @NotNull final String key) {
        final Node existing = parent.children.get(key);
        if (existing != null) {
            return existing;
        }
        final Node created = new Node();
        if (parent.content.containsKey(key)) {
            created.content.putFirst(VALUE_KEY, parent.content.get(key));
        }
        parent.children.put(key, created);
        parent.content.put(key, created.view);
        return created;
    }

    /**
     * Renders one literal segment as a canonical one-segment path.
     *
     * @param segment decoded segment name
     * @return canonical segment spelling
     */
    @NotNull
    private static String segmentKey(@NotNull final String segment) {
        return XiniPath.of(segment).toString();
    }

    /**
     * Returns a bounded count-only description.
     *
     * @return listed key count without paths or values
     */
    @NotNull
    @Override
    public String toString() {
        return "SectionListing[" + this.reads.size() + " keys]";
    }

    /**
     * Holds one mutable tree node while the iterative builder wires unmodifiable live views into its parent.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Ordered values and child-map views exposed for this node.
         */
        @NotNull
        private final LinkedHashMap<String, Object> content = new LinkedHashMap<>();

        /**
         * Structural children used to distinguish nested maps from map-valued leaves.
         */
        @NotNull
        private final LinkedHashMap<String, Node> children = new LinkedHashMap<>();

        /**
         * Unmodifiable live view inserted into the parent as soon as the node is created.
         */
        @NotNull
        private final @Unmodifiable Map<String, Object> view = Collections.unmodifiableMap(this.content);
    }
}
