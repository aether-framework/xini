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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.document.DocumentPaths;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Spells entry and section names and verifies generated snippets by parsing them back.
 *
 * <p>XINI names use the model path printer. INI keys stay verbatim, while an INI section path requires either one
 * opaque segment or an explicit separator. The self-check compares decoded model paths rather than source strings, so
 * profile trimming and delimiter rules cannot silently change the requested name. The type has no state and is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ItemNames {

    /**
     * Prevents construction of the stateless namespace.
     */
    private ItemNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells one normalized entry-key segment at a language level.
     *
     * @param name normalized literal segment name
     * @param level target language level
     * @return source spelling suitable before an entry delimiter
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, malformed or not normalized
     */
    @NotNull
    @Contract(pure = true)
    public static String key(@NotNull final String name, @NotNull final XiniLevel level) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(level, "level");
        return level == XiniLevel.XINI ? PathSegment.of(name).toString() : PathSegment.of(name).name();
    }

    /**
     * Spells an absolute section path at a language level.
     *
     * @param path non-root normalized section path
     * @param level target language level
     * @param iniSectionSeparator INI separator, or {@link XiniLoadOptions#NO_INI_SECTION_SEPARATOR}
     * @return source spelling between section brackets
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is root or cannot be represented with the INI separator choice
     */
    @NotNull
    @Contract(pure = true)
    public static String section(@NotNull final XiniPath path, @NotNull final XiniLevel level,
                                 @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(level, "level");
        if (path.isRoot()) {
            throw new IllegalArgumentException("the root section has no header");
        }
        if (level == XiniLevel.XINI) {
            return path.toString();
        }
        if (path.length() == 1) {
            return path.last();
        }
        requireSeparator(iniSectionSeparator);
        if (iniSectionSeparator < 0) {
            throw new IllegalArgumentException("a multi-segment INI section needs a separator");
        }
        final String separator = Character.toString(iniSectionSeparator);
        return String.join(separator, path.segments());
    }

    /**
     * Verifies that a generated entry line and optional header decode to the requested paths.
     *
     * <p>The snippet carries no language marker because parsing, rather than model header checking, is the intended
     * oracle. The optional header is absent exactly for the root section. {@link XiniProfile#WINDOWS} is the
     * exception: it ignores the entries before the first header, so a root key reads back only below the nameless
     * header {@code []}. Parse diagnostics are intentionally not rendered because the entry line can contain a secret
     * literal.
     *
     * <p>At INI level a snippet with an error does not read back: a profile can reject a line at a place where its
     * names alone look right, such as an entry before the first section. At XINI level only the names are compared.
     *
     * @param headerLine complete section-header line without a terminator, or {@code null} for entries before the first
     *                   header
     * @param entryLine complete entry line without a terminator
     * @param expectedSection expected absolute section path
     * @param expectedKey expected normalized key segment
     * @param language configured parser and profile
     * @param names names of the file the entry is meant for
     * @param iniSectionSeparator INI section separator, or the disabled sentinel
     * @param maxDepth maximum admitted absolute path depth
     * @param cancellation cooperative cancellation token
     * @return whether the file would read the snippet as exactly the requested section and entry path
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws IllegalArgumentException if a line contains a terminator, a bound is invalid or the header/root shape
     *                                  disagrees
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean readsBack(@Nullable final String headerLine, @NotNull final String entryLine,
                                    @NotNull final XiniPath expectedSection, @NotNull final String expectedKey,
                                    @NotNull final XiniLanguage language,
                                    @NotNull final DocumentNames names,
                                    @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator,
                                    @Range(from = 1, to = XiniPath.MAX_LENGTH) final int maxDepth,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(entryLine, "entryLine");
        Objects.requireNonNull(expectedSection, "expectedSection");
        Objects.requireNonNull(expectedKey, "expectedKey");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(cancellation, "cancellation");
        requireLine(headerLine, "headerLine");
        requireLine(entryLine, "entryLine");
        final boolean namelessHeader = language.level() == XiniLevel.INI
                && language.options().profile() == XiniProfile.WINDOWS;
        if (headerLine == null ? !expectedSection.isRoot() : expectedSection.isRoot() && !namelessHeader) {
            throw new IllegalArgumentException("a header is absent exactly for the root section");
        }
        final String text = headerLine == null ? entryLine + '\n' : headerLine + '\n' + entryLine + '\n';
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("item", text));
        final XiniParse parse = language.parse(unit, cancellation);
        if (language.level() == XiniLevel.INI && parse.hasErrors()) {
            return false;
        }
        final FileView file = new FileView(parse.tree().root());
        final SectionView section;
        if (headerLine == null) {
            section = file.rootSection();
            if (section == null || namelessHeader || !file.sections().isEmpty()) {
                return false;
            }
        } else {
            final List<SectionView> sections = file.sections();
            if (sections.size() != 1 || file.rootSection() != null) {
                return false;
            }
            section = sections.getFirst();
        }
        final List<EntryView> entries = section.entries();
        if (entries.size() != 1) {
            return false;
        }
        final XiniPath actualSection = DocumentPaths.section(section, language.level(), iniSectionSeparator,
                maxDepth, cancellation);
        final XiniPath actualKey = DocumentPaths.key(entries.getFirst(), language.level(), maxDepth, cancellation);
        if (actualSection == null || actualKey == null) {
            return false;
        }
        final XiniPath readSection = names.section(actualSection);
        return expectedSection.equals(readSection)
                && XiniPath.of(expectedKey).equals(names.key(readSection, actualKey));
    }

    /**
     * Rejects a supplied line that could create another parsed item.
     *
     * @param line nullable candidate line
     * @param name parameter name for a failure
     * @throws IllegalArgumentException if the line contains CR or LF
     */
    private static void requireLine(@Nullable final String line, @NotNull final String name) {
        if (line != null && (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0)) {
            throw new IllegalArgumentException(name + " contains a line terminator");
        }
    }

    /**
     * Validates the disabled sentinel or one visible Unicode scalar separator.
     *
     * @param separator candidate separator
     * @throws IllegalArgumentException if the separator cannot split an INI section name
     */
    private static void requireSeparator(final int separator) {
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
