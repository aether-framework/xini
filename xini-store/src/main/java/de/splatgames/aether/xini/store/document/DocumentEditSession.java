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

package de.splatgames.aether.xini.store.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.document.DocumentPaths;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.SectionPath;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.Bounded;
import de.splatgames.aether.xini.store.internal.CommentBlock;
import de.splatgames.aether.xini.store.internal.CommentRemoval;
import de.splatgames.aether.xini.store.internal.EditedText;
import de.splatgames.aether.xini.store.internal.ItemExtent;
import de.splatgames.aether.xini.store.internal.ItemNames;
import de.splatgames.aether.xini.store.internal.JavaValues;
import de.splatgames.aether.xini.store.internal.LineStyle;
import de.splatgames.aether.xini.store.internal.LiteralRespeller;
import de.splatgames.aether.xini.store.internal.Placement;
import de.splatgames.aether.xini.store.internal.ReparseCheck;
import de.splatgames.aether.xini.store.internal.Spelling;
import de.splatgames.aether.xini.store.internal.StyleInference;
import de.splatgames.aether.xini.store.internal.TreeEdits;
import de.splatgames.aether.xini.store.internal.XiniAnchors;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Implements one callback-confined document-edit transaction.
 *
 * <p>The session indexes immutable syntax and records semantic intents before creating source changes in deterministic
 * phases. Stored value spellings are never rendered by descriptions or failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentEditSession implements XiniDocumentEditor {

    /**
     * Interval between cancellation checks in input-shaped walks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Maximum number of lines named by an ambiguity failure.
     */
    private static final int MAX_AMBIGUOUS_LINES = 10;

    /**
     * Maximum number of operations in one public session.
     */
    static final int MAX_OPERATIONS = TreeEdits.MAX_CHANGES;

    /**
     * Orders contextual modifiers exactly as the formatter does.
     */
    @NotNull
    private static final Comparator<XiniModifier> MODIFIER_ORDER = Comparator
            .comparingInt(DocumentEditSession::modifierRank).thenComparing(Enum::name);

    /**
     * Immutable document being edited.
     */
    @NotNull
    private final XiniDocument document;

    /**
     * Parser configured with the document's retained level and profile.
     */
    @NotNull
    private final XiniLanguage language;

    /**
     * Cooperative cancellation token for all work in the transaction.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Thread allowed to invoke this session.
     */
    @NotNull
    private final Thread owner;

    /**
     * Per-session operation bound.
     */
    private final int maxOperations;

    /**
     * Per-site intents in first-operation order.
     */
    @NotNull
    private final Map<Site, SiteIntent> siteIntents = new LinkedHashMap<>();

    /**
     * Added keys in callback order.
     */
    @NotNull
    private final Map<XiniPath, AddIntent> additions = new LinkedHashMap<>();

    /**
     * Lazy immutable site index.
     */
    @Nullable
    private SiteIndex index;

    /**
     * Lazy mapping from written names to the names the document is read by.
     */
    @Nullable
    private DocumentNames names;

    /**
     * Cached file-wide line terminator.
     */
    @Nullable
    private String lineEnding;

    /**
     * Cached fallback style for containers without a direct entry.
     */
    @Nullable
    private LineStyle fallbackStyle;

    /**
     * Styles keyed by unchanging container and insertion coordinate.
     */
    @NotNull
    private final Map<InsertionStyleKey, LineStyle> insertionStyles = new LinkedHashMap<>();

    /**
     * Cached blank-line gap before every appended new section.
     */
    private int blankLinesBeforeNewSection = -1;

    /**
     * Number of accepted operation calls.
     */
    private int operations;

    /**
     * Whether the callback has returned or thrown.
     */
    private volatile boolean closed;

    /**
     * Creates a session with the production operation bound.
     *
     * @param document complete parsed document
     * @param cancellation cooperative cancellation token
     */
    private DocumentEditSession(@NotNull final XiniDocument document,
                                @NotNull final Cancellation cancellation) {
        this(document, cancellation, MAX_OPERATIONS);
    }

    /**
     * Creates a session with a testable operation bound.
     *
     * @param document complete parsed document
     * @param cancellation cooperative cancellation token
     * @param maxOperations positive operation bound
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maxOperations} is less than one
     */
    DocumentEditSession(@NotNull final XiniDocument document, @NotNull final Cancellation cancellation,
                        final int maxOperations) {
        this.document = Objects.requireNonNull(document, "document");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        if (maxOperations < 1) {
            throw new IllegalArgumentException("maxOperations must be positive: " + maxOperations);
        }
        this.language = XiniLanguage.of(document.level(), document.options());
        this.owner = Thread.currentThread();
        this.maxOperations = maxOperations;
    }

    /**
     * Validates a document, runs one callback and produces the checked result.
     *
     * @param document parsed document
     * @param edits callback to invoke
     * @param cancellation cooperative cancellation token
     * @return original or edited document
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the document is incomplete
     * @throws IllegalStateException if the edit batch conflicts or reparses unsafely
     */
    @NotNull
    static XiniDocument edit(@NotNull final XiniDocument document,
                             @NotNull final Consumer<? super XiniDocumentEditor> edits,
                             @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(edits, "edits");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!DocumentPaths.isComplete(document, cancellation)) {
            throw new IllegalArgumentException("the document was cut by a parser limit and cannot be edited");
        }
        final DocumentEditSession session = new DocumentEditSession(document, cancellation);
        try {
            edits.accept(session);
            return session.finish();
        } finally {
            session.closed = true;
        }
    }

    /**
     * Records a checked literal replacement without a line selection.
     *
     * @param path absolute key path
     * @param literal complete literal
     */
    @Override
    public void setLiteral(@NotNull final String path, @NotNull final String literal) {
        this.setLiteral(path, literal, 0);
    }

    /**
     * Records a checked value replacement without a line selection.
     *
     * @param path absolute key path
     * @param value supported value carrier
     */
    @Override
    public void setValue(@NotNull final String path, @NotNull final Object value) {
        this.setValue(path, value, 0);
    }

    /**
     * Records a key addition without a line selection.
     *
     * @param path absolute key path
     * @param value supported value carrier
     * @param modifiers contextual modifiers
     */
    @Override
    public void add(@NotNull final String path, @NotNull final Object value,
                    @NotNull final XiniModifier... modifiers) {
        this.add(path, value, modifiers, 0);
    }

    /**
     * Records removals without a line selection.
     *
     * @param path absolute key path
     * @param comments comment-retention policy
     */
    @Override
    public void remove(@NotNull final String path, @NotNull final CommentPolicy comments) {
        this.remove(path, comments, 0);
    }

    /**
     * Records a comment replacement without a line selection.
     *
     * @param path absolute key path
     * @param lines comment contents
     */
    @Override
    public void setComment(@NotNull final String path, @NotNull final List<String> lines) {
        this.setComment(path, lines, 0);
    }

    /**
     * Records a key-modifier addition without a line selection.
     *
     * @param path absolute key path
     * @param modifier requested modifier
     */
    @Override
    public void addModifier(@NotNull final String path, @NotNull final XiniModifier modifier) {
        this.changeKeyModifier(path, modifier, true, 0);
    }

    /**
     * Records a key-modifier removal without a line selection.
     *
     * @param path absolute key path
     * @param modifier requested modifier
     */
    @Override
    public void removeModifier(@NotNull final String path, @NotNull final XiniModifier modifier) {
        this.changeKeyModifier(path, modifier, false, 0);
    }

    /**
     * Records a section-modifier addition without a line selection.
     *
     * @param section absolute section path
     * @param modifier requested modifier
     */
    @Override
    public void addSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier) {
        this.changeSectionModifier(section, modifier, true, 0);
    }

    /**
     * Records section-modifier removals without a line selection.
     *
     * @param section absolute section path
     * @param modifier requested modifier
     */
    @Override
    public void removeSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier) {
        this.changeSectionModifier(section, modifier, false, 0);
    }

    /**
     * Creates a line-selected view of this session.
     *
     * @param line one-based source line
     * @return new lightweight view
     * @throws IllegalArgumentException if {@code line} is less than one
     * @throws IllegalStateException if the session is unavailable
     */
    @NotNull
    @Override
    public XiniDocumentEditor atLine(@Range(from = 1, to = Integer.MAX_VALUE) final int line) {
        this.requireOpen();
        if (line < 1) {
            throw new IllegalArgumentException("line must be positive: " + line);
        }
        return new LineView(this, line);
    }

    /**
     * Returns a bounded lifecycle description without source or value text.
     *
     * @return operation count and lifecycle state
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniDocumentEditor[" + this.operations + " operations, " + (this.closed ? "closed" : "open") + ']';
    }

    /**
     * Records one validated literal replacement.
     *
     * @param pathText caller path spelling
     * @param literal complete literal
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path, literal or selected entry cannot be edited
     * @throws IllegalStateException if the session is unavailable or the site is scheduled for removal
     */
    private void setLiteral(@NotNull final String pathText, @NotNull final String literal, final int line) {
        this.requireOpen();
        Objects.requireNonNull(literal, "literal");
        final XiniPath path = this.keyPath(pathText);
        final Site site = this.selectKey(path, line);
        this.requireMutable(site);
        if (!this.isCompleteLiteral(literal)) {
            throw new IllegalArgumentException("the literal for " + Bounded.path(path.toString())
                    + " is not one complete value");
        }
        this.requireValueEditable(site, literal);
        this.charge();
        this.intent(site).literal = literal;
    }

    /**
     * Records one respelled typed value replacement.
     *
     * @param pathText caller path spelling
     * @param value supported value carrier
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path, value or selected entry cannot be represented or edited
     * @throws IllegalStateException if the session is unavailable or the site is scheduled for removal
     */
    private void setValue(@NotNull final String pathText, @NotNull final Object value, final int line) {
        this.requireOpen();
        final XiniPath path = this.keyPath(pathText);
        final Site site = this.selectKey(path, line);
        this.requireMutable(site);
        final XiniValue converted = JavaValues.toValue(Objects.requireNonNull(value, "value"));
        final EntryView entry = new EntryView(site.item);
        final ValueView oldValue = entry.value();
        final CharSequence oldText = oldValue == null ? null : oldValue.syntax().text();
        final Spelling spelling = LiteralRespeller.respell(oldText, converted, this.language,
                annotatedQuantityType(entry, converted), TypeResolver.NONE, this.cancellation);
        if (!spelling.isRepresentable()) {
            throw new IllegalArgumentException("the value for " + Bounded.path(path.toString())
                    + " cannot be written at " + this.document.level() + " level");
        }
        this.requireValueEditable(site, spelling.text());
        this.charge();
        this.intent(site).literal = spelling.text();
    }

    /**
     * Returns the type of a requested quantity when the entry's own annotation names it.
     *
     * <p>A document has no model, so the line itself is the only evidence that a unit literal is read as a quantity.
     * The qualifier and the optional mark do not matter for that. Without the annotation the literal would be read as
     * text, and the caller refuses the value.
     *
     * @param entry selected entry
     * @param value requested value, possibly secret
     * @return quantity type to spell under, or {@code null} for any other value or annotation
     */
    @Nullable
    private static XiniType annotatedQuantityType(@NotNull final EntryView entry, @NotNull final XiniValue value) {
        final XiniValue revealed = SecretPayloads.unmask(value);
        final TypeAnnotationView annotation = entry.type();
        if (!(revealed instanceof final XiniValue.Quantity quantity) || annotation == null) {
            return null;
        }
        final TypeReferenceView reference = annotation.type();
        return reference != null && !reference.hasArguments() && quantity.type().name().equals(reference.name())
                ? quantity.type() : null;
    }

    /**
     * Records one checked new-key line.
     *
     * @param pathText caller path spelling
     * @param value supported value carrier
     * @param modifiers requested contextual modifiers
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if an argument or modifier is {@code null}
     * @throws IllegalArgumentException if the path or value cannot be represented
     * @throws IllegalStateException if the session is unavailable, line-selected or already adds the path
     */
    private void add(@NotNull final String pathText, @NotNull final Object value,
                     @NotNull final XiniModifier[] modifiers, final int line) {
        this.requireOpen();
        if (line != 0) {
            throw new IllegalStateException("add places keys by section and takes no line");
        }
        final XiniPath path = this.keyPath(pathText);
        final String key = XiniPath.parse(pathText).last();
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(modifiers, "modifiers");
        final EnumSet<XiniModifier> modifierSet = EnumSet.noneOf(XiniModifier.class);
        for (int index = 0; index < modifiers.length; index++) {
            final XiniModifier modifier = Objects.requireNonNull(modifiers[index],
                    "modifiers contains null at index " + index);
            modifierSet.add(modifier);
        }
        this.requireXiniModifiers(modifierSet.isEmpty());
        if (modifierSet.contains(XiniModifier.DEPRECATED)) {
            throw new IllegalArgumentException("deprecated cannot be added without its argument");
        }
        final SiteIndex sites = this.sites();
        final List<Site> existing = sites.keys.get(path);
        if (existing != null && !existing.isEmpty()) {
            throw new IllegalArgumentException(Bounded.path(path.toString()) + " is already defined at line "
                    + existing.getFirst().line + "; use setValue");
        }
        if (this.additions.containsKey(path)) {
            throw new IllegalStateException(Bounded.path(path.toString()) + " is already added in this edit");
        }
        final XiniValue converted = JavaValues.toValue(value);
        final XiniValue revealed = SecretPayloads.unmask(converted);
        if (revealed instanceof XiniValue.Quantity) {
            throw new IllegalArgumentException("a quantity value cannot be added as a bare literal");
        }
        final Spelling spelling = LiteralRespeller.respell(null, converted, this.language, null,
                TypeResolver.NONE, this.cancellation);
        if (!spelling.isRepresentable()) {
            throw new IllegalArgumentException("the value for " + Bounded.path(path.toString())
                    + " cannot be written at " + this.document.level() + " level");
        }
        final XiniPath section = Objects.requireNonNull(path.parent(), "path.parent");
        final Placement.Choice placement = this.placement(section, sites);
        if (placement == null) {
            throw this.cannotSpell(XiniPath.parse(pathText));
        }
        final String ending = this.lineEnding();
        final int offset = placement.offset(this.document.syntax());
        final LineStyle style = this.insertionStyle(placement.container(), offset, ending);
        final String entryLine;
        final String sectionText;
        try {
            final String keyText = this.keyDeclaration(key, modifierSet);
            entryLine = style.entryLine(keyText, spelling.text());
            sectionText = section.isRoot() ? this.isWindows() ? "[]" : null
                    : '[' + ItemNames.section(section, this.document.level(),
                    this.document.iniSectionSeparator()) + ']';
            if (!ItemNames.readsBack(sectionText, entryLine, section, key, this.language, this.names(),
                    this.document.iniSectionSeparator(), this.maxDepth(), this.cancellation)) {
                throw this.cannotSpell(XiniPath.parse(pathText));
            }
        } catch (final IllegalArgumentException ignoredSpellingFailure) {
            throw this.cannotSpell(XiniPath.parse(pathText));
        }
        this.charge();
        this.additions.put(path, new AddIntent(path, section, placement, entryLine, style.lineEnding()));
    }

    /**
     * Records removal intents for every selected definition.
     *
     * @param pathText caller path spelling
     * @param comments comment-retention policy
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws IllegalStateException if the session is unavailable or a selected site has another pending operation
     */
    private void remove(@NotNull final String pathText, @NotNull final CommentPolicy comments, final int line) {
        this.requireOpen();
        Objects.requireNonNull(comments, "comments");
        final XiniPath path = this.keyPath(pathText);
        final List<Site> selected = this.selectedKeysForRemoval(path, line);
        if (selected.isEmpty()) {
            return;
        }
        for (final Site site : selected) {
            final SiteIntent current = this.siteIntents.get(site);
            if (current != null && current.hasOperation()) {
                throw new IllegalStateException("the definition of " + Bounded.path(path.toString()) + " at line "
                        + site.line + " has another pending operation");
            }
            this.requireLineOwnership(site);
        }
        this.charge();
        for (final Site site : selected) {
            final SiteIntent intent = this.intent(site);
            intent.removed = true;
            intent.commentPolicy = comments;
        }
    }

    /**
     * Records one validated attached-comment replacement.
     *
     * @param pathText caller path spelling
     * @param lines comment contents
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if an argument or comment line is {@code null}
     * @throws IllegalArgumentException if the path is malformed or a comment contains a line terminator
     * @throws IllegalStateException if the session is unavailable or the site is scheduled for removal
     */
    private void setComment(@NotNull final String pathText, @NotNull final List<String> lines, final int line) {
        this.requireOpen();
        final XiniPath path = this.keyPath(pathText);
        final Site site = this.selectKey(path, line);
        this.requireMutable(site);
        Objects.requireNonNull(lines, "lines");
        final List<String> copied = new ArrayList<>(lines.size());
        for (int index = 0; index < lines.size(); index++) {
            final String text = Objects.requireNonNull(lines.get(index), "lines contains null at index " + index);
            if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("comment text at index " + index + " contains a line terminator");
            }
            copied.add(text);
        }
        final ItemExtent extent = ItemExtent.of(site.item);
        final List<String> rendered = CommentBlock.render(copied, extent.indentation(), site.item);
        for (int index = 0; index < rendered.size(); index++) {
            if (!this.isAcceptedCommentLine(rendered.get(index))) {
                throw new IllegalArgumentException("comment text at index " + index
                        + " is not accepted by the XINI lexer");
            }
        }
        this.charge();
        this.intent(site).comments = List.copyOf(copied);
    }

    /**
     * Records a final key-modifier presence state.
     *
     * @param pathText caller path spelling
     * @param modifier requested modifier
     * @param present desired presence
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the path or modifier operation is invalid
     * @throws IllegalStateException if the session is unavailable or the site is scheduled for removal
     */
    private void changeKeyModifier(@NotNull final String pathText, @NotNull final XiniModifier modifier,
                                   final boolean present, final int line) {
        this.requireOpen();
        final XiniPath path = this.keyPath(pathText);
        final XiniModifier checked = this.checkedModifier(modifier, present);
        final Site site = this.selectKey(path, line);
        this.requireMutable(site);
        this.requireModifierEditable(site, checked, present);
        this.charge();
        this.intent(site).modifiers.put(checked, present);
    }

    /**
     * Records final modifier presence for one or more section headers.
     *
     * @param pathText caller section path spelling
     * @param modifier requested modifier
     * @param present desired presence
     * @param line selected line, or zero for no selection
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the path, selection or modifier operation is invalid
     * @throws IllegalStateException if the session is unavailable or a selected site is scheduled for removal
     */
    private void changeSectionModifier(@NotNull final String pathText, @NotNull final XiniModifier modifier,
                                       final boolean present, final int line) {
        this.requireOpen();
        final XiniPath path = this.sectionPath(pathText);
        final XiniModifier checked = this.checkedModifier(modifier, present);
        final List<Site> selected = this.sectionSites(path, line);
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("no section header " + Bounded.path(path.toString())
                    + lineSuffix(line));
        }
        final List<Site> targets;
        if (present) {
            for (final Site site : selected) {
                if (this.hasFinalModifier(site, checked)) {
                    this.charge();
                    return;
                }
            }
            Site target = null;
            for (final Site site : selected) {
                if (!site.conditional) {
                    target = site;
                    break;
                }
            }
            if (target == null && selected.size() == 1) {
                target = selected.getFirst();
            }
            if (target == null) {
                throw this.ambiguousSection(path, selected);
            }
            targets = List.of(target);
        } else {
            final List<Site> carrying = new ArrayList<>();
            for (final Site site : selected) {
                if (this.hasFinalModifier(site, checked)) {
                    carrying.add(site);
                }
            }
            targets = List.copyOf(carrying);
        }
        for (final Site target : targets) {
            this.requireMutable(target);
            this.requireModifierEditable(target, checked, present);
        }
        this.charge();
        for (final Site target : targets) {
            this.intent(target).modifiers.put(checked, present);
        }
    }

    /**
     * Finishes all intents and verifies the reparsed result.
     *
     * @return original instance when unchanged, otherwise the edited document
     * @throws IllegalArgumentException if a retained intent cannot be represented on its selected source line
     * @throws IllegalStateException if source changes conflict or alter structure outside their ranges
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private XiniDocument finish() {
        this.cancellation.checkCancelled();
        final TreeEdits edits = TreeEdits.on(this.document.syntax());
        this.recordInlineChanges(edits);
        this.recordRemovals(edits);
        this.recordAdditions(edits);
        this.recordLeadingChanges(edits);
        if (edits.isEmpty()) {
            return this.document;
        }
        final EditedText edited = edits.finish(this.cancellation);
        if (edited.isUnchanged()) {
            return this.document;
        }
        final XiniDocument result = this.document.withText(edited.text(), this.cancellation);
        final int mismatch = ReparseCheck.firstMismatch(this.document.syntax(), result.syntax(), edited.changes(),
                this.cancellation);
        if (mismatch >= 0) {
            this.requireOwnLines();
            final LineColumn location = result.unit().text().lines().lineColumn(mismatch, ColumnUnit.CODE_POINT);
            throw new IllegalStateException("the edited text changes its structure outside the edits at line "
                    + (location.line() + 1) + ", column " + (location.column() + 1));
        }
        this.requireOneSpelling(result);
        return result;
    }

    /**
     * Rejects additions that take an indented line behind them into their value.
     *
     * <p>Only {@link XiniProfile#CONFIGPARSER} continues a value on an indented line. Such a line cannot follow an
     * entry without belonging to it, so it stands behind a section header, and a new first entry would absorb it.
     *
     * @throws IllegalArgumentException if a line behind an addition would continue its value
     */
    private void requireOwnLines() {
        if (this.document.level() != XiniLevel.INI
                || this.document.options().profile() != XiniProfile.CONFIGPARSER) {
            return;
        }
        final String text = this.document.syntax().text();
        for (final AddIntent addition : this.additions.values()) {
            final int offset = addition.placement.offset(this.document.syntax());
            if (offset < text.length() && (text.charAt(offset) == ' ' || text.charAt(offset) == '\t')) {
                throw this.cannotSpell(addition.path);
            }
        }
    }

    /**
     * Rejects additions that the edited document reads under the spelling of another addition.
     *
     * <p>Every addition was checked against the names of the unedited document, so only two new spellings of one name
     * can still collide. That takes a profile that merges spellings.
     *
     * @param result reparsed edited document
     * @throws IllegalArgumentException if an added key is read under a path other than its own
     */
    private void requireOneSpelling(@NotNull final XiniDocument result) {
        if (this.additions.size() < 2 || !this.isWindows()) {
            return;
        }
        final DocumentNames read = namesOf(result, this.cancellation);
        for (final AddIntent addition : this.additions.values()) {
            final XiniPath key = XiniPath.of(addition.path.last());
            if (!read.section(addition.section).equals(addition.section)
                    || !read.key(addition.section, key).equals(key)) {
                throw this.cannotSpell(addition.path);
            }
        }
    }

    /**
     * Reports whether the document merges names that differ in case only and keeps the first of them.
     *
     * @return whether the windows profile applies to this document
     */
    private boolean isWindows() {
        return this.document.level() == XiniLevel.INI && this.document.options().profile() == XiniProfile.WINDOWS;
    }

    /**
     * Returns or builds the names of the unedited document.
     *
     * @return cached name mapping
     */
    @NotNull
    private DocumentNames names() {
        DocumentNames result = this.names;
        if (result == null) {
            result = namesOf(this.document, this.cancellation);
            this.names = result;
        }
        return result;
    }

    /**
     * Builds the names of one document.
     *
     * @param document complete document
     * @param cancellation cooperative cancellation token
     * @return mapping from written names to the names the document is read by
     */
    @NotNull
    private static DocumentNames namesOf(@NotNull final XiniDocument document,
                                         @NotNull final Cancellation cancellation) {
        return DocumentNames.of(Objects.requireNonNull(document.view(), "file view"),
                XiniLanguage.of(document.level(), document.options()), document.iniSectionSeparator(), cancellation);
    }

    /**
     * Records value replacements, non-leading modifier changes and existing comment-block ranges.
     *
     * @param edits destination text batch
     */
    private void recordInlineChanges(@NotNull final TreeEdits edits) {
        for (final Map.Entry<Site, SiteIntent> pending : this.siteIntents.entrySet()) {
            final Site site = pending.getKey();
            final SiteIntent intent = pending.getValue();
            if (intent.removed) {
                continue;
            }
            if (intent.literal != null) {
                this.recordValue(edits, site, intent.literal);
            }
            this.recordModifierRemovals(edits, site, intent);
            this.recordModifierAdditions(edits, site, intent, false);
            if (intent.comments != null && ItemExtent.of(site.item).hasAttachedComments()) {
                this.recordComments(edits, site, intent.comments);
            }
        }
    }

    /**
     * Records whole-item removals after all in-line ranges.
     *
     * @param edits destination text batch
     * @throws IllegalArgumentException if a selected definition does not own one complete line
     * @throws IllegalStateException if removal ranges conflict or exceed the text-batch limit
     */
    private void recordRemovals(@NotNull final TreeEdits edits) {
        for (final Map.Entry<Site, SiteIntent> pending : this.siteIntents.entrySet()) {
            final Site site = pending.getKey();
            final SiteIntent intent = pending.getValue();
            if (!intent.removed) {
                continue;
            }
            final CommentRemoval mode = CommentRemoval.valueOf(
                    Objects.requireNonNull(intent.commentPolicy, "commentPolicy").name());
            if (!edits.remove(site.item, mode)) {
                throw new IllegalArgumentException("the definition of " + Bounded.path(site.path.toString())
                        + " at line " + site.line + " does not own its line");
            }
        }
    }

    /**
     * Records new-key whole-line insertions in callback order and grouped new sections.
     *
     * <p>The save pipeline repeats this translation in {@code de.splatgames.aether.xini.store.LogApplier}; a change to
     * the grouping or placement rule here belongs there too.
     *
     * @param edits destination text batch
     */
    private void recordAdditions(@NotNull final TreeEdits edits) {
        final Map<XiniPath, List<AddIntent>> newSections = new LinkedHashMap<>();
        for (final AddIntent addition : this.additions.values()) {
            if (addition.placement.newSection()) {
                newSections.computeIfAbsent(addition.section, ignored -> new ArrayList<>()).add(addition);
            } else if (addition.placement.after() != null) {
                edits.insertAfter(addition.placement.after(), List.of(addition.line), addition.lineEnding);
            } else {
                edits.insertAt(TreeEdits.startOfBody(this.document.syntax()), List.of(addition.line),
                        addition.lineEnding);
            }
        }
        for (final Map.Entry<XiniPath, List<AddIntent>> group : newSections.entrySet()) {
            final List<String> lines = new ArrayList<>();
            final int blanks = this.blankLinesBeforeNewSection();
            for (int index = 0; index < blanks; index++) {
                lines.add("");
            }
            final XiniPath section = group.getKey();
            lines.add('[' + ItemNames.section(section, this.document.level(), this.document.iniSectionSeparator())
                    + ']');
            for (final AddIntent addition : group.getValue()) {
                lines.add(addition.line);
            }
            edits.append(lines, group.getValue().getFirst().lineEnding);
        }
    }

    /**
     * Records new attached-comment blocks and leading modifier insertions last.
     *
     * @param edits destination text batch
     */
    private void recordLeadingChanges(@NotNull final TreeEdits edits) {
        for (final Map.Entry<Site, SiteIntent> pending : this.siteIntents.entrySet()) {
            final Site site = pending.getKey();
            final SiteIntent intent = pending.getValue();
            if (intent.removed) {
                continue;
            }
            if (intent.comments != null && !ItemExtent.of(site.item).hasAttachedComments()) {
                this.recordComments(edits, site, intent.comments);
            }
            this.recordModifierAdditions(edits, site, intent, true);
        }
    }

    /**
     * Verifies that a selected entry can accept one literal before the callback returns.
     *
     * @param site selected entry site
     * @param literal exact checked replacement literal
     * @throws IllegalArgumentException if the entry does not own a line, lacks a delimiter, or has a malformed value
     */
    private void requireValueEditable(@NotNull final Site site, @NotNull final String literal) {
        final EntryView entry = new EntryView(site.item);
        final ValueView value = entry.value();
        if (value != null && value.syntax().textEquals(literal)) {
            return;
        }
        final String reason;
        if (!ItemExtent.of(site.item).isLineItem()) {
            reason = "it does not own its line";
        } else if (entry.delimiter() == null && !this.takesDelimiter(site, entry)) {
            reason = "it has no '='";
        } else if (value != null && !TreeEdits.isIntactValue(value)) {
            reason = "its value is malformed";
        } else {
            return;
        }
        throw new IllegalArgumentException("the definition of " + Bounded.path(site.path.toString()) + " at line "
                + site.line + " cannot take a value: " + reason);
    }

    /**
     * Reports whether a value may be written with a new delimiter into an entry that has none.
     *
     * <p>A {@code required} declaration leaves its value to another file, so it never takes one here.
     *
     * @param site selected entry site
     * @param entry view of the selected entry
     * @return whether the entry is an INI-level key or an optional typed XINI-level declaration
     */
    private boolean takesDelimiter(@NotNull final Site site, @NotNull final EntryView entry) {
        return this.document.level() == XiniLevel.INI
                || entry.type() != null && !this.hasModifier(site.item, XiniModifier.REQUIRED);
    }

    /**
     * Verifies that a selected item owns a complete physical line before its removal is retained.
     *
     * @param site selected entry site
     * @throws IllegalArgumentException if the item does not own a complete line
     */
    private void requireLineOwnership(@NotNull final Site site) {
        if (!ItemExtent.of(site.item).isLineItem()) {
            throw new IllegalArgumentException("the definition of " + Bounded.path(site.path.toString()) + " at line "
                    + site.line + " does not own its line");
        }
    }

    /**
     * Resolves one modifier's requested state against the original source state.
     *
     * @param site selected key or section-header site
     * @param modifier modifier to inspect
     * @return {@code true} when the modifier is present after all recorded operations
     */
    private boolean hasFinalModifier(@NotNull final Site site, @NotNull final XiniModifier modifier) {
        final SiteIntent intent = this.siteIntents.get(site);
        if (intent != null && intent.modifiers.containsKey(modifier)) {
            return intent.modifiers.get(modifier);
        }
        return this.hasModifier(site.item, modifier);
    }

    /**
     * Verifies that a selected item can accept or remove the requested modifier at the call.
     *
     * @param site selected key or section-header site
     * @param modifier requested modifier
     * @param present whether the modifier is being added
     * @throws IllegalArgumentException if the item does not own its line or cannot supply a modifier range
     */
    private void requireModifierEditable(@NotNull final Site site, @NotNull final XiniModifier modifier,
                                         final boolean present) {
        final List<ModifierView> modifiers = this.modifiers(site.item);
        if (present && !this.hasModifier(site.item, modifier)) {
            this.requireLineOwnership(site);
            this.modifierInsertionOffset(site.item, modifier);
            return;
        }
        if (!present) {
            for (final ModifierView existing : modifiers) {
                if (!modifier.keyword().equals(existing.name())) {
                    continue;
                }
                this.requireLineOwnership(site);
                final SyntaxToken last = existing.syntax().lastToken();
                if (last == null || last.nextToken() == null) {
                    throw new IllegalArgumentException("the modifier at line " + site.line
                            + " does not own an in-line range");
                }
            }
        }
    }

    /**
     * Records one literal through TreeEdits and translates malformed-site failures.
     *
     * @param edits destination text batch
     * @param site selected key site
     * @param literal checked literal
     * @throws IllegalArgumentException if the selected definition cannot take the value
     * @throws IllegalStateException if the value range conflicts or exceeds the text-batch limit
     */
    private void recordValue(@NotNull final TreeEdits edits, @NotNull final Site site,
                             @NotNull final String literal) {
        final EntryView entry = new EntryView(site.item);
        final boolean changed;
        if (entry.delimiter() == null && this.takesDelimiter(site, entry)) {
            changed = edits.replaceValue(site.item, literal, LineStyle.standard(this.lineEnding()));
        } else {
            changed = edits.replaceValue(site.item, literal);
        }
        if (!changed) {
            final String reason;
            if (!ItemExtent.of(site.item).isLineItem()) {
                reason = "it does not own its line";
            } else if (entry.delimiter() == null) {
                reason = "it has no '='";
            } else {
                reason = "its value is malformed";
            }
            throw new IllegalArgumentException("the definition of " + Bounded.path(site.path.toString())
                    + " at line " + site.line + " cannot take a value: " + reason);
        }
    }

    /**
     * Records removals of all syntactic occurrences whose final state is absent.
     *
     * @param edits destination text batch
     * @param site selected item
     * @param intent accumulated site intent
     * @throws IllegalArgumentException if a modifier or selected definition has no editable in-line range
     * @throws IllegalStateException if modifier ranges conflict or exceed the text-batch limit
     */
    private void recordModifierRemovals(@NotNull final TreeEdits edits, @NotNull final Site site,
                                        @NotNull final SiteIntent intent) {
        for (final Map.Entry<XiniModifier, Boolean> desired : intent.modifiers.entrySet()) {
            if (desired.getValue() || !this.hasModifier(site.item, desired.getKey())) {
                continue;
            }
            for (final ModifierView modifier : this.modifiers(site.item)) {
                if (desired.getKey().keyword().equals(modifier.name())) {
                    final SyntaxToken last = modifier.syntax().lastToken();
                    final SyntaxToken next = last == null ? null : last.nextToken();
                    if (last == null || next == null) {
                        throw new IllegalArgumentException("the modifier at line " + site.line
                                + " does not own an in-line range");
                    }
                    final int start = modifier.syntax().range().start();
                    final int length = next.range().start() - start;
                    if (!edits.replaceInLine(site.item, start, length, "")) {
                        throw new IllegalArgumentException("the definition at line " + site.line
                                + " does not own its line");
                    }
                }
            }
        }
    }

    /**
     * Records absent modifiers whose final state is present for one insertion category.
     *
     * @param edits destination text batch
     * @param site selected item
     * @param intent accumulated site intent
     * @param leading whether to record only additions at the physical line start
     * @throws IllegalArgumentException if the selected definition cannot take a modifier
     * @throws IllegalStateException if modifier insertions conflict or exceed the text-batch limit
     */
    private void recordModifierAdditions(@NotNull final TreeEdits edits, @NotNull final Site site,
                                         @NotNull final SiteIntent intent, final boolean leading) {
        final List<XiniModifier> additions = new ArrayList<>();
        for (final Map.Entry<XiniModifier, Boolean> desired : intent.modifiers.entrySet()) {
            if (desired.getValue() && !this.hasModifier(site.item, desired.getKey())) {
                additions.add(desired.getKey());
            }
        }
        additions.sort(MODIFIER_ORDER);
        for (final XiniModifier modifier : additions) {
            final int offset = this.modifierInsertionOffset(site.item, modifier);
            final boolean atLineStart = offset == ItemExtent.of(site.item).lineStart();
            if (atLineStart != leading) {
                continue;
            }
            if (!edits.replaceInLine(site.item, offset, 0, modifier.keyword() + " ")) {
                throw new IllegalArgumentException("the definition at line " + site.line
                        + " does not own its line");
            }
        }
    }

    /**
     * Renders and records one comment block without retaining content in a failure.
     *
     * @param edits destination text batch
     * @param site selected item
     * @param comments validated comment contents
     * @throws IllegalArgumentException if the selected definition does not own one complete line
     * @throws IllegalStateException if comment changes conflict or exceed the text-batch limit
     */
    private void recordComments(@NotNull final TreeEdits edits, @NotNull final Site site,
                                @NotNull final List<String> comments) {
        final ItemExtent extent = ItemExtent.of(site.item);
        final List<String> rendered = CommentBlock.render(comments, extent.indentation(), site.item);
        final String ending = extent.hasTerminator() ? extent.terminator() : this.lineEnding();
        if (!edits.replaceComments(site.item, rendered, ending)) {
            throw new IllegalArgumentException("the definition at line " + site.line + " does not own its line");
        }
    }

    /**
     * Parses one rendered comment line to reject lexer errors before recording it.
     *
     * @param line complete rendered comment line without its terminator
     * @return whether the current language parses the line without errors
     */
    private boolean isAcceptedCommentLine(@NotNull final String line) {
        final SourceText text = SourceText.of("comment", line + '\n');
        final XiniParse parse = this.language.parse(SourceUnit.standalone(text), this.cancellation);
        return !parse.hasErrors();
    }

    /**
     * Tests one literal by parsing an isolated entry with the document language.
     *
     * @param literal candidate complete literal
     * @return whether exactly one intact value occupies the literal range
     */
    private boolean isCompleteLiteral(@NotNull final String literal) {
        final SourceText text = SourceText.of("literal", "k = " + literal + '\n');
        final XiniParse parse = this.language.parse(SourceUnit.standalone(text), this.cancellation);
        final FileView file = new FileView(parse.tree().root());
        final SectionView root = file.rootSection();
        if (root == null || !file.sections().isEmpty() || root.syntax().children().size() != 1
                || XiniKind.of(root.syntax().children().getFirst().kind()) != XiniKind.ENTRY) {
            return false;
        }
        final EntryView entry = new EntryView(root.syntax().children().getFirst());
        final ValueView parsed = entry.value();
        if (literal.isEmpty()) {
            return parsed == null;
        }
        if (parsed == null || !TreeEdits.isIntactValue(parsed)) {
            return false;
        }
        if (this.document.level() == XiniLevel.INI) {
            return parsed instanceof PlainValueView plain && plain.rawText().equals(literal);
        }
        return parsed.syntax().text().toString().equals(literal);
    }

    /**
     * Lazily constructs the complete definition-site index.
     *
     * <p>Sections whose entries the profile ignores have no sites, so an edit never finds or changes such an entry.
     *
     * @return shared index
     */
    @NotNull
    private SiteIndex sites() {
        if (this.index != null) {
            return this.index;
        }
        final SiteIndex built = new SiteIndex();
        final Deque<WalkFrame> pending = new ArrayDeque<>();
        pending.push(new WalkFrame(this.document.syntax().root(), null, null));
        int visited = 0;
        while (!pending.isEmpty()) {
            final WalkFrame frame = pending.pop();
            final SyntaxNode node = frame.node;
            visited++;
            if (visited % CANCELLATION_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
            SyntaxNode sectionNode = frame.sectionNode;
            XiniPath sectionPath = frame.sectionPath;
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.ROOT_SECTION || kind == XiniKind.SECTION) {
                sectionNode = node;
                sectionPath = DocumentPaths.section(new SectionView(node), this.document.level(),
                        this.document.iniSectionSeparator(), this.maxDepth(), this.cancellation);
                sectionPath = sectionPath == null || !this.names().defines(new SectionView(node))
                        ? null : this.names().section(sectionPath);
                if (kind == XiniKind.ROOT_SECTION && Objects.equals(node.parent(), this.document.syntax().root())) {
                    built.rootSection = node;
                }
                if (kind == XiniKind.SECTION && sectionPath != null) {
                    final SyntaxNode header = node.child(XiniKind.SECTION_HEADER.kind());
                    if (header != null) {
                        final Site site = this.site(sectionPath, header, node, node.range().start());
                        built.sections.computeIfAbsent(sectionPath, ignored -> new ArrayList<>()).add(site);
                    }
                }
            } else if (kind == XiniKind.ENTRY && sectionNode != null && sectionPath != null) {
                final XiniPath written = DocumentPaths.key(new EntryView(node), this.document.level(),
                        this.maxDepth(), this.cancellation);
                final XiniPath relative = written == null ? null : this.names().key(sectionPath, written);
                final SectionPath prefix = SectionPath.of(sectionPath);
                if (relative != null && prefix.admits(relative, this.maxDepth())) {
                    final XiniPath absolute = prefix.key(relative);
                    final Site site = this.site(absolute, node, sectionNode, node.range().start());
                    built.keys.computeIfAbsent(absolute, ignored -> new ArrayList<>()).add(site);
                }
            }
            final List<SyntaxNode> children = node.children();
            for (int index = children.size() - 1; index >= 0; index--) {
                pending.push(new WalkFrame(children.get(index), sectionNode, sectionPath));
            }
        }
        this.cancellation.checkCancelled();
        this.index = built;
        return built;
    }

    /**
     * Builds one site and its source metadata.
     *
     * @param path resolved path
     * @param item entry or section header
     * @param container owning section node
     * @param lineOffset semantic node start used for the one-based line
     * @return new index site
     */
    @NotNull
    private Site site(@NotNull final XiniPath path, @NotNull final SyntaxNode item,
                      @NotNull final SyntaxNode container, final int lineOffset) {
        final int line = this.document.unit().text().lines().lineOf(lineOffset) + 1;
        return new Site(path, item, container, line, XiniAnchors.enclosingBranch(item) != null);
    }

    /**
     * Selects the key site whose value counts, or fails for conditional ambiguity.
     *
     * <p>The last of several unconditional definitions counts, except under the windows profile. There the first
     * one that has a delimiter counts, because a line without one gives the key no value.
     *
     * @param path normalized absolute key path
     * @param line selected line, or zero
     * @return selected site
     * @throws IllegalArgumentException if no selected definition exists or conditional definitions remain ambiguous
     */
    @NotNull
    private Site selectKey(@NotNull final XiniPath path, final int line) {
        final List<Site> selected = this.keySites(path, line);
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("no key " + Bounded.path(path.toString()) + lineSuffix(line));
        }
        if (selected.size() == 1) {
            return selected.getFirst();
        }
        for (final Site site : selected) {
            if (site.conditional) {
                throw this.ambiguousKey(path, selected);
            }
        }
        if (!this.isWindows()) {
            return selected.getLast();
        }
        for (final Site site : selected) {
            if (new EntryView(site.item).delimiter() != null) {
                return site;
            }
        }
        return selected.getFirst();
    }

    /**
     * Returns key sites after an optional line filter.
     *
     * @param path normalized key path
     * @param line selected line, or zero
     * @return immutable selected sites
     */
    @NotNull
    private List<Site> keySites(@NotNull final XiniPath path, final int line) {
        final List<Site> all = this.sites().keys.get(path);
        return filterLine(all, line);
    }

    /**
     * Returns all removal sites after an optional line filter.
     *
     * @param path normalized key path
     * @param line selected line, or zero
     * @return immutable selected sites, possibly empty
     */
    @NotNull
    private List<Site> selectedKeysForRemoval(@NotNull final XiniPath path, final int line) {
        return this.keySites(path, line);
    }

    /**
     * Returns section-header sites after an optional line filter.
     *
     * @param path normalized section path
     * @param line selected line, or zero
     * @return immutable selected sites
     */
    @NotNull
    private List<Site> sectionSites(@NotNull final XiniPath path, final int line) {
        return filterLine(this.sites().sections.get(path), line);
    }

    /**
     * Applies a one-based line filter without changing index order.
     *
     * @param sites all sites, or {@code null}
     * @param line selected line, or zero
     * @return immutable filtered list
     */
    @NotNull
    private static List<Site> filterLine(@Nullable final List<Site> sites, final int line) {
        if (sites == null) {
            return List.of();
        }
        if (line == 0) {
            return List.copyOf(sites);
        }
        final List<Site> result = new ArrayList<>();
        for (final Site site : sites) {
            if (site.line == line) {
                result.add(site);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Creates the documented conditional-key ambiguity failure.
     *
     * @param path ambiguous path
     * @param sites selected sites
     * @return new argument exception
     */
    @NotNull
    private IllegalArgumentException ambiguousKey(@NotNull final XiniPath path,
                                                  @NotNull final List<Site> sites) {
        return new IllegalArgumentException(Bounded.path(path.toString()) + " has " + sites.size()
                + " definitions in conditional branches at lines " + lineList(sites)
                + "; select one with atLine");
    }

    /**
     * Creates the section-header ambiguity failure.
     *
     * @param path ambiguous path
     * @param sites selected header sites
     * @return new argument exception
     */
    @NotNull
    private IllegalArgumentException ambiguousSection(@NotNull final XiniPath path,
                                                      @NotNull final List<Site> sites) {
        return new IllegalArgumentException("section " + Bounded.path(path.toString()) + " has " + sites.size()
                + " conditional headers at lines " + lineList(sites) + "; select one with atLine");
    }

    /**
     * Renders at most ten site lines for an ambiguity message.
     *
     * @param sites selected sites
     * @return bounded comma-separated line list
     */
    @NotNull
    private static String lineList(@NotNull final List<Site> sites) {
        final StringBuilder result = new StringBuilder();
        final int count = Math.min(sites.size(), MAX_AMBIGUOUS_LINES);
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(sites.get(index).line);
        }
        if (sites.size() > count) {
            result.append(", ...");
        }
        return result.toString();
    }

    /**
     * Creates a bounded name-spelling failure for one added path.
     *
     * @param path normalized added path
     * @return new argument exception
     */
    @NotNull
    private IllegalArgumentException cannotSpell(@NotNull final XiniPath path) {
        return new IllegalArgumentException(Bounded.path(path.toString()) + " cannot be spelled at "
                + this.document.level() + " level");
    }

    /**
     * Parses and validates an absolute non-root key path.
     *
     * @param text caller spelling
     * @return normalized path in the spelling the document is read by
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is malformed or represents the root
     */
    @NotNull
    private XiniPath keyPath(@NotNull final String text) {
        Objects.requireNonNull(text, "path");
        final XiniPath path = XiniPath.tryParse(text);
        if (path == null) {
            throw new IllegalArgumentException("malformed path: " + Bounded.path(text));
        }
        if (path.isRoot()) {
            throw new IllegalArgumentException("the root is not a key");
        }
        final XiniPath parent = Objects.requireNonNull(path.parent(), "path.parent");
        final XiniPath written = XiniPath.of(path.last());
        final XiniPath section = this.names().section(parent);
        final XiniPath key = this.names().key(section, written);
        return section.equals(parent) && key.equals(written) ? path : SectionPath.of(section).key(key);
    }

    /**
     * Parses and validates an absolute non-root section path.
     *
     * @param text caller spelling
     * @return normalized path in the spelling the document is read by
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} is malformed or represents the root
     */
    @NotNull
    private XiniPath sectionPath(@NotNull final String text) {
        Objects.requireNonNull(text, "section");
        final XiniPath path = XiniPath.tryParse(text);
        if (path == null) {
            throw new IllegalArgumentException("malformed path: " + Bounded.path(text));
        }
        if (path.isRoot()) {
            throw new IllegalArgumentException("the root section has no header");
        }
        return this.names().section(path);
    }

    /**
     * Finds placement for one added key.
     *
     * <p>The windows profile reads root keys only below the first header without a name.
     *
     * @param section target section path
     * @param sites site index
     * @return immutable placement, or {@code null} when the document has no place for a root key
     */
    @Nullable
    private Placement.Choice placement(@NotNull final XiniPath section, @NotNull final SiteIndex sites) {
        if (section.isRoot() && this.isWindows() && !sites.sections.containsKey(section)) {
            return null;
        }
        if (section.isRoot() && !this.isWindows()) {
            final SyntaxNode root = sites.rootSection == null
                    ? this.document.syntax().root() : sites.rootSection;
            return Placement.choose(this.document.syntax(), root, List.of(), false);
        }
        final List<Placement.Candidate> candidates = new ArrayList<>();
        final List<Site> headers = sites.sections.get(section);
        if (headers != null) {
            for (final Site site : headers) {
                candidates.add(new Placement.Candidate(site.container, site.conditional));
            }
        }
        return Placement.choose(this.document.syntax(), null, candidates, false);
    }

    /**
     * Composes modifiers and one key segment in formatter order.
     *
     * @param name normalized key name
     * @param modifiers collapsed contextual modifiers
     * @return complete declaration prefix
     */
    @NotNull
    private String keyDeclaration(@NotNull final String name, @NotNull final EnumSet<XiniModifier> modifiers) {
        final List<XiniModifier> ordered = new ArrayList<>(modifiers);
        ordered.sort(MODIFIER_ORDER);
        final StringBuilder result = new StringBuilder();
        for (final XiniModifier modifier : ordered) {
            result.append(modifier.keyword()).append(' ');
        }
        return result.append(ItemNames.key(name, this.document.level())).toString();
    }

    /**
     * Returns the final source offset at which one missing modifier belongs.
     *
     * @param item entry or section header
     * @param requested missing modifier
     * @return absolute insertion offset
     * @throws IllegalArgumentException if the selected definition has no key or opening bracket
     */
    private int modifierInsertionOffset(@NotNull final SyntaxNode item, @NotNull final XiniModifier requested) {
        final int requestedRank = modifierRank(requested);
        for (final ModifierView existing : this.modifiers(item)) {
            final XiniModifier parsed = modifier(existing.name());
            if (parsed != null && modifierRank(parsed) > requestedRank) {
                return existing.syntax().range().start();
            }
        }
        final XiniKind targetKind = XiniKind.of(item.kind()) == XiniKind.ENTRY
                ? XiniKind.KEY_PATH : XiniKind.L_BRACKET;
        final SyntaxNode target = item.child(targetKind.kind());
        if (target != null) {
            return target.range().start();
        }
        final SyntaxToken token = item.token(targetKind.kind());
        if (token != null) {
            return token.range().start();
        }
        throw new IllegalArgumentException("the definition cannot take a modifier");
    }

    /**
     * Returns direct modifier views of one entry or section header.
     *
     * @param item entry or section header
     * @return fresh immutable modifier list
     */
    @NotNull
    private List<ModifierView> modifiers(@NotNull final SyntaxNode item) {
        if (XiniKind.of(item.kind()) == XiniKind.ENTRY) {
            return new EntryView(item).modifiers();
        }
        final SyntaxNode list = item.child(XiniKind.MODIFIER_LIST.kind());
        if (list == null) {
            return List.of();
        }
        final List<ModifierView> result = new ArrayList<>();
        for (final SyntaxNode child : list.children()) {
            if (XiniKind.of(child.kind()) == XiniKind.MODIFIER) {
                result.add(new ModifierView(child));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether an item carries at least one requested modifier.
     *
     * @param item entry or section header
     * @param requested requested modifier
     * @return whether an occurrence is present
     */
    private boolean hasModifier(@NotNull final SyntaxNode item, @NotNull final XiniModifier requested) {
        for (final ModifierView modifier : this.modifiers(item)) {
            if (requested.keyword().equals(modifier.name())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Maps one contextual source spelling to the model enum.
     *
     * @param name source keyword
     * @return matching modifier, or {@code null}
     */
    @Nullable
    private static XiniModifier modifier(@Nullable final String name) {
        if (name == null) {
            return null;
        }
        for (final XiniModifier candidate : XiniModifier.values()) {
            if (candidate.keyword().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Returns the formatter rank of one modifier.
     *
     * @param modifier modifier to rank
     * @return rank from zero through six
     */
    private static int modifierRank(@NotNull final XiniModifier modifier) {
        return switch (modifier) {
            case DEPRECATED -> 0;
            case REQUIRED -> 1;
            case LOCAL -> 2;
            case OVERRIDE -> 3;
            case OPEN, FINAL -> 4;
            case SECRET -> 5;
            case READ_ONLY, VOLATILE -> 6;
        };
    }

    /**
     * Validates one modifier operation for the current language level.
     *
     * @param modifier requested modifier
     * @param adding whether this is an addition
     * @return validated modifier
     * @throws NullPointerException if {@code modifier} is {@code null}
     * @throws IllegalArgumentException if modifiers are unavailable or the requested addition needs arguments
     */
    @NotNull
    private XiniModifier checkedModifier(@NotNull final XiniModifier modifier, final boolean adding) {
        final XiniModifier checked = Objects.requireNonNull(modifier, "modifier");
        this.requireXiniModifiers(false);
        if (adding && checked == XiniModifier.DEPRECATED) {
            throw new IllegalArgumentException("deprecated cannot be added without its argument");
        }
        return checked;
    }

    /**
     * Rejects modifier use at INI level.
     *
     * @param noModifiers whether the operation supplied no modifiers
     * @throws IllegalArgumentException if a modifier is requested at INI level
     */
    private void requireXiniModifiers(final boolean noModifiers) {
        if (!noModifiers && this.document.level() == XiniLevel.INI) {
            throw new IllegalArgumentException("modifiers exist at XINI level only");
        }
    }

    /**
     * Returns or creates the intent associated with one site.
     *
     * @param site indexed site
     * @return mutable intent
     */
    @NotNull
    private SiteIntent intent(@NotNull final Site site) {
        return this.siteIntents.computeIfAbsent(site, ignored -> new SiteIntent());
    }

    /**
     * Rejects any operation on a site already scheduled for removal.
     *
     * @param site selected site
     * @throws IllegalStateException if the site is scheduled for removal
     */
    private void requireMutable(@NotNull final Site site) {
        final SiteIntent existing = this.siteIntents.get(site);
        if (existing != null && existing.removed) {
            throw new IllegalStateException("the definition at line " + site.line + " is scheduled for removal");
        }
    }

    /**
     * Charges one accepted operation before storing its intent.
     *
     * @throws IllegalStateException if the finite operation budget is exhausted
     */
    private void charge() {
        if (this.operations >= this.maxOperations) {
            throw new IllegalStateException("the document edit exceeds " + this.maxOperations + " operations");
        }
        this.operations++;
    }

    /**
     * Enforces callback lifecycle, thread confinement and cancellation.
     *
     * @throws IllegalStateException if the session is closed or called from another thread
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void requireOpen() {
        if (this.closed || !Thread.currentThread().equals(this.owner)) {
            throw new IllegalStateException("the document editor is used outside its callback");
        }
        this.cancellation.checkCancelled();
    }

    /**
     * Returns the configured maximum absolute path depth.
     *
     * @return positive path-depth bound
     */
    private int maxDepth() {
        return this.document.options().limits().maxPathDepth();
    }

    /**
     * Infers an insertion style while caching the file-wide fallback for this batch.
     *
     * @param container direct parent of the new source line
     * @param offset insertion offset in unchanged-source coordinates
     * @param ending document line terminator
     * @return direct or file-wide insertion style
     */
    @NotNull
    private LineStyle insertionStyle(@NotNull final SyntaxNode container, final int offset,
                                     @NotNull final String ending) {
        final InsertionStyleKey key = new InsertionStyleKey(container, offset);
        final LineStyle cached = this.insertionStyles.get(key);
        if (cached != null) {
            return cached;
        }
        if (this.fallbackStyle == null) {
            this.fallbackStyle = StyleInference.fallbackForInsertion(this.document.syntax(), ending, this.cancellation);
        }
        final LineStyle inferred = StyleInference.forInsertion(container, offset, ending, this.fallbackStyle,
                this.cancellation);
        this.insertionStyles.put(key, inferred);
        return inferred;
    }

    /**
     * Returns the file-wide blank-line gap cached for all appended sections.
     *
     * @return zero, one or two blank lines
     */
    private int blankLinesBeforeNewSection() {
        if (this.blankLinesBeforeNewSection < 0) {
            this.blankLinesBeforeNewSection = StyleInference.blankLinesBeforeNewSection(this.document.syntax());
        }
        return this.blankLinesBeforeNewSection;
    }

    /**
     * Chooses and caches the document line terminator.
     *
     * @return image terminator, dominant source terminator or LF
     */
    @NotNull
    private String lineEnding() {
        if (this.lineEnding != null) {
            return this.lineEnding;
        }
        if (this.document.image() != null) {
            this.lineEnding = this.document.image().lineEnding();
            return this.lineEnding;
        }
        final String text = this.document.text();
        final int[] counts = new int[3];
        final int[] first = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        for (int offset = 0; offset < text.length(); offset++) {
            if (offset % CANCELLATION_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
            final char character = text.charAt(offset);
            final int kind;
            if (character == '\n') {
                kind = 0;
            } else if (character == '\r' && offset + 1 < text.length() && text.charAt(offset + 1) == '\n') {
                kind = 1;
                offset++;
            } else if (character == '\r') {
                kind = 2;
            } else {
                continue;
            }
            counts[kind]++;
            first[kind] = Math.min(first[kind], offset);
        }
        int selected = -1;
        for (int kind = 0; kind < counts.length; kind++) {
            if (selected < 0 || counts[kind] > counts[selected]
                    || (counts[kind] == counts[selected] && first[kind] < first[selected])) {
                selected = kind;
            }
        }
        this.lineEnding = selected < 0 || counts[selected] == 0 ? "\n"
                : switch (selected) {
                    case 0 -> "\n";
                    case 1 -> "\r\n";
                    case 2 -> "\r";
                    default -> throw new AssertionError(selected);
                };
        return this.lineEnding;
    }

    /**
     * Returns an optional line-selection message suffix.
     *
     * @param line selected line, or zero
     * @return empty string or one line suffix
     */
    @NotNull
    private static String lineSuffix(final int line) {
        return line == 0 ? "" : " at line " + line;
    }

    /**
     * Mutable intents for one original site.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SiteIntent {

        /**
         * Last requested value literal, or {@code null}.
         */
        @Nullable
        private String literal;

        /**
         * Last requested comment contents, or {@code null}.
         */
        @Nullable
        private List<String> comments;

        /**
         * Final requested presence per touched modifier.
         */
        @NotNull
        private final Map<XiniModifier, Boolean> modifiers = new EnumMap<>(XiniModifier.class);

        /**
         * Whether the complete site is removed.
         */
        private boolean removed;

        /**
         * Comment policy for a removal.
         */
        @Nullable
        private CommentPolicy commentPolicy;

        /**
         * Creates an empty intent.
         */
        private SiteIntent() {
        }

        /**
         * Reports whether any operation has been retained.
         *
         * @return whether removal must conflict
         */
        private boolean hasOperation() {
            return this.literal != null || this.comments != null || !this.modifiers.isEmpty() || this.removed;
        }

        /**
         * Returns metadata without stored literal or comment content.
         *
         * @return bounded safe description
         */
        @NotNull
        @Override
        public String toString() {
            return "SiteIntent[value=" + (this.literal != null) + ", comments=" + (this.comments != null)
                    + ", modifiers=" + this.modifiers.size() + ", removed=" + this.removed + ']';
        }
    }

    /**
     * One indexed original definition site.
     *
     * @param path normalized path
     * @param item entry or section-header node
     * @param container owning section node
     * @param line one-based source line
     * @param conditional whether nested in a conditional branch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Site(@NotNull XiniPath path, @NotNull SyntaxNode item,
                        @NotNull SyntaxNode container, int line, boolean conditional) {

        /**
         * Returns path-independent source metadata.
         *
         * @return safe site description
         */
        @NotNull
        @Override
        public String toString() {
            return "Site[line=" + this.line + ", conditional=" + this.conditional + ']';
        }
    }

    /**
     * Definition maps and root-section placement anchor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SiteIndex {

        /**
         * Key definitions in document order.
         */
        @NotNull
        private final Map<XiniPath, List<Site>> keys = new LinkedHashMap<>();

        /**
         * Ordinary section headers in document order.
         */
        @NotNull
        private final Map<XiniPath, List<Site>> sections = new LinkedHashMap<>();

        /**
         * Top-level root-section node, or {@code null} when absent.
         */
        @Nullable
        private SyntaxNode rootSection;

        /**
         * Creates an empty mutable index.
         */
        private SiteIndex() {
        }
    }

    /**
     * Explicit-stack index-walk frame.
     *
     * @param node node to visit
     * @param sectionNode nearest owning section node, or {@code null}
     * @param sectionPath decoded nearest section path, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WalkFrame(@NotNull SyntaxNode node, @Nullable SyntaxNode sectionNode,
                             @Nullable XiniPath sectionPath) {
    }

    /**
     * Stable source location whose direct and fallback style cannot change during one callback.
     *
     * @param container direct parent of the inserted line
     * @param offset unchanged-source insertion coordinate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InsertionStyleKey(@NotNull SyntaxNode container, int offset) {
    }

    /**
     * One checked key addition without value-bearing descriptions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AddIntent {

        /**
         * Full added path.
         */
        @NotNull
        private final XiniPath path;

        /**
         * Parent section path.
         */
        @NotNull
        private final XiniPath section;

        /**
         * Original-tree placement.
         */
        @NotNull
        private final Placement.Choice placement;

        /**
         * Complete rendered entry line, possibly secret.
         */
        @NotNull
        private final String line;

        /**
         * Terminator for inserted lines.
         */
        @NotNull
        private final String lineEnding;

        /**
         * Stores one checked addition.
         *
         * @param path full added path
         * @param section parent section
         * @param placement original-tree placement
         * @param line complete entry line
         * @param lineEnding line terminator
         */
        private AddIntent(@NotNull final XiniPath path, @NotNull final XiniPath section,
                          @NotNull final Placement.Choice placement, @NotNull final String line,
                          @NotNull final String lineEnding) {
            this.path = path;
            this.section = section;
            this.placement = placement;
            this.line = line;
            this.lineEnding = lineEnding;
        }

        /**
         * Returns metadata without the rendered entry line.
         *
         * @return safe addition description
         */
        @NotNull
        @Override
        public String toString() {
            return "AddIntent[path=" + Bounded.path(this.path.toString()) + ", newSection="
                    + this.placement.newSection() + ']';
        }
    }

    /**
     * Lightweight view that supplies one source line to every selection operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LineView implements XiniDocumentEditor {

        /**
         * Shared transaction.
         */
        @NotNull
        private final DocumentEditSession session;

        /**
         * One-based selected source line.
         */
        private final int line;

        /**
         * Creates a line-selected view.
         *
         * @param session shared session
         * @param line one-based selected line
         */
        private LineView(@NotNull final DocumentEditSession session, final int line) {
            this.session = session;
            this.line = line;
        }

        /**
         * Delegates a literal replacement with this line.
         *
         * @param path key path
         * @param literal complete literal
         */
        @Override
        public void setLiteral(@NotNull final String path, @NotNull final String literal) {
            this.session.setLiteral(path, literal, this.line);
        }

        /**
         * Delegates a typed replacement with this line.
         *
         * @param path key path
         * @param value supported value
         */
        @Override
        public void setValue(@NotNull final String path, @NotNull final Object value) {
            this.session.setValue(path, value, this.line);
        }

        /**
         * Rejects line-selected key placement.
         *
         * @param path key path
         * @param value supported value
         * @param modifiers contextual modifiers
         */
        @Override
        public void add(@NotNull final String path, @NotNull final Object value,
                        @NotNull final XiniModifier... modifiers) {
            this.session.add(path, value, modifiers, this.line);
        }

        /**
         * Delegates removals with this line.
         *
         * @param path key path
         * @param comments comment policy
         */
        @Override
        public void remove(@NotNull final String path, @NotNull final CommentPolicy comments) {
            this.session.remove(path, comments, this.line);
        }

        /**
         * Delegates comment replacement with this line.
         *
         * @param path key path
         * @param lines comment contents
         */
        @Override
        public void setComment(@NotNull final String path, @NotNull final List<String> lines) {
            this.session.setComment(path, lines, this.line);
        }

        /**
         * Delegates a modifier addition with this line.
         *
         * @param path key path
         * @param modifier requested modifier
         */
        @Override
        public void addModifier(@NotNull final String path, @NotNull final XiniModifier modifier) {
            this.session.changeKeyModifier(path, modifier, true, this.line);
        }

        /**
         * Delegates a modifier removal with this line.
         *
         * @param path key path
         * @param modifier requested modifier
         */
        @Override
        public void removeModifier(@NotNull final String path, @NotNull final XiniModifier modifier) {
            this.session.changeKeyModifier(path, modifier, false, this.line);
        }

        /**
         * Delegates a section modifier addition with this line.
         *
         * @param section section path
         * @param modifier requested modifier
         */
        @Override
        public void addSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier) {
            this.session.changeSectionModifier(section, modifier, true, this.line);
        }

        /**
         * Delegates a section modifier removal with this line.
         *
         * @param section section path
         * @param modifier requested modifier
         */
        @Override
        public void removeSectionModifier(@NotNull final String section, @NotNull final XiniModifier modifier) {
            this.session.changeSectionModifier(section, modifier, false, this.line);
        }

        /**
         * Replaces this view's line selection.
         *
         * @param selectedLine new one-based line
         * @return another shared view
         */
        @NotNull
        @Override
        public XiniDocumentEditor atLine(
                @Range(from = 1, to = Integer.MAX_VALUE) final int selectedLine) {
            return this.session.atLine(selectedLine);
        }

        /**
         * Returns the shared session description without source text.
         *
         * @return operation count and shared lifecycle
         */
        @NotNull
        @Override
        public String toString() {
            return this.session.toString();
        }
    }
}
