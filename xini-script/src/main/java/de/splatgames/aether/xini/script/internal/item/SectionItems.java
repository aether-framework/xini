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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.OpenPermit;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lists the functions and checks that stand in the sections of one file.
 *
 * <p>The file entries of the model contain keys only. This list adds the items that share the paths of the keys. It is
 * read from the document tree, so it exists for a file whose scripts do not run as well. An item is found by its path
 * without a walk over the others.
 *
 * <p>Two lists are equal if their items and the headers they were read below are equal.
 *
 * <p>The language server finds the same items by the same walk in
 * {@code de.splatgames.aether.xini.lsp.navigation.ScriptSites}, which cannot reach this internal list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SectionItems {

    /**
     * Functions and checks in source order, inactive ones included.
     */
    @NotNull
    @Unmodifiable
    private final List<Item> items;
    /**
     * Paths of the active sections by the start offset of their header.
     */
    @NotNull private final Map<Integer, XiniPath> headers;
    /**
     * The item that counts for every path with an active one.
     */
    @NotNull private final Map<XiniPath, Item> selected;

    /**
     * Copies the list and indexes it.
     *
     * @param items functions and checks in source order
     * @param headers paths of the active sections by header offset, not changed afterwards
     */
    private SectionItems(@NotNull final List<Item> items, @NotNull final Map<Integer, XiniPath> headers) {
        this.items = List.copyOf(items);
        this.headers = headers;
        this.selected = HashMap.newHashMap(this.items.size());
        for (final Item item : this.items) {
            if (item.active()) {
                this.selected.merge(item.path(), item,
                        (first, second) -> second.local() && !first.local() ? first : second);
            }
        }
    }

    /**
     * Collects the items of one document.
     *
     * <p>An item below a header without a usable path has no path itself and is left out.
     *
     * @param file root node of the document
     * @param entries entries of the same document, which know the decoded section paths
     * @param active branch activity
     * @param cancellation token polled every 1,024 elements
     * @return the items
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static SectionItems collect(@NotNull final SyntaxNode file, @NotNull final FileEntries entries,
                                @NotNull final ActiveItems active, @NotNull final Cancellation cancellation) {
        final Map<Integer, XiniPath> headers = headers(entries);
        final List<Item> result = new ArrayList<>();
        final Set<XiniPath> inactiveLocals = new HashSet<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(file, XiniPath.root()));
        int visited = 0;
        while (!stack.isEmpty()) {
            final Frame frame = stack.element();
            if (frame.next == frame.node.elementCount()) {
                stack.pop();
                continue;
            }
            if ((visited++ & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxElement element = frame.node.element(frame.next++);
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            switch (XiniKind.of(child.kind())) {
                case FN_ITEM, CHECK_ITEM -> {
                    final Item item = frame.section == null ? null : item(child, frame.section, active);
                    if (item != null) {
                        result.add(item);
                    }
                }
                case SECTION -> {
                    XiniPath path = sectionPath(child, headers);
                    if (path == null && !active.isActive(child.range().start())) {
                        path = inactivePath(child, inactiveLocals);
                    }
                    stack.push(new Frame(child, path));
                }
                case FILE, HEADER, ROOT_SECTION, CONDITIONAL_GROUP, IF_BRANCH, ELIF_BRANCH, ELSE_BRANCH ->
                        stack.push(new Frame(child, frame.section));
                default -> {
                    // no other node contains items of a section
                }
            }
        }
        if (!inactiveLocals.isEmpty()) {
            result.replaceAll(item -> item.active() || item.local() || !isWithin(item.path(), inactiveLocals) ? item
                    : new Item(item.path(), item.kind(), item.start(), item.span(), false, true,
                            item.secret(), item.deprecated(), item.open(), item.override(), item.targets()));
        }
        return new SectionItems(result, headers);
    }

    /**
     * Reads the path of a section in an inactive branch, which the entries of the model do not contain.
     *
     * @param section the section
     * @param locals receives the path if {@code local} is written before it
     * @return the path, or {@code null} if the header has no usable one
     */
    @Nullable
    private static XiniPath inactivePath(@NotNull final SyntaxNode section, @NotNull final Set<XiniPath> locals) {
        final SectionView view = new SectionView(section);
        final SectionPathView written = view.path();
        if (written == null || !written.isWellFormed()) {
            return null;
        }
        final XiniPath path = XiniPath.tryParse(String.join(".",
                written.segments().stream().map(SyntaxToken::text).toList()));
        if (path != null
                && view.modifiers().stream().anyMatch(modifier -> modifier.keyword() == XiniKind.LOCAL)) {
            locals.add(path);
        }
        return path;
    }

    /**
     * Reports whether a path stands below one of some sections.
     *
     * @param path path of an item
     * @param sections paths of sections
     * @return whether a proper prefix of the path is one of them
     */
    private static boolean isWithin(@NotNull final XiniPath path, @NotNull final Set<XiniPath> sections) {
        for (XiniPath outer = path.parent(); outer != null && !outer.isRoot(); outer = outer.parent()) {
            if (sections.contains(outer)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the items.
     *
     * @return functions and checks in source order, inactive ones included
     */
    @NotNull
    @Unmodifiable
    public List<Item> items() {
        return this.items;
    }

    /**
     * Finds the item that counts for a path.
     *
     * @param path absolute path
     * @return the last active public item, else the last active {@code local} one, or {@code null}
     */
    @Nullable
    public Item find(@NotNull final XiniPath path) {
        return this.selected.get(path);
    }

    /**
     * Finds the path of an active section.
     *
     * @param section section node of the document or of the script tree, which have the same positions
     * @return the path, or {@code null} if the header has no usable one
     */
    @Nullable
    public XiniPath section(@NotNull final SyntaxNode section) {
        return sectionPath(section, this.headers);
    }

    /**
     * Compares the items and the headers.
     *
     * @param other the other object
     * @return {@code true} for equal contents
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final SectionItems that && this.items.equals(that.items)
                && this.headers.equals(that.headers);
    }

    /**
     * Hashes the items.
     *
     * @return a hash that is stable between runs
     */
    @Override
    public int hashCode() {
        return this.items.hashCode();
    }

    /**
     * Describes the list by its size only.
     *
     * @return a bounded text without names
     */
    @NotNull
    @Override
    public String toString() {
        return "SectionItems[" + this.items.size() + "]";
    }

    /**
     * Indexes the usable section headers.
     *
     * @param entries entries of a file
     * @return paths by the start offset of their header
     */
    @NotNull
    private static Map<Integer, XiniPath> headers(@NotNull final FileEntries entries) {
        final Map<Integer, XiniPath> result = HashMap.newHashMap(entries.sections().size());
        for (final SectionDeclaration section : entries.sections()) {
            result.put(section.span().start(), section.path());
        }
        return result;
    }

    /**
     * Finds the path of a section node.
     *
     * @param section the section
     * @param headers paths by header offset
     * @return the path, or {@code null} if the header has no usable one
     */
    @Nullable
    private static XiniPath sectionPath(@NotNull final SyntaxNode section,
                                        @NotNull final Map<Integer, XiniPath> headers) {
        final SyntaxNode header = section.child(XiniKind.SECTION_HEADER.kind());
        return header == null ? null : headers.get(header.span().start());
    }

    /**
     * Describes one item.
     *
     * @param node the function or check
     * @param section path of the section that holds it
     * @param active branch activity
     * @return the item, or {@code null} if it has no usable name
     */
    @Nullable
    private static Item item(@NotNull final SyntaxNode node, @NotNull final XiniPath section,
                             @NotNull final ActiveItems active) {
        final boolean check = XiniKind.of(node.kind()) == XiniKind.CHECK_ITEM;
        final FunctionItemView function = check ? null : new FunctionItemView(node);
        final CheckItemView checkView = check ? new CheckItemView(node) : null;
        final String name = check ? Objects.requireNonNull(checkView, "check").name()
                : Objects.requireNonNull(function, "function").name();
        if (name == null || name.isEmpty() || section.length() == XiniPath.MAX_LENGTH) {
            return null;
        }
        final KeyTable.Kind kind = check ? KeyTable.Kind.CHECK
                : Objects.requireNonNull(function, "function").isWriting() ? KeyTable.Kind.MUT_FUNCTION
                : KeyTable.Kind.FUNCTION;
        boolean local = false;
        boolean secret = false;
        String deprecated = null;
        boolean open = false;
        boolean override = false;
        List<OpenTarget> targets = List.of();
        for (final ModifierView modifier : check ? Objects.requireNonNull(checkView, "check").modifiers()
                : Objects.requireNonNull(function, "function").modifiers()) {
            final XiniKind keyword = modifier.keyword();
            local |= keyword == XiniKind.LOCAL;
            secret |= keyword == XiniKind.SECRET;
            open |= keyword == XiniKind.OPEN;
            if (keyword == XiniKind.OPEN && targets.isEmpty()) {
                targets = OpenPermit.targetsOf(modifier);
            }
            override |= keyword == XiniKind.OVERRIDE;
            if (keyword == XiniKind.DEPRECATED && deprecated == null) {
                deprecated = message(modifier);
            }
        }
        return new Item(section.child(ScriptIdentifiers.normalize(name)), kind, node.range().start(),
                heading(node, check ? Objects.requireNonNull(checkView, "check").nameToken()
                        : Objects.requireNonNull(function, "function").nameToken()),
                active.isActive(node.range().start()), local, secret, deprecated, open, override, targets);
    }

    /**
     * Returns what a report about an item as a whole marks: the item from its beginning to its name, and not its body.
     *
     * @param node the item node
     * @param name the name of the item, or {@code null}
     * @return the span
     * @since 0.2.0
     */
    @NotNull
    private static Span heading(@NotNull final SyntaxNode node, @Nullable final SyntaxToken name) {
        final Span whole = node.span();
        return name == null ? whole : new Span(whole.unit(), whole.start(), name.span().end());
    }

    /**
     * Reads the message of a {@code deprecated} modifier.
     *
     * @param modifier the modifier
     * @return the message, empty if there is no readable one
     */
    @NotNull
    private static String message(@NotNull final ModifierView modifier) {
        if (!modifier.isWellFormed() || modifier.arguments().size() != 1) {
            return "";
        }
        final SyntaxToken token = modifier.arguments().getFirst().quotedToken();
        if (token == null) {
            return "";
        }
        final DecodedString decoded = StringLiterals.decode(XiniKind.of(token.kind()) == XiniKind.RAW_STRING
                ? StringValueView.Form.RAW_STRING : StringValueView.Form.STRING, token.text());
        return decoded.isDecoded() ? Objects.requireNonNull(decoded.value(), "value") : "";
    }

    /**
     * Describes one function or check.
     *
     * @param path absolute path of the item
     * @param kind what the item is, never a value
     * @param start offset of the item node
     * @param span the item from its beginning to its name, which a report about it marks
     * @param active whether the item stands outside every inactive branch
     * @param local whether {@code local} is written before the item
     * @param secret whether {@code secret} is written before the item
     * @param deprecated the written deprecation message, empty if unreadable, or {@code null} without the modifier
     * @param open whether {@code open} is written before the item, with or without targets
     * @param override whether {@code override} is written before the item
     * @param targets the files and modules that {@code open} names, empty for plain {@code open}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Item(@NotNull XiniPath path, @NotNull KeyTable.Kind kind, int start,
            @NotNull Span span, boolean active,
                boolean local, boolean secret, @Nullable String deprecated, boolean open, boolean override,
                @NotNull List<OpenTarget> targets) {

        /**
         * Validates the references.
         *
         * @throws NullPointerException if {@code path} or {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(span, "span");
            targets = List.copyOf(targets);
        }

        /**
         * Compares the components.
         *
         * @param other the other object
         * @return {@code true} for equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Item that && this.path.equals(that.path)
                    && this.kind == that.kind && this.start == that.start && this.span.equals(that.span)
                    && this.active == that.active
                    && this.local == that.local && this.secret == that.secret
                    && Objects.equals(this.deprecated, that.deprecated)
                    && this.open == that.open && this.override == that.override && this.targets.equals(that.targets);
        }

        /**
         * Hashes the position and the path, which differ between items.
         *
         * @return a hash that is stable between runs
         */
        @Override
        public int hashCode() {
            return 31 * this.path.hashCode() + this.start;
        }
    }

    /**
     * Keeps the position of the walk in one open node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Open node.
         */
        @NotNull private final SyntaxNode node;
        /**
         * Path of the enclosing section, or {@code null} if it has no usable one.
         */
        @Nullable private final XiniPath section;
        /**
         * Index of the next element.
         */
        private int next;

        /**
         * Opens a node.
         *
         * @param node the node
         * @param section path of the enclosing section
         */
        Frame(@NotNull final SyntaxNode node, @Nullable final XiniPath section) {
            this.node = node;
            this.section = section;
        }
    }
}
