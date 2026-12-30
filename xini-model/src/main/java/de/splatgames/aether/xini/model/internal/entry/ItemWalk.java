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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Iteratively linearizes model items through nested conditional containers.
 *
 * <p>Steps preserve source order and retain the section selected by the parser's structural containers. Adjacent
 * entries of one container with equal activity are grouped so consumers can process them without reconstructing section
 * state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ItemWalk {

    /**
     * Items of one file, which several readers of the file need.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileKey, List<Step>> STEPS = QueryDef.of("xini.model.itemSteps", ItemWalk::steps);

    /**
     * Prevents construction of the static walker.
     */
    private ItemWalk() {
        throw new AssertionError("no instances");
    }

    /**
     * Walks one file of a load.
     *
     * @param context active query context
     * @param key file key
     * @return immutable source-ordered steps, none for a file without a tree
     * @since 0.2.0
     */
    @NotNull
    private static List<Step> steps(@NotNull final QueryContext context, @NotNull final FileKey key) {
        final XiniDocument document = context.get(XiniModelQueries.DOCUMENT, key);
        final FileView view = document.view();
        if (view == null) {
            return List.of();
        }
        final ActiveItems active = document.level() == XiniLevel.XINI
                ? context.get(XiniModelQueries.ACTIVE_ITEMS, key)
                : ActiveItems.unconditional(context.input(XiniModelQueries.LOAD_OPTIONS, key.load()).symbols());
        return steps(view, active, context.cancellation());
    }

    /**
     * Builds source-ordered item steps, including inactive branch content.
     *
     * @param view parsed file view
     * @param active active-item index
     * @param cancellation cooperative token
     * @return immutable source-ordered steps
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<Step> steps(@NotNull final FileView view, @NotNull final ActiveItems active,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Object> raw = new ArrayList<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(view.syntax(), -1, false, null));
        int nextSection = 0;
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Frame frame = stack.peek();
            if (frame.next == frame.node.elementCount()) {
                stack.pop();
                if (!stack.isEmpty() && XiniKind.of(frame.node.kind()) == XiniKind.SECTION) {
                    final Frame parent = stack.peek();
                    parent.previousSection = frame.node;
                    parent.previousSectionCrossesGroup = frame.groupContainsSection;
                }
                continue;
            }
            final SyntaxElement element = frame.node.element(frame.next);
            frame.next++;
            visited++;
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            final XiniKind kind = XiniKind.of(child.kind());
            if (kind == XiniKind.ENTRY) {
                frame.clearPreviousSection();
                appendEntry(raw, frame, active.isActive(child.range().start()));
                continue;
            }
            if (kind == XiniKind.UNIT_DECLARATION) {
                frame.clearPreviousSection();
                raw.add(new UnitItem(frame.section, active.isActive(child.range().start()),
                        new UnitDeclarationView(child)));
                continue;
            }
            if (kind == XiniKind.FN_ITEM || kind == XiniKind.CHECK_ITEM || kind == XiniKind.SCRIPT_BLOCK) {
                frame.clearPreviousSection();
                raw.add(new ScriptItem(frame.section, active.isActive(child.range().start()), child));
                continue;
            }
            if (kind == XiniKind.ROOT_SECTION) {
                frame.clearPreviousSection();
                stack.push(new Frame(child, -1, frame.underGroup, frame.ownerSection));
                continue;
            }
            if (kind == XiniKind.SECTION) {
                final SectionView section = new SectionView(child);
                final boolean repeats = frame.previousSection != null && frame.previousSectionCrossesGroup
                        && sameHeader(new SectionView(frame.previousSection), section);
                final int number = nextSection;
                nextSection++;
                raw.add(new Header(number, section, active.isActive(child.range().start()), repeats));
                if (frame.underGroup && frame.ownerSection != null) {
                    frame.ownerSection.groupContainsSection = true;
                }
                final Frame sectionFrame = new Frame(child, number, frame.underGroup, null);
                sectionFrame.ownerSection = sectionFrame;
                stack.push(sectionFrame);
                continue;
            }
            frame.clearPreviousSection();
            if (kind == XiniKind.CONDITIONAL_GROUP) {
                stack.push(new Frame(child, frame.section, true, frame.ownerSection));
            } else if (kind == XiniKind.IF_BRANCH || kind == XiniKind.ELIF_BRANCH
                    || kind == XiniKind.ELSE_BRANCH) {
                stack.push(new Frame(child, frame.section, frame.underGroup, frame.ownerSection));
            } else if (kind == XiniKind.FILE || kind == XiniKind.HEADER) {
                stack.push(new Frame(child, frame.section, frame.underGroup, frame.ownerSection));
            }
        }
        final List<Step> result = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Object value = raw.get(index);
            if (value instanceof final EntryBatch batch) {
                result.add(new Entries(batch.section, batch.active, batch.entries()));
            } else {
                result.add((Step) value);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Appends the entry a cursor has just passed to a compatible batch or starts a new batch.
     *
     * @param steps mutable raw output
     * @param frame cursor right behind the entry
     * @param active active-state flag
     * @since 0.2.0
     */
    private static void appendEntry(@NotNull final List<Object> steps, @NotNull final Frame frame,
                                    final boolean active) {
        final EntryBatch batch;
        if (!steps.isEmpty() && steps.getLast() instanceof final EntryBatch previous
                && previous.container == frame.node && previous.active == active) {
            batch = previous;
        } else {
            batch = new EntryBatch(frame.section, active, frame.node);
            steps.add(batch);
        }
        batch.add(frame.next - 1);
    }

    /**
     * Compares the path spelling between two ordinary section brackets.
     *
     * @param first earlier header
     * @param second later header
     * @return whether the headers repeat one spelling
     */
    private static boolean sameHeader(@NotNull final SectionView first, @NotNull final SectionView second) {
        final String firstText = first.path() != null ? first.path().syntax().text() : first.name();
        final String secondText = second.path() != null ? second.path().syntax().text() : second.name();
        return firstText != null && firstText.equals(secondText);
    }

    /**
     * Marker interface for one linearized walk step.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Step permits Header, Entries, UnitItem, ScriptItem {
    }

    /**
     * Introduces one named section.
     *
     * @param section zero-based section number
     * @param view section view
     * @param active whether the header is active
     * @param repeatsOpener whether this header repeats an opener after a branch changed sections
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Header(int section,
            @NotNull SectionView view, boolean active, boolean repeatsOpener) implements Step {

        /**
         * Validates the retained view.
         *
         * @throws NullPointerException if {@code view} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Header {
            Objects.requireNonNull(view, "view");
        }
    }

    /**
     * Groups adjacent entries with one section and activity state.
     *
     * @param section section number, or {@code -1} for the root
     * @param active whether every entry is active
     * @param entries non-empty immutable entry list, whose views are created when they are read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entries(int section, boolean active, @NotNull List<EntryView> entries) implements Step {

        /**
         * Validates the entry list.
         *
         * @throws NullPointerException if {@code entries} is {@code null}
         * @throws IllegalArgumentException if {@code entries} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entries {
            if (Objects.requireNonNull(entries, "entries").isEmpty()) {
                throw new IllegalArgumentException("entries must not be empty");
            }
        }
    }

    /**
     * Identifies one quantity-unit declaration.
     *
     * @param section section number, or {@code -1} for the root
     * @param active whether the declaration is active
     * @param view declaration view
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record UnitItem(int section, boolean active, @NotNull UnitDeclarationView view) implements Step {

        /**
         * Validates the retained declaration view.
         *
         * @throws NullPointerException if {@code view} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UnitItem {
            Objects.requireNonNull(view, "view");
        }
    }

    /**
     * Identifies one function, check, or script-block syntax node.
     *
     * @param section section number, or {@code -1} for the root
     * @param active whether the item is active
     * @param node item node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ScriptItem(int section, boolean active, @NotNull SyntaxNode node) implements Step {

        /**
         * Validates the retained node.
         *
         * @throws NullPointerException if {@code node} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ScriptItem {
            Objects.requireNonNull(node, "node");
        }
    }

    /**
     * Shows some children of a container as entries.
     *
     * <p>The steps of a file stay as long as its load. The list keeps the position of each entry and creates the view
     * when it is read, so a large file does not hold a node and a view for each of its entries.
     *
     * <h2>Thread safety</h2>
     * Immutable.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class EntryList extends AbstractList<EntryView> implements RandomAccess {
        /**
         * Node that contains the entries.
         */
        @NotNull
        private final SyntaxNode container;
        /**
         * Child indexes of the entries in the container, ascending.
         */
        @NotNull
        private final int[] children;

        /**
         * Creates a list.
         *
         * @param container node that contains the entries
         * @param children child indexes of the entries, not changed afterwards
         */
        private EntryList(@NotNull final SyntaxNode container, @NotNull final int[] children) {
            this.container = container;
            this.children = children;
        }

        /**
         * Creates the view of one entry.
         *
         * @param index position in the run
         * @return the entry
         * @throws IndexOutOfBoundsException if the run has no such entry
         */
        @Override
        @NotNull
        public EntryView get(final int index) {
            return new EntryView((SyntaxNode) this.container.element(this.children[index]));
        }

        /**
         * Counts the entries.
         *
         * @return the number of entries
         */
        @Override
        public int size() {
            return this.children.length;
        }
    }

    /**
     * Accumulates one entry run before immutable steps are created.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EntryBatch {
        /**
         * Section number shared by the run.
         */
        private final int section;
        /**
         * Activity state shared by the run.
         */
        private final boolean active;
        /**
         * Node that contains the run.
         *
         * @since 0.2.0
         */
        @NotNull
        private final SyntaxNode container;
        /**
         * Child indexes of the entries, filled up to {@link #size}.
         *
         * @since 0.2.0
         */
        @NotNull
        private int[] children = new int[4];
        /**
         * Number of entries.
         *
         * @since 0.2.0
         */
        private int size;

        /**
         * Starts an empty batch.
         *
         * @param section section number
         * @param active activity state
         * @param container node that contains the run
         */
        private EntryBatch(final int section, final boolean active, @NotNull final SyntaxNode container) {
            this.section = section;
            this.active = active;
            this.container = container;
        }

        /**
         * Adds one entry.
         *
         * @param child child index of the entry in the container
         * @since 0.2.0
         */
        private void add(final int child) {
            if (this.size == this.children.length) {
                this.children = Arrays.copyOf(this.children, this.size + (this.size >> 1));
            }
            this.children[this.size] = child;
            this.size++;
        }

        /**
         * Returns the entries of the run.
         *
         * @return immutable entries in source order
         * @since 0.2.0
         */
        @NotNull
        private List<EntryView> entries() {
            return new EntryList(this.container, Arrays.copyOf(this.children, this.size));
        }
    }

    /**
     * Holds one iterative container cursor and its section context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Container node.
         */
        @NotNull
        private final SyntaxNode node;
        /**
         * Current section number.
         */
        private final int section;
        /**
         * Whether this container lies below a conditional group.
         */
        private final boolean underGroup;
        /**
         * Section frame whose body contains this container.
         */
        @Nullable
        private Frame ownerSection;
        /**
         * Next child index.
         */
        private int next;
        /**
         * Previous direct section child, when it is also the previous node sibling.
         */
        @Nullable
        private SyntaxNode previousSection;
        /**
         * Whether the previous section contains a group that selects a section.
         */
        private boolean previousSectionCrossesGroup;
        /**
         * Whether this section contains a group with a nested named section.
         */
        private boolean groupContainsSection;

        /**
         * Creates one container frame.
         *
         * @param node container node
         * @param section current section number
         * @param underGroup whether the container is below a group
         * @param ownerSection owning section frame
         */
        private Frame(@NotNull final SyntaxNode node, final int section, final boolean underGroup,
                      @Nullable final Frame ownerSection) {
            this.node = node;
            this.section = section;
            this.underGroup = underGroup;
            this.ownerSection = ownerSection;
        }

        /**
         * Clears adjacency state after a non-section node sibling.
         */
        private void clearPreviousSection() {
            this.previousSection = null;
            this.previousSectionCrossesGroup = false;
        }
    }
}
