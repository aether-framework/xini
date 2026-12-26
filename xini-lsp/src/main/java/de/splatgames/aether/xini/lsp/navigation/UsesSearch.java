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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * One search for the uses of a name in all files that can use it.
 *
 * <p>A limit or a file that cannot be read never ends the search with an error. It keeps what was found and notes the
 * first reason why something may be missing.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UsesSearch {

    /**
     * Longest time for the search in other files, in seconds.
     */
    static final long SECONDS = 5;

    /**
     * Largest number of open documents without a matching include line whose loads are opened all the same.
     */
    private static final int MAX_CANDIDATES = 64;

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * Whether declarations are listed.
     */
    private final boolean declarations;

    /**
     * Tells whether the time for the search is over.
     */
    @NotNull
    private final BooleanSupplier spent;

    /**
     * What was found so far.
     */
    @NotNull
    private final UsesFound found = new UsesFound();

    /**
     * The first reason why a use may be missing, or {@code null}.
     */
    @Nullable
    private String reason;

    /**
     * Creates a search.
     *
     * @param context the context of the request
     * @param declarations whether declarations are listed
     * @param spent tells whether the time for the search is over
     */
    UsesSearch(@NotNull final FeatureContext context, final boolean declarations,
               @NotNull final BooleanSupplier spent) {
        this.context = context;
        this.declarations = declarations;
        this.spent = spent;
    }

    /**
     * Creates the measure of the time for one search, which starts now.
     *
     * @return tells whether the time is over
     */
    @NotNull
    static BooleanSupplier budget() {
        final long start = System.nanoTime();
        return () -> System.nanoTime() - start > TimeUnit.SECONDS.toNanos(SECONDS);
    }

    /**
     * Returns the name of a file for a message.
     *
     * @param file the file
     * @return its path on disk, or its address when it has none
     */
    @NotNull
    static String shown(@NotNull final VfsPath file) {
        final Path path = file.resource().toPath();
        return path == null ? file.value() : shown(path);
    }

    /**
     * Returns a path for a message.
     *
     * @param path the path
     * @return the path, with the drive letter as Windows writes it
     */
    @NotNull
    static String shown(@NotNull final Path path) {
        return upperDrive(path.toString());
    }

    /**
     * Writes the drive letter of a Windows path in upper case. The canonical address of a file holds it in lower case,
     * and Windows shows it in upper case.
     *
     * <p>The same rule stands in two places of the tests, which compare addresses and not paths:
     * {@code DriveLetters.upper} of this module and {@code EditorServer.upperDrive} of {@code xini-conformance}. A
     * change of one of the three is checked against the other two.
     *
     * @param path the text of a path
     * @return the text, unchanged unless it starts with a drive letter and a colon
     */
    @NotNull
    static String upperDrive(@NotNull final String path) {
        return path.length() > 2 && path.charAt(0) >= 'a' && path.charAt(0) <= 'z' && path.charAt(1) == ':'
                && path.charAt(2) == '\\' ? Character.toUpperCase(path.charAt(0)) + path.substring(1) : path;
    }

    /**
     * Searches the uses of the name at a caret.
     *
     * @param offset the caret in UTF-16 units
     * @return the places, none when no name is there
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    NameUses at(final int offset) {
        if (LibraryDocuments.isLibraryDocument(this.context)) {
            return NameUses.NONE;
        }
        try (NavigationLoad own = NavigationLoad.open(this.context)) {
            if (own == null) {
                return new NameUses(List.of(), "`" + shown(this.context.path())
                        + "` could not be loaded, so its names have no known uses.");
            }
            final PreprocessorSymbols.Symbol symbol = PreprocessorSymbols.at(own, offset);
            if (symbol != null) {
                return this.symbol(own, symbol.name());
            }
            final List<Span> parameter = TypeParameters.at(own, offset);
            if (!parameter.isEmpty()) {
                return this.parameter(own, parameter);
            }
            final HiddenUses hidden = new HiddenUses(own, this.spent);
            final Site site = own.meantAt(offset);
            final NameTarget target = NameTarget.of(own, site);
            final HiddenUses.Searched searched = site == null || target == null ? hidden.at(offset)
                    : new HiddenUses.Searched(target, HiddenUses.name(own, target, site),
                    NameTarget.declaringFiles(own, target, site.file()), NameTarget.onlyFile(own, target));
            if (searched == null) {
                final String name = hidden.unclear(offset);
                return name == null ? NameUses.NONE : new NameUses(List.of(), "It is not known what `" + name
                        + "` means here in `" + shown(this.context.path())
                        + "`, because no active line reads it, so its uses are not known.");
            }
            this.collect(own, searched.target());
            hidden.visit(own, this.context.path(), searched, this.found);
            // a name that cannot leave its file has every use in the loads of that file
            if (searched.only() == null) {
                this.others(searched, hidden);
            }
            this.miss(hidden.reason(searched));
            if (this.found.isFull()) {
                this.miss("`" + searched.name() + "` from `" + shown(VfsPath.of(searched.homes().iterator().next()))
                        + "` has more uses than the " + XiniReferences.MAX_REFERENCES + " that one search lists.");
            }
            return new NameUses(this.found.places(this.declarations), this.reason);
        }
    }

    /**
     * Notes why a use may be missing, unless something is noted already.
     *
     * @param why the reason for the user, or {@code null}
     */
    private void miss(@Nullable final String why) {
        this.reason = this.reason == null ? why : this.reason;
    }

    /**
     * Lists the places of a preprocessor symbol, which never leaves its file.
     *
     * @param own the load of the requesting document
     * @param name the symbol
     * @return the places
     */
    @NotNull
    private NameUses symbol(@NotNull final NavigationLoad own, @NotNull final String name) {
        final ActiveItems items = items(own);
        final List<NameUses.Place> places = new ArrayList<>();
        for (final FileRange range : PreprocessorSymbols.references(own, name, this.declarations)) {
            places.add(new NameUses.Place(range, !items.isActive(range.range().start())));
        }
        return new NameUses(places, places.size() < XiniReferences.MAX_REFERENCES ? null : "`" + name + "` in `"
                + shown(this.context.path()) + "` has more uses than the " + XiniReferences.MAX_REFERENCES
                + " that one search lists.");
    }

    /**
     * Lists the places of a type parameter, which never leaves its item.
     *
     * @param own the load of the requesting document
     * @param spans the declaration and then the uses
     * @return the places
     */
    @NotNull
    private NameUses parameter(@NotNull final NavigationLoad own, @NotNull final List<Span> spans) {
        final ActiveItems items = items(own);
        for (final Span span : spans) {
            final FileRange range = own.load().locate(span);
            if (range != null) {
                this.found.add(range, !items.isActive(span.start()), span.equals(spans.getFirst()));
            }
        }
        return new NameUses(this.found.places(this.declarations), null);
    }

    /**
     * Returns the branches of the requesting document.
     *
     * @param own its load
     * @return the branches
     */
    @NotNull
    private static ActiveItems items(@NotNull final NavigationLoad own) {
        return own.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(own.load().key(), own.document()));
    }

    /**
     * Adds the places of a target in one load.
     *
     * @param load the load to search
     * @param target what is searched
     */
    private void collect(@NotNull final NavigationLoad load, @NotNull final NameTarget target) {
        for (final Site site : TargetSites.in(load, target)) {
            final FileRange range = this.found.isFull() ? null : load.load().locate(site.span());
            if (range != null) {
                this.found.add(range, false, TargetSites.isDeclaration(site));
            }
        }
    }

    /**
     * Adds what the loads of other files hold that read a declaring file.
     *
     * @param searched what is searched
     * @param hidden the search in the branches that are not active
     */
    private void others(@NotNull final HiddenUses.Searched searched, @NotNull final HiddenUses hidden) {
        final List<IncludingFiles.Open> open = IncludingFiles.open(this.context,
                (@NotNull final String file) -> this.miss(unread(file)));
        if (open == null) {
            return;
        }
        final Set<VfsPath> including = this.including(searched, open);
        final Set<VfsPath> roots = new LinkedHashSet<>(including);
        open.stream().map(IncludingFiles.Open::path).filter(file -> !roots.contains(file)).limit(MAX_CANDIDATES)
                .toList().forEach(roots::add);
        int read = 0;
        for (final VfsPath root : roots) {
            this.context.cancellation().checkCancelled();
            if (root.equals(this.context.path())) {
                read++;
                continue;
            }
            final boolean includes = including.contains(root);
            if (read == XiniReferences.MAX_ROOTS || this.found.isFull() || this.spent.getAsBoolean()) {
                if (includes) {
                    this.miss(read == XiniReferences.MAX_ROOTS ? "At least " + including.size()
                            + " files can use this name, and one search reads at most " + XiniReferences.MAX_ROOTS
                            + ". `" + shown(root) + "` is one that was not read, so uses may be missing."
                            : "The search for this name took longer than " + SECONDS + " seconds. `" + shown(root)
                            + "` is one file that was not read by then, so uses may be missing.");
                }
                return;
            }
            read++;
            try (NavigationLoad other = NavigationLoad.openOther(this.context, root)) {
                if (other == null) {
                    if (exists(root)) {
                        this.miss(unread(shown(root)));
                    }
                    continue;
                }
                final boolean reads = searched.isReadBy(other);
                if (reads) {
                    this.collect(other, searched.target());
                }
                if (reads || includes) {
                    hidden.visit(other, root, searched, this.found);
                }
            }
        }
    }

    /**
     * Finds the files that include a declaring one.
     *
     * @param searched what is searched
     * @param open the documents that the editor has open
     * @return the declaring files and those that include them
     */
    @NotNull
    private Set<VfsPath> including(@NotNull final HiddenUses.Searched searched,
                                   @NotNull final List<IncludingFiles.Open> open) {
        final List<Path> folders = IncludingFiles.folders(this.context);
        final Set<VfsPath> roots = new LinkedHashSet<>();
        for (final ResourceId home : searched.homes()) {
            final VfsPath path = VfsPath.of(home);
            // no include line names a text of the library
            if (LibraryDocuments.isLibrary(path)) {
                continue;
            }
            roots.add(path);
            final IncludingFiles.Found including = IncludingFiles.SHARED.find(path, open, folders,
                    this.context.cancellation(), this.spent);
            roots.addAll(including.roots());
            if (including.unread() != null) {
                this.miss(unread(shown(including.unread())));
            }
            if (!including.complete()) {
                this.miss((this.spent.getAsBoolean() ? "The search for the files that include others took longer than "
                        + SECONDS + " seconds" : IncludingFiles.TOO_MANY) + ", so uses of names from `" + shown(path)
                        + "` may be missing.");
            }
        }
        return roots;
    }

    /**
     * Says that a file that may hold uses cannot be read.
     *
     * @param file the file
     * @return the reason
     */
    @NotNull
    private static String unread(@NotNull final String file) {
        return "`" + file + "` may use this name and cannot be read, so uses may be missing.";
    }

    /**
     * Reports whether a file is there.
     *
     * @param file the file
     * @return {@code false} when it is on no disk or was deleted
     */
    private static boolean exists(@NotNull final VfsPath file) {
        final Path path = file.resource().toPath();
        return path != null && Files.exists(path, LinkOption.NOFOLLOW_LINKS);
    }
}
