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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.OverrideOutlook;
import de.splatgames.aether.xini.model.query.OverrideProbe;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What may start a key line: the modifiers, and the keys of the caret's section that its file does not set yet.
 *
 * <p>The keys come from the branches of the file that are not taken and from the included files. A key that the file
 * may not set, because an included file closes it, is left out. A dotted key is offered part by part.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeyItems {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL = 1_024;

    /**
     * Caret whose line is completed.
     */
    @NotNull
    private final LoadedCaret at;

    /**
     * Start of the caret's line.
     */
    @NotNull
    private final CaretContext.KeyStart caret;

    /**
     * Path that the offered keys lie below.
     */
    @NotNull
    private final XiniPath scope;

    /**
     * Paths that are not offered: the file sets them, or a nearer file closes them.
     */
    @NotNull
    private final Set<XiniPath> closed = new HashSet<>();

    /**
     * Keys of the file of the caret by their names.
     */
    @NotNull
    private final Map<String, Key> own = new TreeMap<>(ItemData.BY_NAME);

    /**
     * Keys of the included files by their names.
     */
    @NotNull
    private final Map<String, Key> included = new TreeMap<>(ItemData.BY_NAME);

    /**
     * Modifiers that the definition would have: those in front of the word and those of its section headers.
     */
    @NotNull
    private final Set<XiniModifier> written = EnumSet.noneOf(XiniModifier.class);

    /**
     * Creates the source for one caret.
     *
     * @param at the caret
     * @param caret the start of the line
     * @param scope the path that the keys lie below
     */
    private KeyItems(@NotNull final LoadedCaret at, @NotNull final CaretContext.KeyStart caret,
                     @NotNull final XiniPath scope) {
        this.at = at;
        this.caret = caret;
        this.scope = scope;
    }

    /**
     * Lists what may stand at the start of a key line.
     *
     * <p>The keys come first, the modifiers behind them. Behind {@code override} the keys of the included files lead.
     *
     * @param at the caret, or {@code null} to get the modifiers only
     * @param caret the start of the line
     * @return the items in their order
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@Nullable final LoadedCaret at,
                                                    @NotNull final CaretContext.KeyStart caret) {
        final List<CompletionItem> modifiers = caret.parent().isRoot()
                ? FixedItems.modifiers(caret.modifiers()) : List.of();
        final XiniPath scope = at == null ? null : scope(at, caret);
        if (scope == null) {
            return modifiers;
        }
        final KeyItems keys = new KeyItems(at, caret, scope);
        keys.collectWritten(at.own(XiniModelQueries.FILE_ENTRIES));
        keys.collectOwn(at.own(XiniModelQueries.FILE_ENTRIES));
        keys.collectIncluded();
        final List<CompletionItem> items = new ArrayList<>();
        if (caret.modifiers().contains(XiniModifier.OVERRIDE)) {
            keys.add(keys.included, items);
            keys.add(keys.own, items);
        } else {
            keys.add(keys.own, items);
            keys.add(keys.included, items);
        }
        items.addAll(modifiers);
        return List.copyOf(items);
    }

    /**
     * Builds the documentation of a key.
     *
     * @param context the context of the request
     * @param item the data of the item
     * @return the documentation, or {@code null} when the load no longer has the key
     */
    @Nullable
    static Markup documentation(@NotNull final FeatureContext context, @NotNull final ItemData item) {
        final XiniPath path = XiniPath.tryParse(item.name());
        return path == null || item.file() == null ? null : ItemTexts.keyDocumentation(context, item.file(), path);
    }

    /**
     * Finds the path that the word at the caret continues.
     *
     * @param at the caret
     * @param caret the start of the line
     * @return the path of the section with the parts before the word, or {@code null} when the header of the section
     *         cannot be read
     */
    @Nullable
    private static XiniPath scope(@NotNull final LoadedCaret at, @NotNull final CaretContext.KeyStart caret) {
        if (caret.section() == null) {
            return caret.parent();
        }
        for (final SectionDeclaration section : at.own(XiniModelQueries.FILE_ENTRIES).sections()) {
            if (caret.section().range().contains(section.span().start())) {
                return section.path().length() + caret.parent().length() > XiniPath.MAX_LENGTH
                        ? null : section.path().resolve(caret.parent());
            }
        }
        return null;
    }

    /**
     * Collects the modifiers that a definition at the caret would have.
     *
     * @param entries the entries of the file
     */
    private void collectWritten(@NotNull final FileEntries entries) {
        this.written.addAll(this.caret.modifiers());
        for (final SectionDeclaration section : entries.sections()) {
            if (this.scope.startsWith(section.path())) {
                for (final XiniModifier modifier : XiniModifier.values()) {
                    if (section.modifiers().contains(modifier)) {
                        this.written.add(modifier);
                    }
                }
            }
        }
    }

    /**
     * Collects the keys of the caret's file: what it sets is closed, and so is what a branch sets that can be in force
     * together with the caret. A key that only the other branches of the caret's group set is offered. Of a longer path
     * that the file sets, the next part is offered.
     *
     * @param entries the entries of the file
     */
    private void collectOwn(@NotNull final FileEntries entries) {
        for (final Declaration key : this.inScope(entries, entries.writtenKeys())) {
            if (!this.isAtCaret(key.keySpan())) {
                this.closed.add(key.path());
                if (key.path().length() > this.scope.length() + 1) {
                    this.offer(this.own, key);
                }
            }
        }
        final List<Declaration> inactive = this.inScope(entries, entries.inactive());
        final Set<XiniPath> other = new HashSet<>();
        for (final Declaration key : inactive) {
            if (!this.isAtCaret(key.keySpan())
                    && !this.at.active().excludesBranch(this.at.branch(), key.keySpan().start())) {
                this.closed.add(key.path());
            }
        }
        for (final Declaration key : inactive) {
            if (!this.closed.contains(key.path()) && other.add(key.path())
                    && this.outlook(key.path()) != OverrideOutlook.REFUSED) {
                this.offer(this.own, key);
            }
        }
    }

    /**
     * Collects the keys of the included files, the nearest file first.
     */
    private void collectIncluded() {
        final IncludedFiles files = IncludedFiles.of(this.at);
        for (final FileEntries entries : files.files()) {
            for (final Declaration key : this.inScope(entries, entries.writtenKeys())) {
                if (key.effectiveModifiers().contains(XiniModifier.LOCAL) || this.closed.contains(key.path())) {
                    continue;
                }
                if (files.isSealed(key.path()) || this.outlook(key.path()) == OverrideOutlook.REFUSED) {
                    this.closed.add(key.path());
                } else {
                    this.offer(this.included, key);
                }
            }
        }
    }

    /**
     * Selects the keys that belong to the section of the caret.
     *
     * <p>A key that stands in a deeper section is left out: it belongs to that section, not to a dotted key of this
     * one.
     *
     * @param entries the entries of a file
     * @param keys keys of the file in the order of the document
     * @return the keys below the scope
     */
    @NotNull
    private List<Declaration> inScope(@NotNull final FileEntries entries, @NotNull final List<Declaration> keys) {
        final List<SectionDeclaration> sections = entries.sections();
        final List<Declaration> found = new ArrayList<>();
        int next = 0;
        int depth = 0;
        int steps = 0;
        for (final Declaration key : keys) {
            if (++steps % POLL == 0) {
                this.at.context().cancellation().checkCancelled();
            }
            while (next < sections.size() && sections.get(next).span().start() <= key.keySpan().start()) {
                depth = sections.get(next++).path().length();
            }
            if (depth <= this.scope.length() && key.path().length() > this.scope.length()
                    && key.path().startsWith(this.scope)) {
                found.add(key);
            }
        }
        return found;
    }

    /**
     * Reports whether a key is the one that is being written at the caret.
     *
     * @param span the span of the key
     * @return whether it touches the word at the caret
     */
    private boolean isAtCaret(@NotNull final Span span) {
        return span.start() <= this.caret.word().end() && this.caret.word().start() <= span.end();
    }

    /**
     * Asks the language what it would say about a definition of a key at the caret.
     *
     * @param path the path of the key
     * @return the answer
     */
    @NotNull
    private OverrideOutlook outlook(@NotNull final XiniPath path) {
        this.at.context().cancellation().checkCancelled();
        return this.at.load().evaluator().get(XiniModelQueries.OVERRIDE_OUTLOOK,
                new OverrideProbe(new KeyRef(this.at.load().key(), path), this.written));
    }

    /**
     * Offers the next part of a key's path, unless a nearer key offers it already.
     *
     * @param keys the keys to offer
     * @param key the key
     */
    private void offer(@NotNull final Map<String, Key> keys, @NotNull final Declaration key) {
        final String name = PathSegment.of(key.path().segments().get(this.scope.length())).toString();
        if (keys != this.own && this.own.containsKey(name)) {
            return;
        }
        final Key known = keys.get(name);
        if (known == null) {
            keys.put(name, new Key(key, key));
        } else if (!known.typed().hasTypeAnnotation() && key.hasTypeAnnotation()
                && known.nearest().path().equals(key.path())) {
            keys.put(name, new Key(known.nearest(), key));
        }
    }

    /**
     * Adds the items of keys.
     *
     * @param keys the keys by their names
     * @param items receives the items
     */
    private void add(@NotNull final Map<String, Key> keys, @NotNull final List<CompletionItem> items) {
        for (final Map.Entry<String, Key> entry : keys.entrySet()) {
            items.add(this.item(entry.getKey(), entry.getValue()));
        }
    }

    /**
     * Creates the item of a key.
     *
     * @param name the next part of its path
     * @param key the key
     * @return the item, which writes {@code override} where the language asks for it
     */
    @NotNull
    private CompletionItem item(@NotNull final String name, @NotNull final Key key) {
        final Declaration nearest = key.nearest();
        if (nearest.path().length() > this.scope.length() + 1) {
            return CompletionItem.of(name, CompletionKind.MODULE);
        }
        final ResourceId file = nearest.resource();
        final boolean foreign = !file.equals(this.at.file().resource());
        final String detail = (ItemTexts.key(this.at.load(), nearest, key.typed())
                + (foreign ? ItemTexts.in(file) : "")).strip();
        final boolean override = this.outlook(nearest.path()) == OverrideOutlook.NEEDS_OVERRIDE;
        final boolean dotted = !this.caret.parent().isRoot();
        final CompletionItem item = CompletionItem.of(name, CompletionKind.PROPERTY)
                .withInsertText(override && !dotted ? XiniModifier.OVERRIDE.keyword() + ' ' + name : name)
                .withAdditionalEdits(override && dotted ? List.of(this.overrideAtLineStart()) : List.of())
                .withDeprecated(nearest.effectiveModifiers().contains(XiniModifier.DEPRECATED));
        return new ItemData(ItemData.Kind.KEY, file, nearest.path().toString()).addTo(
                detail.isEmpty() ? item : item.withDetail(detail));
    }

    /**
     * Writes {@code override} in front of the dotted key of the caret's line, where the word at the caret is not the
     * start of the key.
     *
     * @return the edit
     */
    @NotNull
    private TextReplacement overrideAtLineStart() {
        final String text = this.at.context().text().asString();
        int start = this.caret.word().start();
        while (start > 0 && text.charAt(start - 1) != '\n') {
            start--;
        }
        while (text.charAt(start) == ' ' || text.charAt(start) == '\t') {
            start++;
        }
        return new TextReplacement(TextRange.empty(start), XiniModifier.OVERRIDE.keyword() + ' ');
    }

    /**
     * A key to offer.
     *
     * @param nearest the declaration that decides about the key
     * @param typed the nearest declaration that writes the type of the key, or {@code nearest} when none does
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Key(@NotNull Declaration nearest, @NotNull Declaration typed) {
    }
}
