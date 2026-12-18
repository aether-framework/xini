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
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Applies the presence and string-view rules to one resolved model snapshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SnapshotReads {

    /**
     * Prevents construction of the static read utility.
     *
     * @throws AssertionError always
     */
    private SnapshotReads() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a path is an entry or an existing section.
     *
     * @param snapshot snapshot to read
     * @param path parsed absolute path
     * @return whether either shape exists
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean has(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(path, "path");
        return snapshot.contains(path) || snapshot.hasSection(path);
    }

    /**
     * Reports whether a path is an entry with a value.
     *
     * @param snapshot snapshot to read
     * @param path parsed absolute path
     * @return whether a valued entry exists
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean hasKey(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(path, "path");
        final ResolvedEntry entry = snapshot.find(path);
        return entry != null && entry.value() != null;
    }

    /**
     * Reports whether a path denotes an existing section.
     *
     * @param snapshot snapshot to read
     * @param path parsed absolute path
     * @return whether the section exists
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean hasSection(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        Objects.requireNonNull(snapshot, "snapshot");
        return snapshot.hasSection(Objects.requireNonNull(path, "path"));
    }

    /**
     * Locates one entry and applies the level-specific no-value rule.
     *
     * <p>An INI-level key without an equals sign supplies an empty string. A XINI-level declaration without a value is
     * absent. Script values are identified without evaluating or revealing them.
     *
     * @param snapshot snapshot to read
     * @param path parsed absolute path
     * @return a non-throwing located read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static EntryRead read(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(path, "path");
        final ResolvedEntry entry = snapshot.find(path);
        final boolean section = snapshot.hasSection(path);
        if (entry == null) {
            return EntryRead.absent(path, null, section, false);
        }
        final EntryRead classified = classify(entry);
        return switch (classified.kind()) {
            case VALUE -> EntryRead.value(entry, classified.value(), section, classified.isIniLevel());
            case ABSENT -> EntryRead.absent(entry, section, classified.isIniLevel());
            case COMPUTED -> EntryRead.computed(entry, classified.value(), section, classified.isIniLevel());
        };
    }

    /**
     * Applies the level-specific no-value, effective secret and computed-value rules to an existing entry.
     *
     * <p>Effective secret metadata wraps a stored value once in {@link XiniValue.Secret}, including a deferred script
     * that the model intentionally retains as an {@link XiniValue.Script}. The result does not perform a section lookup
     * and therefore reports no section at the entry path. This makes one classification reusable by listing walks that
     * already know their section boundary.
     *
     * @param entry resolved entry to classify
     * @return the value, absence or computed classification with section status {@code false}
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    @NotNull
    public static EntryRead classify(@NotNull final ResolvedEntry entry) {
        Objects.requireNonNull(entry, "entry");
        final boolean iniLevel = entry.origin().file().level() == XiniLevel.INI;
        final XiniValue stored = entry.value();
        if (stored == null) {
            return iniLevel ? EntryRead.value(entry, XiniValue.of(""), false, true)
                    : EntryRead.absent(entry, false, false);
        }
        final XiniValue protectedValue = entry.isSecret() ? XiniValue.secret(stored) : stored;
        final XiniValue revealed = SecretPayloads.unmask(protectedValue);
        return revealed instanceof XiniValue.Script ? EntryRead.computed(entry, protectedValue, false, iniLevel)
                : EntryRead.value(entry, protectedValue, false, iniLevel);
    }

    /**
     * Reads the value, absence and section status at one path.
     *
     * @param snapshot snapshot to read
     * @param path parsed absolute path
     * @return a non-throwing internal read result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static StringRead string(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final XiniPath path) {
        final EntryRead located = read(snapshot, path);
        return switch (located.kind()) {
            case ABSENT -> StringRead.absent(located.isSection());
            case COMPUTED -> StringRead.computed();
            case VALUE -> stringOf(located.value(), located.isSection());
        };
    }

    /**
     * Converts one model value to the string-read branches without evaluating scripts.
     *
     * @param value model value or null for absence
     * @param section whether an absent path names a section
     * @return a non-secret internal read result
     * @throws IllegalStateException if the model violates the universal string-view contract
     */
    @NotNull
    public static StringRead stringOf(@Nullable final XiniValue value, final boolean section) {
        if (value == null) {
            return StringRead.absent(section);
        }
        final XiniValue unmasked = SecretPayloads.unmask(value);
        if (unmasked instanceof XiniValue.Script) {
            return StringRead.computed();
        }
        final XiniConversion.Outcome converted = SecretPayloads.convert(unmasked, XiniType.STRING);
        if (converted instanceof final XiniConversion.Converted success) {
            return StringRead.value((String) success.value());
        }
        throw new IllegalStateException("every non-script data value has a string view");
    }
}
