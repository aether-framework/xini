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

package de.splatgames.aether.xini.model.internal.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.internal.entry.PathReader;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Carries secrecy declared under one spelling to the other spellings an INI file uses for the same name.
 *
 * <p>Protection is looked up by exact path, but an INI profile can give {@code password} and {@code PASSWORD} one
 * meaning. The two stay separate keys when they stand in different files, so an exact lookup would show the second in
 * the clear. This index compares by the profile's identities and records every path an INI file spells differently as
 * a further contribution of the file that declared the secret. Other modifiers are not carried: they decide what a
 * load accepts, and that follows the paths of the model.
 *
 * <p>An instance is confined to one scan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecretSpellings {

    /**
     * The only modifier that is carried to other spellings.
     */
    @NotNull
    private static final Set<XiniModifier> SECRET = Set.of(XiniModifier.SECRET);

    /**
     * Profile whose identities decide which spellings name one thing.
     */
    @NotNull
    private final XiniProfile profile;
    /**
     * First secret section header of each section identity.
     */
    @NotNull
    private final Map<List<String>, Secret> headers = new HashMap<>();
    /**
     * First secret definition of each key identity.
     */
    @NotNull
    private final Map<List<String>, Secret> definitions = new HashMap<>();
    /**
     * Sections that already received a further header, so that each adds at most one.
     */
    @NotNull
    private final Set<XiniPath> addedHeaders = new HashSet<>();
    /**
     * Keys that already received a further definition, so that each adds at most one.
     */
    @NotNull
    private final Set<XiniPath> addedDefinitions = new HashSet<>();

    /**
     * Creates an empty index.
     *
     * @param profile profile of the INI files in the load
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    public SecretSpellings(@NotNull final XiniProfile profile) {
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    /**
     * Remembers a section header when it is secret and its name has other spellings.
     *
     * @param rank rank of the declaring document
     * @param path section path
     * @param written written modifiers
     */
    public void header(final int rank, @NotNull final XiniPath path, @NotNull final ModifierSet written) {
        if (this.profile != XiniProfile.INI_1 && written.contains(XiniModifier.SECRET)) {
            this.headers.putIfAbsent(this.sectionIdentity(path), new Secret(rank, path, written.retain(SECRET)));
        }
    }

    /**
     * Remembers a key definition when it is secret and its name has other spellings.
     *
     * @param rank rank of the declaring document
     * @param path absolute key path
     * @param written written modifiers
     */
    public void definition(final int rank, @NotNull final XiniPath path, @NotNull final ModifierSet written) {
        if (this.profile != XiniProfile.INI_1 && written.contains(XiniModifier.SECRET)) {
            final XiniPath section = Objects.requireNonNull(path.parent(), "path.parent");
            this.definitions.putIfAbsent(this.keyIdentity(this.sectionIdentity(section), path.last()),
                    new Secret(rank, path, written.retain(SECRET)));
        }
    }

    /**
     * Adds a contribution for every section and key of one INI document that spells a secret name differently.
     *
     * @param document INI document of the load
     * @param separator INI section-name separator, or a negative value
     * @param target protection under construction
     * @param cancellation cooperative token
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public void spread(@NotNull final XiniDocument document, final int separator,
                @NotNull final LoadProtection.Builder target, @NotNull final Cancellation cancellation) {
        final FileView view = document.view();
        if (view == null || (this.headers.isEmpty() && this.definitions.isEmpty())) {
            return;
        }
        final int maxDepth = document.options().limits().maxPathDepth();
        final DocumentNames names = DocumentNames.of(view, XiniLanguage.of(document.level(), document.options()),
                separator, cancellation);
        final List<SectionView> sections = new ArrayList<>();
        if (view.rootSection() != null) {
            sections.add(view.rootSection());
        }
        sections.addAll(view.sections());
        int inspected = 0;
        for (final SectionView part : sections) {
            if ((inspected++ & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final XiniPath written = PathReader.section(part, XiniLevel.INI, separator, maxDepth, cancellation).path();
            if (written == null) {
                continue;
            }
            final XiniPath section = names.section(written);
            final List<String> identity = this.sectionIdentity(section);
            if (!this.headers.isEmpty()) {
                this.spreadHeaders(section, identity, target);
            }
            if (this.definitions.isEmpty()) {
                continue;
            }
            for (final EntryView entry : part.entries()) {
                if ((inspected++ & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                final XiniPath key = PathReader.key(entry, XiniLevel.INI, maxDepth, cancellation).path();
                if (key == null) {
                    continue;
                }
                final XiniPath name = names.key(section, key);
                final Secret secret = this.definitions.get(this.keyIdentity(identity, name.last()));
                if (secret == null || section.length() + name.length() > XiniPath.MAX_LENGTH) {
                    continue;
                }
                final XiniPath path = section.resolve(name);
                if (!path.equals(secret.path) && this.addedDefinitions.add(path)) {
                    target.definition(secret.rank, path, secret.modifier);
                }
            }
        }
    }

    /**
     * Adds the secret headers that cover one section under another spelling.
     *
     * @param section mapped section path
     * @param identity identities of the section's segments
     * @param target protection under construction
     */
    private void spreadHeaders(@NotNull final XiniPath section, @NotNull final List<String> identity,
                               @NotNull final LoadProtection.Builder target) {
        for (int length = 1; length <= identity.size(); length++) {
            final Secret secret = this.headers.get(identity.subList(0, length));
            if (secret == null) {
                continue;
            }
            final XiniPath covered = XiniPath.of(section.segments().subList(0, length).toArray(String[]::new));
            if (!covered.equals(secret.path) && this.addedHeaders.add(covered)) {
                target.header(secret.rank, covered, secret.modifier);
            }
            return;
        }
    }

    /**
     * Returns the identities of a section's segments.
     *
     * @param section section path
     * @return identities from the outside in
     */
    @NotNull
    private List<String> sectionIdentity(@NotNull final XiniPath section) {
        final List<String> result = new ArrayList<>(section.length() + 1);
        for (final String segment : section.segments()) {
            result.add(this.profile.sectionIdentity(segment));
        }
        return result;
    }

    /**
     * Returns the identity of a key below a section.
     *
     * @param section identities of the section's segments
     * @param name last segment of the key path
     * @return identities from the outside in
     */
    @NotNull
    private List<String> keyIdentity(@NotNull final List<String> section, @NotNull final String name) {
        final List<String> result = new ArrayList<>(section);
        result.add(this.profile.keyIdentity(name));
        return result;
    }

    /**
     * Holds one declared secret.
     *
     * @param rank rank of the declaring document
     * @param path path as declared
     * @param modifier the secret modifier with its site
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Secret(int rank, @NotNull XiniPath path, @NotNull ModifierSet modifier) {
    }
}
