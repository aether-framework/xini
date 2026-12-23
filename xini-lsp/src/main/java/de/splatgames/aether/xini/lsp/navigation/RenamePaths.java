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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the places of one segment of a path in the files of a load, and the places that are in the way of a new name.
 *
 * <p>Every key, header and function of a file is read from its syntax, also in a branch that is not active, and its
 * path is compared with the one that the load knows. A place whose path the load does not know is in the way as soon as
 * its written path can mean the renamed one or the new one. The same holds for a path in a script without a known
 * meaning, and for a text that a script gives to {@code get} or {@code has} of a section.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenamePaths {

    /**
     * Nodes and tokens visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The functions of a section that take a path as text.
     */
    @NotNull
    private static final Set<String> LOOKUPS = Set.of("get", "has");

    /**
     * Kinds of tokens that hold the text of a script.
     */
    @NotNull
    private static final Set<SyntaxKind> TEXTS = Set.of(XiniKind.STRING.kind(), XiniKind.RAW_STRING.kind(),
            XiniKind.TEXT_BLOCK.kind(), XiniKind.RAW_TEXT_BLOCK.kind(), XiniKind.TEMPLATE_TEXT.kind());

    /**
     * Kinds of tokens that only document.
     */
    @NotNull
    private static final Set<SyntaxKind> COMMENTS = Set.of(XiniKind.HASH_COMMENT.kind(), XiniKind.SEMI_COMMENT.kind(),
            XiniKind.LINE_COMMENT.kind(), XiniKind.BLOCK_COMMENT.kind(), XiniKind.DOC_COMMENT.kind(),
            XiniKind.DOC_LINE.kind(), XiniKind.INNER_DOC_LINE.kind());

    /**
     * The load to search.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * The renamed segment.
     */
    @NotNull
    private final NameTarget.SegmentTarget target;

    /**
     * The path that ends with the renamed segment.
     */
    @NotNull
    private final XiniPath path;

    /**
     * The same path with the new name.
     */
    @NotNull
    private final XiniPath fresh;

    /**
     * Receives what is in the way.
     */
    @NotNull
    private final List<NameObstacle> obstacles;

    /**
     * The places found so far.
     */
    @NotNull
    private final List<NamePlace> places = new ArrayList<>();

    /**
     * Keys of the exact path that are {@code local}, when the target is a path that files share.
     */
    @NotNull
    private final List<NameObstacle> rivals = new ArrayList<>();

    /**
     * Creates a search.
     *
     * @param load the load to search
     * @param target the renamed segment
     * @param newName the name that it gets
     * @param obstacles receives what is in the way
     */
    private RenamePaths(@NotNull final NavigationLoad load, @NotNull final NameTarget.SegmentTarget target,
                        @NotNull final String newName, @NotNull final List<NameObstacle> obstacles) {
        this.load = load;
        this.target = target;
        this.path = target.path();
        this.fresh = this.path.parent().child(newName);
        this.obstacles = obstacles;
    }

    /**
     * Finds the segment under a caret.
     *
     * @param load the load of the requesting document
     * @param site the site at the caret
     * @param offset the caret
     * @return the segment, or {@code null} when the site names no path or the caret stands beside its names
     */
    @Nullable
    static Segment segmentAt(@NotNull final NavigationLoad load, @NotNull final Site site, final int offset) {
        return switch (site) {
            case final Site.KeyName key -> {
                final Declaration declaration = key.declaration();
                final boolean local = isLocal(declaration);
                final Segment found = written(load, declaration.resource(), declaration.keySpan(), declaration.path(),
                        offset);
                // the segments before the last one of a local key name sections that other files share
                yield found != null && local && found.target().path().equals(declaration.path())
                        ? new Segment(new NameTarget.SegmentTarget(declaration.path(), declaration.resource()),
                        found.name()) : found;
            }
            case final Site.SectionName section -> written(load, section.section().resource(),
                    section.section().pathSpan(), section.section().path(), offset);
            case final Site.CallName call when call.key() != null -> read(load, call, call.key(), null, offset);
            case final Site.SectionRead section -> read(load, section, section.target().path(), null, offset);
            case Site.KeyRead _, Site.KeyWrite _ -> {
                final NameTarget named = NameTarget.of(load, site);
                yield named instanceof final NameTarget.PathTarget key
                        ? read(load, site, key.path(), key.local() ? site.file() : null, offset) : null;
            }
            default -> null;
        };
    }

    /**
     * Finds the segment of a script path under a caret.
     *
     * @param load the load of the requesting document
     * @param site the site at the caret
     * @param path the path up to the name of the site
     * @param local the file of a {@code local} key, or {@code null}
     * @param offset the caret
     * @return the segment, or {@code null} when the caret stands beside the name
     */
    @Nullable
    private static Segment read(@NotNull final NavigationLoad load, @NotNull final Site site,
                                @NotNull final XiniPath path, @Nullable final ResourceId local, final int offset) {
        final TextRange own = load.ownRange(site.nameSpan());
        return own == null || own.isEmpty() || path.isRoot() || offset < own.start() || offset > own.end() ? null
                : new Segment(new NameTarget.SegmentTarget(path, local), site.nameSpan());
    }

    /**
     * Finds the segment of a header or key under a caret.
     *
     * @param load the load of the requesting document
     * @param file the file
     * @param name the span of all segments
     * @param path the path that the last segment ends
     * @param offset the caret
     * @return the segment, or {@code null} when the caret stands beside every one
     */
    @Nullable
    private static Segment written(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                                   @NotNull final Span name, @NotNull final XiniPath path, final int offset) {
        final XiniDocument document = load.load().graph().find(file);
        if (document == null || path.isRoot()) {
            return null;
        }
        if (document.level() == XiniLevel.INI) {
            return new Segment(new NameTarget.SegmentTarget(path, null), name);
        }
        final SyntaxToken inside = document.syntax().root().tokenAtOffset(name.start()).right();
        final List<SyntaxToken> segments = inside == null ? List.of() : segments(inside.parent());
        XiniPath current = path;
        for (int i = segments.size() - 1; i >= 0 && !current.isRoot(); i--) {
            final TextRange own = load.ownRange(segments.get(i).span());
            if (own != null && own.start() <= offset && offset <= own.end()) {
                return new Segment(new NameTarget.SegmentTarget(current, null), segments.get(i).span());
            }
            current = current.parent();
        }
        return null;
    }

    /**
     * Collects the places of a segment in the files of a load.
     *
     * @param load the load to search
     * @param target the renamed segment
     * @param newName the name that it gets
     * @param obstacles receives what is in the way
     * @return the places to write
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<NamePlace> collect(@NotNull final NavigationLoad load, @NotNull final NameTarget.SegmentTarget target,
                                   @NotNull final String newName, @NotNull final List<NameObstacle> obstacles) {
        final RenamePaths paths = new RenamePaths(load, target, newName, obstacles);
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId resource = document.unit().resource();
            if (resource != null) {
                load.cancellation().checkCancelled();
                if (document.level() == XiniLevel.INI) {
                    paths.ini(resource);
                } else {
                    paths.new Source(resource, document).search();
                }
            }
        }
        obstacles.addAll(paths.rivals);
        return List.copyOf(paths.places);
    }

    /**
     * Reports whether a file is read by the rules of INI.
     *
     * @param load the load that read the file
     * @param file the file
     * @return whether it is
     */
    static boolean isIni(@NotNull final NavigationLoad load, @NotNull final ResourceId file) {
        final XiniDocument document = load.load().graph().find(file);
        return document != null && document.level() == XiniLevel.INI;
    }

    /**
     * Notes the places of an INI file, in which nothing is written.
     *
     * @param file the file
     */
    private void ini(@NotNull final ResourceId file) {
        if (this.target.local() != null) {
            return;
        }
        final FileEntries entries = this.entries(file);
        for (final SectionDeclaration section : entries.sections()) {
            this.ini(file, section.path(), section.pathSpan());
        }
        for (final Declaration key : entries.writtenKeys()) {
            this.ini(file, key.path(), key.keySpan());
        }
    }

    /**
     * Notes one name of an INI file if it stands in the way.
     *
     * @param file the file
     * @param written the path of the name
     * @param name the span of the name
     */
    private void ini(@NotNull final ResourceId file, @NotNull final XiniPath written, @NotNull final Span name) {
        if (written.startsWith(this.path)) {
            this.obstacle(file, name, "`" + this.path.last() + "` also stands in this INI file, in which nothing is "
                    + "renamed.");
        } else if (written.startsWith(this.fresh)) {
            this.exists(file, name);
        }
    }

    /**
     * Notes that the new name is taken.
     *
     * @param file the file
     * @param name the place that has it
     */
    private void exists(@NotNull final ResourceId file, @NotNull final Span name) {
        this.obstacle(file, name, "`" + this.fresh.last() + "` exists already, so nothing was renamed.");
    }

    /**
     * Notes a place that is in the way, whatever another load knows about it.
     *
     * @param file the file
     * @param span the place
     * @param reason why it is in the way
     */
    private void obstacle(@NotNull final ResourceId file, @NotNull final Span span, @NotNull final String reason) {
        this.obstacles.add(this.found(file, span, reason, true));
    }

    /**
     * Describes a place that is in the way.
     *
     * @param file the file
     * @param span the place
     * @param reason why it is in the way
     * @param firm whether it stays in the way even if another load knows what it means
     * @return the obstacle
     */
    @NotNull
    private NameObstacle found(@NotNull final ResourceId file, @NotNull final Span span, @NotNull final String reason,
                               final boolean firm) {
        return new NameObstacle(file, span.range(), this.load.load().locate(span), reason, firm);
    }

    /**
     * Returns the entries of a file.
     *
     * @param file the file
     * @return its entries
     */
    @NotNull
    private FileEntries entries(@NotNull final ResourceId file) {
        return this.load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(this.load.load().key(), file));
    }

    /**
     * Returns the segments of a header or key.
     *
     * @param node the node of the path
     * @return the tokens, none for another node
     */
    @NotNull
    @Unmodifiable
    private static List<SyntaxToken> segments(@NotNull final SyntaxNode node) {
        return node.kind().equals(XiniKind.KEY_PATH.kind()) ? new KeyPathView(node).segments()
                : node.kind().equals(XiniKind.SECTION_PATH.kind()) ? new SectionPathView(node).segments() : List.of();
    }

    /**
     * Reports whether a key belongs to its file alone.
     *
     * @param declaration the declaration
     * @return whether it is {@code local}
     */
    private static boolean isLocal(@NotNull final Declaration declaration) {
        return declaration.effectiveModifiers().contains(XiniModifier.LOCAL);
    }

    /**
     * Returns the decoded name of a token.
     *
     * @param token a segment
     * @return the name, or {@code null} when the token is no segment
     */
    @Nullable
    private static String decoded(@NotNull final SyntaxToken token) {
        return PathSegment.tryDecode(token.text());
    }

    /**
     * Reports whether a script can write a name without quotes, as the name of a function is always written.
     *
     * @param name the name
     * @return whether it can
     */
    private static boolean isFunctionName(@NotNull final String name) {
        return ScriptIdentifiers.isIdentifier(name) && !XiniKindSets.SCRIPT_RESERVED_WORDS.contains(name)
                && !name.equals("_");
    }

    /**
     * Appends a segment to a path.
     *
     * @param path the path, or {@code null}
     * @param name the segment, or {@code null}
     * @return the longer path, or {@code null} when it cannot be told
     */
    @Nullable
    private static XiniPath child(@Nullable final XiniPath path, @Nullable final String name) {
        return path == null || name == null || path.length() == XiniPath.MAX_LENGTH ? null : path.child(name);
    }

    /**
     * Reports whether a text holds a name as a word of its own.
     *
     * @param text the text
     * @param name the name
     * @return whether it does
     */
    private static boolean holds(@NotNull final String text, @NotNull final String name) {
        final String normalized = ScriptIdentifiers.normalize(text);
        for (int at = normalized.indexOf(name); at >= 0; at = normalized.indexOf(name, at + 1)) {
            final int end = at + name.length();
            if ((at == 0 || !Character.isUnicodeIdentifierPart(normalized.codePointBefore(at)))
                    && (end == normalized.length()
                    || !Character.isUnicodeIdentifierPart(normalized.codePointAt(end)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * A segment under a caret.
     *
     * @param target the segment as a target
     * @param name the span of the segment
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Segment(@NotNull NameTarget.SegmentTarget target, @NotNull Span name) {
    }

    /**
     * A section header and the branch it stands in.
     *
     * @param start the offset of the header
     * @param branch the index of the branch, or {@code -1} outside of every one
     * @param path the path, or {@code null} when it cannot be told
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Header(int start, int branch, @Nullable XiniPath path) {
    }

    /**
     * What a script expression means as a path of the configuration.
     *
     * @param possible whether it can be such a path at all
     * @param path the path, or {@code null} when it cannot be told
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Chain(boolean possible, @Nullable XiniPath path) {

        /**
         * An expression that names no key or section.
         */
        @NotNull
        private static final Chain NONE = new Chain(false, null);
    }

    /**
     * The search in one file of the load.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private final class Source {

        /**
         * The file.
         */
        @NotNull
        private final ResourceId file;

        /**
         * Its document.
         */
        @NotNull
        private final XiniDocument document;

        /**
         * The entries that the load knows.
         */
        @NotNull
        private final FileEntries entries;

        /**
         * The branches of the file.
         */
        @NotNull
        private final ActiveItems items;

        /**
         * The syntax with the scripts taken apart.
         */
        @NotNull
        private final SyntaxTree tree;

        /**
         * Whether the scripts are taken apart, which a file that does not permit them prevents.
         */
        private final boolean structured;

        /**
         * The headers in the order of the file.
         */
        @NotNull
        private final List<Header> headers = new ArrayList<>();

        /**
         * The starts of all names that were looked at.
         */
        @NotNull
        private final Set<Integer> seen = new HashSet<>();

        /**
         * Counts what was visited.
         */
        private int visited;

        /**
         * Creates the search.
         *
         * @param file the file
         * @param document its document
         */
        private Source(@NotNull final ResourceId file, @NotNull final XiniDocument document) {
            final NavigationLoad read = RenamePaths.this.load;
            final FileKey key = new FileKey(read.load().key(), file);
            this.file = file;
            this.document = document;
            this.entries = RenamePaths.this.entries(file);
            this.items = read.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
            final SyntaxTree structured = read.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
            this.structured = structured != null;
            this.tree = structured == null ? document.syntax() : structured;
        }

        /**
         * Searches the file.
         */
        private void search() {
            final SiteIndex index = RenamePaths.this.load.index(this.file);
            if (index.all().size() >= ScriptSites.MAX_USES || this.entries.isTruncated()) {
                RenamePaths.this.obstacles.add(new NameObstacle(this.file, TextRange.empty(0), null, "`"
                        + this.document.unit().name() + "` has too many names to change one of them safely.", true));
                return;
            }
            this.declarations();
            final Set<Long> known = new HashSet<>();
            final Map<Long, XiniPath> sections = new HashMap<>();
            for (final Site site : index.all()) {
                this.poll();
                final XiniPath named = switch (site) {
                    case final Site.KeyRead read -> read.target().path();
                    case final Site.KeyWrite write -> write.target().path();
                    case final Site.SectionRead read -> {
                        sections.put(read.span().range().packed(), read.target().path());
                        yield read.target().path();
                    }
                    default -> null;
                };
                if (!(site instanceof final Site.CallName call && call.weak())) {
                    known.add(site.nameSpan().range().packed());
                }
                if (RenamePaths.this.path.equals(named) && !site.nameSpan().isEmpty()
                        && this.isMeant(site)) {
                    this.place(site.nameSpan(), true);
                }
            }
            this.scripts(known, sections);
            this.broken(known);
        }

        /**
         * Reports whether a read or a write of the exact path means the target.
         *
         * @param site the site
         * @return whether it does; only a key of its own file is {@code local}
         */
        private boolean isMeant(@NotNull final Site site) {
            return RenamePaths.this.target.local() == null || this.file.equals(RenamePaths.this.target.local())
                    && !(site instanceof Site.SectionRead);
        }

        /**
         * Searches the headers, keys and functions.
         */
        private void declarations() {
            final Map<Integer, Declaration> keys = new HashMap<>();
            for (final Declaration declaration : this.entries.writtenKeys()) {
                keys.put(declaration.keySpan().start(), declaration);
            }
            for (final XiniPath written : this.entries.chainPaths()) {
                this.poll();
                for (final Declaration local : RenamePaths.this.load.locals(written)) {
                    if (local.resource().equals(this.file)) {
                        keys.putIfAbsent(local.keySpan().start(), local);
                    }
                }
            }
            final Map<Integer, XiniPath> sections = new HashMap<>();
            for (final SectionDeclaration section : this.entries.sections()) {
                sections.put(section.pathSpan().start(), section.path());
            }
            for (final SyntaxNode node : this.tree.root().descendants()) {
                this.poll();
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == XiniKind.SECTION_PATH) {
                    final List<SyntaxToken> names = segments(node);
                    final XiniPath known = sections.get(node.range().start());
                    XiniPath written = XiniPath.root();
                    for (final SyntaxToken name : names) {
                        written = child(written, decoded(name));
                    }
                    final int start = node.range().start();
                    this.headers.add(new Header(start, this.items.branchAt(start), known == null ? written : known));
                    this.declared(names, known == null ? written : known, known != null, false);
                } else if (kind == XiniKind.KEY_PATH) {
                    final List<SyntaxToken> names = segments(node);
                    final Declaration known = keys.get(node.range().start());
                    XiniPath written = this.section(node.range().start());
                    for (final SyntaxToken name : names) {
                        written = child(written, decoded(name));
                    }
                    this.declared(names, known == null ? written : known.path(), known != null,
                            known != null && isLocal(known));
                } else if ((kind == XiniKind.FN_ITEM || kind == XiniKind.CHECK_ITEM) && !isInBlock(node)) {
                    this.function(node, kind == XiniKind.CHECK_ITEM);
                }
            }
        }

        /**
         * Searches the name of a function or check of a section.
         *
         * @param node its node
         * @param check whether it is a check, whose name is no path that something can read
         */
        private void function(@NotNull final SyntaxNode node, final boolean check) {
            final SyntaxToken name = check ? new CheckItemView(node).nameToken()
                    : new FunctionItemView(node).nameToken();
            final boolean active = this.items.isActive(node.range().start());
            if (name == null || check && active) {
                return;
            }
            final XiniPath written = child(this.section(node.range().start()),
                    ScriptIdentifiers.normalize(name.text()));
            if (check) {
                if (RenamePaths.this.fresh.equals(written)) {
                    this.taken(name, false);
                }
                return;
            }
            XiniPath known = null;
            for (final Site site : RenamePaths.this.load.index(this.file).within(name.range())) {
                if (site instanceof final Site.CallName call && call.key() != null) {
                    known = call.key();
                }
            }
            final boolean renamed = RenamePaths.this.path.equals(known) && RenamePaths.this.target.local() == null;
            final String fresh = RenamePaths.this.fresh.last();
            if (renamed && !isFunctionName(fresh)) {
                RenamePaths.this.obstacles.add(new NameObstacle(this.file, name.range(), null, "`" + fresh
                        + "` cannot be the name of a function" + (XiniKindSets.SCRIPT_RESERVED_WORDS.contains(fresh)
                        ? ": it is a word of the language."
                        : ": use letters, digits and `_`, and do not start with a digit."), true));
                return;
            }
            this.declared(List.of(name), known == null ? written : known, known != null, false);
        }

        /**
         * Compares a declaration with the old and the new path.
         *
         * @param names the written segments
         * @param written the path that the last segment ends, or {@code null} when it cannot be told
         * @param known whether the load knows the declaration
         * @param local whether the declaration belongs to this file alone
         */
        private void declared(@NotNull final List<SyntaxToken> names, @Nullable final XiniPath written,
                              final boolean known, final boolean local) {
            if (known) {
                // what the load does not know can be a broken line of another kind, such as a check
                for (final SyntaxToken name : names) {
                    this.seen.add(name.range().start());
                }
            }
            final RenamePaths outer = RenamePaths.this;
            if (written == null || !known && !this.items.isEvaluated()) {
                // the path cannot be told, so a segment with one of the two names is in the way
                for (final SyntaxToken name : names) {
                    final String text = decoded(name);
                    if (outer.path.last().equals(text) || outer.fresh.last().equals(text)) {
                        this.unknown(name.span(), text);
                    }
                }
                return;
            }
            final int index = outer.path.length() - 1 - (written.length() - names.size());
            if (index < 0 || index >= names.size()) {
                return;
            }
            final SyntaxToken name = names.get(index);
            if (written.startsWith(outer.fresh)) {
                // a key of one file and a key that others share can have the same path only by an error
                if (outer.target.local() == null || known && this.file.equals(outer.target.local())
                        || !known && written.equals(outer.fresh)) {
                    this.taken(name, known);
                }
                return;
            }
            if (!written.startsWith(outer.path)) {
                return;
            }
            final boolean exact = written.equals(outer.path);
            if (outer.target.local() != null) {
                if (!exact) {
                    return;
                }
                if (known && local) {
                    if (this.file.equals(outer.target.local())) {
                        this.place(name.span(), false);
                    }
                } else if (known || this.file.equals(outer.target.local())) {
                    this.rival(name, known);
                }
            } else if (known && local && exact) {
                this.rival(name, true);
            } else if (known) {
                this.place(name.span(), false);
            } else {
                this.unknown(name.span(), outer.path.last());
            }
        }

        /**
         * Notes a key that shares its path with the target and is another key.
         *
         * @param name the name
         * @param known whether the load knows the key
         */
        private void rival(@NotNull final SyntaxToken name, final boolean known) {
            if (!known) {
                this.unknown(name.span(), RenamePaths.this.path.last());
                return;
            }
            RenamePaths.this.rivals.add(RenamePaths.this.found(this.file, name.span(), "`"
                    + RenamePaths.this.path.last() + "` is a key of this file alone and also a key that other files "
                    + "share, so nothing was renamed.", true));
        }

        /**
         * Notes a declaration that has the new name.
         *
         * @param name the name
         * @param known whether the load knows the declaration
         */
        private void taken(@NotNull final SyntaxToken name, final boolean known) {
            if (!known && !this.items.isActive(name.range().start())) {
                this.unknown(name.span(), RenamePaths.this.fresh.last());
            } else {
                RenamePaths.this.exists(this.file, name.span());
            }
        }

        /**
         * Notes a name whose meaning is not known.
         *
         * @param span the place
         * @param name the old or the new name, whichever stands there
         */
        private void unknown(@NotNull final Span span, @NotNull final String name) {
            final boolean active = this.items.isActive(span.start());
            final boolean old = name.equals(RenamePaths.this.path.last());
            RenamePaths.this.obstacle(this.file, span, active ? old
                    ? "`" + name + "` also stands here, and it is not known what it names."
                    : "`" + name + "` stands here already, and it is not known what it means." : old
                    ? "`" + name + "` also stands in this branch, which is not active, so nothing was renamed."
                    : "`" + name + "` stands in this branch already, which is not active, so nothing was renamed.");
        }

        /**
         * Notes a place to write.
         *
         * @param span the segment
         * @param script whether it stands in a script
         */
        private void place(@NotNull final Span span, final boolean script) {
            this.seen.add(span.start());
            final RenamePaths outer = RenamePaths.this;
            final FileRange host = outer.load.load().locate(span);
            final String old = PathSegment.tryDecode(outer.load.text(this.file, span));
            if (host == null || !outer.path.last().equals(old)) {
                outer.obstacle(this.file, span, "A place in this file uses `" + outer.path.last()
                        + "` and cannot be changed, so nothing was renamed.");
                return;
            }
            final PathSegment name = PathSegment.of(outer.fresh.last());
            final String replacement = script && name.isBare() && !isFunctionName(name.name())
                    ? '"' + name.name() + '"' : name.toString();
            outer.places.add(new NamePlace(this.file, span.range(), replacement, false, host));
        }

        /**
         * Finds the section that a place belongs to.
         *
         * @param offset the offset of an entry or item
         * @return the path of the last header before it whose branch is around it, or {@code null} when it cannot be
         *         told
         */
        @Nullable
        private XiniPath section(final int offset) {
            final int branch = this.items.branchAt(offset);
            for (int i = this.headers.size() - 1; i >= 0; i--) {
                final Header header = this.headers.get(i);
                if (header.start() < offset) {
                    for (int around = branch; ; around = this.items.conditions().get(around).parent()) {
                        if (around == header.branch()) {
                            return header.path();
                        }
                        if (around < 0) {
                            break;
                        }
                    }
                }
            }
            return XiniPath.root();
        }

        /**
         * Searches the scripts for paths without a known meaning and for paths that are written as text.
         *
         * @param known the ranges of the names whose meaning is known
         * @param sections the sections that script paths name, by the range of the path
         */
        private void scripts(@NotNull final Set<Long> known, @NotNull final Map<Long, XiniPath> sections) {
            final NavigationLoad read = RenamePaths.this.load;
            final EffectiveScriptMode mode = read.load().evaluator().get(XiniModelQueries.SCRIPT_MODE,
                    new FileKey(read.load().key(), this.file));
            if (mode.retainsScriptText() && !mode.runsScripts() && !mode.isBelowRequest()) {
                // the file asks for its scripts as text only, so no application runs them
                return;
            }
            if (!this.structured) {
                this.denied();
                return;
            }
            for (final SyntaxNode node : this.tree.root().descendants()) {
                this.poll();
                final XiniKind kind = XiniKind.of(node.kind());
                final SyntaxToken name;
                if (kind == XiniKind.FIELD_EXPR) {
                    name = new FieldExprView(node).nameToken();
                } else if (kind == XiniKind.METHOD_CALL_EXPR) {
                    name = new MethodCallExprView(node).nameToken();
                    if (name != null && LOOKUPS.contains(name.text())) {
                        this.lookup(node, name, known, sections);
                    }
                } else if (kind == XiniKind.NAME_EXPR && new NameExprView(node).isQualified()
                        && !new NameExprView(node).names().isEmpty()) {
                    name = new NameExprView(node).names().getLast();
                } else {
                    continue;
                }
                if (name == null || known.contains(name.range().packed())) {
                    continue;
                }
                final Chain chain = this.chain(node);
                final RenamePaths outer = RenamePaths.this;
                if (!chain.possible()) {
                    continue;
                }
                final String text = decoded(name);
                if (chain.path() == null ? outer.path.last().equals(text) || outer.fresh.last().equals(text)
                        : chain.path().equals(outer.path) || chain.path().equals(outer.fresh)) {
                    this.unknown(name.span(), text == null ? outer.path.last() : text);
                }
            }
        }

        /**
         * Notes the names in scripts that the file does not permit: with the permission they can be paths.
         */
        private void denied() {
            for (final SyntaxToken token : this.tree.root().descendantTokens()) {
                this.poll();
                if (COMMENTS.contains(token.kind()) || !ScriptSites.inScript(token.parent())) {
                    continue;
                }
                for (final XiniPath wanted : List.of(RenamePaths.this.path, RenamePaths.this.fresh)) {
                    if (holds(token.text(), wanted.last())) {
                        this.unknown(token.span(), wanted.last());
                    }
                }
            }
        }

        /**
         * Reads a script expression as a path of the configuration, from its syntax alone.
         *
         * @param expression the expression
         * @return the path as far as it can be told
         */
        @NotNull
        private Chain chain(@NotNull final SyntaxNode expression) {
            final ArrayDeque<SyntaxToken> names = new ArrayDeque<>();
            SyntaxNode node = expression;
            while (node != null) {
                this.poll();
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == XiniKind.FIELD_EXPR || kind == XiniKind.METHOD_CALL_EXPR) {
                    final SyntaxToken name = kind == XiniKind.FIELD_EXPR ? new FieldExprView(node).nameToken()
                            : new MethodCallExprView(node).nameToken();
                    if (name == null) {
                        return new Chain(true, null);
                    }
                    names.addFirst(name);
                    final var receiver = kind == XiniKind.FIELD_EXPR ? new FieldExprView(node).receiver()
                            : new MethodCallExprView(node).receiver();
                    node = receiver == null ? null : receiver.syntax();
                } else if (kind == XiniKind.NAME_EXPR) {
                    final NameExprView view = new NameExprView(node);
                    if (!view.isQualified()) {
                        return Chain.NONE;
                    }
                    XiniPath path = XiniPath.root();
                    for (final SyntaxToken name : view.names()) {
                        path = child(path, decoded(name));
                    }
                    return new Chain(true, extended(path, names));
                } else if (kind == XiniKind.ANCHOR_EXPR) {
                    return this.anchored(node, names);
                } else {
                    return Chain.NONE;
                }
            }
            return new Chain(true, null);
        }

        /**
         * Reads the path behind {@code self}, {@code super} or {@code root}.
         *
         * @param node the anchor
         * @param names the names behind it
         * @return the path as far as it can be told
         */
        @NotNull
        private Chain anchored(@NotNull final SyntaxNode node, @NotNull final ArrayDeque<SyntaxToken> names) {
            final AnchorExprView.Anchor anchor = new AnchorExprView(node).anchor();
            if (anchor == AnchorExprView.Anchor.ROOT) {
                return new Chain(true, extended(XiniPath.root(), names));
            }
            if (anchor == null || isInBlock(node)) {
                for (final SyntaxNode around : node.ancestors()) {
                    if (around.kind().equals(XiniKind.IMPL_DECL.kind())) {
                        // the value that a method works on
                        return Chain.NONE;
                    }
                }
                return new Chain(true, null);
            }
            final XiniPath section = this.section(node.range().start());
            if (section == null || anchor == AnchorExprView.Anchor.SELF) {
                return new Chain(true, extended(section, names));
            }
            return new Chain(true, section.isRoot() ? null : extended(section.parent(), names));
        }

        /**
         * Searches the texts that a script gives to a function of a section that takes a path.
         *
         * @param call the call
         * @param name the name of the function
         * @param known the ranges of the names whose meaning is known
         * @param sections the sections that script paths name, by the range of the path
         */
        private void lookup(@NotNull final SyntaxNode call, @NotNull final SyntaxToken name,
                            @NotNull final Set<Long> known, @NotNull final Map<Long, XiniPath> sections) {
            final var receiver = new MethodCallExprView(call).receiver();
            final SyntaxNode arguments = call.child(XiniKind.ARG_LIST.kind());
            if (receiver == null || arguments == null) {
                return;
            }
            XiniPath section = sections.get(receiver.syntax().range().packed());
            if (section == null) {
                final Chain chain = this.chain(receiver.syntax());
                if (known.contains(name.range().packed()) || !chain.possible()) {
                    // a function of a map or another value, whose keys are data
                    return;
                }
                section = chain.path();
            }
            final RenamePaths outer = RenamePaths.this;
            for (final SyntaxToken text : arguments.descendantTokens()) {
                this.poll();
                if (!TEXTS.contains(text.kind())) {
                    continue;
                }
                final String written = text.kind().equals(XiniKind.TEMPLATE_TEXT.kind()) ? null : decoded(text);
                final XiniPath relative = written == null ? null : XiniPath.tryParse(written);
                for (final XiniPath wanted : List.of(outer.path, outer.fresh)) {
                    final boolean named = section == null || relative == null ? holds(text.text(), wanted.last())
                            : section.length() < wanted.length() && section.length() + relative.length()
                            <= XiniPath.MAX_LENGTH && section.resolve(relative).startsWith(wanted);
                    if (named) {
                        outer.obstacle(this.file, text.span(), "This text names `" + wanted.last()
                                + "`, so nothing was renamed.");
                    }
                }
            }
        }

        /**
         * Notes the names in the elements that a syntax error breaks: with the error repaired they can be keys.
         *
         * @param known the ranges of the names whose meaning is known
         */
        private void broken(@NotNull final Set<Long> known) {
            final BrokenElements broken = BrokenElements.of(RenamePaths.this.load, this.file, this.document);
            if (broken.isEmpty()) {
                return;
            }
            for (final SyntaxToken token : this.tree.root().descendantTokens()) {
                this.poll();
                if (COMMENTS.contains(token.kind()) || !token.span().unit().equals(this.document.unit().id())
                        || this.seen.contains(token.range().start()) || known.contains(token.range().packed())
                        || !broken.covers(token.span())) {
                    continue;
                }
                for (final XiniPath wanted : List.of(RenamePaths.this.path, RenamePaths.this.fresh)) {
                    if (holds(token.text(), wanted.last())) {
                        RenamePaths.this.obstacle(this.file, token.span(), "`" + wanted.last()
                                + "` also stands here, and an error in this file hides what it means.");
                    }
                }
            }
        }

        /**
         * Counts a visited node and checks from time to time whether the request was cancelled.
         */
        private void poll() {
            if (++this.visited % POLL_INTERVAL == 0) {
                RenamePaths.this.load.cancellation().checkCancelled();
            }
        }

        /**
         * Reports whether a node belongs to a {@code script} block.
         *
         * @param node the node
         * @return whether it does
         */
        private static boolean isInBlock(@NotNull final SyntaxNode node) {
            for (final SyntaxNode around : node.ancestors()) {
                if (around.kind().equals(XiniKind.SCRIPT_BLOCK.kind())) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Adds the names behind the start of a script path.
         *
         * @param start the start, or {@code null}
         * @param names the names, of which {@code super} leads to the section around
         * @return the path, or {@code null} when it cannot be told
         */
        @Nullable
        private static XiniPath extended(@Nullable final XiniPath start,
                                         @NotNull final ArrayDeque<SyntaxToken> names) {
            XiniPath path = start;
            for (final SyntaxToken name : names) {
                if (name.kind().equals(XiniKind.SUPER.kind())) {
                    path = path == null || path.isRoot() ? null : path.parent();
                } else {
                    path = child(path, decoded(name));
                }
            }
            return path;
        }
    }
}
