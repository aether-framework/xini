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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldInitView;
import de.splatgames.aether.xini.syntax.view.script.expression.ForExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.FieldPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.StructExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.StructPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.TupleStructPatternView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Finds the name tokens of the paths in one script syntax tree.
 *
 * <p>Checked scripts and read sets carry the span of a whole path, such as {@code app.net::net(2)} or
 * {@code root.s.port}. This index finds the syntax node of exactly that span and takes the names from the node, so a
 * name is never confused with another part of the path that is spelled alike.
 *
 * <h2>Thread safety</h2>
 * An instance is immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PathNames {

    /**
     * Nodes between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The outermost path node of each span.
     */
    @NotNull
    private final Map<Span, SyntaxNode> nodes = new HashMap<>();

    /**
     * Indexes one tree.
     *
     * @param root the root of the script syntax tree, or {@code null} for a file without one
     * @param unit the source of the file; nodes of other sources are left out
     * @param cancellation the token polled while the tree is read
     * @throws NullPointerException if {@code unit} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    PathNames(@Nullable final SyntaxNode root, @NotNull final SourceId unit, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        if (root == null) {
            return;
        }
        int steps = 0;
        for (final SyntaxNode node : root.descendants()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == null || !isPath(kind)) {
                continue;
            }
            final Span span = node.span();
            if (!span.unit().equals(unit)) {
                continue;
            }
            this.nodes.putIfAbsent(span, node);
            if (kind == XiniKind.METHOD_CALL_EXPR) {
                final SyntaxToken name = new MethodCallExprView(node).nameToken();
                if (name != null) {
                    this.nodes.putIfAbsent(new Span(unit, span.start(), name.span().end()), node);
                }
            }
        }
    }

    /**
     * Returns whether a checked node or a read can carry the span of a node of this kind.
     *
     * @param kind the kind of the syntax node
     * @return {@code true} when the node is indexed
     */
    private static boolean isPath(@NotNull final XiniKind kind) {
        return switch (kind) {
            case NAME_EXPR, CALL_EXPR, STRUCT_EXPR, ANCHOR_EXPR, FIELD_EXPR, METHOD_CALL_EXPR, FIELD_INIT,
                    NAME_PATTERN, BINDING_PATTERN, STRUCT_PATTERN, TUPLE_STRUCT_PATTERN, ASSIGN_STMT, LET_STMT,
                    FOR_EXPR, CLOSURE_EXPR -> true;
            default -> false;
        };
    }

    /**
     * Returns the name that ends the path of an item, such as {@code net} of {@code app.net::net(2)}.
     *
     * @param span the span of the name, call, struct literal or pattern
     * @return the path with its last name, or {@code null} when the node names no item
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @Nullable
    ItemName item(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        if (node == null) {
            return null;
        }
        final XiniKind kind = XiniKind.of(node.kind());
        if (kind == null) {
            return null;
        }
        return switch (kind) {
            case NAME_EXPR -> item(new NameExprView(node));
            case CALL_EXPR -> {
                ExprView callee = new CallExprView(node).callee();
                while (callee instanceof final ParenExprView paren) {
                    callee = paren.inner();
                }
                yield callee instanceof final NameExprView name ? item(name) : null;
            }
            case STRUCT_EXPR -> item(new StructExprView(node).name());
            case NAME_PATTERN -> item(new NamePatternView(node));
            case BINDING_PATTERN -> {
                final SyntaxToken name = node.firstToken();
                yield name == null ? null : new ItemName(name, List.of(), false, null);
            }
            case STRUCT_PATTERN -> item(new StructPatternView(node).name());
            case TUPLE_STRUCT_PATTERN -> item(new TupleStructPatternView(node).name());
            case FIELD_INIT -> {
                final FieldInitView field = new FieldInitView(node);
                final SyntaxToken name = field.isShorthand() ? field.nameToken() : null;
                yield name == null ? null : new ItemName(name, List.of(), false, null);
            }
            default -> null;
        };
    }

    /**
     * Returns the name of the method that a call names, such as {@code len} of {@code text.len()}.
     *
     * @param span the span of the call
     * @return the name, or {@code null} when no method call has this span or its name is not written
     * @throws NullPointerException if {@code span} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    SyntaxToken method(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        if (node == null || !node.kind().equals(XiniKind.METHOD_CALL_EXPR.kind())) {
            return null;
        }
        final SyntaxToken name = new MethodCallExprView(node).nameToken();
        return name != null && name.kind().equals(XiniKind.IDENT.kind()) ? name : null;
    }

    /**
     * Returns the last name of a path in an expression.
     *
     * @param path the path, or {@code null} under recovery
     * @return the last name, or {@code null} when none is written
     */
    @Nullable
    private static ItemName item(@Nullable final NameExprView path) {
        return path == null ? null : item(path.names(), path.qualifier(), path.isQualified());
    }

    /**
     * Returns the last name of a path in a pattern.
     *
     * @param path the path, or {@code null} under recovery
     * @return the last name, or {@code null} when none is written
     */
    @Nullable
    private static ItemName item(@Nullable final NamePatternView path) {
        return path == null ? null : item(path.names(), path.qualifier(), path.isQualified());
    }

    /**
     * Returns the last of the names of a path.
     *
     * @param names the names after the module
     * @param module the parts of the module before the names
     * @param qualified whether a module or type stands before the names
     * @return the last name, or {@code null} when none is written
     */
    @Nullable
    private static ItemName item(@NotNull final List<SyntaxToken> names, @NotNull final List<SyntaxToken> module,
                                 final boolean qualified) {
        if (names.isEmpty() || !names.getLast().kind().equals(XiniKind.IDENT.kind())) {
            return null;
        }
        return new ItemName(names.getLast(), module, qualified || names.size() > 1,
                names.size() > 1 ? names.get(names.size() - 2) : null);
    }

    /**
     * Returns the names of a configuration path, such as {@code s} and {@code port} of {@code root.s.port}.
     *
     * @param span the span of the path from its start to its last name
     * @return the names the path writes; empty when no node has this span
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    KeyPath keyPath(@NotNull final Span span) {
        final Deque<SyntaxToken> names = new ArrayDeque<>();
        SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        boolean complete = true;
        while (node != null) {
            final XiniKind kind = XiniKind.of(node.kind());
            SyntaxToken name = null;
            ExprView next = null;
            if (kind == XiniKind.FIELD_EXPR) {
                final FieldExprView field = new FieldExprView(node);
                final boolean plain = field.form() == FieldExprView.Form.NAME
                        || field.form() == FieldExprView.Form.QUOTED;
                name = plain ? field.nameToken() : null;
                next = field.receiver();
            } else if (kind == XiniKind.METHOD_CALL_EXPR) {
                final MethodCallExprView call = new MethodCallExprView(node);
                name = call.nameToken();
                next = call.receiver();
            } else if (kind == XiniKind.PAREN_EXPR) {
                final ExprView inner = new ParenExprView(node).inner();
                node = inner == null ? null : inner.syntax();
                continue;
            } else if (kind == XiniKind.NAME_EXPR) {
                final NameExprView path = new NameExprView(node);
                if (path.isQualified() && path.names().size() == 1) {
                    final SyntaxToken first = path.names().getFirst();
                    if (complete && first.kind().equals(XiniKind.IDENT.kind())) {
                        names.addFirst(first);
                    }
                    return new KeyPath(List.copyOf(names), path.qualifier());
                }
                return new KeyPath(List.copyOf(names), List.of());
            }
            complete = complete && name != null && !name.kind().equals(XiniKind.SUPER.kind());
            if (complete) {
                names.addFirst(name);
            }
            node = next == null ? null : next.syntax();
        }
        return new KeyPath(List.copyOf(names), List.of());
    }

    /**
     * Returns the local that an assignment or an updating call starts with, such as {@code point} of
     * {@code point.x = 1}.
     *
     * @param span the span of the statement or call
     * @param wanted the name of the assigned local
     * @return the name token of the local, or {@code null} when the place does not start with it
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    SyntaxToken place(@NotNull final Span span, @NotNull final String wanted) {
        Objects.requireNonNull(wanted, "wanted");
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        if (node == null) {
            return null;
        }
        ExprView place = changed(node);
        while (place != null) {
            switch (place) {
                case final FieldExprView field -> place = field.receiver();
                case final IndexExprView index -> place = index.receiver();
                case final ParenExprView paren -> place = paren.inner();
                case final NameExprView name -> {
                    final List<SyntaxToken> names = name.names();
                    return !name.isQualified() && names.size() == 1
                            && ScriptIdentifiers.normalize(names.getFirst().text()).equals(wanted)
                            ? names.getFirst() : null;
                }
                default -> place = null;
            }
        }
        return null;
    }

    /**
     * Returns the name of the field that an access names, such as {@code x} of {@code zone.at.x}.
     *
     * @param span the span of the access
     * @return the name, or {@code null} when no access by a plain name has this span
     * @throws NullPointerException if {@code span} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    SyntaxToken field(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        return node == null || !node.kind().equals(XiniKind.FIELD_EXPR.kind()) ? null
                : plainName(new FieldExprView(node));
    }

    /**
     * Returns the names of the fields that a literal or pattern with named fields writes, in written order.
     *
     * @param span the span of the literal or pattern
     * @return the names; empty when no such node has this span
     * @throws NullPointerException if {@code span} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<Member> members(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        if (node == null) {
            return List.of();
        }
        final List<Member> members = new ArrayList<>();
        if (node.kind().equals(XiniKind.STRUCT_EXPR.kind())) {
            for (final FieldInitView field : new StructExprView(node).fields()) {
                member(members, field.nameToken(), field.isShorthand());
            }
        } else if (node.kind().equals(XiniKind.STRUCT_PATTERN.kind())) {
            for (final FieldPatternView field : new StructPatternView(node).fields()) {
                member(members, field.nameToken(), field.isShorthand());
            }
        }
        return List.copyOf(members);
    }

    /**
     * Adds the name of one field unless recovery left it out.
     *
     * @param members the names collected so far
     * @param name the name token, or {@code null} under recovery
     * @param shorthand whether the name also stands for the value
     * @since 0.2.0
     */
    private static void member(@NotNull final List<Member> members, @Nullable final SyntaxToken name,
                               final boolean shorthand) {
        if (name != null && name.kind().equals(XiniKind.IDENT.kind())) {
            members.add(new Member(name, shorthand));
        }
    }

    /**
     * Returns the links of the place that an assignment or an updating call changes, from the local outwards, such as
     * {@code at} and {@code x} of {@code zone.at.x = 1}.
     *
     * @param span the span of the statement or call
     * @return one entry for each field and index; {@code null} for an index and for a position in a tuple
     * @throws NullPointerException if {@code span} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    List<@Nullable SyntaxToken> links(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        final ArrayList<@Nullable SyntaxToken> links = new ArrayList<>();
        ExprView place = node == null ? null : changed(node);
        while (place != null) {
            switch (place) {
                case final FieldExprView field -> {
                    links.add(plainName(field));
                    place = field.receiver();
                }
                case final IndexExprView index -> {
                    links.add(null);
                    place = index.receiver();
                }
                case final ParenExprView paren -> place = paren.inner();
                default -> place = null;
            }
        }
        Collections.reverse(links);
        return links;
    }

    /**
     * Returns the place that a statement or call changes.
     *
     * @param node the assignment or method call
     * @return the place, or {@code null} for any other node and under recovery
     * @since 0.2.0
     */
    @Nullable
    private static ExprView changed(@NotNull final SyntaxNode node) {
        if (node.kind().equals(XiniKind.ASSIGN_STMT.kind())) {
            return new AssignStmtView(node).place();
        }
        return node.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()) ? new MethodCallExprView(node).receiver() : null;
    }

    /**
     * Returns the name of an access that names its field with an identifier.
     *
     * @param access the access
     * @return the name, or {@code null} for every other form
     * @since 0.2.0
     */
    @Nullable
    private static SyntaxToken plainName(@NotNull final FieldExprView access) {
        final SyntaxToken name = access.form() == FieldExprView.Form.NAME ? access.nameToken() : null;
        return name != null && name.kind().equals(XiniKind.IDENT.kind()) ? name : null;
    }

    /**
     * Returns the patterns that a {@code let}, a {@code for} loop or a closure binds, in written order.
     *
     * @param span the span of the statement, loop or closure
     * @return the patterns, {@code null} for a parameter without one; empty when no such node has this span
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    List<@Nullable PatternView> patterns(@NotNull final Span span) {
        final SyntaxNode node = this.nodes.get(Objects.requireNonNull(span, "span"));
        final List<@Nullable PatternView> patterns = new ArrayList<>();
        if (node == null) {
            return patterns;
        }
        if (node.kind().equals(XiniKind.LET_STMT.kind())) {
            patterns.add(new LetStmtView(node).pattern());
        } else if (node.kind().equals(XiniKind.FOR_EXPR.kind())) {
            patterns.add(new ForExprView(node).pattern());
        } else if (node.kind().equals(XiniKind.CLOSURE_EXPR.kind())) {
            for (final ClosureParamView parameter : new ClosureExprView(node).parameters()) {
                patterns.add(parameter.pattern());
            }
        }
        return patterns;
    }

    /**
     * The last name of an item's path.
     *
     * @param token the name token
     * @param module the parts of the module before {@code ::}; empty for a name of the own file
     * @param qualified whether a module or an owner stands before the name
     * @param owner the name directly before the last one when the path has more than one name after the module, such
     * as {@code Small} of {@code duration::Small::MAX}; {@code null} when the module part is all that stands before
     * the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ItemName(@NotNull SyntaxToken token, @NotNull @Unmodifiable List<SyntaxToken> module, boolean qualified,
                    @Nullable SyntaxToken owner) {
    }

    /**
     * The name of a field in a literal or pattern.
     *
     * @param token the name token
     * @param shorthand whether the name also stands for the value, as in {@code Point { x }}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Member(@NotNull SyntaxToken token, boolean shorthand) {
    }

    /**
     * The names of a configuration path.
     *
     * @param names the names in written order, aligned with the end of the path
     * @param module the parts of the module before {@code ::}; empty for a path of the own file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeyPath(@NotNull @Unmodifiable List<SyntaxToken> names, @NotNull @Unmodifiable List<SyntaxToken> module) {
    }
}
