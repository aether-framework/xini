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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proposes changes for mistakes whose diagnostics carry none.
 *
 * <p>A proposal follows from the diagnostic and from the syntax around it. Whether it repairs the mistake and breaks
 * nothing is for {@link ChangeProof} to find out; until then nobody may offer it. Where a new declaration needs a type
 * that nothing tells, there is no proposal.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MistakeFixes {

    /**
     * Codes of the mistakes that have proposals.
     */
    @NotNull
    static final Set<String> CODES = Set.of("XINI1013", "XINI1100", "XINI1102", "XINI1201", "XINI1312", "XINI2117",
            "XINI2201", "XINI2202", "XINI2211", "XINI2301", "XINI2305", "XINI2402");

    /**
     * Largest number of missing arguments that are added.
     */
    private static final int MAX_ADDED = 4;

    /**
     * What stands for a value that the user has yet to write.
     */
    private static final String TODO = "todo()";

    /**
     * A name in backquotes, as messages write it.
     */
    @NotNull
    private static final Pattern QUOTED = Pattern.compile("`([^`]+)`");

    /**
     * A name that may stand alone or behind sections.
     */
    @NotNull
    private static final Pattern PATH = Pattern.compile("[\\p{L}_][\\p{L}\\p{N}_-]*(\\.[\\p{L}_][\\p{L}\\p{N}_-]*)*");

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
     * A type or a variant by convention.
     */
    @NotNull
    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Za-z0-9_]*");

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The load that is asked for types.
     */
    @NotNull
    private final ChangeProof proof;

    /**
     * The text of the editor.
     */
    @NotNull
    private final String text;

    /**
     * The file.
     */
    @NotNull
    private final FileKey file;

    /**
     * The syntax of the file, with its scripts if they run, or {@code null} for a file that could not be loaded.
     */
    @Nullable
    private final SyntaxNode root;

    /**
     * Where a {@code use} would go, or {@code null} without a place.
     */
    @Nullable
    private final UseSite useSite;

    /**
     * Reads the file.
     *
     * @param context the context of the request
     * @param proof the load of the request, which holds the text of the editor still
     * @throws NullPointerException if {@code context} or {@code proof} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    MistakeFixes(@NotNull final FeatureContext context, @NotNull final ChangeProof proof) {
        this.context = Objects.requireNonNull(context, "context");
        this.proof = Objects.requireNonNull(proof, "proof");
        this.text = context.text().asString();
        final XiniEditorLoad load = proof.load();
        this.file = load.rootFile();
        final XiniDocument document = load.isLoaded() ? load.graph().root() : null;
        final SyntaxTree scripts = document == null ? null
                : load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, this.file).tree();
        // a file that runs no scripts has no second tree
        this.root = document == null ? null : (scripts == null ? document.syntax() : scripts).root();
        final List<UseSite> sites = this.root == null ? List.of()
                : load.evaluator().get(XiniScriptQueries.USE_SITE, this.file);
        this.useSite = sites.isEmpty() ? null : sites.getFirst();
    }

    /**
     * Proposes changes for one mistake.
     *
     * @param diagnostic the diagnostic, which stands in the file of the request
     * @return the proposals, the best one first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<Proposal> of(@NotNull final Diagnostic diagnostic) {
        final Span span = diagnostic.anchorSpan();
        if (this.root == null || span == null || !span.unit().equals(this.context.unit().id())
                || span.end() > this.text.length() || !this.root.fullRange().contains(span.start())) {
            return List.of();
        }
        final SyntaxToken token = this.root.tokenAtOffset(span.start()).preferRight();
        if (token == null || token.parent() == null) {
            return List.of();
        }
        final Proposal proposal = switch (String.valueOf(diagnostic.code())) {
            case "XINI1013", "XINI1201" -> this.secondKey(token);
            case "XINI1100", "XINI2202" -> this.type(token);
            case "XINI1102", "XINI2301" -> this.declaredType(token, span, diagnostic);
            case "XINI1312" -> this.successor(span, diagnostic);
            case "XINI2117" -> this.unitDeclaration(token);
            case "XINI2201" -> this.name(token);
            case "XINI2211" -> this.unit(span, diagnostic);
            case "XINI2305" -> this.arguments(token, span, diagnostic);
            case "XINI2402" -> this.arm(token, span);
            default -> null;
        };
        return proposal == null || proposal.edits().isEmpty() ? List.of() : List.of(proposal);
    }

    /**
     * Removes a key that the file has already.
     *
     * @param key the first token of the second key
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal secondKey(@NotNull final SyntaxToken key) {
        final SyntaxNode entry = around(key, Set.of(XiniKind.ENTRY, XiniKind.FN_ITEM, XiniKind.MAP_ENTRY,
                XiniKind.MAP_ENTRY_EXPR));
        if (entry == null) {
            return null;
        }
        final XiniKind kind = XiniKind.of(entry.kind());
        return new Proposal("Remove the second `" + shown(key.text()) + "`",
                kind == XiniKind.ENTRY || kind == XiniKind.FN_ITEM ? this.removal(entry.range()) : this.element(entry),
                key.text());
    }

    /**
     * Declares a type that does not exist: a struct in a script, an enum for a key with a word as its value.
     *
     * @param name the first token of the type
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal type(@NotNull final SyntaxToken name) {
        final String type = name.text();
        if (!TYPE.matcher(type).matches()) {
            return null;
        }
        final SyntaxNode annotation = around(name, Set.of(XiniKind.TYPE_ANNOTATION));
        if (annotation == null) {
            // a unit at a wrong place moves, and a struct would then be in its way
            return Pattern.compile("\\bunit\\s+" + Pattern.quote(type) + "\\b").matcher(this.text).find() ? null
                    : this.item(name, "Create the struct `" + shown(type) + "`", "struct " + type + " { }");
        }
        final SyntaxNode entry = annotation.parent();
        final SyntaxNode value = entry == null ? null : entry.child(XiniKind.PLAIN_VALUE.kind());
        final String variant = value == null ? "" : value.text().strip();
        final Proposal created = !annotation.text().replaceAll("[\\s:]", "").equals(type)
                || !TYPE.matcher(variant).matches() ? null
                : this.item(name, "Create the enum `" + shown(type) + "` with `" + shown(variant) + "`",
                "enum " + type + " { " + variant + " }");
        return created == null ? null : new Proposal(created.title(), created.edits(), key(entry));
    }

    /**
     * Gives a declaration the type of its value.
     *
     * @param value the first token of the value
     * @param span the span of the value
     * @param diagnostic the diagnostic, which names both types
     * @return the proposal, or {@code null} when the value has no declaration of its own
     */
    @Nullable
    private Proposal declaredType(@NotNull final SyntaxToken value, @NotNull final Span span,
                                  @NotNull final Diagnostic diagnostic) {
        final SyntaxNode declaration = around(value, Set.of(XiniKind.LET_STMT, XiniKind.CONST_DECL, XiniKind.FN_DECL,
                XiniKind.CLOSURE_EXPR, XiniKind.ENTRY));
        final String kind = argument(diagnostic, "kind");
        final String expected = argument(diagnostic, kind == null ? "expected" : "type");
        final String found = kind == null ? argument(diagnostic, "found") : typeOf(kind);
        if (declaration == null || expected == null || found == null) {
            return null;
        }
        final SyntaxNode annotation = declaration.child(XiniKind.TYPE_ANNOTATION.kind());
        for (final SyntaxNode child : (annotation == null ? declaration : annotation).children()) {
            if (child.range().end() <= span.start() && child.text().strip().equals(expected)) {
                return new Proposal("Change the type to `" + shown(found) + "`",
                        List.of(this.replace(child.range(), found)), annotation == null ? null : key(declaration));
            }
        }
        return null;
    }

    /**
     * Finds the type for what the message about a key calls its value.
     *
     * @param kind the word of the message
     * @return the type, or {@code null} for a value that needs more than one word
     */
    @Nullable
    private static String typeOf(@NotNull final String kind) {
        return switch (kind) {
            case "text", "string" -> "string";
            case "integer" -> "int";
            case "real" -> "double";
            case "boolean" -> "boolean";
            default -> null;
        };
    }

    /**
     * Reads the name of a key.
     *
     * @param entry the key with its value
     * @return its path, or {@code null} without one
     */
    @Nullable
    private static String key(@NotNull final SyntaxNode entry) {
        final SyntaxNode path = entry.child(XiniKind.KEY_PATH.kind());
        return path == null ? null : path.text().strip();
    }

    /**
     * Uses the key that the text of a deprecation names.
     *
     * @param span the span of the old key
     * @param diagnostic the diagnostic with the text
     * @return the proposal, or {@code null} when the text does not name exactly one key
     */
    @Nullable
    private Proposal successor(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final String message = argument(diagnostic, "message");
        final Matcher quoted = QUOTED.matcher(message == null ? "" : message);
        final String name = quoted.find() ? quoted.group(1) : "";
        if (!PATH.matcher(name).matches() || quoted.find()) {
            return null;
        }
        final String old = this.text.substring(span.start(), span.end());
        final int last = old.lastIndexOf('.') + 1;
        final String changed = name.indexOf('.') < 0 ? old.substring(0, last) + name : name;
        return !PATH.matcher(old).matches() || changed.equals(old) ? null
                : new Proposal("Change to `" + shown(changed) + "`",
                List.of(TextEdit.replace(span, changed)));
    }

    /**
     * Moves a unit declaration out of its script block.
     *
     * @param unit the word {@code unit}
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal unitDeclaration(@NotNull final SyntaxToken unit) {
        final SyntaxNode declaration = around(unit, Set.of(XiniKind.ERROR));
        final SyntaxNode block = around(unit, Set.of(XiniKind.SCRIPT_BLOCK));
        if (declaration == null || block == null) {
            return null;
        }
        final List<TextEdit> edits = new ArrayList<>(this.removal(declaration.range()));
        final int place = this.lineStart(block.range().start());
        if (edits.isEmpty() || !this.text.substring(place, block.range().start()).isBlank()) {
            return null;
        }
        final StringBuilder moved = new StringBuilder();
        for (final TextEdit edit : edits) {
            final String part = this.text.substring(edit.span().start(), edit.span().end());
            moved.append(part.stripTrailing()).append(part.isBlank() ? "" : "\n");
        }
        final String end = TextFixes.terminatorAt(this.text, TextFixes.lineEnd(this.text, place));
        final String lines = String.join(end, moved.toString().stripIndent().strip().lines().toList());
        edits.addFirst(TextEdit.insert(this.context.unit().id(), place,
                (lines.endsWith(";") ? lines.substring(0, lines.length() - 1) : lines) + end + end));
        return new Proposal("Move the unit out of the script", edits);
    }

    /**
     * Declares a function, a constant or a variable that does not exist, with the types that its use tells.
     *
     * @param name the name
     * @return the proposal, or {@code null} when the types are unknown
     */
    @Nullable
    private Proposal name(@NotNull final SyntaxToken name) {
        final SyntaxNode use = name.parent();
        if (use == null || !use.kind().equals(XiniKind.NAME_EXPR.kind()) || !use.text().equals(name.text())) {
            return null;
        }
        final SyntaxNode parent = use.parent();
        if (parent != null && parent.kind().equals(XiniKind.CALL_EXPR.kind()) && use.equals(parent.firstChild())) {
            return LOCAL.matcher(name.text()).matches() ? this.function(name, parent) : null;
        }
        final String type = this.expected(use.range().start());
        if (type == null || parent != null && parent.kind().equals(XiniKind.ASSIGN_STMT.kind())
                && use.equals(parent.firstChild())) {
            return null;
        }
        if (CONSTANT.matcher(name.text()).matches()) {
            final String value = switch (type) {
                case "int", "long" -> "0";
                case "float", "double", "decimal" -> "0.0";
                case "string" -> "\"\"";
                case "boolean" -> "false";
                default -> null;
            };
            final UseSite site = this.useSite;
            return value == null || site == null ? null
                    : new Proposal("Create the constant `" + shown(name.text()) + "`",
                    List.of(this.insert(site.offset(), site.before() + "const " + name.text() + ": " + type + " = "
                            + value + ";" + site.after())));
        }
        return LOCAL.matcher(name.text()).matches() ? this.variable(name, use, type) : null;
    }

    /**
     * Declares a variable in front of the statement that uses it.
     *
     * @param name the name
     * @param use the use
     * @param type the type that the place asks for
     * @return the proposal, or {@code null} without a place for a statement
     */
    @Nullable
    private Proposal variable(@NotNull final SyntaxToken name, @NotNull final SyntaxNode use,
                              @NotNull final String type) {
        SyntaxNode statement = use;
        while (statement.parent() != null && !statement.parent().kind().equals(XiniKind.BLOCK_EXPR.kind())
                && !statement.parent().kind().equals(XiniKind.COMPUTED_VALUE.kind())
                && !statement.parent().kind().equals(XiniKind.SCRIPT_BODY.kind())) {
            statement = statement.parent();
        }
        if (statement.parent() == null || XiniKind.of(statement.kind()) == XiniKind.FN_DECL
                || XiniKind.of(statement.kind()) == XiniKind.CONST_DECL) {
            return null;
        }
        final int start = statement.range().start();
        final int line = this.lineStart(start);
        final String indentation = this.text.substring(line, start);
        final String behind = indentation.isBlank()
                ? TextFixes.terminatorAt(this.text, TextFixes.lineEnd(this.text, start)) + indentation : " ";
        return new Proposal("Create the variable `" + shown(name.text()) + "`", List.of(this.insert(start,
                "let " + name.text() + ": " + type + " = " + TODO + ";" + behind)));
    }

    /**
     * Declares a function for a call.
     *
     * @param name the name
     * @param call the call
     * @return the proposal, or {@code null} when a type is unknown
     */
    @Nullable
    private Proposal function(@NotNull final SyntaxToken name, @NotNull final SyntaxNode call) {
        final SyntaxNode parent = call.parent();
        final boolean isStatement = parent != null && parent.kind().equals(XiniKind.EXPR_STMT.kind());
        final String result = isStatement ? "" : this.expected(call.range().start());
        final SyntaxNode list = call.child(XiniKind.ARG_LIST.kind());
        if (result == null || list == null) {
            return null;
        }
        final List<SyntaxNode> arguments = list.children();
        final StringBuilder parameters = new StringBuilder();
        if (!arguments.isEmpty()) {
            // the types are those that the arguments have on their own
            final List<TextEdit> alone = List.of(this.replace(name.range(), "{ let _ = "),
                    this.insert(call.range().end(), "; " + TODO + " }"));
            final List<@Nullable String> types = this.proof.types(alone,
                    arguments.stream().map(SyntaxNode::range).toList());
            final Set<String> taken = new HashSet<>();
            for (int index = 0; index < arguments.size(); index++) {
                final String type = types.get(index);
                if (type == null) {
                    return null;
                }
                parameters.append(index == 0 ? "" : ", ").append(parameter(arguments.get(index), taken))
                        .append(": ").append(type);
            }
        }
        return this.item(name, "Create the function `" + shown(name.text()) + "`", "fn " + name.text() + "("
                + parameters + ")" + (result.isEmpty() ? " { }" : " -> " + result + " = " + TODO + ";"));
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
     * Writes a unit as the help of the diagnostic spells it.
     *
     * @param span the span of the literal
     * @param diagnostic the diagnostic with the help
     * @return the proposal, or {@code null} without a similar unit
     */
    @Nullable
    private Proposal unit(@NotNull final Span span, @NotNull final Diagnostic diagnostic) {
        final Matcher wrong = QUOTED.matcher(String.valueOf(argument(diagnostic, "what")));
        String similar = null;
        for (final Note child : diagnostic.notes()) {
            final Matcher quoted = QUOTED.matcher(child.message().toPlainString());
            while (quoted.find()) {
                similar = quoted.group(1);
            }
        }
        if (similar == null || !wrong.find()) {
            return null;
        }
        final Matcher place = Pattern.compile("(?<!\\p{L})" + Pattern.quote(wrong.group(1)) + "(?!\\p{L})")
                .matcher(this.text.substring(span.start(), span.end()));
        return place.find() ? new Proposal("Change to `" + shown(similar) + "`", List.of(TextEdit.replace(
                Span.of(span.unit(), span.start() + place.start(), span.start() + place.end()), similar))) : null;
    }

    /**
     * Adds the arguments that a call lacks, or removes those that are too many, at the end.
     *
     * @param first the first token of the call
     * @param span the span of the call
     * @param diagnostic the diagnostic with both numbers
     * @return the proposal, or {@code null}
     */
    @Nullable
    private Proposal arguments(@NotNull final SyntaxToken first, @NotNull final Span span,
                               @NotNull final Diagnostic diagnostic) {
        SyntaxNode list = null;
        for (final SyntaxNode node : first.ancestors()) {
            if (node.range().start() <= span.start() && node.range().end() >= span.end()
                    && node.child(XiniKind.ARG_LIST.kind()) != null) {
                list = node.child(XiniKind.ARG_LIST.kind());
                break;
            }
        }
        final Matcher number = Pattern.compile("\\d+").matcher(String.valueOf(argument(diagnostic, "expected")));
        final SyntaxToken open = list == null ? null : list.token(XiniKind.L_PAREN.kind());
        if (list == null || open == null || !number.find() || number.group().length() > 4) {
            return null;
        }
        final List<SyntaxNode> arguments = list.children();
        final int missing = Integer.parseInt(number.group()) - arguments.size();
        final int end = arguments.isEmpty() ? open.range().end() : arguments.getLast().range().end();
        if (missing > 0 && missing <= MAX_ADDED) {
            final String added = String.join(", ", Collections.nCopies(missing, TODO));
            return new Proposal(missing == 1 ? "Add the missing argument as `todo()`"
                    : "Add the missing arguments, each as `todo()`",
                    List.of(this.insert(end, (arguments.isEmpty() ? "" : ", ") + added)));
        }
        if (missing >= 0) {
            return null;
        }
        final int kept = arguments.size() + missing;
        final int start = kept == 0 ? open.range().end() : arguments.get(kept - 1).range().end();
        return hasComment(list) ? null : new Proposal(missing == -1 ? "Remove the last argument"
                : "Remove the last " + -missing + " arguments", List.of(this.replace(TextRange.of(start, end), "")));
    }

    /**
     * Removes an arm that never runs.
     *
     * @param first the first token of its pattern
     * @param span the span of the pattern
     * @return the proposal, or {@code null} when only a part of the pattern never matches
     */
    @Nullable
    private Proposal arm(@NotNull final SyntaxToken first, @NotNull final Span span) {
        final SyntaxNode arm = around(first, Set.of(XiniKind.MATCH_ARM));
        final SyntaxNode pattern = arm == null ? null : arm.firstChild();
        return pattern == null || pattern.range().start() != span.start() || pattern.range().end() != span.end() ? null
                : new Proposal("Remove the arm that never runs", this.element(arm));
    }

    /**
     * Adds an item to a script block: behind the item that needs it, else at the end of the block that a {@code use}
     * would go to, which may be a new one.
     *
     * @param use where the item is used
     * @param title the title
     * @param item the source of the item
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    private Proposal item(@NotNull final SyntaxToken use, @NotNull final String title, @NotNull final String item) {
        SyntaxNode before = null;
        for (final SyntaxNode node : use.ancestors()) {
            if (isItem(node)) {
                before = node;
            }
        }
        final UseSite site = this.useSite;
        if (before == null && site == null) {
            return null;
        }
        if (before == null && this.root != null) {
            for (final SyntaxNode node : this.root.descendants()) {
                final SyntaxNode block = isItem(node) ? around(node, XiniKind.SCRIPT_BLOCK) : null;
                if (block != null && block.range().start() < site.offset() && site.offset() < block.range().end()) {
                    before = node;
                }
            }
        }
        if (before == null) {
            return new Proposal(title, List.of(this.insert(site.offset(), site.before() + item + site.after())));
        }
        final int start = before.range().start();
        final int end = before.range().end();
        final int lineEnd = TextFixes.lineEnd(this.text, end);
        final String indentation = this.text.substring(this.lineStart(start), start);
        final String rest = this.text.substring(end, lineEnd).strip();
        if (!indentation.isBlank() || !rest.isEmpty() && !rest.startsWith("//")) {
            return new Proposal(title, List.of(this.insert(end, " " + item)));
        }
        final String line = TextFixes.terminatorAt(this.text, lineEnd);
        return new Proposal(title, List.of(this.insert(lineEnd, line + line + indentation + item)));
    }

    /**
     * Reports whether a node is an item of a script block.
     *
     * @param node the node
     * @return whether it stands directly in the body of a block
     */
    private static boolean isItem(@NotNull final SyntaxNode node) {
        final SyntaxNode body = node.parent();
        final SyntaxNode block = body == null ? null : body.parent();
        return block != null && body.kind().equals(XiniKind.SCRIPT_BODY.kind())
                && block.kind().equals(XiniKind.SCRIPT_BLOCK.kind());
    }

    /**
     * Finds the type that a place asks for.
     *
     * @param offset the start of the expression
     * @return the type, or {@code null} when any fits
     */
    @Nullable
    private String expected(final int offset) {
        final CheckType type = this.proof.load().evaluator().get(XiniScriptQueries.CARET_TYPES,
                new CaretKey(this.file, offset)).expected();
        return type == null ? null : type.toString();
    }

    /**
     * Removes an element of a list together with the comma behind it, else with the one in front of it.
     *
     * @param element the element
     * @return the edits; none when a comment would go with the comma
     */
    @NotNull
    private List<TextEdit> element(@NotNull final SyntaxNode element) {
        final SyntaxToken last = element.lastToken();
        final SyntaxToken first = element.firstToken();
        final SyntaxToken next = last == null ? null : last.nextToken();
        final SyntaxToken previous = first == null ? null : first.previousToken();
        if (next != null && next.kind().equals(XiniKind.COMMA.kind())) {
            return this.removal(TextRange.of(element.range().start(), next.range().end()));
        }
        if (previous == null || !previous.kind().equals(XiniKind.COMMA.kind())) {
            return this.removal(element.range());
        }
        return this.text.substring(previous.range().end(), element.range().start()).isBlank()
                ? List.of(this.replace(TextRange.of(previous.range().start(), element.range().end()), "")) : List.of();
    }

    /**
     * Reports whether a node has a comment in it.
     *
     * @param node the node
     * @return whether it has one
     */
    private static boolean hasComment(@NotNull final SyntaxNode node) {
        final String text = node.text();
        return text.contains("//") || text.contains("/*");
    }

    /**
     * Finds the innermost node of some kinds.
     *
     * @param token a token in it
     * @param kinds the kinds
     * @return the node, or {@code null}
     */
    @Nullable
    private static SyntaxNode around(@NotNull final SyntaxToken token, @NotNull final Set<XiniKind> kinds) {
        for (final SyntaxNode node : token.ancestors()) {
            if (kinds.contains(XiniKind.of(node.kind()))) {
                return node;
            }
        }
        return null;
    }

    /**
     * Finds the innermost node of a kind around another one.
     *
     * @param inner the other node
     * @param kind the kind
     * @return the node, or {@code null}
     */
    @Nullable
    private static SyntaxNode around(@NotNull final SyntaxNode inner, @NotNull final XiniKind kind) {
        for (final SyntaxNode node : inner.ancestors()) {
            if (node.kind().equals(kind.kind())) {
                return node;
            }
        }
        return null;
    }

    /**
     * Reads a part of a message.
     *
     * @param diagnostic the diagnostic
     * @param name the name of the part
     * @return its text, or {@code null} when the message has no such part
     */
    @Nullable
    private static String argument(@NotNull final Diagnostic diagnostic, @NotNull final String name) {
        if (diagnostic.message() instanceof final Message.Formatted formatted) {
            for (final Arg argument : formatted.args()) {
                if (argument.name().equals(name)) {
                    return argument.value();
                }
            }
        }
        return null;
    }

    /**
     * Shortens a name for a title.
     *
     * @param name the name
     * @return the name, or its beginning
     */
    @NotNull
    private static String shown(@NotNull final String name) {
        return name.length() <= TextFixes.MAX_TITLE / 2 ? name : name.substring(0, TextFixes.MAX_TITLE / 2) + "...";
    }

    /**
     * Finds the start of a line.
     *
     * @param offset an offset in the line
     * @return the start of the line
     */
    private int lineStart(final int offset) {
        int start = offset;
        while (start > 0 && this.text.charAt(start - 1) != '\n' && this.text.charAt(start - 1) != '\r') {
            start--;
        }
        return start;
    }

    /**
     * Removes a part with its documentation and its own lines.
     *
     * @param part the part
     * @return the edits; none when a directive stands in it
     */
    @NotNull
    private List<TextEdit> removal(@NotNull final TextRange part) {
        return SourceRemoval.of(this.text, List.of(Span.of(this.context.unit().id(), part.start(), part.end())));
    }

    /**
     * Replaces a part.
     *
     * @param part the part
     * @param replacement the new text
     * @return the edit
     */
    @NotNull
    private TextEdit replace(@NotNull final TextRange part, @NotNull final String replacement) {
        return TextEdit.replace(Span.of(this.context.unit().id(), part.start(), part.end()), replacement);
    }

    /**
     * Inserts a text.
     *
     * @param offset where
     * @param inserted the text
     * @return the edit
     */
    @NotNull
    private TextEdit insert(final int offset, @NotNull final String inserted) {
        return TextEdit.insert(this.context.unit().id(), offset, inserted);
    }

    /**
     * A change that may repair a mistake.
     *
     * @param title what the editor shows
     * @param edits the edits on the text of the editor
     * @param key the key that changes for the files that include this one, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Proposal(@NotNull String title, @NotNull List<TextEdit> edits, @Nullable String key) {

        /**
         * Describes a change that no other file can see.
         *
         * @param title what the editor shows
         * @param edits the edits on the text of the editor
         */
        Proposal(@NotNull final String title, @NotNull final List<TextEdit> edits) {
            this(title, edits, null);
        }
    }
}
