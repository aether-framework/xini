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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * One key of an {@link ExportDocument}: its path, what is written for it, the type annotation and the modifiers that
 * survive into the export.
 *
 * <p>The {@linkplain #type() type} is the annotation a flattened-XINI sink writes: the declared type where the key has
 * one, otherwise the type of the value. It is {@code null} for a masked key, whose real type must not leak through the
 * annotation, and for a script text without a declared type. The {@linkplain #modifiers() modifiers} are those of the
 * effective set that a flattened file can carry: {@code read-only}, {@code volatile}, {@code secret},
 * {@code deprecated} and {@code required}. {@code final}, {@code open}, {@code override} and {@code local} describe
 * the layering of files and are dropped.
 *
 * <p>No view of an entry prints a value: {@link #toString()} names the path and the kind of the content.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportDocument
 */
@ApiStatus.Experimental
public final class ExportEntry {

    /**
     * The path of the key.
     */
    @NotNull
    private final XiniPath path;

    /**
     * What is written for the key.
     */
    @NotNull
    private final ExportContent content;

    /**
     * The type annotation, or {@code null} for none.
     */
    @Nullable
    private final XiniType type;

    /**
     * The modifiers that survive into the export.
     */
    @NotNull
    private final ModifierSet modifiers;

    /**
     * The origin of the winning definition.
     */
    @NotNull
    private final XiniOrigin origin;

    /**
     * Creates one entry.
     *
     * @param path the path of the key
     * @param content what is written for the key
     * @param type the type annotation, or {@code null}
     * @param modifiers the modifiers that survive into the export
     * @param origin the origin of the winning definition
     * @throws NullPointerException if a required argument is {@code null}
     */
    ExportEntry(@NotNull final XiniPath path, @NotNull final ExportContent content, @Nullable final XiniType type,
                @NotNull final ModifierSet modifiers, @NotNull final XiniOrigin origin) {
        this.path = Objects.requireNonNull(path, "path");
        this.content = Objects.requireNonNull(content, "content");
        this.type = type;
        this.modifiers = Objects.requireNonNull(modifiers, "modifiers");
        this.origin = Objects.requireNonNull(origin, "origin");
    }

    /**
     * Returns the path of the key.
     *
     * @return the non-root path
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns what is written for the key.
     *
     * @return the value, the mask or the script text
     */
    @NotNull
    @Contract(pure = true)
    public ExportContent content() {
        return this.content;
    }

    /**
     * Returns the type annotation of the key.
     *
     * @return the declared type, else the type of the value; {@code null} for a masked key and for a script text
     *         without a declared type
     */
    @Nullable
    @Contract(pure = true)
    public XiniType type() {
        return this.type;
    }

    /**
     * Returns the modifiers that survive into the export.
     *
     * @return a subset of {@code read-only}, {@code volatile}, {@code secret}, {@code deprecated} and
     *         {@code required}; {@code secret} is present for every secret key
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet modifiers() {
        return this.modifiers;
    }

    /**
     * Returns the origin of the winning definition of the key.
     *
     * @return the file and line of the definition
     */
    @NotNull
    @Contract(pure = true)
    public XiniOrigin origin() {
        return this.origin;
    }

    /**
     * Describes the entry by its path and the kind of its content.
     *
     * @return a bounded description that holds no value
     */
    @NotNull
    @Override
    public String toString() {
        final String text = this.path.toString();
        final String bounded = text.length() <= 100 ? text : text.substring(0, 97) + "...";
        return "ExportEntry[" + bounded + ", " + this.content + ']';
    }
}
