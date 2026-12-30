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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.WriteSite;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Finds the paths of one script body that lead into the configuration and resolves them.
 *
 * <p>A path starts at {@code self}, {@code super}, {@code root} or at the name of a module. It names the longest prefix
 * that is a key or a section; what follows a key is a field or a method of its value and belongs to the type checker.
 *
 * <p>The walk keeps its own stack, steps the budget for every node and reports each bad path once. The type checker
 * asks for results by span, so it never resolves a path again.
 *
 * <p>A place that an assignment changes is recorded as written. Whether the body may write at all is a question for the
 * type checker, which comes later. The walk therefore keeps silent about the path of a write that is not allowed, so
 * that one write never gets two reports.
 *
 * <h2>Thread safety</h2>
 * An instance serves one body on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ReadCollector {

    /**
     * Most diagnostics reported for one body.
     */
    private static final int MAX_REPORTS = 4_096;
    /**
     * Most segments shown of one path, and most longer prefixes looked up in inactive branches.
     */
    private static final int MAX_SEGMENTS = 32;
    /**
     * Longest path shown, in UTF-16 units.
     */
    private static final int MAX_TEXT = 256;

    /**
     * File that contains the body.
     */
    @NotNull private final ResourceId file;
    /**
     * Section that {@code self} means, or {@code null} for the body of an item.
     */
    @Nullable private final XiniPath section;
    /**
     * Whether {@code self} is the receiver of a method.
     */
    private final boolean receiver;
    /**
     * Whether the body is the value of a constant, which reads no configuration.
     */
    private final boolean constant;
    /**
     * Known paths.
     */
    @NotNull private final KeyTable table;
    /**
     * Items and modules.
     */
    @NotNull private final ScriptScopes scopes;
    /**
     * Report sink.
     */
    @NotNull private final Diagnostics diagnostics;
    /**
     * Budget stepped for every node.
     */
    @NotNull private final Budget budget;
    /**
     * Minor version of the language that the file uses.
     *
     * @since 0.2.0
     */
    private final int minor;

    /**
     * Whether messages mask secrets, so that no help names a {@code secret} key.
     *
     * @since 0.2.0
     */
    private final boolean masksSecrets;
    /**
     * Methods that a section has in this version, which a path does not consume as a segment.
     *
     * @since 0.2.0
     */
    @NotNull private final Set<String> methods;
    /**
     * Nodes still to visit, the next one first.
     */
    @NotNull private final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
    /**
     * Resolved places by span.
     */
    @NotNull private final Map<Span, ConfigurationTarget> sites = new LinkedHashMap<>();
    /**
     * Spans of the paths that are bad.
     */
    @NotNull private final Set<Span> failed = new LinkedHashSet<>();
    /**
     * Assigned places by span.
     */
    @NotNull private final Map<Span, ConfigurationTarget> writes = new LinkedHashMap<>();
    /**
     * Paths of the keys that plain names also name, by the span of the name.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<Span, String> named = new LinkedHashMap<>();
    /**
     * Syntax of the script that is walked.
     *
     * @since 0.2.0
     */
    @Nullable private SyntaxNode body;
    /**
     * Whether the body may write keys, outside its closures.
     *
     * @since 0.2.0
     */
    private boolean writer;
    /**
     * Key that holds the script, or {@code null} for the body of an item.
     *
     * @since 0.2.0
     */
    @Nullable private XiniPath own;
    /**
     * What the statement does with the path that is being resolved.
     */
    @NotNull private Use use = Use.READ;
    /**
     * Whether the type checker rejects the current write, so that its path is not reported.
     */
    private boolean quiet;
    /**
     * Outermost node of the path that is being resolved.
     *
     * @since 0.2.0
     */
    @Nullable private SyntaxNode site;
    /**
     * Whether the current write changes only a part of what the path names, such as an element.
     *
     * @since 0.2.0
     */
    private boolean partial;
    /**
     * Number of reported diagnostics.
     */
    private int reports;

    /**
     * Stores the surroundings of a body.
     *
     * @param file file that contains the body
     * @param section section that {@code self} means, or {@code null} for the body of an item
     * @param receiver whether {@code self} is the receiver of a method
     * @param constant whether the body is the value of a constant, in which every path is an error
     * @param table known paths
     * @param scopes items and modules
     * @param diagnostics report sink
     * @param budget budget stepped for every node
     * @param minor minor version of the language that the file uses
     * @param masksSecrets whether messages mask secrets, so that no help names a {@code secret} key
     * @throws NullPointerException if an argument other than {@code section} is {@code null}
     * @throws IllegalArgumentException if {@code minor} is negative
     */
    public ReadCollector(@NotNull final ResourceId file, @Nullable final XiniPath section, final boolean receiver,
                  final boolean constant, @NotNull final KeyTable table, @NotNull final ScriptScopes scopes,
                  @NotNull final Diagnostics diagnostics, @NotNull final Budget budget, final int minor,
                  final boolean masksSecrets) {
        this.file = Objects.requireNonNull(file, "file");
        this.section = section;
        this.receiver = receiver;
        this.constant = constant;
        this.table = Objects.requireNonNull(table, "table");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.minor = minor;
        this.masksSecrets = masksSecrets;
        this.methods = sectionMethods(minor);
    }

    /**
     * Returns the names of the methods that a section has in a minor version.
     *
     * @param minor the minor version of the file
     * @return the immutable names
     * @throws IllegalArgumentException if {@code minor} is negative
     * @since 0.2.0
     */
    @NotNull
    public static @Unmodifiable Set<String> sectionMethods(final int minor) {
        return BuiltinSignatures.standard().members(CheckType.SECTION, minor).stream()
                .map(BuiltinSignature::name).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Resolves every path below the body of a script that writes nothing.
     *
     * @param body the syntax of the script
     * @return the resolved and the bad paths
     * @throws NullPointerException if {@code body} is {@code null}
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public ReadSet collect(@NotNull final SyntaxNode body) {
        return this.collect(body, false);
    }

    /**
     * Resolves every path below a node.
     *
     * @param body the syntax of the script
     * @param writer whether the body may write keys, outside its closures
     * @return the resolved and the bad paths
     * @throws NullPointerException if {@code body} is {@code null}
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public ReadSet collect(@NotNull final SyntaxNode body, final boolean writer) {
        return this.collect(body, writer, null);
    }

    /**
     * Resolves every path below a node of the script of a key.
     *
     * @param body the syntax of the script
     * @param writer whether the body may write keys, outside its closures
     * @param own the key that holds the script, which is never offered to itself, or {@code null} for an item
     * @return the resolved and the bad paths
     * @throws NullPointerException if {@code body} is {@code null}
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public ReadSet collect(@NotNull final SyntaxNode body, final boolean writer, @Nullable final XiniPath own) {
        this.body = Objects.requireNonNull(body, "body");
        this.writer = writer;
        this.own = own;
        this.open.push(body);
        while (!this.open.isEmpty()) {
            final SyntaxNode node = this.open.pop();
            this.budget.step();
            switch (XiniKind.of(node.kind())) {
                case FIELD_EXPR, METHOD_CALL_EXPR, CALL_EXPR, ANCHOR_EXPR, NAME_EXPR -> this.chain(node);
                case ASSIGN_STMT -> this.assignment(new AssignStmtView(node));
                default -> this.later(node.children());
            }
        }
        final List<ReadSite> result = new ArrayList<>(this.sites.size());
        this.sites.forEach((span, target) -> result.add(new ReadSite(span, target)));
        final List<WriteSite> written = new ArrayList<>(this.writes.size());
        this.writes.forEach((span, target) -> written.add(new WriteSite(span, target)));
        return ReadSet.of(result, written, List.copyOf(this.failed), this.named);
    }

    /**
     * Queues nodes so that they are visited in source order.
     *
     * @param nodes the nodes
     */
    private void later(@NotNull final List<SyntaxNode> nodes) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            this.open.push(nodes.get(index));
        }
    }

    /**
     * Queues everything in a node except one child, which the caller follows.
     *
     * @param node the node
     * @param followed the child to leave out, or {@code null}
     */
    private void laterExcept(@NotNull final SyntaxNode node, @Nullable final SyntaxNode followed) {
        this.later(node.children().stream().filter(child -> !child.equals(followed)).toList());
    }

    /**
     * Resolves an assigned place and visits its index expressions and the assigned value.
     *
     * <p>Names behind an index belong to the value of the key, so only those before it are resolved.
     *
     * @param statement the assignment
     */
    private void assignment(@NotNull final AssignStmtView statement) {
        if (statement.value() != null) {
            this.open.push(statement.value().syntax());
        }
        final List<Link> links = new ArrayList<>();
        SyntaxNode place = statement.place() == null ? null : statement.place().syntax();
        while (place != null) {
            this.budget.step();
            switch (XiniKind.of(place.kind())) {
                case FIELD_EXPR -> {
                    final FieldExprView field = new FieldExprView(place);
                    links.add(link(field));
                    final SyntaxNode next = field.receiver() == null ? null : field.receiver().syntax();
                    this.laterExcept(place, next);
                    place = next;
                }
                case INDEX_EXPR -> {
                    this.partial = true;
                    links.clear();
                    final IndexExprView element = new IndexExprView(place);
                    final SyntaxNode next = element.receiver() == null ? null : element.receiver().syntax();
                    this.laterExcept(place, next);
                    place = next;
                }
                case PAREN_EXPR -> {
                    final ParenExprView inner = new ParenExprView(place);
                    place = inner.inner() == null ? null : inner.inner().syntax();
                }
                case ANCHOR_EXPR, NAME_EXPR -> {
                    this.use = statement.isCompound() ? Use.UPDATE : Use.WRITE;
                    this.quiet = !this.constant && !this.mayWrite(statement.syntax());
                    this.site = place;
                    // a plain name before a dot is not the key that is assigned
                    this.partial |= XiniKind.of(place.kind()) == XiniKind.NAME_EXPR && !links.isEmpty()
                            && !new NameExprView(place).isQualified();
                    Collections.reverse(links);
                    if (XiniKind.of(place.kind()) == XiniKind.ANCHOR_EXPR) {
                        this.anchor(new AnchorExprView(place), links);
                    } else {
                        this.module(new NameExprView(place), links);
                    }
                    this.use = Use.READ;
                    this.quiet = false;
                    this.partial = false;
                    place = null;
                }
                default -> {
                    this.open.push(place);
                    place = null;
                }
            }
        }
    }

    /**
     * Reports whether a key can be written at a place: the body may write, and no closure surrounds the place.
     *
     * @param place the statement or the expression
     * @return {@code true} if a write is allowed there
     * @since 0.2.0
     */
    private boolean mayWrite(@NotNull final SyntaxNode place) {
        if (!this.writer) {
            return false;
        }
        for (SyntaxNode node = place; node != null && !node.equals(this.body); node = node.parent()) {
            this.budget.step();
            if (XiniKind.of(node.kind()) == XiniKind.CLOSURE_EXPR) {
                return false;
            }
        }
        return true;
    }

    /**
     * Follows a chain of fields and calls down to its base and resolves it when the base is an anchor or a module.
     *
     * @param top outermost node of the chain
     */
    private void chain(@NotNull final SyntaxNode top) {
        final List<Link> links = new ArrayList<>();
        this.site = top;
        SyntaxNode node = top;
        while (node != null) {
            this.budget.step();
            switch (XiniKind.of(node.kind())) {
                case FIELD_EXPR -> {
                    final FieldExprView field = new FieldExprView(node);
                    links.add(link(field));
                    final SyntaxNode next = field.receiver() == null ? null : field.receiver().syntax();
                    this.laterExcept(node, next);
                    node = next;
                }
                case METHOD_CALL_EXPR -> {
                    final MethodCallExprView call = new MethodCallExprView(node);
                    links.clear();
                    final SyntaxNode next = call.receiver() == null ? null : call.receiver().syntax();
                    if (next != null && call.nameToken() != null) {
                        final SyntaxToken name = call.nameToken();
                        links.add(new Link(Span.of(node.span().unit(), node.range().start(), name.range().end()),
                                name.span(), ScriptIdentifiers.normalize(name.text()), Form.METHOD));
                    }
                    this.laterExcept(node, next);
                    node = next;
                }
                case CALL_EXPR -> {
                    final CallExprView call = new CallExprView(node);
                    links.clear();
                    final SyntaxNode next = call.callee() == null ? null : call.callee().syntax();
                    this.laterExcept(node, next);
                    node = next;
                }
                case ANCHOR_EXPR -> {
                    Collections.reverse(links);
                    this.anchor(new AnchorExprView(node), links);
                    return;
                }
                case NAME_EXPR -> {
                    Collections.reverse(links);
                    this.module(new NameExprView(node), links);
                    return;
                }
                default -> {
                    this.open.push(node);
                    return;
                }
            }
        }
    }

    /**
     * Describes the name behind a dot.
     *
     * @param field the field expression
     * @return the link
     */
    @NotNull
    private static Link link(@NotNull final FieldExprView field) {
        final Span span = field.syntax().span();
        final SyntaxToken token = field.nameToken();
        final FieldExprView.Form form = field.form();
        if (form == FieldExprView.Form.TEMPLATE && field.template() != null) {
            return new Link(span, field.template().syntax().span(), null, Form.NOT_PLAIN);
        }
        if (token == null) {
            return new Link(span, span, null, Form.MISSING);
        }
        if (XiniKind.of(token.kind()) == XiniKind.SUPER) {
            return new Link(span, token.span(), token.text(), Form.SUPER);
        }
        if (form == FieldExprView.Form.TUPLE_INDEX) {
            return new Link(span, token.span(), null, Form.INDEX);
        }
        if (form == FieldExprView.Form.QUOTED) {
            final DecodedString decoded = StringLiterals.decode(XiniKind.of(token.kind()) == XiniKind.RAW_STRING
                    ? StringValueView.Form.RAW_STRING : StringValueView.Form.STRING, token.text());
            return decoded.isDecoded() ? new Link(span, token.span(),
                    ScriptIdentifiers.normalize(Objects.requireNonNull(decoded.value(), "value")), Form.NAME)
                    : new Link(span, token.span(), null, Form.NOT_PLAIN);
        }
        return new Link(span, token.span(), ScriptIdentifiers.normalize(token.text()), Form.NAME);
    }

    /**
     * Resolves a path behind {@code self}, {@code super} or {@code root}.
     *
     * @param view the anchor
     * @param links names behind the anchor in source order
     */
    private void anchor(@NotNull final AnchorExprView view, @NotNull final List<Link> links) {
        final AnchorExprView.Anchor anchor = view.anchor();
        final Span span = view.syntax().span();
        if (anchor == null || (anchor == AnchorExprView.Anchor.SELF && this.receiver)) {
            return;
        }
        final Span whole = links.isEmpty() ? span : links.getLast().span();
        if (anchor == AnchorExprView.Anchor.ROOT) {
            this.resolve(null, List.of(), span, links, whole);
            return;
        }
        if (this.section == null) {
            this.fail(whole);
            this.report(span, "stands in an item, not in a section", null, XiniScriptCodes.NO_SECTION_HERE,
                    Arg.code("anchor", anchor == AnchorExprView.Anchor.SELF ? "self" : "super"));
            return;
        }
        if (anchor == AnchorExprView.Anchor.SELF) {
            this.resolve(null, this.section.segments(), span, links, whole);
            return;
        }
        int supers = 0;
        while (supers < links.size() && links.get(supers).form() == Form.SUPER) {
            supers++;
        }
        final int depth = this.section.length() - supers - 1;
        if (depth < 0) {
            this.fail(whole);
            this.report(links.isEmpty() || supers == 0 ? span : links.get(supers - 1).span(),
                    this.section.isRoot() ? "this script stands in the root section"
                            : "this script stands in the section `" + shown(this.section.segments()) + "`", null,
                    XiniScriptCodes.SUPER_ABOVE_ROOT);
            return;
        }
        this.resolve(null, this.section.segments().subList(0, depth),
                supers == 0 ? span : links.get(supers - 1).span(), links.subList(supers, links.size()), whole);
    }

    /**
     * Resolves a path behind the name of a module, unless it names an item.
     *
     * <p>A qualifier that is a type, an unknown module or a host module is left to the type checker, which reports it.
     *
     * @param view the name before the first dot
     * @param links names behind it in source order
     */
    private void module(@NotNull final NameExprView view, @NotNull final List<Link> links) {
        final List<SyntaxToken> qualifier = view.qualifier();
        final List<SyntaxToken> names = view.names();
        if (!view.isQualified() && names.size() == 1) {
            this.plain(view.syntax(), ScriptIdentifiers.normalize(names.getFirst().text()));
            return;
        }
        if (!view.isQualified() || qualifier.isEmpty() || names.size() != 1) {
            return;
        }
        final boolean root = XiniKind.of(names.getFirst().kind()) == XiniKind.ROOT;
        final String name = ScriptIdentifiers.normalize(names.getFirst().text());
        final String moduleText = String.join(".", qualifier.stream().map(SyntaxToken::text).toList());
        final ModuleName module = ReservedModules.isReserved(moduleText) ? null : ModuleName.lookup(moduleText);
        if (module == null) {
            return;
        }
        if (!root && qualifier.size() == 1
                && this.isType(ScriptIdentifiers.normalize(qualifier.getFirst().text()), module)) {
            return;
        }
        final ResourceId target = this.scopes.module(this.file, module);
        if (target == null) {
            return;
        }
        final Span span = view.syntax().span();
        final Span whole = links.isEmpty() ? span : links.getLast().span();
        if (root) {
            this.resolve(target, List.of(), span, links, whole);
            return;
        }
        final List<Link> all = new ArrayList<>(links.size() + 1);
        all.add(new Link(span, names.getFirst().span(), name, Form.NAME));
        all.addAll(links);
        final boolean present = this.table.find(this.file, target, List.of(name), 0).length() == 1;
        final Resolution<XiniSymbol> value = this.scopes.resolveQualifiedWithoutSuggestions(this.file, module, name,
                XiniNamespace.VALUE).resolution();
        final Resolution<XiniSymbol> type = this.scopes.resolveQualifiedWithoutSuggestions(this.file, module, name,
                XiniNamespace.TYPE).resolution();
        if (value instanceof Resolution.Found<XiniSymbol> || type instanceof Resolution.Found<XiniSymbol>) {
            if (present) {
                this.fail(whole);
                this.report(span, null, null, XiniScriptCodes.ITEM_AND_KEY,
                        Arg.code("item", moduleText + "::" + name), Arg.code("key", moduleText + "::root." + name));
            }
            return;
        }
        final boolean item = value instanceof Resolution.Inaccessible<XiniSymbol>
                || type instanceof Resolution.Inaccessible<XiniSymbol>;
        if (present || (!item && (!links.isEmpty() || this.inactive(target, all, List.of(), 0) != null))) {
            this.resolve(target, List.of(), null, all, whole);
        }
    }

    /**
     * Records the key that a plain name also names, so that a report about the name can tell how the key is reached.
     *
     * @param name the syntax of the name
     * @param text the normalised name
     * @since 0.2.0
     */
    private void plain(@NotNull final SyntaxNode name, @NotNull final String text) {
        if (this.constant || text.isEmpty()) {
            return;
        }
        if (this.section != null && this.isUsable(name, this.section.segments(), text)) {
            this.named.put(name.span(), "self." + quoted(text));
        } else if ((this.section == null || !this.section.isRoot()) && this.isUsable(name, List.of(), text)) {
            this.named.put(name.span(), "root." + quoted(text));
        }
    }

    /**
     * Reports whether a section has a key that the script could use in place of a plain name.
     *
     * @param name the syntax of the name, whose surroundings decide what the key has to be
     * @param base segments of the section
     * @param key name of the key
     * @return {@code true} for a key that can be read, called or written there and that a help may name
     * @since 0.2.0
     */
    private boolean isUsable(@NotNull final SyntaxNode name, @NotNull final List<String> base,
                             @NotNull final String key) {
        this.budget.step();
        if (base.size() == XiniPath.MAX_LENGTH) {
            return false;
        }
        final List<String> segments = new ArrayList<>(base);
        segments.add(key);
        final KeyTable.Hit hit = this.table.find(this.file, null, segments, base.size());
        if (!hit.key() || hit.length() != segments.size()) {
            return false;
        }
        final XiniPath path = XiniPath.of(segments.toArray(String[]::new));
        final KeyTable.Placed placed = this.table.definition(path, hit.local() ? this.file : null);
        final SyntaxNode parent = name.parent();
        final boolean called = parent != null && XiniKind.of(parent.kind()) == XiniKind.CALL_EXPR;
        // an element or a field of a key cannot be assigned, so the key would not help there
        return placed != null && !(this.partial && this.use != Use.READ)
                && !(this.masksSecrets && placed.item().secret())
                && this.fits(placed.item(), path, called, name);
    }

    /**
     * Reports whether a key could stand at a place of a script, which decides whether a report may offer it.
     *
     * @param item the definition of the key
     * @param path the path of the key
     * @param called whether the place calls it
     * @param place the syntax of the place
     * @return {@code true} if the script would load with the key there
     * @since 0.2.0
     */
    private boolean fits(@NotNull final KeyTable.Item item, @NotNull final XiniPath path, final boolean called,
                         @NotNull final SyntaxNode place) {
        final KeyTable.Kind kind = item.kind();
        if (this.use != Use.READ) {
            return !this.quiet && !this.partial && kind == KeyTable.Kind.DATA && !item.local() && !item.readOnly();
        }
        return switch (kind) {
            case DATA -> !called;
            // a value that reads a key can lead back to the one that asks for it
            case COMPUTED -> !called && !path.equals(this.own) && !(this.isComputedValue() && item.dependent());
            case FUNCTION -> called || isArgument(place);
            case MUT_FUNCTION -> called && this.mayWrite(place);
            case CHECK -> false;
        };
    }

    /**
     * Reports whether the script is the value of a computed key.
     *
     * @return {@code true} for a computed value
     * @since 0.2.0
     */
    private boolean isComputedValue() {
        if (this.own == null) {
            return false;
        }
        final KeyTable.Placed placed = this.table.definition(this.own, this.file);
        return placed != null && placed.item().kind() == KeyTable.Kind.COMPUTED;
    }

    /**
     * Reports whether a place is an argument of a call, where a function can be given by its name.
     *
     * @param place the syntax of the place
     * @return {@code true} for an argument
     * @since 0.2.0
     */
    private static boolean isArgument(@NotNull final SyntaxNode place) {
        final SyntaxNode parent = place.parent();
        return parent != null && XiniKind.of(parent.kind()) == XiniKind.ARG_LIST;
    }

    /**
     * Reports whether a name before {@code ::} is a type, which wins over a module.
     *
     * @param name normalised name
     * @param module the module of that name
     * @return {@code true} for a declared type and for a built-in type that the module does not hide
     */
    private boolean isType(@NotNull final String name, @NotNull final ModuleName module) {
        return PreludeNames.typeBeforeModule(this.scopes, this.file, name, module) != null
                || this.scopes.resolve(this.file, name, XiniNamespace.TYPE).resolution()
                instanceof Resolution.Found<XiniSymbol>;
    }

    /**
     * Resolves an absolute path.
     *
     * @param only file that has to define the path, or {@code null} for every visible file
     * @param base segments that the anchor stands for
     * @param anchor span of the anchor, or {@code null} when the first link is the anchor
     * @param links names behind the anchor
     * @param whole span of the whole path
     */
    private void resolve(@Nullable final ResourceId only, @NotNull final List<String> base,
                         @Nullable final Span anchor, @NotNull final List<Link> links, @NotNull final Span whole) {
        if (this.constant) {
            this.fail(whole);
            this.report(whole, null, null, XiniScriptCodes.NOT_CONSTANT, Arg.text("action", "read a key"));
            return;
        }
        final List<String> segments = new ArrayList<>(base);
        for (final Link link : links) {
            if (link.name() == null) {
                break;
            }
            segments.add(link.name());
        }
        final int named = segments.size() - base.size();
        final KeyTable.Hit hit = this.table.find(this.file, only, segments, base.size());
        final int matched = hit.length() - base.size();
        if (hit.key()) {
            final XiniPath path = XiniPath.of(segments.subList(0, hit.length()).toArray(String[]::new));
            final ResourceId defining = hit.local() ? this.file
                    : only == null ? null : this.table.definer(this.file, only, path);
            this.key(path, defining, links.get(matched - 1).span(), whole);
            return;
        }
        final boolean method = named == links.size() && named > 0 && links.getLast().form() == Form.METHOD
                && this.methods.contains(links.getLast().name());
        final int wanted = method ? named - 1 : named;
        if (matched < wanted) {
            this.missing(only, links, segments, hit, whole);
            return;
        }
        if (wanted < links.size() && links.get(wanted).form() == Form.NOT_PLAIN) {
            this.fail(whole);
            this.report(links.get(wanted).label(), null, null, XiniScriptCodes.SEGMENT_NOT_PLAIN);
            return;
        }
        if (wanted < links.size() && links.get(wanted).form() == Form.MISSING) {
            this.fail(whole);
            return;
        }
        final Span span = wanted == 0 ? anchor : links.get(wanted - 1).span();
        if (span == null) {
            this.fail(whole);
            return;
        }
        final ConfigurationTarget section = new ConfigurationTarget.Section(XiniPath.of(
                segments.subList(0, base.size() + wanted).toArray(String[]::new)));
        (this.use == Use.READ ? this.sites : this.writes).putIfAbsent(span, section);
    }

    /**
     * Records a key.
     *
     * @param path path of the key
     * @param defining file that has to define it, or {@code null} for the winner of the load
     * @param span span of the path up to the key
     * @param whole span of the whole path
     */
    private void key(@NotNull final XiniPath path, @Nullable final ResourceId defining, @NotNull final Span span,
                     @NotNull final Span whole) {
        final KeyTable.Placed placed = this.table.definition(path, defining);
        if (placed != null && placed.item().kind() == KeyTable.Kind.CHECK) {
            this.fail(span);
            this.fail(whole);
            this.report(span, null, null, this.use == Use.READ ? XiniScriptCodes.NOT_A_VALUE
                    : XiniScriptCodes.NOT_WRITABLE, Arg.code("path", shown(path.segments())),
                    Arg.code("kind", "check"));
            return;
        }
        if (placed != null && placed.item().local() && this.use != Use.READ) {
            // a local key is no data key of the view the calls run against
            this.fail(span);
            this.fail(whole);
            this.report(span, null, null, XiniScriptCodes.NOT_WRITABLE, Arg.code("path", shown(path.segments())),
                    Arg.code("kind", "local key"));
            return;
        }
        final ConfigurationTarget target = new ConfigurationTarget.Key(path, defining);
        if (this.use != Use.WRITE) {
            this.sites.putIfAbsent(span, target);
        }
        if (this.use != Use.READ) {
            this.writes.putIfAbsent(span, target);
        }
    }

    /**
     * Reports a path that no visible file defines, at the first unknown segment.
     *
     * @param only file that has to define the path, or {@code null} for every visible file
     * @param links names behind the anchor
     * @param segments absolute path
     * @param hit longest known prefix
     * @param whole span of the whole path
     */
    private void missing(@Nullable final ResourceId only, @NotNull final List<Link> links,
                         @NotNull final List<String> segments, @NotNull final KeyTable.Hit hit,
                         @NotNull final Span whole) {
        this.fail(whole);
        if (this.table.isIncomplete(this.file)) {
            return;
        }
        final int base = segments.size() - namedLinks(links);
        final int unknown = hit.length() - base;
        final XiniPath inactive = this.inactive(only, links, segments.subList(0, base), unknown);
        Repair repair = null;
        if (inactive != null) {
            repair = new Repair("`" + shown(inactive.segments()) + "` stands in a branch that is not active");
        } else {
            final boolean last = hit.length() == segments.size() - 1;
            final List<String> near = this.suggestions(segments.subList(0, hit.length()), segments.get(hit.length()),
                    hit.next(), last, last && links.getLast().form() == Form.METHOD);
            if (!near.isEmpty()) {
                repair = new Repair(NearNames.question(shown(List.of(near.getFirst()))),
                        TextFixes.changes(links.get(unknown).label(), near.stream().map(ReadCollector::quoted)
                                .toList()));
            } else if (hit.length() == segments.size() - 1 && links.getLast().form() == Form.METHOD) {
                final BuiltinSignature newer = BuiltinSignatures.standard().member(CheckType.SECTION,
                        segments.getLast(), Integer.MAX_VALUE);
                repair = newer == null ? null
                        : new Repair("raise the header to `#xini 1." + newer.minor() + "`");
            }
        }
        this.report(links.get(unknown).span(), null, repair, XiniScriptCodes.KEY_NOT_FOUND,
                Arg.code("path", shown(segments.subList(0, hit.length() + 1))));
    }

    /**
     * Counts the leading links with a readable name.
     *
     * @param links the links
     * @return the number
     */
    private static int namedLinks(@NotNull final List<Link> links) {
        int count = 0;
        while (count < links.size() && links.get(count).name() != null) {
            count++;
        }
        return count;
    }

    /**
     * Finds the shortest prefix of a path that an inactive branch defines.
     *
     * @param only file that has to define the path, or {@code null} for every visible file
     * @param links names behind the anchor
     * @param base segments that the anchor stands for
     * @param known number of links that are known to exist
     * @return the inactive path, or {@code null}
     */
    @Nullable
    private XiniPath inactive(@Nullable final ResourceId only, @NotNull final List<Link> links,
                              @NotNull final List<String> base, final int known) {
        final List<String> segments = new ArrayList<>(base);
        for (int index = 0; index < links.size() && index < known + MAX_SEGMENTS; index++) {
            final String name = links.get(index).name();
            if (name == null || name.isEmpty() || segments.size() == XiniPath.MAX_LENGTH) {
                return null;
            }
            segments.add(name);
            if (index < known) {
                continue;
            }
            final XiniPath path = path(segments);
            if (path == null) {
                return null;
            }
            if (this.table.isInactive(this.file, only, path)) {
                return path;
            }
        }
        return null;
    }

    /**
     * Builds a path from names that a script wrote.
     *
     * @param segments the names
     * @return the path, or {@code null} if a name cannot name a key
     */
    @Nullable
    private static XiniPath path(@NotNull final List<String> segments) {
        final StringBuilder source = new StringBuilder();
        for (final String segment : segments) {
            source.append(source.isEmpty() ? "" : ".").append(quoted(segment));
        }
        return XiniPath.tryParse(source.toString());
    }

    /**
     * Finds the names that the author may have meant.
     *
     * <p>Only a name that would work at the place is compared: at the end of a path a key has to fit the use, and a
     * check, which has no value, never does.
     *
     * @param base segments before the unknown name
     * @param name the unknown name
     * @param candidates names that exist there
     * @param last whether the unknown name ends the path
     * @param called whether the path is called
     * @return the closest ones, equally likely; empty when none is close
     * @since 0.2.0
     */
    @NotNull
    private List<String> suggestions(@NotNull final List<String> base, @NotNull final String name,
                              @NotNull final KeyTable.Names candidates, final boolean last, final boolean called) {
        final String same = candidates.ignoringCase(name, this.budget);
        if (same != null && this.offers(base, same, last, called)) {
            return List.of(same);
        }
        if (name.isEmpty() || name.length() > MAX_TEXT) {
            return List.of();
        }
        // only the closest names are examined, and the next ones when none of them fits
        final List<String> names = new ArrayList<>(candidates.first(NearNames.MAX_CANDIDATES, MAX_TEXT, this.budget));
        List<String> near = NearNames.nearest(name, names);
        while (!near.isEmpty()) {
            final List<String> fitting = near.stream().filter(one -> this.offers(base, one, last, called)).toList();
            if (!fitting.isEmpty()) {
                return fitting;
            }
            names.removeAll(near);
            near = NearNames.nearest(name, names);
        }
        return List.of();
    }

    /**
     * Reports whether a name in a section could replace an unknown one.
     *
     * @param base segments of the section
     * @param name the name
     * @param last whether it would end the path
     * @param called whether the path is called
     * @return {@code true} if it fits
     * @since 0.2.0
     */
    private boolean offers(@NotNull final List<String> base, @NotNull final String name, final boolean last,
                           final boolean called) {
        this.budget.step();
        final List<String> segments = new ArrayList<>(base);
        segments.add(name);
        final XiniPath path = XiniPath.of(segments.toArray(String[]::new));
        final KeyTable.Placed placed = this.table.definition(path, null);
        if (path.equals(this.own) && !(placed != null && placed.item().kind().isFunction())) {
            return false;
        }
        if (placed == null) {
            // a section, which can be read through but not assigned
            return !last || this.use == Use.READ;
        }
        if (placed.item().kind() == KeyTable.Kind.CHECK) {
            return false;
        }
        return !last || this.fits(placed.item(), path, called, Objects.requireNonNull(this.site, "site"));
    }

    /**
     * Formats the start of a path.
     *
     * @param segments names of the path
     * @return the dotted form, cut with an ellipsis when it is long
     */
    @NotNull
    public static String shown(@NotNull final List<String> segments) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < segments.size(); index++) {
            if (index == MAX_SEGMENTS || result.length() > MAX_TEXT) {
                return result.append("...").toString();
            }
            result.append(index == 0 ? "" : ".").append(bounded(quoted(segments.get(index))));
        }
        return result.toString();
    }

    /**
     * Cuts one name without splitting a character.
     *
     * @param text the name
     * @return the name or its start
     */
    @NotNull
    private static String bounded(@NotNull final String text) {
        if (text.length() <= MAX_TEXT) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
        return text.substring(0, end) + "...";
    }

    /**
     * Writes a name the way a path spells it.
     *
     * @param name the name
     * @return the name, in quotes unless it is an identifier
     */
    @NotNull
    private static String quoted(@NotNull final String name) {
        final boolean plain = !name.isEmpty() && name.codePoints().noneMatch(Character::isISOControl)
                && name.codePoints().noneMatch(point -> point >= Character.MIN_SURROGATE
                && point <= Character.MAX_SURROGATE);
        return plain ? XiniPath.of(name).toString() : "\"" + name + "\"";
    }

    /**
     * Marks a path as bad, so that the type checker says nothing more about it.
     *
     * @param span span of the whole path
     */
    private void fail(@NotNull final Span span) {
        this.failed.add(span);
    }

    /**
     * Reports one finding; after {@link #MAX_REPORTS} of them, one report about the limit follows.
     *
     * @param span primary span
     * @param label text at the span, or {@code null}
     * @param repair help and change, or {@code null}
     * @param code the code
     * @param arguments arguments of the message
     */
    private void report(@NotNull final Span span, @Nullable final String label,
                        @Nullable final Repair repair, @NotNull final XiniScriptCodes code,
                        @NotNull final Arg... arguments) {
        if (this.quiet || this.reports > MAX_REPORTS) {
            return;
        }
        this.reports++;
        if (this.reports > MAX_REPORTS) {
            this.emit(XiniSyntaxCodes.LIMIT_EXCEEDED, span, null, null, Arg.code("file", "script"),
                    Arg.number("max", MAX_REPORTS), Arg.text("unit", "configuration path errors"));
            return;
        }
        this.emit(code, span, label, repair, arguments);
    }

    /**
     * Emits one diagnostic.
     *
     * @param code the code
     * @param span primary span
     * @param label text at the span, or {@code null}
     * @param repair help and change, or {@code null}
     * @param arguments arguments of the message
     */
    private void emit(@NotNull final CodeDeclaration code, @NotNull final Span span, @Nullable final String label,
                      @Nullable final Repair repair, @NotNull final Arg... arguments) {
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message(arguments)).primary(span, label);
        if (repair != null) {
            repair.addTo(builder);
        }
        this.diagnostics.emit(builder.build());
    }

    /**
     * Names what a statement does with a path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Use {
        /**
         * The path is read.
         */
        READ,
        /**
         * The path is assigned.
         */
        WRITE,
        /**
         * The path is read and assigned, as {@code +=} does.
         */
        UPDATE
    }

    /**
     * Classifies a link of a path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Form {
        /**
         * An identifier or a plain string.
         */
        NAME,
        /**
         * The name of a called method.
         */
        METHOD,
        /**
         * The word {@code super}.
         */
        SUPER,
        /**
         * The index of a tuple element.
         */
        INDEX,
        /**
         * A string with an interpolation or a bad escape.
         */
        NOT_PLAIN,
        /**
         * Nothing, which the parser reported.
         */
        MISSING
    }

    /**
     * Describes one name of a path.
     *
     * @param span span from the start of the path to this name
     * @param label span of the name alone
     * @param name decoded and normalised name, or {@code null} if the link is no segment
     * @param form what is written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Link(@NotNull Span span, @NotNull Span label, @Nullable String name, @NotNull Form form) {
    }
}
