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

import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Classifies one resolved path before a facade accessor converts its value.
 *
 * <p>The result keeps secret values masked and distinguishes a computed value from ordinary data without retaining
 * script text in its representation. A live insertion has an absolute path but no loaded entry. Instances are immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EntryRead {

    /**
     * Names the three states visible to an accessor before conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public enum Kind {
        /**
         * A data value is available.
         */
        VALUE,
        /**
         * No value is available.
         */
        ABSENT,
        /**
         * An unevaluated script value is present.
         */
        COMPUTED
    }

    /**
     * Classified state.
     */
    @NotNull
    private final Kind kind;
    /**
     * Absolute path that was read.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Resolved entry when one exists.
     */
    @Nullable
    private final ResolvedEntry entry;
    /**
     * Stored value, including a secret wrapper, when present.
     */
    @Nullable
    private final XiniValue value;
    /**
     * Whether the requested path names a section.
     */
    private final boolean section;
    /**
     * Whether the winning definition belongs to an INI-level file.
     */
    private final boolean iniLevel;
    /**
     * Whether the read is absent because a computed key evaluated to {@code None}.
     */
    private final boolean computedNone;

    /**
     * Stores a validated located read.
     *
     * @param kind classified state
     * @param path absolute path
     * @param entry resolved entry or null
     * @param value stored value or null
     * @param section section-presence flag
     * @param iniLevel defining-level flag
     * @param computedNone whether an absent read stands for {@code None} of a computed key
     * @throws NullPointerException if a required argument is null
     * @throws IllegalArgumentException if a value or entry violates the classification
     */
    private EntryRead(@NotNull final Kind kind, @NotNull final XiniPath path,
                      @Nullable final ResolvedEntry entry, @Nullable final XiniValue value,
                      final boolean section, final boolean iniLevel, final boolean computedNone) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.path = Objects.requireNonNull(path, "path");
        this.entry = entry;
        this.value = value;
        this.section = section;
        this.iniLevel = iniLevel;
        this.computedNone = computedNone;
        if ((kind == Kind.ABSENT) == (value != null)) {
            throw new IllegalArgumentException("entry-read value presence does not match " + kind);
        }
        if (entry == null && kind == Kind.COMPUTED) {
            throw new IllegalArgumentException("an in-memory insertion cannot be computed");
        }
    }

    /**
     * Creates a value result for an existing entry.
     *
     * @param entry resolved entry
     * @param value stored or synthetic empty value
     * @param section whether the path also names a section
     * @param iniLevel whether the defining file is INI-level
     * @return a new value result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static EntryRead value(@NotNull final ResolvedEntry entry, @NotNull final XiniValue value,
                                  final boolean section, final boolean iniLevel) {
        Objects.requireNonNull(entry, "entry");
        return value(entry.path(), entry, value, section, iniLevel);
    }

    /**
     * Creates a value result that may represent an in-memory insertion.
     *
     * @param path absolute path
     * @param entry resolved entry or {@code null} for an insertion
     * @param value stored value
     * @param section whether the path also names a section
     * @param iniLevel whether the defining file is INI-level
     * @return a new value result
     * @throws NullPointerException if {@code path} or {@code value} is {@code null}
     */
    @NotNull
    public static EntryRead value(@NotNull final XiniPath path, @Nullable final ResolvedEntry entry,
                                  @NotNull final XiniValue value, final boolean section, final boolean iniLevel) {
        return new EntryRead(Kind.VALUE, path, entry, Objects.requireNonNull(value, "value"), section, iniLevel,
                false);
    }

    /**
     * Creates a computed result for an existing entry.
     *
     * @param entry resolved entry
     * @param value stored script value, possibly secret
     * @param section whether the path also names a section
     * @param iniLevel whether the defining file is INI-level
     * @return a new computed result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static EntryRead computed(@NotNull final ResolvedEntry entry, @NotNull final XiniValue value,
                                     final boolean section, final boolean iniLevel) {
        Objects.requireNonNull(entry, "entry");
        return new EntryRead(Kind.COMPUTED, entry.path(), entry, Objects.requireNonNull(value, "value"), section,
                iniLevel, false);
    }

    /**
     * Creates an absent result using a loaded entry path or root for legacy unlocated probes.
     *
     * @param entry no-value XINI declaration, or null when no entry exists
     * @param section whether the path names a section
     * @param iniLevel whether an existing declaration belongs to an INI-level file
     * @return a new absent result
     */
    @NotNull
    public static EntryRead absent(@Nullable final ResolvedEntry entry, final boolean section,
                                   final boolean iniLevel) {
        final XiniPath path = entry == null ? XiniPath.root() : entry.path();
        return absent(path, entry, section, iniLevel);
    }

    /**
     * Creates an absent result at an explicit path.
     *
     * @param path absolute path
     * @param entry no-value XINI declaration, or null when no entry exists
     * @param section whether the path names a section
     * @param iniLevel whether an existing declaration belongs to an INI-level file
     * @return a new absent result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public static EntryRead absent(@NotNull final XiniPath path, @Nullable final ResolvedEntry entry,
                                   final boolean section, final boolean iniLevel) {
        return new EntryRead(Kind.ABSENT, path, entry, null, section, iniLevel, false);
    }

    /**
     * Creates the absent result of a computed key whose script evaluated to {@code None}.
     *
     * <p>The key exists in the file, so {@code hasKey} stays true; a getter reads it like a key without a value and
     * says why in a note.
     *
     * @param entry the computed entry
     * @param section whether the path also names a section
     * @param iniLevel whether the defining file is INI-level
     * @return a new absent result that remembers the evaluation
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @NotNull
    public static EntryRead none(@NotNull final ResolvedEntry entry, final boolean section, final boolean iniLevel) {
        Objects.requireNonNull(entry, "entry");
        return new EntryRead(Kind.ABSENT, entry.path(), entry, null, section, iniLevel, true);
    }

    /**
     * Returns the located state.
     *
     * @return value, absence or computed
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the absolute path that was read.
     *
     * @return immutable absolute path
     */
    @NotNull
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the resolved entry when the path has one.
     *
     * @return the entry, or {@code null}
     */
    @Nullable
    public ResolvedEntry entry() {
        return this.entry;
    }

    /**
     * Returns the loaded declaration's type constraint when one exists.
     *
     * @return declared type, or {@code null}
     */
    @Nullable
    public XiniType declaredType() {
        return this.entry == null ? null : this.entry.declaredType();
    }

    /**
     * Returns the stored or synthetic value without revealing a secret.
     *
     * @return the value
     * @throws IllegalStateException if the result is absent
     */
    @NotNull
    public XiniValue value() {
        if (this.value == null) {
            throw new IllegalStateException("an absent read has no value");
        }
        return this.value;
    }

    /**
     * Reports whether the path names a section.
     *
     * @return the section-presence flag
     */
    public boolean isSection() {
        return this.section;
    }

    /**
     * Reports whether the defining entry belongs to an INI-level file.
     *
     * @return the defining-level flag
     */
    public boolean isIniLevel() {
        return this.iniLevel;
    }

    /**
     * Reports whether the read is absent because a computed key evaluated to {@code None}.
     *
     * @return {@code true} only for a result of {@link #none}
     */
    public boolean isComputedNone() {
        return this.computedNone;
    }

    /**
     * Returns the state name without a configuration value.
     *
     * @return a value-free description
     */
    @NotNull
    @Override
    public String toString() {
        return "EntryRead[" + this.kind + ']';
    }
}
