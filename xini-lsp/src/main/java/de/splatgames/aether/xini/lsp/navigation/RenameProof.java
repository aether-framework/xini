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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Proves that a rename changes names and no meaning, by loading every root again with the changed texts.
 *
 * <p>Diagnostics alone prove nothing: a name that moves under another declaration of the same type gives no error. So
 * every name of the old text is compared with the name at the same place of the new one. Names that meant the same
 * thing have to mean the same thing afterwards, and names that meant different things have to stay apart. No key may
 * take its value from another line, and no error may be new.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameProof {

    /**
     * Sites visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The load of the texts as they are.
     */
    @NotNull
    private final NavigationLoad before;

    /**
     * The load of the texts as they would be.
     */
    @NotNull
    private final NavigationLoad after;

    /**
     * The changes of each file.
     */
    @NotNull
    private final Map<ResourceId, Shift> shifts;

    /**
     * What each old target became.
     */
    @NotNull
    private final Map<Object, Object> forward = new HashMap<>();

    /**
     * What each new target was.
     */
    @NotNull
    private final Map<Object, Object> backward = new HashMap<>();

    /**
     * Creates the comparison of two loads.
     *
     * @param before the load of the texts as they are
     * @param after the load of the texts as they would be
     * @param shifts the changes of each file
     */
    private RenameProof(@NotNull final NavigationLoad before, @NotNull final NavigationLoad after,
                        @NotNull final Map<ResourceId, Shift> shifts) {
        this.before = before;
        this.after = after;
        this.shifts = shifts;
    }

    /**
     * Checks every load that a rename can reach.
     *
     * @param context the context of the request
     * @param scope the places and the roots of the rename
     * @param newName the name that the target gets
     * @return the refusal with the first place whose meaning would change, or {@code null} when none would
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static RenameRefusal check(@NotNull final FeatureContext context, @NotNull final RenameScope scope,
                               @NotNull final String newName) {
        final Map<ResourceId, Shift> shifts = new HashMap<>();
        scope.places().forEach((file, places) -> shifts.put(file, new Shift(places)));
        for (final VfsPath root : scope.roots()) {
            context.cancellation().checkCancelled();
            try (NavigationLoad before = NavigationLoad.openOther(context, root)) {
                if (before == null) {
                    return RenameScope.unread(UsesSearch.shown(root));
                }
                final Map<ResourceId, String> texts = texts(before, shifts);
                if (texts.isEmpty()) {
                    continue;
                }
                try (NavigationLoad after = NavigationLoad.openEdited(context, root, texts)) {
                    if (after == null || !after.files().equals(before.files())) {
                        return RenameRefusal.of("The files could not be read with the new name, so nothing was "
                                + "renamed.");
                    }
                    final RenameRefusal refusal = new RenameProof(before, after, shifts).compare(newName);
                    if (refusal != null) {
                        return refusal;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Writes the changes into the texts of a load.
     *
     * @param load the load
     * @param shifts the changes of each file
     * @return the changed texts of the changed files that the load reads
     */
    @NotNull
    @Unmodifiable
    private static Map<ResourceId, String> texts(@NotNull final NavigationLoad load,
                                                 @NotNull final Map<ResourceId, Shift> shifts) {
        final Map<ResourceId, String> texts = new HashMap<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            final Shift shift = shifts.get(document.unit().resource());
            if (shift != null) {
                texts.put(document.unit().resource(), shift.apply(document.text()));
            }
        }
        return Map.copyOf(texts);
    }

    /**
     * Compares the two loads.
     *
     * @param newName the name that the target gets
     * @return the refusal for the first difference, or {@code null} when there is none
     */
    @Nullable
    private RenameRefusal compare(@NotNull final String newName) {
        final RenameRefusal error = this.errors(newName);
        if (error != null) {
            return error;
        }
        for (final ResourceId file : this.before.files()) {
            final Place place = this.sites(file);
            if (place != null) {
                return this.refuse(place.file(), place.range(),
                        "`" + newName + "` would change what this name means, so nothing was renamed.");
            }
        }
        for (final ResourceId file : this.before.files()) {
            for (final XiniPath path : this.before.paths(file)) {
                this.before.cancellation().checkCancelled();
                final Place place = this.winner(path);
                if (place != null) {
                    return this.refuse(place.file(), place.range(),
                            "`" + newName + "` would change the value of this key, so nothing was renamed.");
                }
            }
        }
        return null;
    }

    /**
     * Finds the first error that only the new texts have.
     *
     * @param newName the name that the target gets
     * @return the refusal, or {@code null} when no error is new
     */
    @Nullable
    private RenameRefusal errors(@NotNull final String newName) {
        final Map<Error, Integer> known = new HashMap<>();
        final Map<SourceId, ResourceId> old = units(this.before);
        for (final Diagnostic diagnostic : this.before.diagnostics().errors()) {
            final Span span = diagnostic.anchorSpan();
            final ResourceId file = span == null ? null : old.get(span.unit());
            known.merge(new Error(String.valueOf(diagnostic.code()), file,
                    file == null ? null : this.shift(file).shifted(span.range())), 1, Integer::sum);
        }
        final Map<SourceId, ResourceId> fresh = units(this.after);
        for (final Diagnostic diagnostic : this.after.diagnostics().errors()) {
            this.after.cancellation().checkCancelled();
            final Span span = diagnostic.anchorSpan();
            final ResourceId file = span == null ? null : fresh.get(span.unit());
            final Integer count = known.computeIfPresent(new Error(String.valueOf(diagnostic.code()), file,
                    file == null ? null : span.range()), (_, left) -> left - 1);
            if (count == null || count < 0) {
                final String reason = "With `" + newName + "` there would be an error here: "
                        + diagnostic.message().toPlainString().lines().findFirst().orElse("");
                return file == null ? RenameRefusal.of(reason)
                        : this.refuse(file, this.shift(file).original(span.range()), reason);
            }
        }
        return null;
    }

    /**
     * Compares the names of one file.
     *
     * @param file the file
     * @return the old place of the first name whose meaning differs, or {@code null} when none does
     */
    @Nullable
    private Place sites(@NotNull final ResourceId file) {
        final Shift shift = this.shift(file);
        final Map<Spot, List<Site>> fresh = new LinkedHashMap<>();
        int count = 0;
        for (final Site site : this.after.index(file).all()) {
            fresh.computeIfAbsent(new Spot(site.getClass(), site.span().range(), site.nameSpan().range()),
                    _ -> new ArrayList<>(1)).add(site);
        }
        for (final Site site : this.before.index(file).all()) {
            if (++count % POLL_INTERVAL == 0) {
                this.before.cancellation().checkCancelled();
            }
            final Spot spot = new Spot(site.getClass(), shift.moved(site, site.span().range()),
                    shift.moved(site, site.nameSpan().range()));
            final List<Site> there = fresh.get(spot);
            if (there == null || !this.matches(Meaning.of(site), Meaning.of(there.removeFirst()))) {
                return new Place(file, site.nameSpan().range());
            }
            if (there.isEmpty()) {
                fresh.remove(spot);
            }
        }
        for (final Spot spot : fresh.keySet()) {
            return new Place(file, shift.original(spot.name()));
        }
        return null;
    }

    /**
     * Reports whether two names mean the same thing.
     *
     * @param old the meaning of a name before the rename
     * @param fresh the meaning of the name at the same place afterwards
     * @return whether the fixed parts are equal and each target became the same one as everywhere else
     */
    private boolean matches(@NotNull final Meaning old, @NotNull final Meaning fresh) {
        if (!old.fixed().equals(fresh.fixed()) || old.targets().size() != fresh.targets().size()) {
            return false;
        }
        for (int i = 0; i < old.targets().size(); i++) {
            final Object from = old.targets().get(i);
            final Object to = fresh.targets().get(i);
            final Object known = this.forward.putIfAbsent(from, to);
            final Object other = this.backward.putIfAbsent(to, from);
            if (known != null && !known.equals(to) || other != null && !other.equals(from)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares the lines that give a key its value.
     *
     * @param path the path of the key before the rename
     * @return the first line that takes another part afterwards, or {@code null} when all are the same
     */
    @Nullable
    private Place winner(@NotNull final XiniPath path) {
        final XiniPath renamed = this.forward.get(path) instanceof final XiniPath other ? other : path;
        final List<Declaration> old = this.before.occurrences(path);
        final List<Declaration> fresh = this.after.occurrences(renamed);
        for (int i = 0; i < old.size(); i++) {
            final Declaration line = old.get(i);
            if (old.size() != fresh.size() || line.ordinal() != fresh.get(i).ordinal()
                    || !line.resource().equals(fresh.get(i).resource())) {
                return new Place(line.resource(), line.keySpan().range());
            }
        }
        return null;
    }

    /**
     * Returns the changes of a file.
     *
     * @param file the file
     * @return its changes, none for a file that stays as it is
     */
    @NotNull
    private Shift shift(@NotNull final ResourceId file) {
        return this.shifts.getOrDefault(file, Shift.NONE);
    }

    /**
     * Refuses with a place of the old text.
     *
     * @param file the file
     * @param range the range in its old text
     * @param reason the reason
     * @return the refusal
     */
    @NotNull
    private RenameRefusal refuse(@NotNull final ResourceId file, @NotNull final TextRange range,
                                 @NotNull final String reason) {
        final XiniDocument document = this.before.load().graph().find(file);
        final FileRange host = document == null ? null
                : this.before.load().locate(Span.of(document.unit().id(), range));
        return new NameObstacle(file, range, host, reason, true).refusal();
    }

    /**
     * Lists the files of a load by the unit that its spans name.
     *
     * @param load the load
     * @return the files
     */
    @NotNull
    @Unmodifiable
    private static Map<SourceId, ResourceId> units(@NotNull final NavigationLoad load) {
        final Map<SourceId, ResourceId> units = new HashMap<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            if (document.unit().resource() != null) {
                units.put(document.unit().id(), document.unit().resource());
            }
        }
        return Map.copyOf(units);
    }

    /**
     * An error as far as both texts can have it.
     *
     * @param code the code
     * @param file the file, or {@code null} for an error without a place
     * @param range the range in the new text, or {@code null} for an error without a place
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Error(@NotNull String code, @Nullable ResourceId file, @Nullable TextRange range) {
    }

    /**
     * A place in an old text.
     *
     * @param file the file
     * @param range the range
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(@NotNull ResourceId file, @NotNull TextRange range) {
    }

    /**
     * Where a site of a new text is expected.
     *
     * @param type the kind of the site
     * @param range the range of the site
     * @param name the range of its name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Spot(@NotNull Class<?> type, @NotNull TextRange range, @NotNull TextRange name) {
    }

    /**
     * What a site says about the program.
     *
     * @param targets what the site names; a rename may give each of them another name
     * @param fixed what has to be the same after a rename
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Meaning(@NotNull @Unmodifiable List<Object> targets, @NotNull @Unmodifiable List<Object> fixed) {

        /**
         * Splits a site into what may and what must not change.
         *
         * @param site the site
         * @return its meaning
         */
        @NotNull
        static Meaning of(@NotNull final Site site) {
            return switch (site) {
                case final Site.KeyName key -> key(key.declaration());
                case final Site.KeyValue value -> key(value.declaration());
                case final Site.SectionName section -> of(List.of(section.section().path()));
                case final Site.IncludePath include -> of(List.of(), include.edge().target(), include.edge().outcome());
                case final Site.KeyRead read -> of(List.of(read.target().path()), read.target().definingFile());
                case final Site.KeyWrite write -> of(List.of(write.target().path()), write.target().definingFile());
                case final Site.SectionRead read -> of(List.of(read.target().path()), read.definingFile());
                case final Site.ItemUse use when use.alias() != null -> of(List.of(
                        new NameTarget.ItemTarget(use.item()), new NameTarget.AliasTarget(use.file(),
                                use.alias().range())));
                case final Site.QuantityName name when name.alias() != null -> of(List.of(
                        new NameTarget.QuantityTarget(name.declaration().resource(), name.declaration().name()),
                        new NameTarget.AliasTarget(name.file(), name.alias().range())));
                case final Site.VariantName variant -> named(site, variant.declaration());
                case final Site.LocalName local ->
                        named(site, local.parameter(), local.declaration(), local.assigned());
                case final Site.FieldName field -> named(site, field.declaration(), field.assigned());
                case final Site.MethodName method -> named(site, method.method(), method.declaration());
                case final Site.UnitName unit -> named(site, unit.isDeclaration(), unit.count());
                case Site.ItemUse _, Site.ItemName _, Site.QuantityName _ -> named(site);
                case final Site.BuiltInType type -> of(List.of(), type.declaration(), type.annotation());
                case final Site.BuiltInName name -> of(List.of(), name.kind(), name.declaration());
                case final Site.BuiltInUnit unit -> of(List.of(), unit.unit(), unit.type());
                case final Site.CallName call -> of(call.key() == null ? List.of() : List.of(call.key()),
                        call.method(), call.declaration());
                case final Site.ModulePart part when part.target() != null ->
                        of(List.of(new Symbol(part.module(), part.target())), part.target());
                case final Site.ModulePart part -> of(List.of(), part.module(), part.target());
                case final Site.HeaderName header -> of(List.of(new Symbol(header.name(),
                        header.file())), header.module());
                case final Site.SymbolUse symbol -> of(List.of(new Symbol(symbol.name(),
                        symbol.file())), symbol.state());
                case final Site.DirectiveWord word -> of(List.of(), word.directive());
                case final Site.OverrideWord word -> of(List.of(word.path()), word.what());
                case final Site.AllowAttribute allow -> of(List.of(), allow.lints());
                case Site.Wildcard _ -> of(List.of());
            };
        }

        /**
         * Returns the meaning of a line that sets a key.
         *
         * @param declaration the line
         * @return its meaning
         */
        @NotNull
        private static Meaning key(@NotNull final Declaration declaration) {
            return of(List.of(declaration.path()), declaration.ordinal());
        }

        /**
         * Returns the meaning of a name that a script or a unit declares.
         *
         * @param site the site
         * @param fixed what must not change
         * @return its meaning
         */
        @NotNull
        private static Meaning named(@NotNull final Site site, @Nullable final Object... fixed) {
            final NameTarget target = NameTarget.nominal(site);
            return of(target == null ? List.of() : List.of(target), fixed);
        }

        /**
         * Builds a meaning.
         *
         * @param targets what the site names
         * @param fixed what must not change
         * @return the meaning
         */
        @NotNull
        private static Meaning of(@NotNull final List<Object> targets, @Nullable final Object... fixed) {
            return new Meaning(targets, Arrays.asList(fixed));
        }
    }

    /**
     * The name of a preprocessor symbol.
     *
     * @param name the name
     * @param file the file it belongs to
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Symbol(@NotNull String name, @NotNull ResourceId file) {
    }

    /**
     * The changes of one file, and where its other text moves by them.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Shift {

        /**
         * The changes of a file that stays as it is.
         */
        @NotNull
        private static final Shift NONE = new Shift(List.of());

        /**
         * The changes in the order of the text.
         */
        @NotNull
        @Unmodifiable
        private final List<NamePlace> places;

        /**
         * The start of each change in the new text.
         */
        private final int @NotNull [] starts;

        /**
         * The packed ranges of the shorthands that become a pair.
         */
        @NotNull
        private final Set<Long> pairs = new HashSet<>();

        /**
         * Orders the changes of one file.
         *
         * @param places the changes, none of which overlaps another
         */
        private Shift(@NotNull final List<NamePlace> places) {
            this.places = places.stream().sorted(Comparator.comparingInt(place -> place.range().start())).toList();
            this.starts = new int[this.places.size()];
            int delta = 0;
            for (int i = 0; i < this.starts.length; i++) {
                final NamePlace place = this.places.get(i);
                this.starts[i] = place.range().start() + delta;
                delta += place.delta();
                if (place.pair()) {
                    this.pairs.add(place.range().packed());
                }
            }
        }

        /**
         * Writes the changes into a text.
         *
         * @param text the old text
         * @return the new text
         */
        @NotNull
        String apply(@NotNull final String text) {
            final StringBuilder result = new StringBuilder(text.length() + this.places.size() * 8);
            int from = 0;
            for (final NamePlace place : this.places) {
                result.append(text, from, place.range().start()).append(place.replacement());
                from = place.range().end();
            }
            return result.append(text, from, text.length()).toString();
        }

        /**
         * Moves a range of the old text.
         *
         * @param range the range
         * @return the range in the new text
         */
        @NotNull
        TextRange shifted(@NotNull final TextRange range) {
            return TextRange.of(this.shifted(range.start()), this.shifted(range.end()));
        }

        /**
         * Moves a range of a site. In a shorthand that becomes a pair the field is the first word, the local the last.
         *
         * @param site the site
         * @param range the range of the site or of its name
         * @return the range in the new text
         */
        @NotNull
        TextRange moved(@NotNull final Site site, @NotNull final TextRange range) {
            final TextRange whole = this.shifted(range);
            if (!this.pairs.contains(range.packed())) {
                return whole;
            }
            final String text = this.places.get(this.changeAt(range.start(), false)).replacement();
            final int colon = text.indexOf(':');
            return site instanceof Site.FieldName ? TextRange.of(whole.start(), whole.start() + colon)
                    : TextRange.of(whole.start() + colon + 2, whole.end());
        }

        /**
         * Finds the range of the old text that a range of the new one came from.
         *
         * @param range a range of the new text
         * @return the old range; all of the old name for a part of a new one
         */
        @NotNull
        TextRange original(@NotNull final TextRange range) {
            final int start = this.original(range.start(), false);
            return TextRange.of(start, Math.max(start, this.original(range.end(), true)));
        }

        /**
         * Moves an offset of the old text. One inside a changed name keeps its distance to the end of the name, because
         * an error about something missing marks the last character before the gap.
         *
         * @param offset the offset
         * @return the offset in the new text
         */
        private int shifted(final int offset) {
            int low = 0;
            int high = this.places.size();
            while (low < high) {
                final int middle = low + high >>> 1;
                if (this.places.get(middle).range().end() <= offset) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            if (low < this.starts.length && this.places.get(low).range().start() < offset) {
                final NamePlace around = this.places.get(low);
                return this.starts[low]
                        + Math.max(0, around.replacement().length() - (around.range().end() - offset));
            }
            if (low == 0) {
                return offset;
            }
            final NamePlace last = this.places.get(low - 1);
            return this.starts[low - 1] + last.replacement().length() + offset - last.range().end();
        }

        /**
         * Moves an offset of the new text back.
         *
         * @param offset the offset
         * @param end whether it ends a range
         * @return the offset in the old text
         */
        private int original(final int offset, final boolean end) {
            final int index = this.changeAt(offset, true);
            if (index < 0) {
                return offset;
            }
            final NamePlace place = this.places.get(index);
            final int inside = offset - this.starts[index];
            if (inside == 0) {
                return place.range().start();
            }
            return inside < place.replacement().length() ? end ? place.range().end() : place.range().start()
                    : place.range().end() + inside - place.replacement().length();
        }

        /**
         * Finds the last change that starts at an offset or before it.
         *
         * @param offset the offset
         * @param fresh whether the offset counts in the new text
         * @return the index of the change, or {@code -1} when all start later
         */
        private int changeAt(final int offset, final boolean fresh) {
            int low = 0;
            int high = this.places.size();
            while (low < high) {
                final int middle = low + high >>> 1;
                if ((fresh ? this.starts[middle] : this.places.get(middle).range().start()) <= offset) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low - 1;
        }
    }
}
