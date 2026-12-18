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

package de.splatgames.aether.xini.model.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.internal.condition.ConditionReader;
import de.splatgames.aether.xini.model.internal.entry.PathReader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Reads normalized model paths from one document's typed syntax views.
 *
 * <p>The methods apply the same path decoding and recovered-syntax rejection as the model loader. An unavailable path
 * returns {@code null}; syntax and decoding diagnostics remain owned by the ordinary model load. INI section names use
 * the caller's explicit separator choice, while INI keys stay opaque. Every input-shaped scan polls the supplied
 * cancellation token.
 *
 * <p>The returned paths are the names as written. Under an INI profile that treats several spellings as one name,
 * {@link DocumentNames} turns them into the paths the model uses.
 *
 * <h2>Completeness</h2>
 * A document cut by a lexer or parser limit cannot safely support a complete path index. {@link #isComplete} detects
 * those limit diagnostics before a tool starts editing the tree.
 *
 * <h2>Thread safety and performance</h2>
 * The type has no state and is thread-safe. Reading one path is linear in its bounded source spelling and segment
 * count. The completeness check is linear in the document's diagnostic count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniDocument
 * @see DocumentNames
 */
@ApiStatus.Experimental
public final class DocumentPaths {

    /**
     * Prevents construction of the stateless namespace.
     */
    private DocumentPaths() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads the absolute path a root or ordinary section writes.
     *
     * <p>The root section returns {@link XiniPath#root()}. A malformed, recovered, undecodable or over-depth ordinary
     * section returns {@code null}. A negative INI separator keeps one opaque section segment.
     *
     * @param section section view from the document
     * @param level document language level
     * @param iniSectionSeparator INI section-name separator, or
     *         {@link XiniLoadOptions#NO_INI_SECTION_SEPARATOR}
     * @param maxDepth maximum admitted segment count
     * @param cancellation cooperative cancellation token
     * @return the normalized absolute section path, or {@code null} when unavailable
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maxDepth} is outside {@code [1, 1024]} or the separator is invalid
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Contract(pure = true)
    public static XiniPath section(@NotNull final SectionView section, @NotNull final XiniLevel level,
                                   @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator,
                                   @Range(from = 1, to = XiniPath.MAX_LENGTH) final int maxDepth,
                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cancellation, "cancellation");
        requireDepth(maxDepth);
        requireSeparator(iniSectionSeparator);
        return PathReader.section(section, level, iniSectionSeparator, maxDepth, cancellation).path();
    }

    /**
     * Reads the relative path one entry key writes.
     *
     * <p>A malformed, recovered, undecodable or over-depth key returns {@code null}. INI keys always remain one opaque
     * segment regardless of the section separator used by the containing document.
     *
     * @param entry entry view from the document
     * @param level document language level
     * @param maxDepth maximum admitted segment count
     * @param cancellation cooperative cancellation token
     * @return the normalized relative key path, or {@code null} when unavailable
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maxDepth} is outside {@code [1, 1024]}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Contract(pure = true)
    public static XiniPath key(@NotNull final EntryView entry, @NotNull final XiniLevel level,
                               @Range(from = 1, to = XiniPath.MAX_LENGTH) final int maxDepth,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cancellation, "cancellation");
        requireDepth(maxDepth);
        return PathReader.key(entry, level, maxDepth, cancellation).path();
    }

    /**
     * Reports whether the document tree was not cut by a lexer or parser resource limit.
     *
     * <p>Ordinary malformed input can still be complete and is accepted. The method inspects diagnostics only and does
     * not run semantic model checks.
     *
     * @param document parsed document
     * @param cancellation cooperative cancellation token
     * @return {@code true} when no frontend-limit diagnostic makes the tree incomplete
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Contract(pure = true)
    public static boolean isComplete(@NotNull final XiniDocument document,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        return !ConditionReader.hasFrontendLimit(document, cancellation);
    }

    /**
     * Validates a configured path-depth bound.
     *
     * @param maxDepth candidate maximum segment count
     * @throws IllegalArgumentException if the value is outside the path model's finite range
     */
    private static void requireDepth(final int maxDepth) {
        if (maxDepth < 1 || maxDepth > XiniPath.MAX_LENGTH) {
            throw new IllegalArgumentException("maxDepth must be between 1 and " + XiniPath.MAX_LENGTH + ", got "
                    + maxDepth);
        }
    }

    /**
     * Validates the disabled sentinel or one visible Unicode scalar separator.
     *
     * @param separator candidate separator
     * @throws IllegalArgumentException if the value cannot split an INI section name
     */
    static void requireSeparator(final int separator) {
        if (separator == XiniLoadOptions.NO_INI_SECTION_SEPARATOR) {
            return;
        }
        if (!Character.isValidCodePoint(separator) || (separator >= Character.MIN_SURROGATE
                && separator <= Character.MAX_SURROGATE) || separator == ' ' || separator == '\t'
                || Character.isISOControl(separator)) {
            throw new IllegalArgumentException("iniSectionSeparator must be a visible character: " + separator);
        }
    }
}
