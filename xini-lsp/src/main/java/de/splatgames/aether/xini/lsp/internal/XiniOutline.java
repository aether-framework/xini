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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.ide.structure.SymbolProvider;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.directive.RegionDirectiveView;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Builds a source-order document outline containing names and no value text.
 *
 * <p>Named sections contain their entries, function and check items, unit declarations and source regions. Root entries
 * and header declarations remain top-level. Conditional groups and branches are transparent. Unit declarations contain
 * their named unit members. Region boundaries pair across containers; a paired region range is clamped to the section
 * that owns its opener, while an unmatched opener uses its own directive range.
 *
 * <p>Recovered elements without a usable name are skipped, and every selection and child range is clamped before a
 * symbol is built. No symbol has display detail. The provider exposes keys and declaration names, including a secret
 * entry key when recovery establishes it unambiguously, but never a configuration value. Traversal and symbol
 * construction are iterative, linear and thread-safe.
 *
 * <p>A text of the standard library has an outline of its declarations instead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniOutline implements SymbolProvider {

    /**
     * Number of traversed elements between cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Shared immutable provider instance.
     */
    @NotNull
    public static final XiniOutline INSTANCE = new XiniOutline();

    /**
     * Creates the shared stateless provider.
     */
    private XiniOutline() {
    }

    /**
     * Builds a hierarchy of syntax names in document order.
     *
     * @param context active request context
     * @return immutable top-level document symbols
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<DocumentSymbol> symbols(@NotNull final FeatureContext context) {
        return this.symbols(context, List.of());
    }

    /**
     * Builds the outline and marks every symbol that starts inside an inactive range as deprecated.
     *
     * <p>The marked symbols are the ones the editor presents as inactive: a section, entry, item, unit declaration or
     * region whose first character lies in a branch body that is not taken. The ranges are computed by the caller from
     * the model, so that the outline stays a pure function of syntax.
     *
     * @param context active request context
     * @param inactive ascending, disjoint inactive ranges in the coordinates of the context's text
     * @return immutable top-level document symbols
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public List<DocumentSymbol> symbols(@NotNull final FeatureContext context,
                                        @NotNull final List<TextRange> inactive) {
        Objects.requireNonNull(inactive, "inactive");
        final FeatureContext checked = Objects.requireNonNull(context, "context");
        final LibraryDocument library = LibraryDocument.of(checked);
        if (library != null) {
            return LibraryOutline.symbols(library.root(), checked.cancellation());
        }
        final SyntaxNode syntax = checked.syntax().tree().root();
        final int textLength = checked.text().length();
        final Poller poller = new Poller(checked.cancellation());
        final Map<Integer, Integer> regionEnds = pairRegions(syntax, poller);
        final List<TextRange> secrets = SecretSyntax.valueRanges(syntax, checked.cancellation());
        final TextRange fileRange = TextRange.of(0, textLength);
        final SymbolDraft root = new SymbolDraft("<root>", SymbolKind.FILE, fileRange, fileRange);
        final ArrayDeque<SyntaxNode> nodes = new ArrayDeque<>();
        final ArrayDeque<SymbolDraft> owners = new ArrayDeque<>();
        nodes.push(syntax);
        owners.push(root);

        while (!nodes.isEmpty()) {
            poller.step();
            final SyntaxNode node = nodes.pop();
            final SymbolDraft owner = owners.pop();
            SymbolDraft childOwner = owner;
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.SECTION) {
                final SymbolDraft section = section(node, textLength);
                root.add(section);
                childOwner = section;
            } else if (kind != null) {
                final SymbolDraft symbol = symbol(node, kind, owner.range(), regionEnds, textLength, poller, secrets);
                if (symbol != null) {
                    owner.add(symbol);
                }
            }
            if (descendInto(kind)) {
                for (int index = node.elementCount() - 1; index >= 0; index--) {
                    poller.step();
                    final SyntaxElement element = node.element(index);
                    if (element instanceof SyntaxNode child) {
                        nodes.push(child);
                        owners.push(childOwner);
                    }
                }
            }
        }
        return build(root, inactive, poller);
    }

    /**
     * Reports whether outline discovery enters the children of one node kind.
     *
     * <p>Entry values, item bodies, unit declarations and region directives are leaves of the outline. In particular,
     * script bodies are never inspected for document symbols.
     *
     * @param kind recognized node kind, or {@code null} for a foreign recovery node
     * @return whether structural discovery should inspect node children
     */
    private static boolean descendInto(@Nullable final XiniKind kind) {
        return switch (kind) {
            case ENTRY, FN_ITEM, CHECK_ITEM, UNIT_DECLARATION, REGION_DIRECTIVE, ENDREGION_DIRECTIVE,
                    SCRIPT_BLOCK, COMPUTED_VALUE -> false;
            case null, default -> true;
        };
    }

    /**
     * Pairs every closing region with the innermost open region in document order.
     *
     * @param root syntax root
     * @param poller bounded cancellation poller
     * @return opening-start to closing-end offsets
     */
    @NotNull
    private static Map<Integer, Integer> pairRegions(@NotNull final SyntaxNode root,
                                                     @NotNull final Poller poller) {
        final Map<Integer, Integer> result = new HashMap<>();
        final ArrayDeque<Integer> regions = new ArrayDeque<>();
        final ArrayDeque<SyntaxNode> nodes = new ArrayDeque<>();
        nodes.push(root);
        while (!nodes.isEmpty()) {
            poller.step();
            final SyntaxNode node = nodes.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.REGION_DIRECTIVE) {
                regions.push(node.range().start());
            } else if (kind == XiniKind.ENDREGION_DIRECTIVE && !regions.isEmpty()) {
                result.put(regions.pop(), node.range().end());
            }
            if (descendInto(kind)) {
                for (int index = node.elementCount() - 1; index >= 0; index--) {
                    poller.step();
                    final SyntaxElement element = node.element(index);
                    if (element instanceof SyntaxNode child) {
                        nodes.push(child);
                    }
                }
            }
        }
        return result;
    }

    /**
     * Creates an ordinary section symbol, including the empty-header recovery name.
     *
     * @param node section node
     * @param textLength complete document length
     * @return section draft with no children yet
     */
    @NotNull
    private static SymbolDraft section(@NotNull final SyntaxNode node, final int textLength) {
        final SectionView view = new SectionView(node);
        final TextRange range = clampToText(node.range(), textLength);
        final SyntaxToken iniName = view.nameToken();
        final SectionPathView path = view.path();
        final String name;
        final TextRange selection;
        if (iniName != null && !iniName.text().isBlank()) {
            name = iniName.text();
            selection = contained(iniName.range(), range);
        } else if (path != null && !path.syntax().text().isBlank()) {
            name = path.syntax().text();
            selection = contained(path.syntax().range(), range);
        } else {
            name = "[]";
            final SyntaxNode header = node.child(XiniKind.SECTION_HEADER.kind());
            selection = contained(header == null ? range : header.range(), range);
        }
        return new SymbolDraft(name, SymbolKind.NAMESPACE, range, selection);
    }

    /**
     * Creates a named leaf or unit container for one recognized syntax node.
     *
     * @param node syntax node
     * @param kind validated XINI kind
     * @param ownerRange range of the owning file, section or unit
     * @param regionEnds paired region endpoints by opener start
     * @param textLength complete document length
     * @param poller bounded cancellation poller
     * @param secrets ranges of secret value text, which no name may lie in
     * @return symbol draft, or {@code null} when the node is transparent or nameless
     */
    @Nullable
    private static SymbolDraft symbol(@NotNull final SyntaxNode node,
                                      @NotNull final XiniKind kind,
                                      @NotNull final TextRange ownerRange,
                                      @NotNull final Map<Integer, Integer> regionEnds,
                                      final int textLength,
                                      @NotNull final Poller poller,
                                      @NotNull final List<TextRange> secrets) {
        return switch (kind) {
            case ENTRY -> entry(node, ownerRange, secrets);
            case FN_ITEM -> function(node, ownerRange);
            case CHECK_ITEM -> check(node, ownerRange);
            case UNIT_DECLARATION -> unit(node, ownerRange, poller);
            case REGION_DIRECTIVE -> region(node, ownerRange, regionEnds, textLength);
            default -> null;
        };
    }

    /**
     * Creates a property symbol from an INI key token or XINI key path.
     *
     * @param node entry node
     * @param ownerRange containing range
     * @param secrets ranges of secret value text, which no name may lie in
     * @return property draft, or {@code null} for a nameless or secret-ambiguous entry
     */
    @Nullable
    private static SymbolDraft entry(@NotNull final SyntaxNode node, @NotNull final TextRange ownerRange,
                                     @NotNull final List<TextRange> secrets) {
        final EntryView view = new EntryView(node);
        if (XiniSecretRecovery.hasAmbiguousKey(view)) {
            return null;
        }
        final SyntaxToken iniKey = view.keyToken();
        final KeyPathView path = view.keyPath();
        final String name;
        final TextRange selection;
        if (iniKey != null && !iniKey.text().isBlank()) {
            name = iniKey.text();
            selection = iniKey.range();
        } else if (path != null && !path.syntax().text().isBlank()) {
            name = path.syntax().text();
            selection = path.syntax().range();
        } else {
            return null;
        }
        if (SecretSyntax.overlaps(secrets, selection.start(), selection.end())) {
            return null;
        }
        final TextRange range = contained(node.range(), ownerRange);
        return new SymbolDraft(name, SymbolKind.PROPERTY, range, contained(selection, range));
    }

    /**
     * Creates a function symbol when recovery retained a non-blank name.
     *
     * @param node function-item node
     * @param ownerRange containing range
     * @return function draft, or {@code null} when nameless
     */
    @Nullable
    private static SymbolDraft function(@NotNull final SyntaxNode node, @NotNull final TextRange ownerRange) {
        final FunctionItemView view = new FunctionItemView(node);
        return namedLeaf(view.name(), view.nameToken(), node, SymbolKind.FUNCTION, ownerRange);
    }

    /**
     * Creates a check symbol when recovery retained a non-blank name.
     *
     * @param node check-item node
     * @param ownerRange containing range
     * @return function-kind draft, or {@code null} when nameless
     */
    @Nullable
    private static SymbolDraft check(@NotNull final SyntaxNode node, @NotNull final TextRange ownerRange) {
        final CheckItemView view = new CheckItemView(node);
        return namedLeaf(view.name(), view.nameToken(), node, SymbolKind.FUNCTION, ownerRange);
    }

    /**
     * Creates a unit declaration and its named unit members.
     *
     * @param node unit-declaration node
     * @param ownerRange containing range
     * @param poller bounded cancellation poller
     * @return enum draft, or {@code null} when the declaration is nameless
     */
    @Nullable
    private static SymbolDraft unit(@NotNull final SyntaxNode node,
                                    @NotNull final TextRange ownerRange,
                                    @NotNull final Poller poller) {
        final UnitDeclarationView view = new UnitDeclarationView(node);
        final SymbolDraft declaration = namedLeaf(
                view.name(), view.nameToken(), node, SymbolKind.ENUM, ownerRange);
        if (declaration == null) {
            return null;
        }
        for (final UnitEntryView entry : view.entries()) {
            poller.step();
            final SymbolDraft member = namedLeaf(
                    entry.name(), entry.nameToken(), entry.syntax(), SymbolKind.ENUM_MEMBER, declaration.range());
            if (member != null) {
                declaration.add(member);
            }
        }
        return declaration;
    }

    /**
     * Creates a region symbol with its label or fixed fallback name.
     *
     * @param node opening region directive
     * @param ownerRange containing range
     * @param regionEnds paired region endpoints by opener start
     * @param textLength complete document length
     * @return package-kind region draft
     */
    @NotNull
    private static SymbolDraft region(@NotNull final SyntaxNode node,
                                      @NotNull final TextRange ownerRange,
                                      @NotNull final Map<Integer, Integer> regionEnds,
                                      final int textLength) {
        final RegionDirectiveView view = new RegionDirectiveView(node);
        final SyntaxToken label = view.label();
        final String text = label == null ? "" : label.text().trim();
        final String name = text.isBlank() ? "#region" : text;
        final Integer pairedEnd = regionEnds.get(node.range().start());
        final TextRange candidate = pairedEnd == null
                ? node.range()
                : TextRange.of(node.range().start(), Math.max(node.range().start(), pairedEnd));
        final TextRange range = contained(clampToText(candidate, textLength), ownerRange);
        return new SymbolDraft(name, SymbolKind.PACKAGE, range, contained(node.range(), range));
    }

    /**
     * Creates one ordinary named leaf after validating its name token.
     *
     * @param name candidate display name
     * @param token candidate selection token
     * @param node complete syntax node
     * @param kind symbol category
     * @param ownerRange containing range
     * @return leaf draft, or {@code null} for a missing or blank name
     */
    @Nullable
    private static SymbolDraft namedLeaf(@Nullable final String name,
                                         @Nullable final SyntaxToken token,
                                         @NotNull final SyntaxNode node,
                                         @NotNull final SymbolKind kind,
                                         @NotNull final TextRange ownerRange) {
        if (name == null || name.isBlank() || token == null) {
            return null;
        }
        final TextRange range = contained(node.range(), ownerRange);
        return new SymbolDraft(name, kind, range, contained(token.range(), range));
    }

    /**
     * Clamps a range to the complete text.
     *
     * @param range candidate range
     * @param textLength document length
     * @return range inside the document
     */
    @NotNull
    private static TextRange clampToText(@NotNull final TextRange range, final int textLength) {
        final int start = Math.min(Math.max(0, range.start()), textLength);
        final int end = Math.min(Math.max(start, range.end()), textLength);
        return TextRange.of(start, end);
    }

    /**
     * Clamps a child range to a containing range, including disjoint recovery ranges.
     *
     * @param candidate candidate child range
     * @param container required containing range
     * @return range wholly contained by {@code container}
     */
    @NotNull
    private static TextRange contained(@NotNull final TextRange candidate,
                                       @NotNull final TextRange container) {
        final int start = Math.min(Math.max(candidate.start(), container.start()), container.end());
        final int end = Math.min(Math.max(candidate.end(), start), container.end());
        return TextRange.of(start, end);
    }

    /**
     * Builds every draft in iterative post-order and returns the root children.
     *
     * @param root synthetic file container
     * @param inactive ascending, disjoint inactive ranges
     * @param poller bounded cancellation poller
     * @return immutable top-level symbols
     */
    @NotNull
    private static List<DocumentSymbol> build(@NotNull final SymbolDraft root,
                                              @NotNull final List<TextRange> inactive,
                                              @NotNull final Poller poller) {
        final IdentityHashMap<SymbolDraft, DocumentSymbol> built = new IdentityHashMap<>();
        final ArrayDeque<SymbolDraft> drafts = new ArrayDeque<>();
        final ArrayDeque<Boolean> expanded = new ArrayDeque<>();
        for (int index = root.children().size() - 1; index >= 0; index--) {
            drafts.push(root.children().get(index));
            expanded.push(Boolean.FALSE);
        }
        while (!drafts.isEmpty()) {
            poller.step();
            final SymbolDraft draft = drafts.pop();
            final boolean done = expanded.pop();
            if (!done) {
                drafts.push(draft);
                expanded.push(Boolean.TRUE);
                for (int index = draft.children().size() - 1; index >= 0; index--) {
                    drafts.push(draft.children().get(index));
                    expanded.push(Boolean.FALSE);
                }
            } else {
                final List<DocumentSymbol> children = new ArrayList<>();
                for (final SymbolDraft child : draft.children()) {
                    poller.step();
                    children.add(Objects.requireNonNull(built.get(child), "built child"));
                }
                final DocumentSymbol symbol = DocumentSymbol.builder(
                                draft.name(), draft.kind(), draft.range(), draft.selection())
                        .children(children)
                        .deprecated(isInactive(inactive, draft.range().start()))
                        .build();
                built.put(draft, symbol);
            }
        }
        final List<DocumentSymbol> result = new ArrayList<>();
        for (final SymbolDraft child : root.children()) {
            poller.step();
            result.add(Objects.requireNonNull(built.get(child), "built top-level symbol"));
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether an offset lies inside one of the ascending, disjoint inactive ranges.
     *
     * @param inactive ascending, disjoint ranges
     * @param offset document offset
     * @return {@code true} when a range contains the offset
     */
    private static boolean isInactive(@NotNull final List<TextRange> inactive, final int offset) {
        int low = 0;
        int high = inactive.size() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final TextRange range = inactive.get(middle);
            if (offset < range.start()) {
                high = middle - 1;
            } else if (offset >= range.end()) {
                low = middle + 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds one mutable symbol during iterative outline construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SymbolDraft {

        /**
         * Non-blank display name.
         */
        @NotNull
        private final String name;

        /**
         * Symbol category.
         */
        @NotNull
        private final SymbolKind kind;

        /**
         * Complete clamped range.
         */
        @NotNull
        private final TextRange range;

        /**
         * Name selection range.
         */
        @NotNull
        private final TextRange selection;

        /**
         * Child drafts in document order.
         */
        @NotNull
        private final List<SymbolDraft> children = new ArrayList<>();

        /**
         * Creates one draft from already validated scalar fields.
         *
         * @param name non-blank display name
         * @param kind symbol category
         * @param range complete clamped range
         * @param selection contained selection range
         */
        private SymbolDraft(@NotNull final String name,
                            @NotNull final SymbolKind kind,
                            @NotNull final TextRange range,
                            @NotNull final TextRange selection) {
            this.name = name;
            this.kind = kind;
            this.range = range;
            this.selection = selection;
        }

        /**
         * Appends one child in document order.
         *
         * @param child child draft
         */
        private void add(@NotNull final SymbolDraft child) {
            this.children.add(child);
        }

        /**
         * Returns the display name.
         *
         * @return non-blank name
         */
        @NotNull
        private String name() {
            return this.name;
        }

        /**
         * Returns the symbol category.
         *
         * @return category
         */
        @NotNull
        private SymbolKind kind() {
            return this.kind;
        }

        /**
         * Returns the complete range.
         *
         * @return clamped range
         */
        @NotNull
        private TextRange range() {
            return this.range;
        }

        /**
         * Returns the selection range.
         *
         * @return contained range
         */
        @NotNull
        private TextRange selection() {
            return this.selection;
        }

        /**
         * Returns mutable child storage during construction.
         *
         * @return child list in document order
         */
        @NotNull
        private List<SymbolDraft> children() {
            return this.children;
        }
    }

    /**
     * Polls one cancellation token at a fixed traversal cadence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Poller {

        /**
         * Request cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of traversal steps observed so far.
         */
        private int steps;

        /**
         * Starts a poller and checks cancellation on its first step.
         *
         * @param cancellation request cancellation token
         */
        private Poller(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Records one bounded unit of work and polls when the cadence is reached.
         */
        private void step() {
            if (this.steps % POLL_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
            this.steps++;
        }
    }
}
