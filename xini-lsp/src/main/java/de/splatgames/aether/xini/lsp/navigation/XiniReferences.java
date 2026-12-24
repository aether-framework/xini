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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Lists the references of the key, section, script item, quantity type or unit under the caret across the loads that
 * read its file.
 *
 * <p>A reference is a script read of a key or section, a use of a script item, or a name of a quantity type or unit
 * outside its declaration, in any file of a searched load; quantity types and units are matched by declaring file and
 * name, never by structure. A path qualified with a module refers to the value of that file, and an alias that a
 * {@code use} item introduces is a name of its own. The requesting document's load is searched first, then the loads
 * of up to {@link #MAX_ROOTS} files that include the declaring file, the open ones before the closed ones of the
 * workspace. So a file that includes the document contributes its reads and overriding declarations and one that does
 * not contributes nothing. A symbol of the preprocessor never leaves its file: its references are the conditions,
 * {@code #undef} lines, values and scripts of that file that name it, and its declarations the {@code #define} lines.
 * Declaration sites are listed only when the client asks for them. The result holds at most {@link #MAX_REFERENCES}
 * ranges; the host sorts them and removes duplicates. A text of the standard library has none.
 *
 * <p>The files are searched for five seconds at most. If that or a limit ends the search before a use is found, the
 * request fails, because an empty answer would say that the name has no use.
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
     * Largest number of other files whose loads are searched.
     */
    static final int MAX_ROOTS = 256;

    /**
     * Largest number of open documents without a matching include line whose loads are opened all the same.
     */
    private static final int MAX_CANDIDATES = 64;

    /**
     * Longest time for the search in other files, in nanoseconds.
     */
    private static final long BUDGET = TimeUnit.SECONDS.toNanos(5);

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
     * @throws IllegalStateException if the search ended before every file was read and has found no use
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<FileRange> references(@NotNull final FeatureContext context,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      final boolean includeDeclaration) {
        final long start = System.nanoTime();
        return references(context, offset, includeDeclaration, () -> System.nanoTime() - start > BUDGET);
    }

    /**
     * Returns the references with another measure of time.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @param spent tells whether the time for the search in other files is over
     * @return the ranges, empty when no key, section or item is at the offset
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the search ended before every file was read and has found no use
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<FileRange> references(@NotNull final FeatureContext context, final int offset,
                                      final boolean includeDeclaration, @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(spent, "spent");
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
            final Set<FileRange> uses = new LinkedHashSet<>();
            final Set<FileRange> declarations = new LinkedHashSet<>();
            collect(own, target, uses, declarations);
            // a name that cannot leave its file has every use in the load of that file
            final boolean whole = NameTarget.onlyFile(own, target) != null
                    || collectOthers(own, target, NameTarget.declaringFiles(own, target, site.file()), uses,
                            declarations, spent);
            if (!whole && uses.isEmpty()) {
                throw new IllegalStateException(
                        "Not every file that may use this name could be searched, and no use was found so far.");
            }
            if (includeDeclaration) {
                uses.addAll(declarations);
            }
            final List<FileRange> list = List.copyOf(uses);
            return list.size() > MAX_REFERENCES ? list.subList(0, MAX_REFERENCES) : list;
        }
    }

    /**
     * Adds what the loads of other files hold that read a declaring file.
     *
     * @param own the load of the requesting document
     * @param target what is searched
     * @param homes the declaring files
     * @param uses the uses so far
     * @param declarations the declarations so far
     * @param spent tells whether the time is over
     * @return whether every such file was searched
     */
    private static boolean collectOthers(@NotNull final NavigationLoad own, @NotNull final NameTarget target,
                                         @NotNull final Set<ResourceId> homes, @NotNull final Set<FileRange> uses,
                                         @NotNull final Set<FileRange> declarations,
                                         @NotNull final BooleanSupplier spent) {
        final FeatureContext context = own.context();
        final List<IncludingFiles.Open> open = IncludingFiles.open(context, unread -> { });
        if (open == null) {
            return false;
        }
        final List<Path> folders = IncludingFiles.folders(context);
        final Set<VfsPath> roots = new LinkedHashSet<>();
        boolean whole = true;
        for (final ResourceId home : homes) {
            final VfsPath path = VfsPath.of(home);
            // no include line names a text of the library
            if (!LibraryDocuments.isLibrary(path)) {
                roots.add(path);
                final IncludingFiles.Found found = IncludingFiles.SHARED.find(path, open, folders,
                        context.cancellation(), spent);
                roots.addAll(found.roots());
                whole &= found.complete();
            }
        }
        final int including = roots.size();
        open.stream().map(IncludingFiles.Open::path).filter(file -> !roots.contains(file)).limit(MAX_CANDIDATES)
                .toList().forEach(roots::add);
        int searched = 0;
        for (final VfsPath root : roots) {
            context.cancellation().checkCancelled();
            if (root.equals(context.path())) {
                searched++;
                continue;
            }
            if (searched == MAX_ROOTS || uses.size() >= MAX_REFERENCES || spent.getAsBoolean()) {
                return whole && searched >= including;
            }
            searched++;
            try (NavigationLoad other = NavigationLoad.openOther(context, root)) {
                if (other == null) {
                    whole = false;
                } else if (reads(other, homes)) {
                    collect(other, target, uses, declarations);
                }
            }
        }
        return whole;
    }

    /**
     * Reports whether a load read one of the declaring files.
     *
     * @param load the load of another file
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
     * Adds the uses and the declarations of a target in one load.
     *
     * @param load the load to search
     * @param target what is searched
     * @param uses the uses so far
     * @param declarations the declarations so far
     */
    private static void collect(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                @NotNull final Set<FileRange> uses, @NotNull final Set<FileRange> declarations) {
        for (final Site site : TargetSites.in(load, target)) {
            add(load, site, TargetSites.isDeclaration(site) ? declarations : uses);
        }
    }

    /**
     * Adds the range of a site unless the host cannot place it or the result is full.
     *
     * @param load the load of the site
     * @param site the site
     * @param result the ranges so far
     */
    private static void add(@NotNull final NavigationLoad load, @NotNull final Site site,
                            @NotNull final Set<FileRange> result) {
        final FileRange range = result.size() >= MAX_REFERENCES ? null : load.load().locate(site.span());
        if (range != null) {
            result.add(range);
        }
    }
}
