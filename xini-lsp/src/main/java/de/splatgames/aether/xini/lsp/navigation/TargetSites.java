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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds every place of a load that names a target, declarations included. The result is never cut.
 *
 * <p>A path is matched as it is written: a section that is only the front of a longer path is no place of the target,
 * and a key that another file declares counts when the target covers that file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class TargetSites {

    /**
     * Sites visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     */
    private TargetSites() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the places of a target in the files that a load read.
     *
     * @param load the load to search
     * @param target what is searched
     * @return the sites of the files in graph order, each file in offset order, then the declarations of a path
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site> in(@NotNull final NavigationLoad load, @NotNull final NameTarget target) {
        final NameTarget.PathTarget path = target instanceof final NameTarget.PathTarget written ? written : null;
        final List<Site> found = new ArrayList<>();
        int count = 0;
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource == null || path != null && path.local() && !path.files().contains(resource)) {
                continue;
            }
            for (final Site site : load.index(resource).all()) {
                if (++count % POLL_INTERVAL == 0) {
                    load.cancellation().checkCancelled();
                }
                if (path == null ? target.equals(NameTarget.nominal(site)) : names(site, path)) {
                    found.add(site);
                }
            }
            for (final Site site : load.mentions(resource)) {
                if (path == null ? target.equals(NameTarget.nominal(site)) : names(site, path)) {
                    found.add(site);
                }
            }
        }
        if (path != null) {
            declarations(load, path, found);
        }
        return List.copyOf(found);
    }

    /**
     * Reports whether a site introduces its name, so that it is no reference to it.
     *
     * @param site a site of a target
     * @return whether the site declares a key, a section, an item or a member, or is the alias in a {@code use} item
     */
    static boolean isDeclaration(@NotNull final Site site) {
        return switch (site) {
            case Site.KeyName _, Site.SectionName _, Site.ItemName _, Site.CallName _ -> true;
            case Site.ItemUse use -> use.span().equals(use.alias());
            case Site.QuantityName name -> name.isDeclaration() || name.span().equals(name.alias());
            case Site.UnitName unit -> unit.isDeclaration();
            case Site.FieldName field -> field.declaration();
            case Site.MethodName method -> method.declaration();
            case Site.VariantName variant -> variant.declaration();
            case Site.LocalName local -> local.declaration();
            default -> false;
        };
    }

    /**
     * Reports whether a script site names a path.
     *
     * @param site a site
     * @param path the key or section
     * @return whether the site reads, assigns or declares it in a script
     */
    private static boolean names(@NotNull final Site site, @NotNull final NameTarget.PathTarget path) {
        return switch (site) {
            case Site.KeyRead read -> path.covers(false, read.target().path(), read.target().definingFile());
            case Site.KeyWrite write -> path.covers(false, write.target().path(), write.target().definingFile());
            case Site.SectionRead read -> path.covers(true, read.target().path(), read.definingFile());
            case Site.CallName call -> !path.section() && path.path().equals(call.key()) && path.lists(call.file());
            default -> false;
        };
    }

    /**
     * Adds the declarations of a path.
     *
     * @param load the load to search
     * @param path the key or section
     * @param found receives the sites
     */
    private static void declarations(@NotNull final NavigationLoad load, @NotNull final NameTarget.PathTarget path,
                                     @NotNull final List<Site> found) {
        if (path.section()) {
            for (final SectionDeclaration section : load.sections(path.path())) {
                if (path.lists(section.resource()) && load.index(section.resource()).isName(section.pathSpan())) {
                    found.add(new Site.SectionName(section));
                }
            }
            return;
        }
        int count = 0;
        for (final Declaration key : path.local() ? load.locals(path.path()) : load.occurrences(path.path())) {
            if (++count % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            if (path.lists(key.resource()) && load.index(key.resource()).isName(key.keySpan())) {
                found.add(new Site.KeyName(key));
            }
        }
    }
}
