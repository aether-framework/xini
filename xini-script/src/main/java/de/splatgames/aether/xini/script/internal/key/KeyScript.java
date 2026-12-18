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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Holds the syntax of one script of a key.
 *
 * <p>Two scripts are equal when their kind, section, text and start are equal. The trees of two parses are different
 * objects, so the identity of a node would make every edit of the file reach the readers of every script in it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeyScript {

    /**
     * Stands for a definition that is data, is missing, or belongs to a file whose scripts do not run.
     */
    @NotNull static final KeyScript NONE = new KeyScript(KeyTable.Kind.DATA, XiniPath.root(), null);

    /**
     * What the script belongs to.
     */
    @NotNull private final KeyTable.Kind kind;
    /**
     * Path of the section that holds the script.
     */
    @NotNull private final XiniPath section;
    /**
     * The computed value or the function item.
     */
    @Nullable private final SyntaxNode node;
    /**
     * Text of the node.
     */
    @NotNull private final String text;

    /**
     * Stores a script.
     *
     * @param kind what the script belongs to
     * @param section path of the section that holds it
     * @param node the computed value or the item, or {@code null} for no script
     */
    private KeyScript(@NotNull final KeyTable.Kind kind, @NotNull final XiniPath section,
                      @Nullable final SyntaxNode node) {
        this.kind = kind;
        this.section = section;
        this.node = node;
        this.text = node == null ? "" : node.text();
    }

    /**
     * Finds the script that a file defines at a path.
     *
     * <p>When a file writes the path more than once, the last public definition counts, as it does in the table of
     * paths; a local one counts only when there is no public one.
     *
     * @param context active query context
     * @param definition the definition
     * @return the script, or {@link #NONE}
     */
    @NotNull
    static KeyScript find(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final SyntaxTree tree = context.get(XiniScriptQueries.SCRIPT_SYNTAX, definition.file()).tree();
        if (tree == null) {
            return NONE;
        }
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, definition.file());
        Declaration entry = null;
        boolean entryLocal = true;
        for (final Declaration candidate : entries.find(definition.path())) {
            final boolean local = candidate.effectiveModifiers().contains(XiniModifier.LOCAL);
            if (entry == null || !local || entryLocal) {
                entry = candidate;
                entryLocal = local;
            }
        }
        final SectionItems items = context.get(KeyQueries.SECTION_ITEMS, definition.file());
        final SectionItems.Item item = items.find(definition.path());
        if (item != null && (entry == null || (entryLocal && !item.local())
                || (entryLocal == item.local() && item.start() > entry.span().start()))) {
            return at(tree, item.kind(), new TextRange(item.start(), item.start()), items);
        }
        if (entry == null || entry.valueSpan() == null || !(entry.value() instanceof XiniValue.Script)) {
            return NONE;
        }
        return at(tree, KeyTable.Kind.COMPUTED, entry.valueSpan().range(), items);
    }

    /**
     * Finds the node of a script by its position, which is the same in the document and in the script tree.
     *
     * @param tree the structured tree
     * @param kind what the script belongs to
     * @param range position of the value, or the start of the item
     * @param items items of the file, which know the paths of its sections
     * @return the script, or {@link #NONE} if the tree has no such node
     */
    @NotNull
    private static KeyScript at(@NotNull final SyntaxTree tree, @NotNull final KeyTable.Kind kind,
                                @NotNull final TextRange range, @NotNull final SectionItems items) {
        final XiniKind wanted = kind == KeyTable.Kind.COMPUTED ? XiniKind.COMPUTED_VALUE
                : kind == KeyTable.Kind.CHECK ? XiniKind.CHECK_ITEM : XiniKind.FN_ITEM;
        SyntaxNode found = null;
        SyntaxNode node = tree.root();
        while (node != null) {
            final XiniKind current = XiniKind.of(node.kind());
            if (current == wanted) {
                found = node;
                break;
            }
            node = ScriptNodes.childAt(node, range.start());
        }
        if (found == null) {
            return NONE;
        }
        XiniPath section = XiniPath.root();
        for (final SyntaxNode outer : found.ancestors()) {
            if (XiniKind.of(outer.kind()) == XiniKind.SECTION) {
                section = items.section(outer);
                break;
            }
        }
        return section == null ? NONE : new KeyScript(kind, section, found);
    }

    /**
     * Returns what the script belongs to.
     *
     * @return the kind; {@link KeyTable.Kind#DATA} when there is no script
     */
    @NotNull
    KeyTable.Kind kind() {
        return this.kind;
    }

    /**
     * Returns the section that {@code self} means.
     *
     * @return the path of the section around the script
     */
    @NotNull
    XiniPath section() {
        return this.section;
    }

    /**
     * Returns the syntax.
     *
     * @return the computed value or the item, or {@code null} when there is no script
     */
    @Nullable
    public SyntaxNode node() {
        return this.node;
    }

    /**
     * Compares kind, section, position and text.
     *
     * @param other the other value
     * @return whether a check of both scripts gives the same result
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final KeyScript that && this.kind == that.kind
                && this.start() == that.start() && this.section.equals(that.section)
                && this.source().equals(that.source()) && this.text.equals(that.text));
    }

    /**
     * Hashes position and text.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return 31 * this.text.hashCode() + this.start();
    }

    /**
     * Returns the start of the script.
     *
     * @return the offset, or {@code -1} without a script
     */
    private int start() {
        return this.node == null ? -1 : this.node.range().start();
    }

    /**
     * Returns the source unit that the spans of the script refer to.
     *
     * @return an identity with value equality
     */
    @NotNull
    private Object source() {
        return this.node == null ? Objects.class : this.node.span().unit();
    }

    /**
     * Describes the script without its text.
     *
     * @return kind and position
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyScript[kind=" + this.kind + ", start=" + this.start() + "]";
    }
}
