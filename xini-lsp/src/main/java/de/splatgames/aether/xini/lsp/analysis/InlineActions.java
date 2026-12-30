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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldInitView;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Offers to write the value of a local variable at every use of it, and to take the variable away.
 *
 * <p>The place is the name behind {@code let}. The value may read names, keys and constants and calculate with them; a
 * call that could do something is never moved, and neither is one that gets a function to call. A value that could
 * fail, or that reads a key, only moves when its first use runs in any case and nothing happens before it. The script
 * then still fails when it did and reads the same, but of two expressions that both fail another one can be the first,
 * so that the script stops with the message of that one. A key with a script can give another value at each read, and
 * another file can give an open key a script, so a value that reads one of them only moves to a single use, with no
 * other read of a key before it. Nothing is offered in a script that was not read to its end. Brackets are added where
 * an operator beside the use would otherwise take a part of the value.
 *
 * <p>The change is loaded in memory first and offered only when it brings no new message and changes no type. Where the
 * value only goes back in the next statement, {@link RedundantVariables} has the smaller change.
 *
 * <h2>Thread safety</h2>
 * An instance serves one call on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class InlineActions {

    /**
     * What a value does while it is computed.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Moved {

        /**
         * It can fail, as an addition that is too large does.
         */
        FAILS,

        /**
         * It reads a key, which the script could change.
         */
        READS_KEY,

        /**
         * It reads a key that can give another value at each read.
         */
        READS_CHANGING
    }

    /**
     * Number of steps between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * How far before the caret the word {@code let} is looked for.
     */
    private static final int MAX_FRONT = 200;

    /**
     * What stands before a caret at the name of a variable.
     */
    @NotNull
    private static final Pattern DECLARED = Pattern.compile("(?U)\\blet\\s+(?:mut\\s+)?\\w*$");

    /**
     * The places that take a whole expression, whatever its operator.
     */
    @NotNull
    private static final Set<SyntaxKind> OPEN_PLACES = Set.of(XiniKind.ARG_LIST.kind(), XiniKind.LET_STMT.kind(),
            XiniKind.ASSIGN_STMT.kind(), XiniKind.RETURN_EXPR.kind(), XiniKind.BREAK_EXPR.kind(),
            XiniKind.PAREN_EXPR.kind(), XiniKind.BLOCK_EXPR.kind(), XiniKind.SCRIPT_BODY.kind(),
            XiniKind.EXPR_STMT.kind(), XiniKind.FIELD_INIT.kind(), XiniKind.LIST_EXPR.kind(),
            XiniKind.TUPLE_EXPR.kind(), XiniKind.MAP_ENTRY_EXPR.kind(), XiniKind.MATCH_ARM.kind(),
            XiniKind.INTERPOLATION.kind());

    /**
     * The places in front of a block, which take any operator but no braces.
     */
    @NotNull
    private static final Set<SyntaxKind> HEADS = Set.of(XiniKind.IF_ARM.kind(), XiniKind.WHILE_EXPR.kind(),
            XiniKind.MATCH_EXPR.kind(), XiniKind.FOR_EXPR.kind());

    /**
     * The expressions whose first part a sign behind it belongs to.
     */
    @NotNull
    private static final Set<SyntaxKind> RECEIVERS = Set.of(XiniKind.FIELD_EXPR.kind(),
            XiniKind.METHOD_CALL_EXPR.kind(), XiniKind.INDEX_EXPR.kind(), XiniKind.CALL_EXPR.kind(),
            XiniKind.TRY_EXPR.kind());

    /**
     * The parts of a script that need not run when what is around them does.
     */
    @NotNull
    private static final Set<SyntaxKind> CONDITIONAL = Set.of(XiniKind.BLOCK_EXPR.kind(), XiniKind.ELSE_ARM.kind(),
            XiniKind.MATCH_ARM.kind(), XiniKind.CLOSURE_EXPR.kind());

    /**
     * The expressions that run a part more than once.
     */
    @NotNull
    private static final Set<SyntaxKind> LOOPS = Set.of(XiniKind.LOOP_EXPR.kind(), XiniKind.WHILE_EXPR.kind(),
            XiniKind.FOR_EXPR.kind());

    /**
     * The parts of a file that the parser reads as a script.
     */
    @NotNull
    private static final Set<SyntaxKind> SCRIPTS = Set.of(XiniKind.SCRIPT_BLOCK.kind(), XiniKind.SCRIPT_BODY.kind(),
            XiniKind.FN_ITEM.kind());

    /**
     * The operators by how tightly they bind, the loosest first.
     */
    @NotNull
    private static final List<Set<String>> LEVELS = List.of(Set.of("??"), Set.of("||"), Set.of("&&"),
            Set.of("==", "!=", "<", "<=", ">", ">="), Set.of("|"), Set.of("^"), Set.of("&"), Set.of("<<", ">>"),
            Set.of("+", "-", "+%", "-%", "+|", "-|"), Set.of("*", "/", "%", "*%", "*|"));

    /**
     * Level of {@code ??}, which groups from the right.
     */
    private static final int COALESCE = 0;

    /**
     * Level of the comparisons, which do not follow each other.
     */
    private static final int COMPARISON = 3;

    /**
     * The load of the request.
     */
    @NotNull
    private final XiniEditorLoad load;

    /**
     * The text of the editor.
     */
    @NotNull
    private final String text;

    /**
     * The statement that declares the variable.
     */
    @NotNull
    private final SyntaxNode statement;

    /**
     * The block with the statement.
     */
    @NotNull
    private final SyntaxNode block;

    /**
     * The value of the variable.
     */
    @NotNull
    private final SyntaxNode value;

    /**
     * The uses of all local values in the body by their start.
     */
    @NotNull
    private final TreeMap<Integer, LocalId> locals = new TreeMap<>();

    /**
     * Where the body changes a local value.
     */
    @NotNull
    private final Map<LocalId, List<Span>> changes = new HashMap<>();

    /**
     * What can do something, or leave the block.
     */
    @NotNull
    private final List<Span> effects = new ArrayList<>();

    /**
     * Where the body reads a key or a section.
     */
    @NotNull
    private final List<Span> reads = new ArrayList<>();

    /**
     * Steps since the start, for the cancellation polls.
     */
    private int steps;

    /**
     * Creates the change for one variable.
     *
     * @param load the load of the request
     * @param text the text of the editor
     * @param statement the statement that declares the variable
     * @param block the block with the statement
     * @param value the value
     */
    private InlineActions(@NotNull final XiniEditorLoad load, @NotNull final String text,
                          @NotNull final SyntaxNode statement, @NotNull final SyntaxNode block,
                          @NotNull final SyntaxNode value) {
        this.load = load;
        this.text = text;
        this.statement = statement;
        this.block = block;
        this.value = value;
    }

    /**
     * Reports whether a place looks like the name of a variable behind {@code let}, without a look at the script.
     *
     * @param text the text of the editor
     * @param range the caret or the selection
     * @return whether it does
     */
    static boolean isDeclared(@NotNull final String text, @NotNull final TextRange range) {
        final int start = Math.min(range.start(), text.length());
        return DECLARED.matcher(text.substring(Math.max(0, start - MAX_FRONT), start)).find();
    }

    /**
     * Offers the change for the variable whose name is at a place.
     *
     * @param context the context of the request
     * @param proof the checks of the request
     * @param range the caret or the selection
     * @return the change, or an empty list when there is no variable or the script could mean something else
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final ChangeProof proof,
                                    @NotNull final TextRange range) {
        final String text = Objects.requireNonNull(context, "context").text().asString();
        Objects.requireNonNull(proof, "proof");
        if (!isDeclared(text, Objects.requireNonNull(range, "range")) || !proof.time().isChecked()) {
            return List.of();
        }
        final SyntaxNode root = SurroundActions.root(proof);
        final SyntaxNode statement = root == null ? null : declaration(root, range);
        final LetStmtView let = statement == null ? null : new LetStmtView(statement);
        final SyntaxNode block = statement == null ? null : statement.parent();
        final ExprView value = let == null ? null : let.value();
        final SyntaxToken name = value == null || let.pattern() == null ? null
                : new BindingPatternView(let.pattern().syntax()).nameToken();
        if (block == null || name == null) {
            return List.of();
        }
        final InlineActions actions = new InlineActions(proof.load(), text, statement, block, value.syntax());
        final HirStmt.Let checked = actions.checked();
        final List<TextEdit> edits = checked == null ? List.of() : actions.edits(name, checked);
        if (edits.isEmpty() || !proof.moves(edits, TextRange.of(value.syntax().span().start(),
                value.syntax().span().end()))) {
            return List.of();
        }
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final TextEdit one : edits) {
            final WorkspaceEdit.Builder _ = edit.replace(context.file(),
                    TextRange.of(one.span().start(), one.span().end()), one.replacement());
        }
        return List.of(CodeAction.of(RedundantVariables.TITLE, CodeActionKind.REFACTOR_INLINE, edit.build()));
    }

    /**
     * Finds the statement that declares the name at a place.
     *
     * @param root the syntax of the scripts
     * @param range the caret or the selection
     * @return the {@code let} statement, or {@code null} when the place is no name of a single variable
     */
    @Nullable
    private static SyntaxNode declaration(@NotNull final SyntaxNode root, @NotNull final TextRange range) {
        for (final SyntaxToken token : new SyntaxToken[]{root.tokenAtOffset(range.start()).right(),
                root.tokenAtOffset(range.start()).left()}) {
            final SyntaxNode pattern = token == null ? null : token.parent();
            final SyntaxNode around = pattern == null ? null : pattern.parent();
            if (around != null && pattern.kind().equals(XiniKind.BINDING_PATTERN.kind())
                    && around.kind().equals(XiniKind.LET_STMT.kind()) && token.span().end() >= range.end()
                    && new BindingPatternView(pattern).subPattern() == null) {
                return around;
            }
        }
        return null;
    }

    /**
     * Collects what the body with the statement does.
     *
     * @return the checked statement, or {@code null} when no body without a mistake has it
     */
    @Nullable
    private HirStmt.Let checked() {
        for (final HirExpr body : UnusedNames.bodies(this.load)) {
            this.locals.clear();
            this.changes.clear();
            this.effects.clear();
            this.reads.clear();
            final BodyUses uses = BodyUses.of(body, new HashSet<>(), new HashMap<>(), this::poll, this::see);
            final HirStmt.Let let = uses.lets().get(this.statement.span().start());
            if (let != null) {
                return uses.hasError() || this.isBroken() ? null : let;
            }
        }
        return null;
    }

    /**
     * Reports whether the parser found a mistake in the script with the statement. What it left out is not checked.
     *
     * @return whether an error of the syntax stands in the script, or has no place
     */
    private boolean isBroken() {
        Span script = this.statement.span();
        for (SyntaxNode node = this.statement; node != null; node = node.parent()) {
            if (SCRIPTS.contains(node.kind())) {
                script = node.span();
            }
        }
        final List<Diagnostic> messages = new ArrayList<>(this.load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, this.load.key(), Accumulator.DIAGNOSTICS));
        messages.addAll(this.load.evaluator().accumulated(
                XiniScriptQueries.SCRIPT_CHECK, this.load.key(), Accumulator.DIAGNOSTICS));
        for (final Diagnostic message : messages) {
            this.poll();
            if (message.severity().compareTo(Severity.ERROR) < 0 || !isSyntax(message.code())) {
                continue;
            }
            if (message.labels().isEmpty()) {
                return true;
            }
            for (final Label label : message.labels()) {
                if (label.span().unit().equals(script.unit()) && label.span().start() <= script.end()
                        && label.span().end() >= script.start()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reports whether a message is one of the parser.
     *
     * @param code the code of the message, or {@code null}
     * @return whether it is about the syntax of a script or of what stands in it
     */
    private static boolean isSyntax(@Nullable final DiagnosticCode code) {
        return code instanceof XiniScriptSyntaxCodes || code instanceof XiniSyntaxCodes
                || code instanceof XiniTypeSyntaxCodes || code instanceof XiniPathSyntaxCodes
                || code instanceof XiniValueSyntaxCodes;
    }

    /**
     * Counts a step and observes cancellation now and then.
     */
    private void poll() {
        if (this.steps++ % POLL_INTERVAL == 0) {
            this.load.cancellation().checkCancelled();
        }
    }

    /**
     * Takes note of an expression.
     *
     * @param node the expression
     */
    private void see(@NotNull final HirExpr node) {
        if (isRead(node)) {
            this.reads.add(node.span());
            if (!this.isPlain(node)) {
                // the script of the key can do something
                this.effects.add(node.span());
            }
        }
        switch (node) {
            case final HirExpr.Local local -> this.locals.put(local.span().start(), local.local());
            case final HirExpr.UpdateBuiltin update -> {
                this.change(update.target(), update.span());
                if (takesFunction(update.arguments())) {
                    this.effects.add(update.span());
                }
            }
            case final HirExpr.Call _, final HirExpr.CallMethod _, final HirExpr.CallHost _,
                    final HirExpr.CallCapability _, final HirExpr.CallValue _, final HirExpr.Return _,
                    final HirExpr.Break _, final HirExpr.Continue _, final HirExpr.Try _ ->
                    this.effects.add(node.span());
            case final HirExpr.CallBuiltin call when isCheck(call) || takesFunction(call.arguments()) ->
                    this.effects.add(call.span());
            case final HirExpr.Block part -> {
                for (final HirStmt one : part.statements()) {
                    switch (one) {
                        case final HirStmt.Assign assignment -> this.change(assignment.target(), assignment.span());
                        case final HirStmt.Update update -> this.change(update.target(), update.span());
                        case final HirStmt.WriteKey write -> this.effects.add(write.span());
                        default -> {
                            // its expressions come on their own
                        }
                    }
                }
            }
            default -> {
                // neither uses a local value nor does anything
            }
        }
    }

    /**
     * Takes note of a change of a local value.
     *
     * @param target the local value
     * @param span the expression or statement that changes it
     */
    private void change(@NotNull final LocalId target, @NotNull final Span span) {
        this.changes.computeIfAbsent(target, _ -> new ArrayList<>()).add(span);
    }

    /**
     * Reports whether a call is one that exists to stop the script.
     *
     * @param call the call
     * @return whether it is {@code assert}, {@code todo} or another of these
     */
    private static boolean isCheck(@NotNull final HirExpr.CallBuiltin call) {
        return PreludeNames.isCheckFunction(call.function().name());
    }

    /**
     * Reports whether a call gets a function, which it then calls.
     *
     * @param arguments the arguments of the call
     * @return whether one is a function or holds one, as a list of functions does
     */
    private static boolean takesFunction(@NotNull final List<HirExpr> arguments) {
        final ArrayDeque<CheckType> open = new ArrayDeque<>();
        arguments.forEach(argument -> open.push(argument.type()));
        while (!open.isEmpty()) {
            final CheckType type = open.pop();
            if (type.form() == CheckType.Form.FUNCTION) {
                return true;
            }
            type.arguments().forEach(open::push);
        }
        return false;
    }

    /**
     * Reports whether an expression reads a key, or is a section, whose keys can be read by name.
     *
     * @param node the expression
     * @return whether it is
     */
    private static boolean isRead(@NotNull final HirExpr node) {
        return node instanceof HirExpr.KeyRead || node.type().form() == CheckType.Form.SECTION;
    }

    /**
     * Reports whether an expression that reads keys gives the same at each read, unless a script writes to them.
     *
     * @param node an expression that {@link #isRead} accepts
     * @return whether every key that it can read is known and has a value without a script in every file, also in a
     *         branch of this file that is not taken, and no file can give it one
     */
    private boolean isPlain(@NotNull final HirExpr node) {
        final XiniResolvedSnapshot keys = this.load.evaluator().get(XiniModelQueries.SNAPSHOT, this.load.key());
        final XiniPath path = switch (node) {
            case final HirExpr.KeyRead read -> read.target().path();
            case final HirExpr.SectionRead read -> read.target().path();
            default -> null;
        };
        for (final Declaration other : path == null ? List.<Declaration>of() : this.load.evaluator()
                .get(XiniModelQueries.FILE_ENTRIES, this.load.rootFile()).inactive()) {
            this.poll();
            if (other.path().startsWith(path) && !isPlain(other)) {
                return false;
            }
        }
        return switch (node) {
            case final HirExpr.KeyRead read -> {
                final ResolvedEntry entry = keys.find(read.target().path());
                yield entry != null && isPlain(entry);
            }
            case final HirExpr.SectionRead read -> {
                for (final ResolvedEntry entry : keys.entries()) {
                    this.poll();
                    if (entry.path().startsWith(read.target().path()) && !isPlain(entry)) {
                        yield false;
                    }
                }
                yield true;
            }
            default -> false;
        };
    }

    /**
     * Reports whether a key has a value without a script wherever it is given one.
     *
     * @param entry the key
     * @return whether it has, and is not open
     */
    private static boolean isPlain(@NotNull final ResolvedEntry entry) {
        return !entry.modifiers().contains(XiniModifier.OPEN)
                && entry.provenance().stream().allMatch(place -> isPlain(place.declaration()));
    }

    /**
     * Reports whether one line gives a key a value without a script, and lets no file that includes it give one.
     *
     * @param line the line of the key
     * @return whether it does
     */
    private static boolean isPlain(@NotNull final Declaration line) {
        return line.value() != null && !(line.value() instanceof XiniValue.Script)
                && !line.effectiveModifiers().contains(XiniModifier.OPEN);
    }

    /**
     * Makes the change.
     *
     * @param name the name in the declaration
     * @param let the checked statement
     * @return the edits, or an empty list where the script could mean something else
     */
    @NotNull
    private List<TextEdit> edits(@NotNull final SyntaxToken name, @NotNull final HirStmt.Let let) {
        final int from = this.statement.span().end();
        final Set<Moved> moved = this.moved(let.value());
        final List<SyntaxToken> uses = moved == null || let.local() == null
                || this.changes.containsKey(let.local()) ? null
                : this.uses(name.text(), let.local(), this.block.span().end());
        if (uses == null || uses.isEmpty() || this.hasComment()
                || !UnusedVariables.isSpare(this.statement, this.block)) {
            return List.of();
        }
        int limit = from;
        boolean isRepeated = false;
        boolean isLater = false;
        for (final SyntaxToken use : uses) {
            for (SyntaxNode node = use.parent(); !node.equals(this.block);
                    node = Objects.requireNonNull(node.parent())) {
                isRepeated |= LOOPS.contains(node.kind());
                isLater |= node.kind().equals(XiniKind.CLOSURE_EXPR.kind());
                limit = Math.max(limit, node.span().end());
            }
        }
        final int first = uses.getFirst().span().start();
        // a closure can run after everything that stands behind it
        if (moved.contains(Moved.READS_KEY) && isLater
                || !moved.isEmpty() && (this.isConditional(uses.getFirst()) || this.acts(from, first))
                || moved.contains(Moved.READS_KEY)
                && this.acts(from, isRepeated ? limit : uses.getLast().span().start())
                || moved.contains(Moved.READS_CHANGING)
                && (uses.size() > 1 || isRepeated || isIn(this.reads, from, first))
                || !this.keepsNames(limit, isLater || this.acts(from, limit))) {
            return List.of();
        }
        final List<TextEdit> edits = new ArrayList<>(SourceRemoval.of(this.text, List.of(this.statement.span())));
        if (edits.isEmpty()) {
            return List.of();
        }
        for (final SyntaxToken use : uses) {
            final String replacement = this.replacement(use);
            if (replacement == null) {
                return List.of();
            }
            edits.add(TextEdit.replace(use.span(), replacement));
        }
        return edits;
    }

    /**
     * Looks at what a value is made of.
     *
     * @param value the checked value
     * @return what it does, empty when nothing can happen, or {@code null} when it could do something
     */
    @Nullable
    private Set<Moved> moved(@NotNull final HirExpr value) {
        final Set<Moved> moved = new HashSet<>();
        final ArrayDeque<HirExpr> open = new ArrayDeque<>(List.of(value));
        while (!open.isEmpty()) {
            final HirExpr part = open.pop();
            if (isRead(part)) {
                moved.add(Moved.FAILS);
                moved.add(Moved.READS_KEY);
                if (!this.isPlain(part)) {
                    moved.add(Moved.READS_CHANGING);
                }
            }
            switch (part) {
                case final HirExpr.Literal _, final HirExpr.Unit _, final HirExpr.Local _, final HirExpr.Symbol _,
                        final HirExpr.FunctionValue _, final HirExpr.KeyRead _, final HirExpr.SectionRead _ -> {
                    // is there already, or is a read
                }
                case final HirExpr.Constant _ -> moved.add(Moved.FAILS);
                case final HirExpr.Unary unary -> {
                    if (unary.operator() != UnaryOperator.NOT && !(unary.operand() instanceof HirExpr.Literal)) {
                        moved.add(Moved.FAILS);
                    }
                    open.push(unary.operand());
                }
                case final HirExpr.Binary binary -> {
                    final BinaryOperator operator = binary.operator();
                    if (!operator.isComparison() && !operator.isShortCircuit()) {
                        moved.add(Moved.FAILS);
                    }
                    open.push(binary.left());
                    open.push(binary.right());
                }
                case final HirExpr.Coalesce either -> {
                    open.push(either.left());
                    open.push(either.right());
                }
                case final HirExpr.Field field -> open.push(field.receiver());
                case final HirExpr.Index index -> {
                    moved.add(Moved.FAILS);
                    open.push(index.receiver());
                    open.push(index.index());
                }
                case final HirExpr.Interpolation parts -> {
                    moved.add(Moved.FAILS);
                    parts.parts().forEach(open::push);
                }
                case final HirExpr.CallBuiltin call when !isCheck(call) && !takesFunction(call.arguments()) -> {
                    moved.add(Moved.FAILS);
                    call.arguments().forEach(open::push);
                }
                case final HirExpr.ListOf list -> list.elements().forEach(open::push);
                case final HirExpr.TupleOf tuple -> tuple.elements().forEach(open::push);
                case final HirExpr.MapOf map -> {
                    if (map.entries().size() > 1) {
                        // two entries can have the same key
                        moved.add(Moved.FAILS);
                    }
                    map.entries().forEach(entry -> {
                        open.push(entry.key());
                        open.push(entry.value());
                    });
                }
                case final HirExpr.OptionalOf optional -> {
                    if (optional.value() != null) {
                        open.push(optional.value());
                    }
                }
                case final HirExpr.ResultOf result -> open.push(result.value());
                case final HirExpr.StructOf struct -> {
                    struct.fields().forEach(field -> open.push(field.value()));
                    if (struct.base() != null) {
                        open.push(struct.base());
                    }
                }
                case final HirExpr.VariantOf variant -> variant.fields().forEach(field -> open.push(field.value()));
                default -> {
                    return null;
                }
            }
        }
        return moved;
    }

    /**
     * Reports whether a comment would be lost with the declaration.
     *
     * @return whether one stands around the value or behind the statement in its line
     */
    private boolean hasComment() {
        final int start = this.statement.span().start();
        final int end = this.statement.span().end();
        return RedundantVariables.hasComment(this.text.substring(start, this.value.span().start()))
                || RedundantVariables.hasComment(this.text.substring(this.value.span().end(), end))
                || RedundantVariables.hasCommentBehind(this.text, end);
    }

    /**
     * Collects the uses of a name behind the declaration, when all of them mean the same value.
     *
     * @param name the name
     * @param local the value that it means, or {@code null} for a name that is no local value
     * @param limit where to stop
     * @return the uses, ascending, or {@code null} when the name is declared again, changed or not understood
     */
    @Nullable
    private List<SyntaxToken> uses(@NotNull final String name, @Nullable final LocalId local, final int limit) {
        final String wanted = ScriptIdentifiers.normalize(name);
        final List<SyntaxToken> uses = new ArrayList<>();
        for (final SyntaxToken token : this.block.descendantTokens()) {
            this.poll();
            final int start = token.span().start();
            if (start < this.statement.span().end() || start >= limit
                    || !ScriptIdentifiers.normalize(token.text()).equals(wanted)) {
                continue;
            }
            final SyntaxNode parent = token.parent();
            if (parent.kind().equals(XiniKind.NAME_EXPR.kind()) || isShorthand(parent)) {
                if (!Objects.equals(this.locals.get(start), local)) {
                    return null;
                }
                uses.add(token);
            } else if (!RECEIVERS.contains(parent.kind()) && !parent.kind().equals(XiniKind.FIELD_INIT.kind())) {
                return null;
            }
        }
        return uses;
    }

    /**
     * Reports whether a node is a field of a structure that has the name of its value.
     *
     * @param node the node
     * @return whether it is
     */
    private static boolean isShorthand(@NotNull final SyntaxNode node) {
        return node.kind().equals(XiniKind.FIELD_INIT.kind()) && new FieldInitView(node).isShorthand();
    }

    /**
     * Reports whether every name in the value still means the same at the last use.
     *
     * @param limit where the statement with the last use ends
     * @param isLater whether something can run in between, or a use can run after a change behind it
     * @return whether nothing between declares or changes one of them
     */
    private boolean keepsNames(final int limit, final boolean isLater) {
        final Set<String> seen = new HashSet<>();
        for (final SyntaxToken token : this.value.descendantTokens()) {
            final LocalId local = this.locals.get(token.span().start());
            final boolean isName = token.parent().kind().equals(XiniKind.NAME_EXPR.kind())
                    || isShorthand(token.parent());
            // `self` has no other name to look for
            final List<Span> written = local == null ? List.of() : this.changes.getOrDefault(local, List.of());
            if (written.stream().anyMatch(change -> isLater || !isName
                    || change.end() > this.statement.span().end() && change.start() < limit)
                    || isName && seen.add(token.text()) && this.uses(token.text(), local, limit) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether something happens in a part of the text.
     *
     * @param from the start of the part
     * @param end its end
     * @return whether a call, a read of a key with a script, a change of a key or a way out ends in it
     */
    private boolean acts(final int from, final int end) {
        return isIn(this.effects, from, end);
    }

    /**
     * Reports whether a part of the text has one of some places.
     *
     * @param places the places
     * @param from the start of the part
     * @param end its end
     * @return whether one lies in it as a whole
     */
    private static boolean isIn(@NotNull final List<Span> places, final int from, final int end) {
        return places.stream().anyMatch(place -> place.start() >= from && place.end() <= end);
    }

    /**
     * Reports whether a use need not run when the declaration does.
     *
     * @param use the use
     * @return whether it stands in a branch, a loop, a closure or behind an operator that can skip it
     */
    private boolean isConditional(@NotNull final SyntaxToken use) {
        SyntaxNode node = use.parent();
        while (!node.equals(this.block)) {
            final SyntaxNode around = Objects.requireNonNull(node.parent());
            final boolean isFirst = node.equals(around.firstChild());
            if (CONDITIONAL.contains(node.kind()) || node.kind().equals(XiniKind.IF_ARM.kind()) && !isFirst
                    || around.kind().equals(XiniKind.BINARY_EXPR.kind()) && !isFirst
                    && level(around) <= LEVELS.indexOf(Set.of("&&"))) {
                return true;
            }
            node = around;
        }
        return false;
    }

    /**
     * Writes the value for one use.
     *
     * @param use the use
     * @return the text, or {@code null} where the value cannot stand
     */
    @Nullable
    private String replacement(@NotNull final SyntaxToken use) {
        final String written = this.text.substring(this.value.span().start(), this.value.span().end());
        final SyntaxNode place = use.parent();
        final boolean isShorthand = isShorthand(place);
        if (written.lines().count() > 1
                && !this.indent(use.span().start()).equals(this.indent(this.statement.span().start()))) {
            return null;
        }
        for (SyntaxNode node = place; !node.equals(this.block); node = Objects.requireNonNull(node.parent())) {
            if (node.kind().equals(XiniKind.INTERPOLATION.kind())
                    && written.chars().anyMatch(sign -> "\"'{}\\\r\n".indexOf(sign) >= 0)) {
                return null;
            }
        }
        final String whole = !isShorthand && this.needsBrackets(place) ? "(" + written + ")" : written;
        final SyntaxToken let = this.statement.firstToken();
        SyntaxToken before = use.previousToken();
        if (before != null && let != null && before.span().start() < this.statement.span().end()
                && before.span().start() >= let.span().start()) {
            before = let.previousToken();
        }
        final int sign = whole.codePointAt(0);
        // a sign behind a block would continue the expression, and braces at the start of a statement are a block
        if (before != null && before.text().equals("}") && !Character.isLetterOrDigit(sign) && sign != '_'
                && sign != '"'
                || sign == '{' && (before == null || Set.of("{", "}", ";", "=>").contains(before.text()))) {
            return null;
        }
        return isShorthand ? use.text() + ": " + whole : whole;
    }

    /**
     * Returns the blanks at the start of a line.
     *
     * @param offset an offset in the line
     * @return the blanks
     */
    @NotNull
    private String indent(final int offset) {
        int start = offset;
        while (start > 0 && this.text.charAt(start - 1) != '\n' && this.text.charAt(start - 1) != '\r') {
            start--;
        }
        int end = start;
        while (end < offset && Character.isWhitespace(this.text.charAt(end))) {
            end++;
        }
        return this.text.substring(start, end);
    }

    /**
     * Reports whether the value needs brackets at a use.
     *
     * @param use the name there
     * @return whether an operator or a sign beside the use would take a part of the value, also where that is uncertain
     */
    private boolean needsBrackets(@NotNull final SyntaxNode use) {
        final SyntaxNode around = Objects.requireNonNull(use.parent());
        final SyntaxKind place = around.kind();
        final SyntaxKind kind = this.value.kind();
        final boolean isFirst = use.equals(around.firstChild());
        if (OPEN_PLACES.contains(place) || place.equals(XiniKind.INDEX_EXPR.kind()) && !isFirst) {
            return false;
        }
        final String written = this.text.substring(this.value.span().start(), this.value.span().end());
        final boolean isBinary = kind.equals(XiniKind.BINARY_EXPR.kind());
        final boolean isPrefix = kind.equals(XiniKind.PREFIX_EXPR.kind());
        if (kind.equals(XiniKind.LITERAL_EXPR.kind()) || kind.equals(XiniKind.TEMPLATE_EXPR.kind())) {
            return RECEIVERS.contains(place) && Character.isDigit(written.charAt(0));
        }
        if (!isBinary && !isPrefix || HEADS.contains(place)) {
            return written.contains("{");
        }
        if (!place.equals(XiniKind.BINARY_EXPR.kind()) || written.contains("{")) {
            return true;
        }
        if (isPrefix) {
            return false;
        }
        final int inner = this.level(this.value);
        final int outer = this.level(around);
        return inner < outer || inner == outer && (inner == COALESCE ? isFirst : !isFirst || inner == COMPARISON);
    }

    /**
     * Finds how tightly an operator binds.
     *
     * @param binary an expression with two operands
     * @return the level, or {@code -1} for an operator that is not known
     */
    private int level(@NotNull final SyntaxNode binary) {
        final BinaryExprView view = new BinaryExprView(binary);
        final ExprView left = view.left();
        final ExprView right = view.right();
        final String operator = left == null || right == null ? ""
                : this.text.substring(left.syntax().span().end(), right.syntax().span().start()).strip();
        for (int level = 0; level < LEVELS.size(); level++) {
            if (LEVELS.get(level).contains(operator)) {
                return level;
            }
        }
        return -1;
    }
}
