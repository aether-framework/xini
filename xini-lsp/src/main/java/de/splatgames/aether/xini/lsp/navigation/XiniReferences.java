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

import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Lists the references of the key, section, script item, quantity type or unit under the caret across the loads that
 * read its file.
 *
 * <p>A reference is a script read of a key or section, a use of a script item, or a name of a quantity type or unit
 * outside its declaration, in any file of a searched load; quantity types and units are matched by declaring file and
 * name, never by structure. A path qualified with a module refers to the value of that file, and an alias that a
 * {@code use} item introduces is a name of its own. The requesting document's load is searched first, then the loads
 * of up to {@link #MAX_ROOTS} other open documents whose source graph holds the file of the site under the caret, or
 * the declaring file of the site, so an open file that includes the document contributes its reads and overriding
 * declarations and one that does not contributes nothing. A symbol of the preprocessor never leaves its file: its
 * references are the conditions, {@code #undef} lines, values and scripts of that file that name it, and its
 * declarations the {@code #define} lines. At most {@link #MAX_CANDIDATES} other documents are loaded
 * to find them. Declaration sites are listed only when the client asks for them. The result holds at most {@link
 * #MAX_REFERENCES} ranges; the host sorts them and removes duplicates. A text of
 * the standard library has none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniReferences implements ReferencesProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniReferences INSTANCE = new XiniReferences();

    /**
     * Largest number of other open documents whose loads are searched.
     */
    static final int MAX_ROOTS = 8;

    /**
     * Largest number of other open documents whose loads are opened to find the roots.
     */
    static final int MAX_CANDIDATES = 64;

    /**
     * Largest number of ranges in one result.
     */
    static final int MAX_REFERENCES = 10_000;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniReferences() {
    }

    /**
     * Returns the references of the site at a caret offset of the context's document.
     *
     * <p>The references of a key are the script reads and assignments of its path, of a section the script reads of
     * the section, and of a script item its uses; the declarations follow when asked for.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @return the ranges, empty when no key, section or item is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<FileRange> references(@NotNull final FeatureContext context,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      final boolean includeDeclaration) {
        Objects.requireNonNull(context, "context");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        try (NavigationLoad own = NavigationLoad.open(context)) {
            if (own == null) {
                return List.of();
            }
            final PreprocessorSymbols.Symbol symbol = PreprocessorSymbols.at(own, offset);
            if (symbol != null) {
                return PreprocessorSymbols.references(own, symbol.name(), includeDeclaration);
            }
            final Site site = own.siteAt(offset);
            final NameTarget target = NameTarget.of(own, site);
            if (site == null || target == null) {
                return List.of();
            }
            final Set<ResourceId> homes = NameTarget.declaringFiles(own, target, site.file());
            final Set<FileRange> result = new LinkedHashSet<>();
            collect(own, target, includeDeclaration, result);
            final Analysis analysis = context.analysis();
            int roots = 0;
            int candidates = 0;
            for (final FileId file : analysis.openFiles()) {
                if (roots == MAX_ROOTS || candidates == MAX_CANDIDATES || result.size() >= MAX_REFERENCES) {
                    break;
                }
                context.cancellation().checkCancelled();
                if (file.equals(context.file())) {
                    continue;
                }
                candidates++;
                try (NavigationLoad other = NavigationLoad.openOther(context, analysis.path(file))) {
                    if (other != null && reads(other, homes)) {
                        roots++;
                        collect(other, target, includeDeclaration, result);
                    }
                }
            }
            final List<FileRange> list = List.copyOf(result);
            return list.size() > MAX_REFERENCES ? list.subList(0, MAX_REFERENCES) : list;
        }
    }

    /**
     * Reports whether a load read one of the declaring files.
     *
     * @param load another open document's load
     * @param homes the declaring files
     * @return whether the load's source graph holds one of them
     */
    private static boolean reads(@NotNull final NavigationLoad load, @NotNull final Set<ResourceId> homes) {
        for (final ResourceId home : homes) {
            if (load.load().graph().find(home) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds the references of a target in one load, its uses first and then its declarations when asked for.
     *
     * @param load the load to search
     * @param target what is searched
     * @param includeDeclaration whether declaration sites are added
     * @param result the ranges so far
     */
    private static void collect(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                final boolean includeDeclaration, @NotNull final Set<FileRange> result) {
        final List<Site> declarations = new ArrayList<>();
        for (final Site site : TargetSites.in(load, target)) {
            if (TargetSites.isDeclaration(site)) {
                declarations.add(site);
            } else if (!add(load, site, result)) {
                return;
            }
        }
        if (includeDeclaration) {
            for (final Site site : declarations) {
                if (!add(load, site, result)) {
                    return;
                }
            }
        }
    }

    /**
     * Adds the range of a site unless the host cannot place it.
     *
     * @param load the load of the site
     * @param site the site
     * @param result the ranges so far
     * @return {@code false} when the result is full and nothing was added
     */
    private static boolean add(@NotNull final NavigationLoad load, @NotNull final Site site,
                               @NotNull final Set<FileRange> result) {
        if (result.size() >= MAX_REFERENCES) {
            return false;
        }
        final FileRange range = load.load().locate(site.span());
        if (range != null) {
            result.add(range);
        }
        return true;
    }
}
