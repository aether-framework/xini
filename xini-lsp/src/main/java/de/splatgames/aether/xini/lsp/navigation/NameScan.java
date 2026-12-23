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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.analysis.InactiveRegions;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/**
 * Finds the places where a name is written and nobody can say what it means there.
 *
 * <p>A name in a branch that is not taken, in a file with a syntax error or in a script that is not checked has no
 * meaning that could be looked up, and neither has a name that does not resolve. A value whose type is an enum can name
 * a variant as text. A rename that passed over such a place could change what the file means.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameScan {

    /**
     * Tokens visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Kinds of tokens that only document.
     */
    private static final Set<SyntaxKind> COMMENTS = kinds(XiniKind.HASH_COMMENT, XiniKind.SEMI_COMMENT,
            XiniKind.LINE_COMMENT, XiniKind.BLOCK_COMMENT, XiniKind.DOC_COMMENT, XiniKind.DOC_LINE,
            XiniKind.INNER_DOC_LINE);

    /**
     * Kinds of tokens that hold plain text; in a script they never name anything.
     */
    private static final Set<SyntaxKind> TEXTS = kinds(XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK,
            XiniKind.RAW_TEXT_BLOCK, XiniKind.TEMPLATE_TEXT);

    /**
     * Kinds of nodes outside a script whose names belong to types and units.
     */
    private static final Set<SyntaxKind> TYPES = kinds(XiniKind.TYPE_ANNOTATION, XiniKind.UNIT_DECLARATION,
            XiniKind.ERROR);

    /**
     * Kinds of literals that end in the name of a unit.
     */
    private static final Set<SyntaxKind> AMOUNTS = kinds(XiniKind.UNIT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL);

    /**
     * Kinds of nodes that a local cannot leave.
     */
    private static final Set<SyntaxKind> BODIES = kinds(XiniKind.FN_ITEM, XiniKind.CHECK_ITEM,
            XiniKind.COMPUTED_VALUE);

    /**
     * The load to search.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * The target whose name is searched.
     */
    @NotNull
    private final NameTarget target;

    /**
     * The normalized name.
     */
    @NotNull
    private final String name;

    /**
     * What was found so far.
     */
    @NotNull
    private final List<NameObstacle> found = new ArrayList<>();

    /**
     * Values whose type may name the target as text, by file and start.
     */
    @NotNull
    private final Map<ResourceId, NavigableMap<Integer, TextRange>> values = new HashMap<>();

    /**
     * Creates a search.
     *
     * @param load the load to search
     * @param target the target whose name is searched
     * @param name the normalized name
     */
    private NameScan(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                     @NotNull final String name) {
        this.load = load;
        this.target = target;
        this.name = name;
    }

    /**
     * Finds the places of a load where a name stands without a known meaning.
     *
     * @param load the load to search
     * @param target the target whose name is searched
     * @param name the normalized name
     * @return the places in graph order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<NameObstacle> in(@NotNull final NavigationLoad load, @NotNull final NameTarget target,
                                 @NotNull final String name) {
        final NameScan scan = new NameScan(load, target, name);
        if (scan.canBeText()) {
            scan.collectValues();
        }
        final ResourceId only = target.onlyFile();
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource != null && (only == null || only.equals(resource)) && document.level() == XiniLevel.XINI
                    && ScriptIdentifiers.normalize(document.text()).contains(name)) {
                load.cancellation().checkCancelled();
                scan.file(resource, document);
            }
        }
        return List.copyOf(scan.found);
    }

    /**
     * Collects kinds into a set.
     *
     * @param kinds the kinds
     * @return their set
     */
    @NotNull
    @Unmodifiable
    private static Set<SyntaxKind> kinds(@NotNull final XiniKind... kinds) {
        final Set<SyntaxKind> set = new HashSet<>();
        for (final XiniKind kind : kinds) {
            set.add(kind.kind());
        }
        return Set.copyOf(set);
    }

    /**
     * Reports whether a value outside a script can name the target.
     *
     * @return whether the target is a variant, a field or a unit
     */
    private boolean canBeText() {
        return this.target instanceof NameTarget.VariantTarget || this.target instanceof NameTarget.FieldTarget
                || this.target instanceof NameTarget.UnitTarget;
    }

    /**
     * Notes every value, also one that another file overrides, whose key has a type that a file declares.
     */
    private void collectValues() {
        final Set<XiniPath> seen = new HashSet<>();
        for (final ResourceId file : this.load.files()) {
            for (final XiniPath path : this.load.paths(file)) {
                this.load.cancellation().checkCancelled();
                if (!seen.add(path)) {
                    continue;
                }
                final List<Declaration> all = new ArrayList<>(this.load.occurrences(path));
                all.addAll(this.load.locals(path));
                if (all.stream().anyMatch(this::hasDeclaredType)) {
                    for (final Declaration declaration : all) {
                        final Span value = declaration.valueSpan();
                        if (value != null) {
                            this.values.computeIfAbsent(declaration.resource(), _ -> new TreeMap<>())
                                    .put(value.start(), value.range());
                        }
                    }
                }
            }
        }
    }

    /**
     * Reports whether the type annotation of a key names a type that a file declares.
     *
     * @param declaration the declaration of the key
     * @return whether it does
     */
    private boolean hasDeclaredType(@NotNull final Declaration declaration) {
        final Span type = declaration.typeSpan();
        if (type == null) {
            return false;
        }
        for (final Site site : this.load.index(declaration.resource()).within(type.range())) {
            if (site instanceof Site.ItemUse || site instanceof Site.QuantityName) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches one file.
     *
     * @param file the file
     * @param document its document
     */
    private void file(@NotNull final ResourceId file, @NotNull final XiniDocument document) {
        final SiteIndex index = this.load.index(file);
        if (index.all().size() >= ScriptSites.MAX_USES) {
            this.found.add(new NameObstacle(file, TextRange.empty(0), null,
                    "`" + document.unit().name() + "` has too many names to change one of them safely."));
            return;
        }
        final FileKey key = new FileKey(this.load.load().key(), file);
        final SyntaxTree structured = this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
        final SyntaxTree tree = structured == null ? document.syntax() : structured;
        final EffectiveScriptMode mode = this.load.load().evaluator().get(XiniModelQueries.SCRIPT_MODE, key);
        final boolean checked = this.load.load().evaluator().get(XiniScriptQueries.SCOPES, this.load.load().key())
                .analysedFiles().contains(file);
        final boolean broken = !BrokenElements.syntaxErrors(this.load.load(), file, document).isEmpty();
        final List<TextRange> inactive = InactiveRegions.of(
                this.load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key), this.load.cancellation());
        final Set<Long> known = known(index);
        final TextRange around = this.target instanceof final NameTarget.LocalTarget local
                ? body(tree, local.binding()) : null;
        final SourceId unit = document.unit().id();
        int count = 0;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                this.load.cancellation().checkCancelled();
            }
            final TextRange range = token.range();
            if (!token.span().unit().equals(unit) || COMMENTS.contains(token.kind())
                    || around != null && !around.contains(range)) {
                continue;
            }
            final boolean script = ScriptSites.inScript(token.parent());
            if (script && (mode.retainsScriptText() && !mode.runsScripts() || TEXTS.contains(token.kind()))) {
                continue;
            }
            final String reason;
            if (this.isTypedValue(file, range) && !script) {
                reason = "This value may mean `" + this.name + "`, and it cannot be told whether it does.";
            } else if (broken && (script || !isText(token) || this.canBeText())) {
                reason = "`" + this.name + "` also stands here, and an error in this file hides what it means.";
            } else if (isIn(inactive, range) && this.isCode(token, script)) {
                reason = "`" + this.name + "` also stands in this branch, which is not active, so its meaning is not "
                        + "known.";
            } else if (!checked && this.isCode(token, script)) {
                reason = "`" + this.name + "` also stands here, and the scripts of this file are not checked.";
            } else if (AMOUNTS.contains(token.kind()) || token.kind().equals(XiniKind.IDENT.kind())
                    && (script || token.parent().kind().equals(XiniKind.TYPE_REFERENCE.kind()))) {
                reason = "`" + this.name + "` also stands here, and it is not known what it names.";
            } else {
                continue;
            }
            this.token(file, token, known, reason);
        }
    }

    /**
     * Adds the occurrences of the name in one token.
     *
     * @param file the file of the token
     * @param token the token
     * @param known the ranges of the names whose meaning is known
     * @param reason why an occurrence cannot be passed over
     */
    private void token(@NotNull final ResourceId file, @NotNull final SyntaxToken token, @NotNull final Set<Long> known,
                       @NotNull final String reason) {
        final String text = token.text();
        final boolean word = token.kind().equals(XiniKind.IDENT.kind());
        if (word && !this.canStandAt(token)) {
            return;
        }
        if (word || text.indexOf(this.name) < 0) {
            if (!known.contains(token.range().packed()) && (word ? ScriptIdentifiers.normalize(text).equals(this.name)
                    : this.next(ScriptIdentifiers.normalize(text), 0) >= 0)) {
                this.add(file, token.span(), reason);
            }
            return;
        }
        for (int at = this.next(text, 0); at >= 0; at = this.next(text, at + this.name.length())) {
            final TextRange range = TextRange.of(token.range().start() + at,
                    token.range().start() + at + this.name.length());
            if (!known.contains(range.packed())) {
                this.add(file, Span.of(token.span().unit(), range), reason);
            }
        }
    }

    /**
     * Adds one obstacle.
     *
     * @param file the file
     * @param span the place
     * @param reason why it cannot be passed over
     */
    private void add(@NotNull final ResourceId file, @NotNull final Span span, @NotNull final String reason) {
        this.found.add(new NameObstacle(file, span.range(), this.load.load().locate(span), reason));
    }

    /**
     * Finds the next place where the name is a word of its own.
     *
     * @param text the text
     * @param from the offset to start at
     * @return the offset, or {@code -1} when there is none
     */
    private int next(@NotNull final String text, final int from) {
        for (int at = text.indexOf(this.name, from); at >= 0; at = text.indexOf(this.name, at + 1)) {
            final int end = at + this.name.length();
            if ((at == 0 || !this.continues(text.codePointBefore(at)))
                    && (end == text.length() || !this.continues(text.codePointAt(end)))) {
                return at;
            }
        }
        return -1;
    }

    /**
     * Reports whether a character beside the name makes it part of a longer one.
     *
     * @param character the character
     * @return whether it does; a unit stands between digits, as in {@code 1min30s}
     */
    private boolean continues(final int character) {
        return this.target instanceof NameTarget.UnitTarget ? Character.isLetter(character)
                : Character.isUnicodeIdentifierPart(character);
    }

    /**
     * Reports whether a name can mean the target where a token stands.
     *
     * @param token a name
     * @return {@code false} behind a dot or a double colon that asks for something else
     */
    private boolean canStandAt(@NotNull final SyntaxToken token) {
        final SyntaxToken before = token.previousToken();
        if (before == null) {
            return true;
        }
        if (before.kind().equals(XiniKind.DOT.kind())) {
            return this.target instanceof NameTarget.FieldTarget || this.target instanceof NameTarget.MethodTarget
                    || this.target instanceof NameTarget.UnitTarget;
        }
        return !before.kind().equals(XiniKind.COLON_COLON.kind()) || this.target.onlyFile() == null
                && !(this.target instanceof NameTarget.FieldTarget);
    }

    /**
     * Reports whether a token whose meaning is not known can hold the name.
     *
     * @param token the token
     * @param script whether it stands in a script
     * @return whether it is part of a script, a type or a unit, or a value that can name the target
     */
    private boolean isCode(@NotNull final SyntaxToken token, final boolean script) {
        if (script) {
            return true;
        }
        if (isText(token) || token.kind().equals(XiniKind.KEY_TEXT.kind())) {
            return this.canBeText() && !isKey(token);
        }
        for (final SyntaxNode node : token.parent().ancestors()) {
            if (TYPES.contains(node.kind())) {
                return true;
            }
        }
        return TYPES.contains(token.parent().kind()) || AMOUNTS.contains(token.kind());
    }

    /**
     * Reports whether a token is the plain text of a value.
     *
     * @param token the token
     * @return whether it is
     */
    private static boolean isText(@NotNull final SyntaxToken token) {
        return token.kind().equals(XiniKind.BARE_VALUE.kind()) || TEXTS.contains(token.kind());
    }

    /**
     * Reports whether a token belongs to the name of a key.
     *
     * @param token the token
     * @return whether it does
     */
    private static boolean isKey(@NotNull final SyntaxToken token) {
        return token.parent().kind().equals(XiniKind.KEY_PATH.kind())
                || token.parent().kind().equals(XiniKind.SECTION_PATH.kind());
    }

    /**
     * Reports whether a range lies in a value that may name the target as text.
     *
     * @param file the file
     * @param range the range
     * @return whether it does
     */
    private boolean isTypedValue(@NotNull final ResourceId file, @NotNull final TextRange range) {
        final NavigableMap<Integer, TextRange> ranges = this.values.get(file);
        final Map.Entry<Integer, TextRange> value = ranges == null ? null : ranges.floorEntry(range.start());
        return value != null && value.getValue().contains(range);
    }

    /**
     * Reports whether one of some ranges holds another.
     *
     * @param ranges the ranges
     * @param range the other range
     * @return whether one does
     */
    private static boolean isIn(@NotNull final List<TextRange> ranges, @NotNull final TextRange range) {
        for (final TextRange candidate : ranges) {
            if (candidate.contains(range)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects the ranges of the names whose meaning is known.
     *
     * @param index the sites of a file
     * @return the packed ranges
     */
    @NotNull
    private static Set<Long> known(@NotNull final SiteIndex index) {
        final Set<Long> known = new HashSet<>();
        for (final Site site : index.all()) {
            final boolean resolved = switch (site) {
                case Site.KeyValue _, Site.IncludePath _ -> false;
                case final Site.CallName call -> !call.weak() || call.key() != null;
                case final Site.ModulePart part -> part.target() != null;
                case final Site.SymbolUse symbol -> symbol.state() != Site.SymbolState.INACTIVE;
                default -> true;
            };
            if (resolved) {
                known.add(site.nameSpan().range().packed());
            }
        }
        return known;
    }

    /**
     * Finds the function, check or value around a local.
     *
     * @param tree the syntax of the file
     * @param offset the start of the local's first name
     * @return the range of the outermost one, or {@code null} when none is around
     */
    @Nullable
    private static TextRange body(@NotNull final SyntaxTree tree, final int offset) {
        TextRange found = null;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            if (token.range().start() == offset) {
                for (final SyntaxNode node : token.ancestors()) {
                    if (BODIES.contains(node.kind())) {
                        found = node.range();
                    }
                }
                return found;
            }
        }
        return null;
    }
}
