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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.ScriptItemPaths;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Sections of a load in which a secret key or a secret function stands.
 *
 * <p>Paths are compared without case, although only some loads do so: two names that differ in case are more likely one
 * section than two.
 *
 * <h2>Thread safety</h2>
 * Confined to one call.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretSections {

    /**
     * Sections with a secret key or function, and secret sections.
     */
    @NotNull
    private final Set<XiniPath> sections = new HashSet<>();

    /**
     * Sections above those of {@link #sections}, without the root.
     */
    @NotNull
    private final Set<XiniPath> above = new HashSet<>();

    /**
     * Whether a secret key with a single name or a secret function stands in front of the first header of a file.
     */
    private boolean top;

    /**
     * Creates an empty set.
     */
    SecretSections() {
    }

    /**
     * Adds the secrets of one file, those in branches not taken as well.
     *
     * @param entries entries of the file
     */
    void add(@NotNull final FileEntries entries) {
        for (final SectionDeclaration section : entries.sections()) {
            if (section.modifiers().contains(XiniModifier.SECRET)) {
                this.add(section.path());
            }
        }
        for (final List<Declaration> declarations : declarations(entries)) {
            for (final Declaration declaration : declarations) {
                if (declaration.isSecret() || declaration.modifiers().contains(XiniModifier.SECRET)) {
                    this.top |= declaration.path().length() == 1;
                    this.add(declaration.path().length() == 1 ? declaration.path() : declaration.path().parent());
                }
            }
        }
    }

    /**
     * Adds the secret functions of one file, those in branches not taken as well.
     *
     * @param steps items of the file
     * @param entries entries of the file
     * @return {@code false} when the section of one of them is not known, so that any section can be its own
     */
    boolean addFunctions(@NotNull final List<ItemWalk.Step> steps, @NotNull final FileEntries entries) {
        final Map<Integer, SectionDeclaration> headers = ScriptItemPaths.sections(steps, entries);
        for (final ItemWalk.Step step : steps) {
            if (!(step instanceof final ItemWalk.ScriptItem item) || !isSecret(item.node())) {
                continue;
            }
            if (item.section() < 0) {
                this.top = true;
                final String name = new FunctionItemView(item.node()).name();
                if (name != null && !name.isEmpty()) {
                    this.add(XiniPath.of(Normalizer.normalize(name, Normalizer.Form.NFC)));
                }
                continue;
            }
            final SectionDeclaration header = headers.get(item.section());
            if (header == null) {
                return false;
            }
            this.add(header.path());
        }
        return true;
    }

    /**
     * Returns whether an item is a secret function.
     *
     * @param item function, check or block
     * @return whether it is a function with that modifier
     */
    private static boolean isSecret(@NotNull final SyntaxNode item) {
        return item.kind().equals(XiniKind.FN_ITEM.kind()) && new FunctionItemView(item).modifiers().stream()
                .anyMatch(modifier -> modifier.keyword() == XiniKind.SECRET);
    }

    /**
     * Returns the entries of a file, also those that the load does not use.
     *
     * @param entries entries of the file
     * @return lists that together have each entry at least once
     */
    @NotNull
    static List<List<Declaration>> declarations(@NotNull final FileEntries entries) {
        return List.of(entries.declarations(), entries.inactive(), entries.writtenKeys());
    }

    /**
     * Returns whether a secret stands in the section of a key, in one above it or in one below it.
     *
     * @param key path of the key
     * @return whether the key is a neighbour of a secret
     */
    boolean isNear(@NotNull final XiniPath key) {
        if (key.length() == 1 && this.top) {
            return true;
        }
        XiniPath path = folded(key.length() == 1 ? key : key.parent());
        if (this.above.contains(path)) {
            return true;
        }
        while (!path.isRoot()) {
            if (this.sections.contains(path)) {
                return true;
            }
            path = path.parent();
        }
        return false;
    }

    /**
     * Adds one section and those above it.
     *
     * @param section path of the section
     */
    private void add(@NotNull final XiniPath section) {
        XiniPath path = folded(section);
        if (path.isRoot() || !this.sections.add(path)) {
            return;
        }
        path = path.parent();
        while (!path.isRoot() && this.above.add(path)) {
            path = path.parent();
        }
    }

    /**
     * Returns a path in the form in which paths are compared.
     *
     * @param path path of a file
     * @return the path without case
     */
    @NotNull
    private static XiniPath folded(@NotNull final XiniPath path) {
        return XiniPath.of(path.segments().stream()
                .map(segment -> segment.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT))
                .toArray(String[]::new));
    }
}
