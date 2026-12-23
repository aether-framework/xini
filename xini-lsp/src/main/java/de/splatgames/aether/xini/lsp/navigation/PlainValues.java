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
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ListExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapEntryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.PrefixExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.StructExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TemplateExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TupleExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Tells whether a reader sees the type of a value in the value itself.
 *
 * <p>That holds for literals, closures and struct literals, for what consists of them, for a comparison, and for a name
 * or call behind the name of the type, such as {@code Mode::Fast} or {@code Point::at(1, 2)}. An empty list or map
 * does not say what it holds.
 *
 * <p>A calculation shows its type only when all its operands are literals of one type and the result has that type too,
 * as in {@code 1 + 2} and {@code 5sec + 3t}. In {@code 1 + 2L} the operands have two types, and {@code 5sec / 1t} is a
 * plain number, so a reader could guess wrong.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PlainValues {

    /**
     * Parts of a value between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The operators whose result is a truth value whatever stands beside them.
     */
    @NotNull
    private static final Set<XiniKind> TRUTH = Set.of(XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.LT, XiniKind.LT_EQ,
            XiniKind.GT, XiniKind.GT_EQ, XiniKind.AMP_AMP, XiniKind.PIPE_PIPE);

    /**
     * What {@link #literalType(ExprView)} returns for an amount with a unit.
     */
    @NotNull
    private static final String AMOUNT = "amount";

    /**
     * Prevents construction of a static utility class.
     */
    private PlainValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a value shows its type.
     *
     * @param value the value
     * @param type its type as a script writes it
     * @param cancellation request cancellation
     * @return whether the type is plain
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static boolean show(@NotNull final ExprView value, @NotNull final String type,
                        @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(cancellation, "cancellation");
        final Deque<ExprView> open = new ArrayDeque<>();
        open.push(Objects.requireNonNull(value, "value"));
        int steps = 0;
        while (!open.isEmpty()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final List<@Nullable ExprView> parts = parts(open.pop(), type);
            if (parts == null) {
                return false;
            }
            for (final ExprView part : parts) {
                if (part == null) {
                    return false;
                }
                open.push(part);
            }
        }
        return true;
    }

    /**
     * Returns the parts of a value that have to show their types so that the value shows its own.
     *
     * @param value the value or a part of it
     * @param type the type of the whole value
     * @return the parts, none when the value itself says enough, or {@code null} when it does not show its type; a part
     *         that is missing is {@code null}
     */
    @Nullable
    private static List<@Nullable ExprView> parts(@NotNull final ExprView value, @NotNull final String type) {
        return switch (value) {
            case final LiteralExprView _ -> List.of();
            case final TemplateExprView _ -> List.of();
            case final StructExprView _ -> List.of();
            case final ClosureExprView _ -> List.of();
            case final ParenExprView paren -> list(paren.inner());
            case final PrefixExprView prefix -> {
                final SyntaxToken operator = prefix.operator();
                yield operator != null && operator.kind().equals(XiniKind.BANG.kind()) ? List.of()
                        : list(prefix.operand());
            }
            case final BinaryExprView binary -> {
                final SyntaxToken operator = binary.operator();
                yield operator != null && TRUTH.contains(XiniKind.of(operator.kind())) || isOfOneType(binary)
                        ? List.of() : null;
            }
            case final TupleExprView tuple -> list(tuple.elements().toArray(ExprView[]::new));
            case final ListExprView list -> list.elements().isEmpty() ? null
                    : list(list.elements().toArray(ExprView[]::new));
            case final MapExprView map -> {
                final List<@Nullable ExprView> parts = new ArrayList<>();
                for (final MapEntryExprView entry : map.entries()) {
                    parts.add(entry.key());
                    parts.add(entry.value());
                }
                yield parts.isEmpty() ? null : parts;
            }
            case final NameExprView name -> isBehind(name, type) ? List.of() : null;
            case final CallExprView call when call.callee() instanceof final NameExprView name -> {
                if (isBehind(name, type)) {
                    yield List.of();
                }
                yield name.syntax().text().contentEquals("Some") ? list(call.arguments().toArray(ExprView[]::new))
                        : null;
            }
            default -> null;
        };
    }

    /**
     * Reports whether a calculation has only literals of one type as operands and a result of that type.
     *
     * @param calculation the calculation, with the calculations inside it
     * @return whether a reader sees its type
     */
    private static boolean isOfOneType(@NotNull final BinaryExprView calculation) {
        final Deque<ExprView> open = new ArrayDeque<>();
        open.push(calculation);
        String common = null;
        boolean isSum = true;
        while (!open.isEmpty()) {
            final ExprView part = open.pop();
            final List<@Nullable ExprView> inner = switch (part) {
                case final ParenExprView paren -> list(paren.inner());
                case final PrefixExprView prefix -> list(prefix.operand());
                case final BinaryExprView binary -> {
                    final SyntaxToken operator = binary.operator();
                    isSum &= operator != null && (operator.kind().equals(XiniKind.PLUS.kind())
                            || operator.kind().equals(XiniKind.MINUS.kind()));
                    yield list(binary.left(), binary.right());
                }
                default -> List.of();
            };
            if (inner.isEmpty()) {
                final String type = literalType(part);
                if (type == null || common != null && !common.equals(type)) {
                    return false;
                }
                common = type;
            }
            for (final ExprView next : inner) {
                if (next == null) {
                    return false;
                }
                open.push(next);
            }
        }
        // the quotient of two amounts is a number, and so are the factors beside one
        return isSum || !AMOUNT.equals(common);
    }

    /**
     * Returns what tells the type of a literal from the types of others.
     *
     * @param value the value
     * @return a text that literals of one type share, or {@code null} when the value is no complete literal
     */
    @Nullable
    private static String literalType(@NotNull final ExprView value) {
        if (value instanceof TemplateExprView) {
            return "string";
        }
        final LiteralExprView.Form form = value instanceof final LiteralExprView literal ? literal.form() : null;
        return switch (form) {
            case null -> null;
            case INTEGER, DECIMAL -> {
                final String text = value.syntax().text().toString().strip().toLowerCase(Locale.ROOT);
                final char last = text.charAt(text.length() - 1);
                // the last digit of a hexadecimal number can be a letter, but never an l
                yield form + (Character.isLetter(last) && (last == 'l' || !text.startsWith("0x")) ? " " + last : "");
            }
            case DURATION, SIZE, UNIT -> AMOUNT;
            case TRUE, FALSE -> "bool";
            case STRING, RAW_STRING, TEXT_BLOCK, RAW_TEXT_BLOCK -> "string";
        };
    }

    /**
     * Collects parts of which some may be missing.
     *
     * @param parts the parts
     * @return the parts
     */
    @NotNull
    private static List<@Nullable ExprView> list(@Nullable final ExprView... parts) {
        return Arrays.asList(parts);
    }

    /**
     * Reports whether a name stands behind the name of a type.
     *
     * @param name the name, such as {@code base::Mode::Fast}
     * @param type the type as a script writes it
     * @return whether the part in front of the last one is the type
     */
    private static boolean isBehind(@NotNull final NameExprView name, @NotNull final String type) {
        final List<SyntaxToken> path = new ArrayList<>(name.qualifier());
        path.addAll(name.names());
        return path.size() > 1 && ScriptIdentifiers.normalize(path.get(path.size() - 2).text())
                .equals(type.substring(type.lastIndexOf(':') + 1));
    }
}
