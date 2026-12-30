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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.internal.state.SaveFiles;
import de.splatgames.aether.xini.internal.session.SourceTexts;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stores a live, thread-safe set of named in-memory files.
 *
 * <p>Names use slash-separated segments and one leading slash is ignored. Every operation is atomic. Arrays are copied
 * on input and output; a configuration keeps the bytes observed during its own load even when the set changes later.
 * Text supplied through {@link #put(String, String)} is encoded as UTF-8, while a loader's charset applies when those
 * bytes are loaded. Keep the loader at UTF-8 or use a named text source when another fallback charset is required.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeMemoryFiles :
 * final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "name = demo\n"));
 * return Xini.load(XiniSource.memory(files, "app.xini")).getString("name");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. Concurrent loads can observe different complete arrays, but never a partially written
 * array. No operation exposes stored mutable state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniMemoryFiles {

    /**
     * Current immutable arrays by normalized name.
     */
    @NotNull
    private final ConcurrentHashMap<String, byte[]> files;

    /**
     * Normalized names that configurations must not write.
     */
    @NotNull
    private final Set<String> readOnly;

    /**
     * Number of saves by normalized name.
     */
    @NotNull
    private final ConcurrentHashMap<String, Integer> writes;

    /**
     * Tells the storage of this set apart from that of every other set.
     *
     * @since 0.2.0
     */
    @NotNull
    private final String identity;

    /**
     * Creates an empty set.
     */
    private XiniMemoryFiles() {
        this.identity = UUID.randomUUID().toString();
        this.files = new ConcurrentHashMap<>();
        this.readOnly = ConcurrentHashMap.newKeySet();
        this.writes = new ConcurrentHashMap<>();
    }

    /**
     * Creates an empty in-memory file set.
     *
     * @return a new independent set
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static XiniMemoryFiles create() {
        return new XiniMemoryFiles();
    }

    /**
     * Creates a set by copying and UTF-8 encoding every supplied text.
     *
     * @param files names mapped to well-formed Java text
     * @return a new independent set
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if a name is malformed, two names normalize alike, or text is not well-formed
     * UTF-16
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniMemoryFiles of(@NotNull final Map<String, String> files) {
        Objects.requireNonNull(files, "files");
        final XiniMemoryFiles result = create();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            final String name = SourceTexts.memoryName(Objects.requireNonNull(entry.getKey(), "key"));
            final String text = Objects.requireNonNull(entry.getValue(), "value");
            SourceTexts.requireWellFormed(text, "text");
            final byte[] previous = result.files.putIfAbsent(name, text.getBytes(StandardCharsets.UTF_8));
            if (previous != null) {
                throw new IllegalArgumentException("duplicate in-memory file name: " + name);
            }
        }
        return result;
    }

    /**
     * Stores well-formed Java text encoded as UTF-8.
     *
     * @param name slash-separated memory name
     * @param text text to encode
     * @return this file set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed or text is not well-formed UTF-16
     */
    @NotNull
    @Contract("_, _ -> this")
    public XiniMemoryFiles put(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        final String normalized = SourceTexts.memoryName(name);
        SourceTexts.requireWellFormed(text, "text");
        this.files.put(normalized, text.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /**
     * Stores a copy of exact encoded bytes.
     *
     * @param name slash-separated memory name
     * @param bytes encoded bytes
     * @return this file set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @NotNull
    @Contract("_, _ -> this")
    public XiniMemoryFiles putBytes(@NotNull final String name, @NotNull final byte[] bytes) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        final String normalized = SourceTexts.memoryName(name);
        this.files.put(normalized, bytes.clone());
        return this;
    }

    /**
     * Deletes one named file when present.
     *
     * @param name slash-separated memory name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    public void delete(@NotNull final String name) {
        this.files.remove(SourceTexts.memoryName(Objects.requireNonNull(name, "name")));
    }

    /**
     * Decodes current bytes as UTF-8 with replacement for malformed sequences.
     *
     * <p>A byte-order mark remains as U+FEFF.
     *
     * @param name slash-separated memory name
     * @return decoded text, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @Nullable
    @Contract(pure = true)
    public String text(@NotNull final String name) {
        final byte[] stored = this.files.get(SourceTexts.memoryName(Objects.requireNonNull(name, "name")));
        return stored == null ? null : new String(stored, StandardCharsets.UTF_8);
    }

    /**
     * Returns a copy of current encoded bytes.
     *
     * @param name slash-separated memory name
     * @return a fresh array, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @Nullable
    @Contract(pure = true)
    public byte[] bytes(@NotNull final String name) {
        final byte[] stored = this.files.get(SourceTexts.memoryName(Objects.requireNonNull(name, "name")));
        return stored == null ? null : stored.clone();
    }

    /**
     * Selects whether configurations may write one named file.
     *
     * <p>Every file is writable by default. A configuration loaded from a file that is not writable refuses changes to
     * its keys, and a save with such changes fails. The mark belongs to the name: it may be set before the file exists
     * and stays when the file is replaced or deleted. {@link #put(String, String)},
     * {@link #putBytes(String, byte[])} and {@link #delete(String)} are not affected.
     *
     * @param name slash-separated memory name
     * @param writable whether a configuration may write the file
     * @return this file set
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @NotNull
    @Contract("_, _ -> this")
    public XiniMemoryFiles writable(@NotNull final String name, final boolean writable) {
        final String normalized = SourceTexts.memoryName(Objects.requireNonNull(name, "name"));
        if (writable) {
            this.readOnly.remove(normalized);
        } else {
            this.readOnly.add(normalized);
        }
        return this;
    }

    /**
     * Returns how often a configuration wrote one named file.
     *
     * <p>Only completed saves count, never {@link #put(String, String)} or {@link #putBytes(String, byte[])}. The count
     * stays when the file is replaced or deleted.
     *
     * @param name slash-separated memory name
     * @return number of saves, zero for a file that was never saved
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is malformed
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int writeCount(@NotNull final String name) {
        return this.writes.getOrDefault(SourceTexts.memoryName(Objects.requireNonNull(name, "name")), 0);
    }

    /**
     * Returns the place to which configurations save one file.
     *
     * @param name already normalized name
     * @return live view of the named file
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    SaveFiles.Slot slot(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return new SaveFiles.Slot() {

            @NotNull
            @Override
            public String storage() {
                return XiniMemoryFiles.this.identity + '-'
                        + HexFormat.of().formatHex(name.getBytes(StandardCharsets.UTF_8));
            }

            /**
             * Returns the bytes stored now.
             *
             * @return stored bytes, or null for a missing file
             */
            @Override
            public byte @Nullable [] read() {
                return XiniMemoryFiles.this.storedBytes(name);
            }

            /**
             * Reports whether the name may be written.
             *
             * @return whether no mark forbids it
             */
            @Override
            public boolean isWritable() {
                return !XiniMemoryFiles.this.readOnly.contains(name);
            }

            /**
             * Replaces the file and counts the save.
             *
             * @param bytes new content, not retained by the caller
             * @throws NullPointerException if {@code bytes} is {@code null}
             */
            @Override
            public void write(@NotNull final byte[] bytes) {
                XiniMemoryFiles.this.files.put(name, Objects.requireNonNull(bytes, "bytes"));
                XiniMemoryFiles.this.writes.merge(name, 1, Integer::sum);
            }
        };
    }

    /**
     * Returns the current immutable stored array to a synchronous model resolver.
     *
     * @param name already normalized name
     * @return the stored array itself, or null
     * @throws NullPointerException if {@code name} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public byte @Nullable [] stored(@NotNull final String name) {
        return this.storedBytes(name);
    }

    /**
     * Returns the current immutable stored array to a synchronous model resolver.
     *
     * @param name already normalized name
     * @return the stored array itself, or null
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    byte @Nullable [] storedBytes(@NotNull final String name) {
        return this.files.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns only the current file count.
     *
     * @return a non-secret count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniMemoryFiles[" + this.files.size() + " files]";
    }
}
