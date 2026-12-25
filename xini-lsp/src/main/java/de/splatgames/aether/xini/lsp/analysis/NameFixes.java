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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.MistakeFixes.Proposal;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.FieldDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proposes declarations for names that do not exist.
 *
 * <p>The use of a name says what it can be: a value is a variable, a parameter, a constant, a key or a function, a
 * call is a function or a method, and a type is a struct, an enum, another name for a type or a quantity. The spelling
 * decides the order. Types come from the place and from the values beside the name; where neither tells one, the type
 * is {@code int}, and every value that nobody has written is {@code todo()}.
 *
 * <p>Proposals with the same title for the same name are alternatives, of which the first one that fits is offered.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameFixes {

    /**
     * What stands for a value that the user has yet to write.
     */
    private static final String TODO = ChangeProof.TODO;

    /**
     * The type of a value about which nothing is known.
     */
    private static final String ANY = "int";

    /**
     * A name in backquotes, as messages write it.
     */
    @NotNull
    private static final Pattern QUOTED = Pattern.compile("`([^`]+)`");

    /**
     * A name that a script can declare.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_]*");

    /**
     * A constant by convention.
     */
    @NotNull
    private static final Pattern CONSTANT = Pattern.compile("[A-Z][A-Z0-9_]*");

    /**
     * A function or a variable by convention.
     */
    @NotNull
    private static final Pattern LOCAL = Pattern.compile("[a-z][A-Za-z0-9_]*");

    /**
     * A type by convention, with a part of it.
     */
    @NotNull
    private static final Pattern PART = Pattern.compile("([A-Z][A-Za-z0-9_]*)\\s*::\\s*([\\p{L}_][\\p{L}\\p{N}_]*)");

    /**
     * A type parameter of other languages, which XINI does not have.
     */
    @NotNull
    private static final Pattern TYPE_PARAMETER = Pattern.compile("[A-Z][0-9]?");

    /**
     * A comment on a line of its own above a key.
     */
    @NotNull
    private static final Pattern COMMENT = Pattern.compile("[ \\t]*(?:;|//|#[ #])");

    /**
     * How the note about the word for no value of another language begins.
     */
    private static final String EMPTY = "the empty value is ";

    /**
     * The patterns that can bind a name.
     */
    @NotNull
    private static final Set<XiniKind> PATTERNS = Set.of(XiniKind.BINDING_PATTERN, XiniKind.NAME_PATTERN,
            XiniKind.FIELD_PATTERN);

    /**
     * What gives a local name to a value.
     */
    @NotNull
    private static final Set<XiniKind> LOCALS = Set.of(XiniKind.BINDING_PATTERN, XiniKind.NAME_PATTERN,
            XiniKind.FIELD_PATTERN, XiniKind.PARAM, XiniKind.CLOSURE_PARAM);

    /**
     * What a comment in a script begins with.
     */
    @NotNull
    private static final Pattern SCRIPT_COMMENT = Pattern.compile("//|/\\*");

    /**
     * A type for a value whose elements are used.
     */
    private static final String LIST = "List<" + ANY + ">";

    /**
     * The names in a type that are built into the language beside the types of values.
     */
    @NotNull
    private static final Set<String> BUILT_IN = Set.of("bool", "List", "Map", "Result", "Section", "Value", "fn",
            "never");

    /**
     * A name in a type.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * Makes the edits.
     */
    @NotNull
    private final MistakeFixes fixes;

    /**
     * The load that is asked for types.
     */
    @NotNull
    private final ChangeProof proof;

    /**
     * Creates the proposals of one request.
     *
     * @param fixes makes the edits
     * @param proof the load of the request
     * @throws NullPointerException if an argument is {@code null}
     */
    NameFixes(@NotNull final MistakeFixes fixes, @NotNull final ChangeProof proof) {
        this.fixes = Objects.requireNonNull(fixes, "fixes");
        this.proof = Objects.requireNonNull(proof, "proof");
    }

    /**
     * Proposes declarations for a name in an expression.
     *
     * @param name the name that does not exist
     * @param diagnostic the diagnostic about it
     * @return the proposals, the best one first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<@Nullable Proposal> of(@NotNull final SyntaxToken name, @NotNull final Diagnostic diagnostic) {
        final SyntaxNode use = name.parent();
        if (use == null || !NAME.matcher(name.text()).matches()) {
            return List.of();
        }
        return switch (String.valueOf(diagnostic.code())) {
            case "XINI2209" -> this.member(name, use, diagnostic);
            case "XINI2513" -> this.enumeration(name, use);
            default -> use.kind().equals(XiniKind.NAME_EXPR.kind()) && use.text().equals(name.text())
                    ? this.name(name, use, diagnostic) : List.of();
        };
    }

    /**
     * Declares a function that a call asks another module for, as that module has to write it.
     *
     * <p>The function is public, because a file outside the module calls it. Its parameters and its result have the
     * types that the call gives and needs here, as for a function of this file, as long as they are built into the
     * language: a type of the calling file may mean nothing in the module.
     *
     * @param name the name of the function after {@code ::}
     * @return the declaration, or {@code null} when the name is not called, there is no time to find the types or a
     *         type is not built in
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    String exported(@NotNull final SyntaxToken name) {
        final SyntaxNode use = name.parent();
        final SyntaxNode call = use == null ? null : use.parent();
        if (call == null || !NAME.matcher(name.text()).matches() || !use.kind().equals(XiniKind.NAME_EXPR.kind())
                || !call.kind().equals(XiniKind.CALL_EXPR.kind()) || !use.equals(call.firstChild())) {
            return null;
        }
        final String declared = this.function(name.text(), call, "", ANY, NameFixes::nameable);
        return declared == null ? null : "pub " + declared;
    }

    /**
     * Writes a type as another module can name it.
     *
     * <p>A type that the calling file declares or imports may mean nothing in the module, and no type takes every
     * value, so only types built into the language are kept.
     *
     * @param type the type as the calling file names it
     * @return the type, or {@code null} when it names a type that is not built in
     */
    @Nullable
    private static String nameable(@NotNull final String type) {
        if (type.contains("::") || type.indexOf('.') >= 0) {
            return null;
        }
        final Matcher word = WORD.matcher(type);
        while (word.find()) {
            if (!BUILT_IN.contains(word.group()) && !XiniType.builtInNames().contains(word.group())) {
                return null;
            }
        }
        return type;
    }

    /**
     * Proposes declarations for a type in a script.
     *
     * @param name the type that does not exist
     * @return the proposals, the best one first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<@Nullable Proposal> ofType(@NotNull final SyntaxToken name) {
        final String type = name.text();
        final String quoted = Pattern.quote(type);
        if (!NAME.matcher(type).matches() || this.isLeftOut(type)
                || TYPE_PARAMETER.matcher(type).matches() && this.proof.reports("XINI2108")
                || Pattern.compile("\\bunit\\s+" + quoted + "\\b").matcher(this.fixes.text()).find()) {
            // a type parameter or a unit in the wrong place, which another message explains
            return List.of();
        }
        final Matcher value = Pattern.compile("\\b" + quoted + "\\??\\s*=\\s*[-+]?\\d[\\d_.]*(\\p{L}*)")
                .matcher(this.fixes.text());
        final boolean isNumber = value.find();
        final List<@Nullable Proposal> proposals = new ArrayList<>();
        if (!isNumber && !this.proof.reports("XINI2211")) {
            proposals.add(this.fixes.item(name, title("struct", type), "struct " + type + " { }"));
            proposals.add(this.fixes.item(name, title("enum", type), "enum " + type + " { }"));
            proposals.add(this.fixes.item(name, title("type alias", type), "type " + type + " = " + ANY + ";"));
        }
        proposals.add(this.proof.guard().one(() -> this.quantity(name, isNumber && !value.group(1).isEmpty()
                ? value.group(1) : type.toLowerCase(Locale.ROOT))));
        return proposals;
    }

    /**
     * Proposes declarations for a name that stands alone or is called.
     *
     * @param name the name
     * @param use the expression of the name
     * @param diagnostic the diagnostic about it
     * @return the proposals, the best one first
     */
    @NotNull
    private List<@Nullable Proposal> name(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use,
                                          @NotNull final Diagnostic diagnostic) {
        if (diagnostic.notes().stream().anyMatch(note -> note.message().toPlainString().startsWith(EMPTY))) {
            // the word for no value of another language, which has a fix of its own
            return List.of();
        }
        final SyntaxNode parent = use.parent();
        final boolean isLeftOut = this.isLeftOut(name.text());
        if (parent != null && parent.kind().equals(XiniKind.CALL_EXPR.kind()) && use.equals(parent.firstChild())) {
            final String declared = isLeftOut ? null : this.function(name.text(), parent, "", ANY,
                    Function.identity());
            return declared == null ? List.of()
                    : Collections.singletonList(this.fixes.item(name, title("function", name.text()), declared));
        }
        if (parent != null && isTarget(use)) {
            return this.variables(name, use, null);
        }
        if (parent != null && parent.kind().equals(XiniKind.STRUCT_EXPR.kind())) {
            return isLeftOut ? List.of() : Collections.singletonList(this.struct(name, parent));
        }
        final String known = this.type(use);
        final String type = known == null ? ANY : known;
        final FixGuard guard = this.proof.guard();
        final List<@Nullable Proposal> variables = guard.all(() -> {
            final List<@Nullable Proposal> ended = new ArrayList<>();
            for (final Proposal variable : this.variables(name, use, known)) {
                ended.add(this.ended(use, variable));
            }
            return ended;
        });
        final Proposal parameter = guard.one(() -> this.ended(use, this.parameter(name, type)));
        final Proposal constant = isLeftOut ? null : guard.one(() -> this.ended(use, this.constant(name, type)));
        final List<@Nullable Proposal> proposals = new ArrayList<>();
        if (CONSTANT.matcher(name.text()).matches()) {
            proposals.add(constant);
            proposals.addAll(variables);
            proposals.add(parameter);
            return proposals;
        }
        proposals.addAll(variables);
        proposals.add(parameter);
        proposals.add(constant);
        proposals.add(guard.one(() -> this.key(name, type)));
        proposals.add(isLeftOut ? null : guard.one(() -> this.value(name, use, type)));
        return proposals;
    }

    /**
     * Declares the struct of a value, with the fields that the value gives.
     *
     * @param name the name of the struct
     * @param value the value
     * @return the proposal, or {@code null} for a value that takes fields from another one, for one with a comment and
     *         when there is no time to find the types of the fields
     */
    @Nullable
    private Proposal struct(@NotNull final SyntaxToken name, @NotNull final SyntaxNode value) {
        final List<SyntaxNode> fields = value.children().stream()
                .filter(child -> child.kind().equals(XiniKind.FIELD_INIT.kind())).toList();
        if (value.child(XiniKind.STRUCT_BASE.kind()) != null || SCRIPT_COMMENT.matcher(value.text()).find()
                || !fields.isEmpty() && !this.proof.time().allows(2)) {
            return null;
        }
        final List<String> types = this.types(value, fields.stream()
                .map(field -> field.children().isEmpty() ? field.range() : field.firstChild().range()).toList());
        final StringBuilder declared = new StringBuilder("struct " + name.text() + " {");
        for (int index = 0; index < fields.size(); index++) {
            declared.append(index == 0 ? " " : ", ")
                    .append(Objects.requireNonNull(fields.get(index).firstToken()).text())
                    .append(": ").append(types.get(index));
        }
        return this.fixes.item(name, title("struct", name.text()), declared.append(" }").toString());
    }

    /**
     * Finds the types that the parts of an expression have on their own, whatever the expression makes of them.
     *
     * @param whole the expression
     * @param parts the ranges of its parts in their order
     * @return a type for each part that a declaration can have; {@link #ANY} where nothing is known
     */
    @NotNull
    private List<String> types(@NotNull final SyntaxNode whole, @NotNull final List<TextRange> parts) {
        if (parts.isEmpty()) {
            return List.of();
        }
        final List<TextEdit> alone = new ArrayList<>();
        int end = whole.range().start();
        for (final TextRange part : parts) {
            alone.add(this.fixes.replace(TextRange.of(end, part.start()),
                    alone.isEmpty() ? "{ let _ = " : "; let _ = "));
            end = part.end();
        }
        alone.add(this.fixes.replace(TextRange.of(end, whole.range().end()), "; " + TODO + " }"));
        final List<@Nullable String> found = this.proof.types(alone, parts);
        final List<String> types = new ArrayList<>();
        for (int index = 0; index < parts.size(); index++) {
            final String type = found.get(index);
            types.add(isValue(type) ? type : open(this.fixes.text().substring(parts.get(index).start(),
                    parts.get(index).end())));
        }
        return types;
    }

    /**
     * Finds a type for a value that has none on its own.
     *
     * @param value the source of the value
     * @return an optional type for {@code None}, a list for one without elements, else {@link #ANY}
     */
    @NotNull
    private static String open(@NotNull final String value) {
        final String text = value.strip();
        return text.startsWith("[") ? "List<" + open(text.substring(1)) + ">"
                : text.startsWith("None") ? ANY + "?" : ANY;
    }

    /**
     * Ends a name that stands alone at the end of a function without a result, which would otherwise be the result.
     *
     * @param use the expression of the name
     * @param proposal the proposal, or {@code null}
     * @return the proposal with a semicolon behind the name where one is missing
     */
    @Nullable
    private Proposal ended(@NotNull final SyntaxNode use, @Nullable final Proposal proposal) {
        final SyntaxNode parent = use.parent();
        if (proposal == null || parent == null || !parent.kind().equals(XiniKind.BLOCK_EXPR.kind())
                || !this.isStatement(use)) {
            return proposal;
        }
        final List<TextEdit> edits = new ArrayList<>(proposal.edits());
        edits.add(this.fixes.insert(use.range().end(), ";"));
        return new Proposal(proposal.title(), edits, proposal.key());
    }

    /**
     * Declares a variable for all uses of a name in the function.
     *
     * <p>One that is only read stands in the innermost block that holds all uses. One that is written becomes a
     * {@code let} at its first value when every other use follows in the same block. Else it stands before the
     * outermost statement, so that a branch or a round of a loop writes to it and the code behind reads it.
     *
     * @param name the name
     * @param use one use
     * @param type the type that the place asks for, or {@code null} for any
     * @return the proposals, of which the first one that fits counts; none without a place for a statement
     */
    @NotNull
    private List<@Nullable Proposal> variables(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use,
                                               @Nullable final String type) {
        final List<SyntaxNode> bodies = bodies(use);
        if (bodies.isEmpty()) {
            return List.of();
        }
        final List<SyntaxNode> uses = this.uses(bodies.getLast(), use, name.text());
        final SyntaxNode first = uses.getFirst();
        final SyntaxNode shared = bodies.stream().filter(body -> uses.stream().allMatch(one -> isIn(one, body)))
                .findFirst().orElseGet(bodies::getLast);
        final String title = title("local variable", name.text());
        if (uses.stream().anyMatch(NameFixes::isTarget)) {
            final SyntaxNode assignment = Objects.requireNonNull(first.parent());
            final SyntaxToken operator = Objects.requireNonNull(first.lastToken()).nextToken();
            if (isTarget(first) && shared.equals(assignment.parent()) && operator != null
                    && operator.text().equals("=") && uses.stream().filter(one -> isIn(one, assignment)).count() == 1) {
                final int start = assignment.range().start();
                return List.of(new Proposal(title, List.of(this.fixes.insert(start, "let "))),
                        new Proposal(title, List.of(this.fixes.insert(start, "let mut "))));
            }
            String written = null;
            for (final SyntaxNode one : uses) {
                written = written != null ? written
                        : isTarget(one) ? this.assignedType(Objects.requireNonNull(one.parent())) : this.type(one);
            }
            return List.of(this.before(statement(bodies.getLast(), first), title,
                    "let mut " + name.text() + ": " + (written == null ? ANY : written) + " = " + TODO + ";"));
        }
        final SyntaxNode statement = statement(shared, first);
        final Proposal typed = this.before(statement, title,
                "let " + name.text() + ": " + (type == null ? ANY : type) + " = " + TODO + ";");
        final Proposal open = this.before(statement, title, "let " + name.text() + " = " + TODO + ";");
        final XiniKind parent = use.parent() == null ? null : XiniKind.of(use.parent().kind());
        // the statement works with every type, so the value decides
        final boolean isOpen = type == null && (parent == XiniKind.EXPR_STMT || parent == XiniKind.LET_STMT
                || parent == XiniKind.BLOCK_EXPR);
        return isOpen ? List.of(open, typed) : List.of(typed, open);
    }

    /**
     * Collects the blocks around an expression, up to the function or the value of the key.
     *
     * @param use the expression
     * @return the blocks, the innermost first
     */
    @NotNull
    private static List<SyntaxNode> bodies(@NotNull final SyntaxNode use) {
        final List<SyntaxNode> bodies = new ArrayList<>();
        for (SyntaxNode node = use.parent(); node != null && !node.kind().equals(XiniKind.FN_DECL.kind());
                node = node.parent()) {
            if (isBody(node)) {
                bodies.add(node);
            }
        }
        return bodies;
    }

    /**
     * Collects the uses of a name that a declaration in a block could serve.
     *
     * @param body the block
     * @param use one use in it
     * @param name the name
     * @return the uses that have no declaration yet, in the order of the text
     */
    @NotNull
    private List<SyntaxNode> uses(@NotNull final SyntaxNode body, @NotNull final SyntaxNode use,
                                  @NotNull final String name) {
        final List<SyntaxNode> uses = new ArrayList<>();
        for (final SyntaxNode node : body.descendants()) {
            if (node.kind().equals(XiniKind.NAME_EXPR.kind()) && node.text().strip().equals(name)
                    && (node.equals(use) || !isValue(this.proof.type(node.range())))) {
                uses.add(node);
            }
        }
        uses.sort(Comparator.comparingInt(node -> node.range().start()));
        return uses;
    }

    /**
     * Finds the statement of a block that holds an expression.
     *
     * @param body the block
     * @param use the expression, which stands in the block
     * @return the statement
     */
    @NotNull
    private static SyntaxNode statement(@NotNull final SyntaxNode body, @NotNull final SyntaxNode use) {
        SyntaxNode statement = use;
        while (!body.equals(statement.parent())) {
            statement = Objects.requireNonNull(statement.parent());
        }
        return statement;
    }

    /**
     * Reports whether a node stands in another one.
     *
     * @param node the node
     * @param outer the other one
     * @return whether its range is a part of the other range
     */
    private static boolean isIn(@NotNull final SyntaxNode node, @NotNull final SyntaxNode outer) {
        return outer.range().start() <= node.range().start() && node.range().end() <= outer.range().end();
    }

    /**
     * Adds a statement in front of another one, on a line of its own when that one begins its line. The comments
     * directly above the other statement stay with it.
     *
     * @param statement the other statement
     * @param title the title
     * @param added the source of the new statement
     * @return the proposal
     */
    @NotNull
    private Proposal before(@NotNull final SyntaxNode statement, @NotNull final String title,
                            @NotNull final String added) {
        final String text = this.fixes.text();
        final int start = statement.range().start();
        final String indentation = text.substring(this.fixes.lineStart(start), start);
        if (!indentation.isBlank()) {
            return new Proposal(title, List.of(this.fixes.insert(start, added + " ")));
        }
        final String end = TextFixes.terminatorAt(text, TextFixes.lineEnd(text, start));
        final SyntaxToken previous = Objects.requireNonNull(statement.firstToken()).previousToken();
        final int above = this.fixes.described(previous == null ? 0 : previous.range().end(), start);
        return new Proposal(title, List.of(above < 0 ? this.fixes.insert(start, added + end + indentation)
                : this.fixes.insert(above, indentation + added + end)));
    }

    /**
     * Declares a constant at the beginning of a script block.
     *
     * @param name the name
     * @param type the type
     * @return the proposal, or {@code null} without a place, and when a pattern binds the name, which would compare
     *         with the constant from then on
     */
    @Nullable
    private Proposal constant(@NotNull final SyntaxToken name, @NotNull final String type) {
        for (final SyntaxNode node : Objects.requireNonNull(this.fixes.root()).descendants()) {
            if (PATTERNS.contains(XiniKind.of(node.kind()))
                    && node.tokens().stream().anyMatch(token -> token.text().equals(name.text()))) {
                return null;
            }
        }
        final UseSite site = this.fixes.useSite();
        return site == null ? null : new Proposal(title("constant", name.text()), List.of(this.fixes.insert(
                site.offset(), site.before() + "const " + name.text() + ": " + type + " = " + TODO + ";"
                        + site.after())));
    }

    /**
     * Adds a parameter to the function around a name, and an argument to each of its calls.
     *
     * @param name the name
     * @param type the type
     * @return the proposal, or {@code null} without a function, for one that every file can call, and for one that is
     *         used in another way than by a call
     */
    @Nullable
    private Proposal parameter(@NotNull final SyntaxToken name, @NotNull final String type) {
        final SyntaxNode function = MistakeFixes.around(name, Set.of(XiniKind.FN_DECL, XiniKind.FN_ITEM));
        final SyntaxNode root = this.fixes.root();
        if (function == null || root == null) {
            return null;
        }
        final boolean isKey = function.kind().equals(XiniKind.FN_ITEM.kind());
        final SyntaxNode body = isKey ? function.child(XiniKind.SCRIPT_BODY.kind()) : function;
        final SyntaxNode list = body == null ? null : body.child(XiniKind.PARAM_LIST.kind());
        SyntaxToken called = function.firstToken();
        while (called != null && !called.text().equals("fn")) {
            if (called.text().equals("pub")) {
                return null;
            }
            called = called.nextToken();
        }
        called = called == null ? null : called.nextToken();
        if (called == null || list == null || name.range().start() < list.range().end()) {
            return null;
        }
        final List<TextEdit> edits = new ArrayList<>();
        edits.addAll(this.appended(list, name.text() + ": " + type));
        for (final SyntaxNode node : root.descendants()) {
            for (final SyntaxToken token : node.tokens()) {
                if (!token.text().equals(called.text()) || token.range().equals(called.range())) {
                    continue;
                }
                final SyntaxNode call = node.kind().equals(XiniKind.NAME_EXPR.kind()) ? node.parent() : node;
                final SyntaxNode arguments = call == null ? null : call.child(XiniKind.ARG_LIST.kind());
                final SyntaxToken next = token.nextToken();
                if (arguments == null || next == null || next.range().start() != arguments.range().start()) {
                    return null;
                }
                final boolean isInside = function.range().start() <= token.range().start()
                        && token.range().end() <= function.range().end();
                edits.addAll(this.appended(arguments, isInside ? name.text() : TODO));
            }
        }
        return new Proposal(title("parameter", name.text()), edits, isKey ? called.text() : null);
    }

    /**
     * Declares a key above the one that uses a name, and reads it there.
     *
     * @param name the name
     * @param type the type
     * @return the proposal, or {@code null} outside the value of a key
     */
    @Nullable
    private Proposal key(@NotNull final SyntaxToken name, @NotNull final String type) {
        final SyntaxNode entry = MistakeFixes.around(name, Set.of(XiniKind.ENTRY));
        if (entry == null) {
            return null;
        }
        final String text = this.fixes.text();
        final int line = this.fixes.lineStart(entry.range().start());
        final String indentation = text.substring(line, entry.range().start());
        final String secret = this.proof.isSecret(entry.range()) ? "secret " : "";
        return !indentation.isBlank() ? null : new Proposal(title("key", name.text()), List.of(
                this.fixes.insert(this.fixes.commented(line, COMMENT), indentation + secret + name.text() + ": " + type
                        + " = ${ " + TODO + " }" + TextFixes.terminatorAt(text, TextFixes.lineEnd(text, line))),
                this.fixes.insert(name.range().start(), "self.")), name.text());
    }

    /**
     * Declares a function that gives the value of a name, and calls it there.
     *
     * @param name the name
     * @param use the expression of the name
     * @param type the type
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    private Proposal value(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use,
                           @NotNull final String type) {
        final Proposal item = this.fixes.item(name, title("function", name.text()), "fn " + name.text() + "()"
                + (this.isStatement(use) ? " { " + TODO + "; }" : " -> " + type + " = " + TODO + ";"));
        if (item == null) {
            return null;
        }
        final List<TextEdit> edits = new ArrayList<>(item.edits());
        edits.add(this.fixes.insert(name.range().end(), "()"));
        return new Proposal(item.title(), edits);
    }

    /**
     * Writes a function for a call.
     *
     * @param name the name
     * @param call the call
     * @param self the first parameter for a method, else an empty text
     * @param result the type of the result when the place asks for none
     * @param named writes a found type as the file of the function can name it, or gives {@code null} when it cannot
     * @return the source of the function, or {@code null} when there is no time to find the types of the arguments or
     *         a type cannot be named
     */
    @Nullable
    private String function(@NotNull final String name, @NotNull final SyntaxNode call, @NotNull final String self,
                            @NotNull final String result,
                            @NotNull final Function<? super String, @Nullable String> named) {
        final SyntaxNode list = call.child(XiniKind.ARG_LIST.kind());
        final List<SyntaxNode> arguments = list == null ? List.of() : list.children();
        if (list == null || !arguments.isEmpty() && !this.proof.time().allows(2)) {
            return null;
        }
        final StringBuilder parameters = new StringBuilder(self);
        if (!arguments.isEmpty()) {
            final List<String> types = this.types(call, arguments.stream().map(SyntaxNode::range).toList());
            final Set<String> taken = new HashSet<>(Set.of(self.substring(0, Math.max(0, self.indexOf(':')))));
            for (int index = 0; index < arguments.size(); index++) {
                final String type = named.apply(types.get(index));
                if (type == null) {
                    return null;
                }
                parameters.append(parameters.isEmpty() ? "" : ", ").append(parameter(arguments.get(index), taken))
                        .append(": ").append(type);
            }
        }
        final String found = this.type(call);
        final String known = found == null ? null : named.apply(found);
        if (found != null && known == null) {
            return null;
        }
        return "fn " + name + "(" + parameters + ")" + (this.isStatement(call) ? " { " + TODO + "; }"
                : " -> " + (known != null ? known : isRead(call) ? "never" : result) + " = " + TODO + ";");
    }

    /**
     * Names a parameter after its argument.
     *
     * @param argument the argument
     * @param taken the names in use, which receives the new one
     * @return the name
     */
    @NotNull
    private static String parameter(@NotNull final SyntaxNode argument, @NotNull final Set<String> taken) {
        final XiniKind kind = XiniKind.of(argument.kind());
        final SyntaxToken last = argument.lastToken();
        final String name = last != null && (kind == XiniKind.NAME_EXPR || kind == XiniKind.FIELD_EXPR)
                && LOCAL.matcher(last.text()).matches() ? last.text() : "value";
        String free = name;
        for (int number = 2; !taken.add(free); number++) {
            free = name + number;
        }
        return free;
    }

    /**
     * Adds what a struct or an enum of this file lacks.
     *
     * @param name the name of the part
     * @param use the expression with the name
     * @param diagnostic the diagnostic, which names the type last
     * @return the proposal, or none for a type of another file
     */
    @NotNull
    private List<@Nullable Proposal> member(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use,
                                            @NotNull final Diagnostic diagnostic) {
        final Matcher quoted = QUOTED.matcher(diagnostic.message().toPlainString());
        String owner = "";
        while (quoted.find()) {
            owner = quoted.group(1);
        }
        final SyntaxNode type = this.declaration(owner);
        if (type == null) {
            return use.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()) ? this.beside(name, use, owner) : List.of();
        }
        final String place = "' in '" + MistakeFixes.shown(owner) + "'";
        final String shown = MistakeFixes.shown(name.text());
        final SyntaxNode call = use.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()) ? use : use.parent();
        final boolean isStatic = use.kind().equals(XiniKind.NAME_EXPR.kind())
                || use.kind().equals(XiniKind.NAME_PATTERN.kind());
        if (call != null && (!isStatic && call.equals(use)
                || isStatic && call.kind().equals(XiniKind.CALL_EXPR.kind()) && use.equals(call.firstChild()))) {
            final String declared = this.function(name.text(), call, isStatic ? "" : "self", isStatic ? owner : ANY,
                    Function.identity());
            return declared == null ? List.of()
                    : List.of(this.method(owner, type, "Create " + (isStatic ? "function" : "method") + " '" + shown
                    + place, declared));
        }
        if (isStatic && type.kind().equals(XiniKind.ENUM_DECL.kind())) {
            return Collections.singletonList(
                    this.variant(type, "Create variant '" + shown + place, name.text(), owner));
        }
        if (!use.kind().equals(XiniKind.FIELD_EXPR.kind()) || !type.kind().equals(XiniKind.STRUCT_DECL.kind())) {
            return List.of();
        }
        final String known = isTarget(use) ? this.assignedType(Objects.requireNonNull(use.parent())) : this.type(use);
        final List<TextEdit> edits = new ArrayList<>();
        edits.addAll(this.part(type, XiniKind.FIELD_DECL, name.text() + ": " + (known == null ? ANY : known)));
        for (final SyntaxNode node : Objects.requireNonNull(this.fixes.root()).descendants()) {
            final SyntaxNode made = node.kind().equals(XiniKind.STRUCT_EXPR.kind()) ? node.firstChild() : null;
            if (made != null && made.text().strip().equals(owner)) {
                edits.addAll(this.part(node, XiniKind.FIELD_INIT, name.text() + ": " + TODO));
            }
            final SyntaxNode taken = node.kind().equals(XiniKind.STRUCT_PATTERN.kind()) ? node.firstChild() : null;
            if (taken != null && taken.text().strip().equals(owner)
                    && !Objects.requireNonNull(Objects.requireNonNull(node.lastToken()).previousToken()).text()
                    .equals("..")) {
                edits.addAll(this.part(node, XiniKind.FIELD_PATTERN, name.text() + ": _"));
            }
        }
        return List.of(new Proposal("Create field '" + shown + place, edits, owner));
    }

    /**
     * Adds a variant to an enum, and an arm to every {@code match} that lacks one then.
     *
     * @param type the declaration of the enum
     * @param title the title without the arms
     * @param variant the name of the variant
     * @param owner the name of the enum
     * @return the proposal, or {@code null} while the arms are not known
     */
    @Nullable
    private Proposal variant(@NotNull final SyntaxNode type, @NotNull final String title, @NotNull final String variant,
                             @NotNull final String owner) {
        final List<TextEdit> edits = new ArrayList<>(this.part(type, XiniKind.VARIANT, variant));
        boolean hasMatch = false;
        for (final SyntaxNode node : Objects.requireNonNull(this.fixes.root()).descendants()) {
            hasMatch |= node.kind().equals(XiniKind.MATCH_EXPR.kind());
        }
        final List<TextEdit> arms = hasMatch ? this.proof.arms(edits) : List.of();
        if (arms == null) {
            return null;
        }
        edits.addAll(arms);
        return new Proposal(arms.isEmpty() ? title : title + " and the missing arms", edits, owner);
    }

    /**
     * Proposes a struct value where {@code new} is called like a function of a type.
     *
     * @param word the word {@code new}
     * @return the proposal, or none for a type of another file and for the word in another place
     */
    @NotNull
    List<@Nullable Proposal> construction(@NotNull final SyntaxToken word) {
        final SyntaxNode error = word.parent();
        final SyntaxNode path = error == null ? null : error.parent();
        final SyntaxNode call = path == null ? null : path.parent();
        final String behind = "::" + word.text();
        if (call == null || !call.kind().equals(XiniKind.CALL_EXPR.kind()) || !path.equals(call.firstChild())
                || !path.text().endsWith(behind)) {
            return List.of();
        }
        final String owner = path.text().substring(0, path.text().length() - behind.length()).strip();
        final SyntaxNode type = this.declaration(owner);
        return type == null ? List.of() : this.literal(owner, type, call);
    }

    /**
     * Writes a struct value for a call of {@code new}, which no function can be called.
     *
     * @param owner the name of the struct
     * @param type its declaration
     * @param call the call
     * @return the proposal with the arguments in the order of the fields, or none when there are more arguments than
     *         fields, for an enum and for a call with a comment
     */
    @NotNull
    private List<@Nullable Proposal> literal(@NotNull final String owner, @NotNull final SyntaxNode type,
                                             @NotNull final SyntaxNode call) {
        final SyntaxNode list = call.child(XiniKind.ARG_LIST.kind());
        final List<SyntaxNode> arguments = list == null ? List.of() : list.children();
        final List<String> fields = new ArrayList<>();
        for (final SyntaxNode child : type.children()) {
            final SyntaxToken field = child.kind().equals(XiniKind.FIELD_DECL.kind())
                    ? new FieldDeclView(child).nameToken() : null;
            if (field != null) {
                fields.add(field.text() + ": " + (fields.size() < arguments.size()
                        ? arguments.get(fields.size()).text().strip() : TODO));
            }
        }
        if (!type.kind().equals(XiniKind.STRUCT_DECL.kind()) || arguments.size() > fields.size()
                || SCRIPT_COMMENT.matcher(call.text()).find()) {
            return List.of();
        }
        final String value = owner + (fields.isEmpty() ? " { }" : " { " + String.join(", ", fields) + " }");
        return List.of(new Proposal("Change to '" + MistakeFixes.shown(value) + "'",
                List.of(this.fixes.replace(call.range(), value))));
    }

    /**
     * Declares a function for a method of a type that is not declared in this file, which can have no method here. The
     * function gets the value before the dot as its first argument.
     *
     * @param name the name of the method
     * @param call the call
     * @param type the type of the value before the dot
     * @return the proposal, or none when no declaration can name that type, and when a local value has the name, which
     *         the call would mean then
     */
    @NotNull
    private List<@Nullable Proposal> beside(@NotNull final SyntaxToken name, @NotNull final SyntaxNode call,
                                            @NotNull final String type) {
        final SyntaxNode receiver = Objects.requireNonNull(call.firstChild());
        final SyntaxNode list = call.child(XiniKind.ARG_LIST.kind());
        final String declared = !isValue(type) || list == null || this.isLeftOut(name.text()) || isLocal(name) ? null
                : this.function(name.text(), call, parameter(receiver, new HashSet<>()) + ": " + type, ANY,
                        Function.identity());
        final Proposal item = declared == null ? null
                : this.fixes.item(name, title("function", name.text()), declared);
        if (item == null) {
            return List.of();
        }
        final List<TextEdit> edits = new ArrayList<>(item.edits());
        // a value in parentheses brings the ones of the call along
        final boolean isEnclosed = receiver.kind().equals(XiniKind.PAREN_EXPR.kind());
        edits.add(this.fixes.insert(receiver.range().start(), name.text() + (isEnclosed ? "" : "(")));
        edits.add(this.fixes.replace(
                TextRange.of(receiver.range().end() - (isEnclosed ? 1 : 0), list.range().start() + 1),
                list.children().isEmpty() ? "" : ", "));
        return List.of(new Proposal(item.title(), edits));
    }

    /**
     * Reports whether a local value or a parameter has the name of a called method.
     *
     * @param name the name of the method
     * @return whether the function or the key around the call gives that name to a value, visible at the call or not
     */
    private static boolean isLocal(@NotNull final SyntaxToken name) {
        final SyntaxNode around = MistakeFixes.around(name,
                Set.of(XiniKind.FN_DECL, XiniKind.FN_ITEM, XiniKind.ENTRY));
        if (around == null) {
            return false;
        }
        for (final SyntaxNode node : around.descendants()) {
            if (LOCALS.contains(XiniKind.of(node.kind()))
                    && node.tokens().stream().anyMatch(token -> token.text().equals(name.text()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a function to what a type can do.
     *
     * @param owner the name of the type
     * @param type the declaration of the type
     * @param title the title
     * @param declared the source of the function
     * @return the proposal
     */
    @NotNull
    private Proposal method(@NotNull final String owner, @NotNull final SyntaxNode type, @NotNull final String title,
                            @NotNull final String declared) {
        final Pattern head = Pattern.compile("impl\\s+" + Pattern.quote(owner) + "\\s*\\{");
        SyntaxNode last = null;
        for (final SyntaxNode node : Objects.requireNonNull(this.fixes.root()).descendants()) {
            if (node.kind().equals(XiniKind.IMPL_DECL.kind()) && head.matcher(node.text()).lookingAt()) {
                for (final SyntaxNode function : node.children()) {
                    last = function.kind().equals(XiniKind.FN_DECL.kind()) ? function : last;
                }
            }
        }
        return last == null ? this.fixes.behind(type, title, "impl " + owner + " { " + declared + " }")
                : this.fixes.behind(last, title, declared);
    }

    /**
     * Declares an enum for a variant of a type that does not exist.
     *
     * @param name the name of the type
     * @param use the expression with both names
     * @return the proposal, or none for the name of a module and for a call
     */
    @NotNull
    private List<@Nullable Proposal> enumeration(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use) {
        final Matcher part = PART.matcher(use.text());
        final SyntaxNode parent = use.parent();
        if (!use.kind().equals(XiniKind.NAME_EXPR.kind()) || !part.matches() || this.isLeftOut(name.text())
                || parent != null && parent.kind().equals(XiniKind.CALL_EXPR.kind())
                && use.equals(parent.firstChild())) {
            return List.of();
        }
        return Collections.singletonList(this.fixes.item(name, title("enum", part.group(1)) + " with '"
                + MistakeFixes.shown(part.group(2)) + "'", "enum " + part.group(1) + " { " + part.group(2) + " }"));
    }

    /**
     * Declares a quantity in front of the script block that names it.
     *
     * @param name the name of the quantity
     * @param unit the name of its unit
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    private Proposal quantity(@NotNull final SyntaxToken name, @NotNull final String unit) {
        final SyntaxNode block = MistakeFixes.around(name, Set.of(XiniKind.SCRIPT_BLOCK));
        if (block == null) {
            return null;
        }
        final String text = this.fixes.text();
        // a unit stands above the first section
        int start = block.range().start();
        for (final SyntaxNode node : Objects.requireNonNull(this.fixes.root()).descendants()) {
            start = node.kind().equals(XiniKind.SECTION.kind()) ? Math.min(start, node.range().start()) : start;
        }
        final int line = this.fixes.lineStart(start);
        final String end = TextFixes.terminatorAt(text, TextFixes.lineEnd(text, line));
        return !text.substring(line, start).isBlank() ? null
                : new Proposal(title("quantity type", name.text()), List.of(this.fixes.insert(
                this.fixes.commented(line, COMMENT), "unit " + name.text() + " { " + unit + " = 1 }" + end + end)));
    }

    /**
     * Finds the declaration of a struct or an enum.
     *
     * @param type its name
     * @return the declaration, or {@code null} when this file has none
     */
    @Nullable
    private SyntaxNode declaration(@NotNull final String type) {
        final SyntaxNode root = this.fixes.root();
        for (final SyntaxNode node : root == null ? List.<SyntaxNode>of() : root.descendants()) {
            if (node.kind().equals(XiniKind.STRUCT_DECL.kind()) || node.kind().equals(XiniKind.ENUM_DECL.kind())) {
                SyntaxToken word = node.firstToken();
                while (word != null && !word.text().equals("struct") && !word.text().equals("enum")) {
                    word = word.nextToken();
                }
                final SyntaxToken name = word == null ? null : word.nextToken();
                if (name != null && name.text().equals(type)) {
                    return node;
                }
            }
        }
        return null;
    }

    /**
     * Adds a part between the braces of a type or a value, behind the comment of the last one.
     *
     * @param owner the type or the value
     * @param kind the kind of the parts
     * @param part the source of the new part
     * @return the edits
     */
    @NotNull
    private List<TextEdit> part(@NotNull final SyntaxNode owner, @NotNull final XiniKind kind,
                                @NotNull final String part) {
        SyntaxNode last = null;
        for (final SyntaxNode child : owner.children()) {
            last = child.kind().equals(kind.kind()) ? child : last;
        }
        final String text = this.fixes.text();
        final int open = text.indexOf('{', owner.range().start()) + 1;
        final List<TextEdit> commented = this.fixes.behindComment(last == null ? null : last.range(), open, part);
        if (!commented.isEmpty()) {
            return commented;
        }
        if (last == null) {
            return List.of(this.fixes.insert(open, " " + part + (text.startsWith("}", open) ? " " : "")));
        }
        final int start = last.range().start();
        final String indentation = text.substring(this.fixes.lineStart(start), start);
        return List.of(this.fixes.insert(last.range().end(), "," + (indentation.isBlank()
                ? TextFixes.terminatorAt(text, TextFixes.lineEnd(text, start)) + indentation : " ") + part));
    }

    /**
     * Adds an element at the end of a list in parentheses, behind the comment of the last one.
     *
     * @param list the list
     * @param element the source of the element
     * @return the edits
     */
    @NotNull
    private List<TextEdit> appended(@NotNull final SyntaxNode list, @NotNull final String element) {
        final SyntaxToken close = Objects.requireNonNull(list.lastToken());
        final SyntaxToken previous = Objects.requireNonNull(close.previousToken());
        final boolean isFirst = previous.text().equals("(");
        final boolean isEnded = previous.text().equals(",");
        final List<TextEdit> commented = this.fixes.behindComment(
                isFirst || list.children().isEmpty() ? null : list.children().getLast().range(),
                previous.range().end(), element);
        return !commented.isEmpty() ? commented : List.of(this.fixes.insert(previous.range().end(),
                isFirst ? element : isEnded ? " " + element : ", " + element));
    }

    /**
     * Finds the type that a name or call must have.
     *
     * @param use the expression
     * @return the type that its place or the other side of its operator has, or {@code null} when any fits
     */
    @Nullable
    private String type(@NotNull final SyntaxNode use) {
        final String expected = this.fixes.expected(use.range().start());
        if (isValue(expected)) {
            return expected;
        }
        final SyntaxNode parent = use.parent();
        if (parent != null && parent.kind().equals(XiniKind.BINARY_EXPR.kind())) {
            for (final SyntaxNode side : parent.children()) {
                final String type = side.equals(use) ? null : this.written(side);
                if (type != null) {
                    return type;
                }
            }
        }
        return parent == null ? null : this.needed(use, parent);
    }

    /**
     * Finds a type that has what is done with a value.
     *
     * @param use the expression with the value
     * @param parent what holds the expression
     * @return a type that fits, of which there may be others, or {@code null} when nothing is known
     */
    @Nullable
    private String needed(@NotNull final SyntaxNode use, @NotNull final SyntaxNode parent) {
        if (parent.kind().equals(XiniKind.PREFIX_EXPR.kind())) {
            return parent.text().startsWith("!") ? "bool" : null;
        }
        if (parent.kind().equals(XiniKind.FOR_EXPR.kind())) {
            return LIST;
        }
        if (!use.equals(parent.firstChild())) {
            return null;
        }
        if (parent.kind().equals(XiniKind.INDEX_EXPR.kind())) {
            final String element = this.type(parent);
            final String value = element == null ? ANY : element;
            // a key that a map does not have gives no value
            return !"string".equals(this.written(parent.children().getLast())) ? "List<" + value + ">"
                    : "Map<string, " + (value.endsWith("?") ? value.substring(0, value.length() - 1) : value) + ">";
        }
        final SyntaxToken dot = isRead(use) ? Objects.requireNonNull(use.lastToken()).nextToken() : null;
        final SyntaxToken member = dot == null ? null : dot.nextToken();
        return member == null ? null
                : MemberTypes.find(Objects.requireNonNull(this.fixes.root()), member.text(),
                parent.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()));
    }

    /**
     * Finds the type of the value that an assignment writes.
     *
     * @param assignment the assignment
     * @return the type, or {@code null} when it is unknown
     */
    @Nullable
    private String assignedType(@NotNull final SyntaxNode assignment) {
        return this.written(assignment.children().getLast());
    }

    /**
     * Finds the type of an expression, also of a literal beside a mistake, which the check gives no type.
     *
     * @param expression the expression
     * @return the type, or {@code null} when it is unknown
     */
    @Nullable
    private String written(@NotNull final SyntaxNode expression) {
        final String type = this.proof.type(expression.range());
        if (isValue(type)) {
            return type;
        }
        final String text = expression.text().strip();
        return text.startsWith("\"") ? "string" : text.equals("true") || text.equals("false") ? "bool"
                : text.matches("\\d[\\d_]*") ? "int" : text.matches("\\d[\\d_]*\\.\\d+") ? "double" : null;
    }

    /**
     * Reports whether nothing reads the value of an expression.
     *
     * @param use the expression
     * @return whether it stands alone, or as the last one in a function without a result
     */
    private boolean isStatement(@NotNull final SyntaxNode use) {
        final SyntaxNode parent = use.parent();
        return parent != null && parent.kind().equals(XiniKind.EXPR_STMT.kind())
                || "()".equals(this.fixes.expected(use.range().start()));
    }

    /**
     * Reports whether a field or a method of a value is read.
     *
     * @param use the expression with the value
     * @return whether a name follows behind a dot
     */
    private static boolean isRead(@NotNull final SyntaxNode use) {
        final SyntaxNode parent = use.parent();
        return parent != null && use.equals(parent.firstChild()) && (parent.kind().equals(XiniKind.FIELD_EXPR.kind())
                || parent.kind().equals(XiniKind.METHOD_CALL_EXPR.kind()));
    }

    /**
     * Reports whether a type is one that a declaration can have.
     *
     * @param type the type, or {@code null}
     * @return whether it has values and is known in all its parts
     */
    static boolean isValue(@Nullable final String type) {
        return type != null && !type.equals("()") && !type.equals("never") && type.indexOf('{') < 0;
    }

    /**
     * Reports whether an expression is what an assignment writes to.
     *
     * @param use the expression
     * @return whether it stands on the left side
     */
    private static boolean isTarget(@NotNull final SyntaxNode use) {
        final SyntaxNode parent = use.parent();
        return parent != null && parent.kind().equals(XiniKind.ASSIGN_STMT.kind()) && use.equals(parent.firstChild());
    }

    /**
     * Reports whether a node has statements.
     *
     * @param node the node
     * @return whether it is a block or the value of a key
     */
    private static boolean isBody(@NotNull final SyntaxNode node) {
        final SyntaxNode parent = node.parent();
        return node.kind().equals(XiniKind.BLOCK_EXPR.kind()) || node.kind().equals(XiniKind.SCRIPT_BODY.kind())
                && parent != null && parent.kind().equals(XiniKind.COMPUTED_VALUE.kind());
    }

    /**
     * Reports whether a branch that the preprocessor leaves out declares a name.
     *
     * @param name the name
     * @return whether a second declaration would stand beside that one
     */
    private boolean isLeftOut(@NotNull final String name) {
        return this.proof.isInactive(Pattern.compile("\\b(?:fn|const|struct|enum|type|unit)\\s+" + Pattern.quote(name)
                + "(?![\\p{L}\\p{N}_])"));
    }

    /**
     * Writes a title.
     *
     * @param kind what is created
     * @param name its name
     * @return the title
     */
    @NotNull
    private static String title(@NotNull final String kind, @NotNull final String name) {
        return "Create " + kind + " '" + MistakeFixes.shown(name) + "'";
    }
}
