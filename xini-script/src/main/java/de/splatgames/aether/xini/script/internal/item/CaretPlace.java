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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.check.CaretRecorder;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Tells which nodes of a syntax tree the caret is about.
 *
 * @param caret the name or literal at the caret
 * @param value the expression or pattern that the caret writes, or {@code null}
 * @param member the field access or method call whose name the caret writes, or {@code null}
 * @param receiver the expression before the dot, or {@code null}
 * @param call the innermost call whose arguments contain the caret, or {@code null}
 * @param argument index of the argument in {@code call}
 * @author Erik Pförtner
 * @since 0.2.0
 */
record CaretPlace(@NotNull Span caret, @Nullable Span value, @Nullable Span member, @Nullable SyntaxNode receiver,
                  @Nullable Span call, int argument) {

    /**
     * Nodes whose first child names them, so that the type asked of that child is asked of the whole.
     */
    @NotNull
    private static final Set<XiniKind> NAMED_WHOLES =
            EnumSet.of(XiniKind.CALL_EXPR, XiniKind.TUPLE_STRUCT_PATTERN, XiniKind.STRUCT_PATTERN);

    /**
     * Finds the nodes around the token at the caret.
     *
     * @param anchor the token
     * @param behind whether the caret stands behind the token instead of writing it, so that only the call around it
     *               and the locals there are asked for
     * @return the place
     */
    @NotNull
    static CaretPlace of(@NotNull final SyntaxToken anchor, final boolean behind) {
        final SyntaxNode parent = Objects.requireNonNull(anchor.parent(), "parent");
        final XiniKind kind = XiniKind.of(parent.kind());
        SyntaxNode value = null;
        Span member = null;
        SyntaxNode receiver = null;
        switch (behind ? XiniKind.ERROR : kind) {
            case NAME_EXPR, ANCHOR_EXPR, LITERAL_EXPR, NAME_PATTERN, BINDING_PATTERN, LITERAL_PATTERN ->
                    value = parent;
            case FIELD_EXPR, METHOD_CALL_EXPR -> {
                final SyntaxNode before = parent.firstChild();
                if (before != null && before.range().end() <= anchor.range().start()) {
                    value = parent;
                    member = parent.span();
                    receiver = before;
                }
            }
            default -> {
                // no expression of its own
            }
        }
        final SyntaxNode outer = value == null ? null : value.parent();
        if (outer != null && NAMED_WHOLES.contains(XiniKind.of(outer.kind())) && value.equals(outer.firstChild())) {
            value = outer;
        }
        Span call = null;
        int argument = 0;
        for (final SyntaxNode node : anchor.ancestors()) {
            // behind the closing parenthesis of a call, only the calls around it are open
            final boolean left = behind && XiniKind.of(anchor.kind()) == XiniKind.R_PAREN && node.equals(parent);
            if (!left && XiniKind.of(node.kind()) == XiniKind.ARG_LIST && node.parent() != null) {
                call = node.parent().span();
                argument = commasBefore(node, anchor.range().start());
                break;
            }
        }
        return new CaretPlace(anchor.span(), value == null ? null : value.span(), member, receiver, call, argument);
    }

    /**
     * Creates the collector for this place.
     *
     * @return a new collector
     */
    @NotNull
    CaretRecorder recorder() {
        return new CaretRecorder(this.caret, this.value, this.member, this.call, this.argument);
    }

    /**
     * Counts the arguments before an offset.
     *
     * @param arguments the argument list
     * @param offset the offset
     * @return the number of commas between them
     */
    private static int commasBefore(@NotNull final SyntaxNode arguments, final int offset) {
        int count = 0;
        for (int index = 0; index < arguments.elementCount(); index++) {
            final SyntaxElement element = arguments.element(index);
            if (element.range().start() >= offset) {
                break;
            }
            if (XiniKind.of(element.kind()) == XiniKind.COMMA) {
                count++;
            }
        }
        return count;
    }
}
