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

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Finds the uses of a name that a load as written passes over.
 *
 * <p>A load knows no meaning for a name in a branch that is not active, and none for one in a value that a later line
 * of the same file replaces. This search reads the files again as if such a branch were active or the other lines were
 * not there, with a text in which every other character keeps its offset. What a name means is therefore answered by
 * the model and never guessed from its spelling. Only files that spell the name in such a place are read again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class HiddenUses {

    /**
     * Largest number of loads that are opened for one request.
     */
    private static final int MAX_LOADS = 256;

    /**
     * Largest number of files whose loads try to give one place a meaning.
     */
    private static final int MAX_TRIES = 3;

    /**
     * The load of the requesting document.
     */
    @NotNull
    private final NavigationLoad own;

    /**
     * Tells whether the time for the search is over.
     */
    @NotNull
    private final BooleanSupplier spent;

    /**
     * The files that were looked at.
     */
    @NotNull
    private final Map<ResourceId, FileView> views = new HashMap<>();

    /**
     * The places that spell the name and that a load passes over, by file.
     */
    @NotNull
    private final Map<ResourceId, List<Spot>> spots = new LinkedHashMap<>();

    /**
     * The declarations without which the target does not exist, by file. They are empty when it is declared as written.
     */
    @NotNull
    private final Map<ResourceId, List<Integer>> forced = new LinkedHashMap<>();

    /**
     * How many loads were opened.
     */
    private int loads;

    /**
     * The first file that was left out because a limit was reached, or {@code null}.
     */
    @Nullable
    private VfsPath left;

    /**
     * Creates a search.
     *
     * @param own the load of the requesting document
     * @param spent tells whether the time for the search is over
     */
    HiddenUses(@NotNull final NavigationLoad own, @NotNull final BooleanSupplier spent) {
        this.own = own;
        this.spent = spent;
    }

    /**
     * Finds what a caret means in a place that the load of its document passes over.
     *
     * @param offset the caret
     * @return what it means, or {@code null} when it stands in no such place or its meaning is not known
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    Searched at(final int offset) {
        final XiniDocument document = PreprocessorSymbols.document(this.own);
        final FileView view = document == null ? null : this.view(this.own, document, true);
        if (view == null || !view.isPassedOver(offset)) {
            return null;
        }
        final Map<ResourceId, BranchChoice> choices = new LinkedHashMap<>();
        choices.put(view.resource(), new BranchChoice(view));
        choices.get(view.resource()).add(offset);
        final Set<ResourceId> files = new LinkedHashSet<>();
        for (final XiniDocument read : this.own.load().graph().documents()) {
            final FileView other = this.view(this.own, read, true);
            if (other != null) {
                files.add(other.resource());
            }
        }
        this.includes(files, choices);
        try (NavigationLoad load = this.open(this.own.context().path(), choices)) {
            final Site site = load == null ? null : load.meantAt(offset);
            final NameTarget target = load == null ? null : NameTarget.of(load, site);
            if (site == null || target == null) {
                return null;
            }
            boolean written = false;
            for (final Site found : TargetSites.in(load, target)) {
                final FileView declaring = TargetSites.isDeclaration(found) ? this.views.get(found.file()) : null;
                if (declaring == null || declaring.knows(found.nameSpan().range())) {
                    written |= declaring != null;
                } else {
                    this.forced.computeIfAbsent(found.file(), _ -> new ArrayList<>()).add(found.span().start());
                }
            }
            if (written) {
                this.forced.clear();
            }
            return new Searched(target, name(load, target, site),
                    NameTarget.declaringFiles(load, target, site.file()), NameTarget.onlyFile(load, target));
        }
    }

    /**
     * Finds the name under a caret whose meaning is not known.
     *
     * @param offset the caret
     * @return the name as written, or {@code null} when none stands there in a script that the load passes over
     */
    @Nullable
    String unclear(final int offset) {
        final XiniDocument document = PreprocessorSymbols.document(this.own);
        final FileView view = this.views.get(this.own.document());
        if (document == null || view == null || !view.isPassedOver(offset)) {
            return null;
        }
        final List<SyntaxToken> names = TypeParameters.tokens(this.own, this.own.document(), document, offset);
        return names.isEmpty() ? null : names.getFirst().text();
    }

    /**
     * Returns the normalized name of a target.
     *
     * @param load the load of the site
     * @param target the target
     * @param site a site of the target
     * @return the name, of a path the last part
     */
    @NotNull
    static String name(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                       @NotNull final Site site) {
        return ScriptIdentifiers.normalize(target instanceof final NameTarget.PathTarget path ? path.path().last()
                : load.text(site.file(), site.nameSpan()));
    }

    /**
     * Searches the files of a load again for what the load passed over.
     *
     * @param base the load, which reads every file as it is written
     * @param root its root
     * @param searched what is searched
     * @param found receives the places
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    void visit(@NotNull final NavigationLoad base, @NotNull final VfsPath root, @NotNull final Searched searched,
               @NotNull final UsesFound found) {
        final Set<ResourceId> files = new LinkedHashSet<>();
        boolean again = this.scan(base, searched, files, true) && !searched.isReadBy(base) || !this.forced.isEmpty();
        boolean declared = !this.forced.isEmpty();
        final Set<Spot> tried = new HashSet<>();
        while (true) {
            final Map<ResourceId, BranchChoice> choices = new LinkedHashMap<>();
            for (final ResourceId file : files) {
                choices.put(file, new BranchChoice(this.views.get(file)));
                if (declared) {
                    this.forced.getOrDefault(file, List.of()).forEach(choices.get(file)::add);
                }
            }
            final List<Spot> round = this.choose(files, choices, tried);
            if (round.isEmpty() && !again) {
                if (!declared) {
                    return;
                }
                // in the other branches the declaration does not exist, but another one of the same name can
                declared = false;
                continue;
            }
            again = false;
            if (!searched.isReadBy(base)) {
                this.includes(files, choices);
            }
            if (choices.values().stream().allMatch(BranchChoice::isEmpty)) {
                continue;
            }
            if (this.loads == MAX_LOADS || this.spent.getAsBoolean()) {
                this.left = this.left == null ? root : this.left;
                return;
            }
            tried.addAll(round);
            try (NavigationLoad load = this.open(root, choices)) {
                if (load != null) {
                    this.scan(load, searched, files, false);
                    this.collect(load, searched, found);
                    this.settle(load, round, declared, searched.isReadBy(load));
                }
            }
        }
    }

    /**
     * Returns why a use may be missing.
     *
     * @param searched what was searched
     * @return the reason for the user, or {@code null} when the meaning of every place is known
     */
    @Nullable
    String reason(@NotNull final Searched searched) {
        if (this.left != null) {
            return "Not every branch that is not active could be searched for `" + searched.name() + "`. `"
                    + UsesSearch.shown(this.left) + "` is one file with such a branch, so uses may be missing.";
        }
        for (final Map.Entry<ResourceId, List<Spot>> file : this.spots.entrySet()) {
            for (final Spot spot : file.getValue()) {
                if (spot.firm && !spot.settled && spot.relevant) {
                    final FileView view = this.views.get(file.getKey());
                    final int start = spot.range.start();
                    final long line = 1 + view.text().substring(0, start).chars().filter(c -> c == '\n').count();
                    return "`" + searched.name() + "` also stands in line " + line + " of `"
                            + UsesSearch.shown(VfsPath.of(file.getKey())) + "`, "
                            + (view.items().isActive(start) ? "in a value that another line replaces"
                            : "in a branch that is not active")
                            + ", and it is not known what it means there, so a use may be missing.";
                }
            }
        }
        return null;
    }

    /**
     * Looks at the files of a load that spell the name.
     *
     * @param load the load
     * @param searched what is searched
     * @param files receives the files
     * @param written whether the load reads every file as it is written
     * @return whether a file spells the name
     */
    private boolean scan(@NotNull final NavigationLoad load, @NotNull final Searched searched,
                         @NotNull final Set<ResourceId> files, final boolean written) {
        boolean spelled = false;
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId file = document.unit().resource();
            if (file == null || files.contains(file) || document.level() != XiniLevel.XINI
                    || searched.only() != null && !searched.only().equals(file)) {
                continue;
            }
            load.cancellation().checkCancelled();
            final boolean spells = ScriptIdentifiers.normalize(document.text()).contains(searched.name());
            // an include line that is not active matters without the name too
            if (!spells && !document.text().contains("#include")) {
                continue;
            }
            final FileView view = this.view(load, document, written);
            if (view == null) {
                continue;
            }
            files.add(file);
            spelled |= spells;
            if (!this.spots.containsKey(file)) {
                final List<Spot> hidden = new ArrayList<>();
                if (spells && view.hidesSomething()) {
                    for (final NameObstacle place : NameScan.passedOver(load, searched.target(), searched.name(),
                            file, document, view::isPassedOver)) {
                        if (!view.knows(place.range())) {
                            hidden.add(new Spot(file, place.range(), place.firm()));
                        }
                    }
                }
                this.spots.put(file, hidden);
            }
        }
        return spelled;
    }

    /**
     * Returns the view of a file and looks at it when nobody has yet.
     *
     * @param load a load that reads the file as it is written
     * @param document the file
     * @param written whether the load reads every file as it is written
     * @return the view, or {@code null} for a file that the editor cannot place and for an INI file
     */
    @Nullable
    private FileView view(@NotNull final NavigationLoad load, @NotNull final XiniDocument document,
                          final boolean written) {
        final ResourceId file = document.unit().resource();
        if (file == null || document.level() != XiniLevel.XINI) {
            return null;
        }
        FileView view = this.views.get(file);
        if (view == null) {
            view = FileView.of(load, document, written);
            if (view != null) {
                this.views.put(file, view);
            }
        }
        return view;
    }

    /**
     * Chooses as many open places as one load can read.
     *
     * @param files the files of the load
     * @param choices the choice for each file, which grows
     * @param tried the places that were read with this root already
     * @return the chosen places, empty when none is left
     */
    @NotNull
    private List<Spot> choose(@NotNull final Set<ResourceId> files,
                              @NotNull final Map<ResourceId, BranchChoice> choices, @NotNull final Set<Spot> tried) {
        final List<Spot> round = new ArrayList<>();
        for (final ResourceId file : files) {
            for (final Spot spot : this.spots.getOrDefault(file, List.of())) {
                if (!spot.settled && spot.tries < MAX_TRIES && !tried.contains(spot)
                        && choices.get(file).add(spot.range.start())) {
                    round.add(spot);
                }
            }
        }
        return round;
    }

    /**
     * Chooses the branches with include lines that can be read beside what is chosen.
     *
     * @param files the files of the load
     * @param choices the choice for each file, which grows
     */
    private void includes(@NotNull final Set<ResourceId> files,
                          @NotNull final Map<ResourceId, BranchChoice> choices) {
        for (final ResourceId file : files) {
            final FileView view = this.views.get(file);
            for (final int include : view.includes()) {
                choices.computeIfAbsent(file, _ -> new BranchChoice(view)).add(include);
            }
        }
    }

    /**
     * Opens a load with the chosen branches.
     *
     * @param root its root
     * @param choices the choice for each file
     * @return the load, or {@code null} when the model did not read the root
     */
    @Nullable
    private NavigationLoad open(@NotNull final VfsPath root, @NotNull final Map<ResourceId, BranchChoice> choices) {
        this.loads++;
        final Map<ResourceId, String> texts = new HashMap<>();
        choices.forEach((file, choice) -> {
            if (!choice.isEmpty()) {
                texts.put(file, choice.text());
            }
        });
        return NavigationLoad.openEdited(this.own.context(), root, texts);
    }

    /**
     * Adds the places that a load with chosen branches knows and the load as written does not.
     *
     * @param load the load with chosen branches
     * @param searched what is searched
     * @param found receives the places
     */
    private void collect(@NotNull final NavigationLoad load, @NotNull final Searched searched,
                         @NotNull final UsesFound found) {
        for (final Site site : TargetSites.in(load, searched.target())) {
            final FileView view = this.views.get(site.file());
            final TextRange range = site.span().range();
            if (view != null && !view.knows(site.nameSpan().range())) {
                found.add(new FileRange(view.file(), range), !view.items().isActive(range.start()),
                        TargetSites.isDeclaration(site));
            }
        }
    }

    /**
     * Notes which places a load gave a meaning.
     *
     * @param load the load with chosen branches
     * @param round the places that it was to read
     * @param declared whether the target exists in the load
     * @param relevant whether the load reads a file that declares the target
     */
    private void settle(@NotNull final NavigationLoad load, @NotNull final List<Spot> round, final boolean declared,
                        final boolean relevant) {
        final Map<ResourceId, Set<Long>> known = new HashMap<>();
        for (final Spot spot : round) {
            final Set<Long> names = known.computeIfAbsent(spot.file, file -> NameScan.known(load.index(file)));
            boolean settled = names.contains(spot.range.packed());
            for (final Site site : load.index(spot.file).within(spot.range)) {
                settled |= spot.range.contains(site.nameSpan().range())
                        && names.contains(site.nameSpan().range().packed());
            }
            spot.settled = settled || !spot.firm || !declared && !this.forced.isEmpty();
            spot.relevant |= relevant;
            spot.tries++;
        }
    }

    /**
     * What a request searches.
     *
     * @param target the target
     * @param name its normalized name, of a path the last part
     * @param homes the files that declare it
     * @param only the file that no use can leave, or {@code null} when other files can use it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Searched(@NotNull NameTarget target, @NotNull String name, @NotNull Set<ResourceId> homes,
                    @Nullable ResourceId only) {

        /**
         * Reports whether a load read one of the declaring files.
         *
         * @param load a load
         * @return whether the load's source graph holds one of them
         */
        boolean isReadBy(@NotNull final NavigationLoad load) {
            for (final ResourceId home : this.homes) {
                if (load.load().graph().find(home) != null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * A place that spells the name and that a load as written passes over.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Spot {

        /**
         * The file.
         */
        @NotNull
        private final ResourceId file;

        /**
         * The place.
         */
        @NotNull
        private final TextRange range;

        /**
         * Whether a name there means something, so that an unknown meaning can hide a use.
         */
        private final boolean firm;

        /**
         * Whether the meaning is known now.
         */
        private boolean settled;

        /**
         * Whether a load that reads a declaring file has tried.
         */
        private boolean relevant;

        /**
         * How many loads have tried.
         */
        private int tries;

        /**
         * Creates a place whose meaning is not known.
         *
         * @param file the file
         * @param range the place
         * @param firm whether a name there means something
         */
        private Spot(@NotNull final ResourceId file, @NotNull final TextRange range, final boolean firm) {
            this.file = file;
            this.range = range;
            this.firm = firm;
        }
    }
}
