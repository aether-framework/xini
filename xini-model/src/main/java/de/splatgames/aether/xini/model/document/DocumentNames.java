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
import de.splatgames.aether.xini.model.internal.entry.PathReader;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Maps the names one document writes to the names the model uses for them.
 *
 * <p>An INI profile can give several spellings one meaning. {@link DocumentPaths} reads what a file says; this type is
 * the second step. It answers which section or key that is, and {@linkplain #defines(SectionView) which sections}
 * define anything at all. Every reader of a document must apply both steps, or two readers disagree about what the file
 * defines.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=modelDocumentNames :
 * final XiniLanguage language = XiniLanguage.ini(
 *         XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
 * final XiniParse parse = language.parse(SourceUnit.standalone(
 *         SourceText.of("server.ini", "[Server]\nPort = 80\nPORT = 81\n")));
 * final FileView file = new FileView(parse.tree().root());
 * final DocumentNames names = DocumentNames.of(
 *         file, language, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Cancellation.NONE);
 *
 * final XiniPath section = names.section(XiniPath.of("SERVER"));
 * final XiniPath key = names.key(section, XiniPath.of("PORT"));
 * final String path = section.resolve(key).toString();  // "Server.Port"
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>At XINI level and under {@link XiniProfile#INI_1} a name stands for itself: both methods return their
 *       argument.</li>
 *   <li>Under {@link XiniProfile#CONFIGPARSER} sections keep their spelling and a key becomes its lower-case
 *       {@linkplain XiniProfile#keyIdentity(String) identity}, whether or not the file contains it.</li>
 *   <li>Under {@link XiniProfile#WINDOWS} names that differ only in case are one name. It is spelled the way the file
 *       spells it first, by position, in a section that counts. A name the file does not contain there is returned as
 *       it is.</li>
 *   <li>Under {@code WINDOWS} only the first section of a name counts. A section that repeats the whole name of an
 *       earlier header defines nothing, and neither do the entries before the first header.</li>
 *   <li>Mapping a mapped name changes nothing. Names the model loader cannot read, such as malformed or over-deep
 *       ones, set no spelling.</li>
 * </ul>
 *
 * <p>The mapping belongs to one document. Two files of one load do not share spellings.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * <h2>Performance</h2>
 * Creating an instance walks the document once under {@code WINDOWS} and costs nothing otherwise. A lookup is linear
 * in the length of the given name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentPaths
 * @see XiniProfile
 */
@ApiStatus.Experimental
public final class DocumentNames {

    /**
     * Number of inspected items between two cancellation polls, minus one.
     */
    private static final int POLL_MASK = 1_023;
    /**
     * Shared mapping of every document whose names stand for themselves.
     */
    @NotNull
    private static final DocumentNames AS_WRITTEN = new DocumentNames(XiniProfile.INI_1);
    /**
     * Shared mapping of every document with lower-case keys.
     */
    @NotNull
    private static final DocumentNames LOWER_CASE_KEYS = new DocumentNames(XiniProfile.CONFIGPARSER);

    /**
     * Profile whose name identities apply.
     */
    @NotNull
    private final XiniProfile profile;
    /**
     * Root section with the first spellings below it, filled under the Windows profile only.
     */
    @NotNull
    private final Section root = new Section("");
    /**
     * Start offsets of the sections that repeat an earlier one, filled under the Windows profile only.
     */
    @NotNull
    private final Set<Integer> repeated = new HashSet<>();

    /**
     * Creates a mapping without a recorded spelling.
     *
     * @param profile profile whose name identities apply
     */
    private DocumentNames(@NotNull final XiniProfile profile) {
        this.profile = profile;
    }

    /**
     * Reads the spellings of one document.
     *
     * @param view file view of the document
     * @param language language and options the document was parsed with
     * @param iniSectionSeparator INI section-name separator, or
     *         {@link de.splatgames.aether.xini.model.load.XiniLoadOptions#NO_INI_SECTION_SEPARATOR}
     * @param cancellation cooperative cancellation token
     * @return the name mapping of the document
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the separator is invalid
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Contract(pure = true)
    public static DocumentNames of(@NotNull final FileView view, @NotNull final XiniLanguage language,
                                   @Range(from = -1, to = Character.MAX_CODE_POINT) final int iniSectionSeparator,
                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(cancellation, "cancellation");
        DocumentPaths.requireSeparator(iniSectionSeparator);
        cancellation.checkCancelled();
        if (language.level() == XiniLevel.XINI) {
            return AS_WRITTEN;
        }
        return switch (language.options().profile()) {
            case INI_1 -> AS_WRITTEN;
            case CONFIGPARSER -> LOWER_CASE_KEYS;
            case WINDOWS -> firstSpellings(view, iniSectionSeparator,
                    language.options().limits().maxPathDepth(), cancellation);
        };
    }

    /**
     * Returns whether the entries of a section define anything.
     *
     * <p>Only {@link XiniProfile#WINDOWS} ignores entries: those before the first header, and those of a section whose
     * name repeats the one of a header above it. They stay in the tree and can still hold a secret.
     *
     * @param section section of the document this mapping was created for
     * @return {@code false} when the profile ignores all entries of the section
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @Contract(pure = true)
    public boolean defines(@NotNull final SectionView section) {
        Objects.requireNonNull(section, "section");
        return this.profile != XiniProfile.WINDOWS
                || !section.isRoot() && !this.repeated.contains(section.syntax().range().start());
    }

    /**
     * Returns the model's path of a section the document writes.
     *
     * <p>The path is mapped segment by segment from the outside in, so {@code server.b} below a section first written
     * as {@code Server} becomes {@code Server.b}.
     *
     * @param written absolute section path as written, or an already mapped one
     * @return the absolute section path the model uses, the argument itself when nothing changes
     * @throws NullPointerException if {@code written} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath section(@NotNull final XiniPath written) {
        Objects.requireNonNull(written, "written");
        if (this.profile != XiniProfile.WINDOWS || written.isRoot()) {
            return written;
        }
        final String[] names = written.segments().toArray(String[]::new);
        boolean changed = false;
        Section current = this.root;
        for (int index = 0; index < names.length; index++) {
            current = current.children.get(this.profile.sectionIdentity(names[index]));
            if (current == null) {
                break;
            }
            changed |= !current.name.equals(names[index]);
            names[index] = current.name;
        }
        return changed ? XiniPath.of(names) : written;
    }

    /**
     * Returns the model's path of a key the document writes.
     *
     * @param section absolute path of the containing section, as written or mapped
     * @param written key path relative to the section, as written or mapped
     * @return the relative key path the model uses, the argument itself when nothing changes
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath key(@NotNull final XiniPath section, @NotNull final XiniPath written) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(written, "written");
        if (this.profile == XiniProfile.INI_1 || written.length() != 1) {
            return written;
        }
        final String name = written.last();
        final String identity = this.profile.keyIdentity(name);
        if (this.profile == XiniProfile.CONFIGPARSER) {
            return identity.equals(name) ? written : XiniPath.of(identity);
        }
        Section current = this.root;
        for (final String segment : section.segments()) {
            current = current.children.get(this.profile.sectionIdentity(segment));
            if (current == null) {
                return written;
            }
        }
        final String first = current.keys.get(identity);
        return first == null || first.equals(name) ? written : XiniPath.of(first);
    }

    /**
     * Records the repeated sections, and the first spelling of every name that the model loader can read in the others.
     *
     * @param view file view of the document
     * @param separator INI section-name separator, or a negative value
     * @param maxDepth maximum admitted segment count
     * @param cancellation cooperative cancellation token
     * @return filled mapping
     */
    @NotNull
    private static DocumentNames firstSpellings(@NotNull final FileView view, final int separator,
                                                final int maxDepth, @NotNull final Cancellation cancellation) {
        final DocumentNames result = new DocumentNames(XiniProfile.WINDOWS);
        final Set<String> seen = new HashSet<>();
        int inspected = 0;
        for (final SectionView section : view.sections()) {
            if ((inspected++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final String whole = section.name();
            if (!seen.add(result.profile.sectionIdentity(whole == null ? "" : whole))) {
                result.repeated.add(section.syntax().range().start());
                continue;
            }
            final XiniPath path = PathReader.section(section, XiniLevel.INI, separator, maxDepth, cancellation)
                    .path();
            if (path == null) {
                continue;
            }
            Section current = result.root;
            for (final String name : path.segments()) {
                current = current.children.computeIfAbsent(result.profile.sectionIdentity(name),
                        ignored -> new Section(name));
            }
            inspected = result.recordKeys(current, section, maxDepth, inspected, cancellation);
        }
        return result;
    }

    /**
     * Records the first spelling of every readable key in one section part.
     *
     * @param target section that owns the keys
     * @param part section part to walk
     * @param maxDepth maximum admitted segment count
     * @param inspected number of items inspected before this part
     * @param cancellation cooperative cancellation token
     * @return number of items inspected after this part
     */
    private int recordKeys(@NotNull final Section target, @NotNull final SectionView part, final int maxDepth,
                           final int inspected, @NotNull final Cancellation cancellation) {
        int count = inspected;
        for (final EntryView entry : part.entries()) {
            if ((count++ & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final XiniPath path = PathReader.key(entry, XiniLevel.INI, maxDepth, cancellation).path();
            if (path != null) {
                target.keys.putIfAbsent(this.profile.keyIdentity(path.last()), path.last());
            }
        }
        return count;
    }

    /**
     * Holds the first spellings of one section and its direct content.
     *
     * <p>Instances change only while the mapping is created and are never published before that.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Section {

        /**
         * First spelling of the section's own segment.
         */
        @NotNull
        private final String name;
        /**
         * Direct child sections by identity.
         */
        @NotNull
        private final Map<String, Section> children = new HashMap<>();
        /**
         * First key spellings by identity.
         */
        @NotNull
        private final Map<String, String> keys = new HashMap<>();

        /**
         * Creates an empty section.
         *
         * @param name first spelling of the section's own segment
         */
        private Section(@NotNull final String name) {
            this.name = name;
        }
    }
}
