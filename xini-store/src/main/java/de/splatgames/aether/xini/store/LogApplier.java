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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.anchor.AnchorMap;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.internal.CommentRemoval;
import de.splatgames.aether.xini.store.internal.EditedText;
import de.splatgames.aether.xini.store.internal.ItemExtent;
import de.splatgames.aether.xini.store.internal.LineStyle;
import de.splatgames.aether.xini.store.internal.StyleInference;
import de.splatgames.aether.xini.store.internal.TextChange;
import de.splatgames.aether.xini.store.internal.TreeEdits;
import de.splatgames.aether.xini.store.internal.XiniAnchors;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Translates one file's validated pending changes into one conflict-checked tree-edit batch.
 *
 * <p>Insertion lines at one logical point are grouped in first-appearance order, matching the planner's placement
 * contract. The document editor performs a similar translation for interactive operations; both paths deliberately keep
 * their own lifecycle and validation because a save consumes a complete immutable change log. The two copies of the
 * insertion translation are {@code LogApplier} and {@code DocumentEditSession#recordAdditions}; a change to the
 * grouping or placement rule in one belongs in the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogApplier {

    /**
     * Number of pending changes between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Bounded reason retained when a validated log no longer applies.
     */
    @NotNull
    private static final String APPLY_FAILURE = "the validated change log does not apply to the loaded tree";

    /**
     * Prevents construction of the stateless namespace.
     */
    private LogApplier() {
        throw new AssertionError("no instances");
    }

    /**
     * Applies changes that target the supplied loaded document.
     *
     * @param document loaded document whose tree supplies every coordinate
     * @param changes changes in log order
     * @param cancellation cooperative cancellation token
     * @return edited text and secret sites, or a bounded failure
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the document has no loaded image
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Applied apply(@NotNull final XiniDocument document, @NotNull final List<PendingChange> changes,
                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (document.image() == null) {
            throw new IllegalArgumentException("document must have a loaded image");
        }
        final ResourceId resource = document.image().resource();
        final TreeEdits edits = TreeEdits.on(document.syntax());
        final AnchorMap anchors = XiniAnchors.map(document.syntax(), cancellation);
        final LineStyle fallback = StyleInference.fallbackForInsertion(
                document.syntax(), document.image().lineEnding(), cancellation);
        final List<Site> secretSites = new ArrayList<>();
        final Map<InsertionPoint, InsertionGroup> insertions = new LinkedHashMap<>();
        try {
            for (int index = 0; index < changes.size(); index++) {
                if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final PendingChange change = Objects.requireNonNull(changes.get(index),
                        "changes contains null at index " + index);
                for (final WriteTarget target : change.targets()) {
                    if (!target.file().equals(resource)) {
                        continue;
                    }
                    if (target.kind() == WriteTarget.Kind.DEFINITION) {
                        if (!applyDefinition(edits, anchors, fallback, change, target, secretSites)) {
                            return Applied.failure(secretSites, APPLY_FAILURE);
                        }
                    } else {
                        final InsertionPoint point = target.insertion();
                        if (point == null) {
                            return Applied.failure(secretSites, APPLY_FAILURE);
                        }
                        final InsertionGroup group = insertions.computeIfAbsent(point, InsertionGroup::new);
                        final String spelling = change.spelling();
                        if (spelling == null) {
                            return Applied.failure(secretSites, APPLY_FAILURE);
                        }
                        group.lines.add(spelling);
                        if (change.isSecret()) {
                            group.secretSpellings.add(spelling);
                        }
                    }
                }
            }
            // A new section ends the body before it. A line for that body has the same offset at the end of the file,
            // where the recording order decides, so every new section is recorded last.
            for (final boolean newSections : new boolean[]{false, true}) {
                for (final InsertionGroup group : insertions.values()) {
                    cancellation.checkCancelled();
                    if ((group.point.kind() == InsertionPoint.Kind.NEW_SECTION) == newSections
                            && !applyInsertion(edits, anchors, group)) {
                        return Applied.failure(secretSites, APPLY_FAILURE);
                    }
                }
            }
            final EditedText applied = edits.finish(cancellation);
            if (!addInsertionSecretSites(applied.changes(), insertions, secretSites)) {
                return Applied.failure(secretSites, APPLY_FAILURE);
            }
            secretSites.sort(java.util.Comparator.comparingInt(Site::start).thenComparingInt(Site::end));
            return Applied.success(applied, secretSites);
        } catch (final IllegalArgumentException | IllegalStateException failure) {
            return Applied.failure(secretSites, APPLY_FAILURE);
        }
    }

    /**
     * Adds one actual edit site for every insertion group that contains a secret.
     *
     * <p>The tree editor owns the final insertion coordinate: it can move a requested end coordinate before an EOF
     * character. Matching its recorded replacement rather than the requested insertion point keeps the public preview
     * masked at that adjusted coordinate.
     *
     * @param changes final edits in source order
     * @param insertions completed insertion groups
     * @param secretSites mutable secret sites to extend
     * @return whether every secret insertion maps to exactly one final edit
     */
    private static boolean addInsertionSecretSites(@NotNull final List<TextChange> changes,
                                                   @NotNull final Map<InsertionPoint, InsertionGroup> insertions,
                                                   @NotNull final List<Site> secretSites) {
        for (final InsertionGroup group : insertions.values()) {
            if (group.secretSpellings.isEmpty()) {
                continue;
            }
            TextChange matched = null;
            for (final TextChange change : changes) {
                if (!change.isInsertion() || !matchesInsertion(group, change)) {
                    continue;
                }
                if (matched != null) {
                    return false;
                }
                matched = change;
            }
            if (matched == null) {
                return false;
            }
            secretSites.add(new Site(matched.offset(), matched.end()));
        }
        return true;
    }

    /**
     * Reports whether one recorded insertion belongs to a planned insertion group.
     *
     * <p>An EOF character can move the editor's coordinate one unit before the requested source end. All other groups
     * retain their requested coordinate, which keeps equal line spellings in separate groups distinguishable.
     *
     * @param group planned insertion group
     * @param change recorded insertion
     * @return whether the change materializes the group
     */
    private static boolean matchesInsertion(@NotNull final InsertionGroup group, @NotNull final TextChange change) {
        final int expected = group.point.offset();
        if (change.offset() != expected && change.offset() + 1 != expected) {
            return false;
        }
        for (final String line : group.lines) {
            if (!change.replacement().contains(line)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Applies one existing-definition update or removal.
     *
     * @param edits accumulating batch
     * @param anchors loaded-tree anchor map
     * @param fallback file-wide fallback style
     * @param change pending operation
     * @param target definition target
     * @param secretSites mutable masking sites
     * @return whether the target resolved and accepted the edit
     */
    private static boolean applyDefinition(@NotNull final TreeEdits edits, @NotNull final AnchorMap anchors,
                                           @NotNull final LineStyle fallback, @NotNull final PendingChange change,
                                           @NotNull final WriteTarget target,
                                           @NotNull final List<Site> secretSites) {
        if (target.anchor() == null) {
            return false;
        }
        final SyntaxNode entry = anchors.resolve(target.anchor());
        if (entry == null || XiniKind.of(entry.kind()) != XiniKind.ENTRY) {
            return false;
        }
        if (change.isSecret()) {
            final ItemExtent extent = ItemExtent.of(entry);
            secretSites.add(new Site(extent.lineStart(), extent.lineEnd()));
        }
        if (change.kind() == XiniWriteRequest.Kind.REMOVE) {
            final de.splatgames.aether.xini.store.plan.CommentPolicy comments = change.comments();
            return comments != null && edits.remove(entry, CommentRemoval.valueOf(comments.name()));
        }
        final String spelling = change.spelling();
        return spelling != null && edits.replaceValue(entry, spelling, fallback);
    }

    /**
     * Applies one grouped insertion in its planned style.
     *
     * @param edits accumulating batch
     * @param anchors loaded-tree anchor map
     * @param group grouped lines at one insertion point
     * @return whether the target resolved and accepted the insertion
     */
    private static boolean applyInsertion(@NotNull final TreeEdits edits, @NotNull final AnchorMap anchors,
                                          @NotNull final InsertionGroup group) {
        final InsertionPoint point = group.point;
        return switch (point.kind()) {
            case START_OF_BODY -> edits.insertAt(point.offset(), group.lines, point.lineEnding());
            case NEW_SECTION -> {
                final List<String> lines = new ArrayList<>(point.blankLinesBefore() + group.lines.size() + 1);
                for (int count = 0; count < point.blankLinesBefore(); count++) {
                    lines.add("");
                }
                lines.add(Objects.requireNonNull(point.header(), "new-section header"));
                lines.addAll(group.lines);
                yield edits.append(lines, point.lineEnding());
            }
            case AFTER_ITEM -> {
                final SyntaxNode anchored = point.after() == null ? null : anchors.resolve(point.after());
                if (anchored == null) {
                    yield false;
                }
                final SyntaxNode item;
                if (XiniKind.of(anchored.kind()) == XiniKind.SECTION) {
                    item = anchored.child(XiniKind.SECTION_HEADER.kind());
                } else {
                    item = anchored;
                }
                yield item != null && edits.insertAfter(item, group.lines, point.lineEnding());
            }
        };
    }

    /**
     * Collects insertion lines without exposing them from a string form.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InsertionGroup {

        /**
         * Shared logical insertion point.
         */
        @NotNull
        private final InsertionPoint point;

        /**
         * Complete entry spellings in log order.
         */
        @NotNull
        private final List<String> lines = new ArrayList<>();

        /**
         * Secret entry spellings that require the final recorded edit to be masked.
         */
        @NotNull
        private final List<String> secretSpellings = new ArrayList<>();

        /**
         * Starts one insertion group.
         *
         * @param point first insertion point
         */
        private InsertionGroup(@NotNull final InsertionPoint point) {
            this.point = point;
        }

        /**
         * Returns location and line count without entry text.
         *
         * @return value-free group summary
         */
        @NotNull
        @Override
        public String toString() {
            return "InsertionGroup[" + this.point.kind() + ", lines=" + this.lines.size() + ']';
        }
    }

    /**
     * Describes one closed source interval whose replacement must be masked.
     *
     * @param start inclusive UTF-16 start
     * @param end inclusive UTF-16 end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Site(int start, int end) {

        /**
         * Validates the closed interval.
         *
         * @throws IllegalArgumentException if either coordinate is negative or {@code end} precedes {@code start}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Site {
            if (start < 0 || end < start) {
                throw new IllegalArgumentException("secret site must be a nonnegative closed interval");
            }
        }
    }

    /**
     * Holds either edited text or one bounded application failure.
     *
     * @param text edited text, or {@code null} after failure
     * @param secretSites closed masking sites in log order
     * @param failure bounded failure text, or {@code null} after success
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Applied(@Nullable EditedText text, @NotNull @Unmodifiable List<Site> secretSites,
                   @Nullable String failure) {

        /**
         * Validates the exclusive success and failure forms and copies masking sites.
         *
         * @throws NullPointerException if {@code secretSites} or an element is {@code null}
         * @throws IllegalArgumentException if text and failure are both present or both absent
         */
        @SuppressWarnings("RequireJavadocComplete")
        Applied {
            secretSites = List.copyOf(Objects.requireNonNull(secretSites, "secretSites"));
            if ((text == null) == (failure == null)) {
                throw new IllegalArgumentException("exactly one of text and failure must be present");
            }
        }

        /**
         * Creates one successful application.
         *
         * @param text edited text
         * @param sites masking sites
         * @return successful value
         */
        @NotNull
        private static Applied success(@NotNull final EditedText text, @NotNull final List<Site> sites) {
            return new Applied(text, sites, null);
        }

        /**
         * Creates one failed application.
         *
         * @param sites masking sites found before the failure
         * @param failure bounded failure text
         * @return failed value
         */
        @NotNull
        private static Applied failure(@NotNull final List<Site> sites, @NotNull final String failure) {
            return new Applied(null, sites, failure);
        }

        /**
         * Returns state and site count without edited or secret text.
         *
         * @return value-free application summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Applied[" + (this.text == null ? "failed" : "edited")
                    + ", secretSites=" + this.secretSites.size() + ']';
        }
    }
}
