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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretRecorder;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.internal.ScriptProviders;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.syntax.ScriptNodes;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Set;

/**
 * Answers what the type checker knows at a caret.
 *
 * <p>The body around the caret is completed, parsed and checked on its own. The other files, the declarations and the
 * keys are those of the load, so nothing else is checked again. Reports about the completed copy are dropped.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class CaretChecks {

    /**
     * Steps that one answer may cost. A body that needs more gives what was found until then.
     */
    private static final long MAX_STEPS = 2_000_000;
    /**
     * Nodes that hold a body of their own.
     */
    @NotNull private static final Set<XiniKind> BODIES = EnumSet.of(XiniKind.COMPUTED_VALUE, XiniKind.FN_ITEM,
            XiniKind.CHECK_ITEM, XiniKind.FN_DECL, XiniKind.CONST_DECL);

    /**
     * Prevents construction of the static provider container.
     */
    private CaretChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks the body around a caret.
     *
     * @param context active query context
     * @param key the caret
     * @return what is known there, or {@link CaretTypes#NONE} outside a body that is checked
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    public static CaretTypes types(@NotNull final QueryContext context, @NotNull final CaretKey key) {
        try {
            return find(context, key);
        } catch (final QueryFailedException failed) {
            if (failed.getCause() instanceof final CancelledException cancelled) {
                throw cancelled;
            }
            context.checkCancelled();
            return CaretTypes.NONE;
        }
    }

    /**
     * Completes and checks the body around a caret.
     *
     * @param context active query context
     * @param key the caret
     * @return what is known there
     */
    @NotNull
    private static CaretTypes find(@NotNull final QueryContext context, @NotNull final CaretKey key) {
        final ScriptSyntax syntax = context.get(XiniScriptQueries.SCRIPT_SYNTAX, key.file());
        if (syntax.tree() == null) {
            return CaretTypes.NONE;
        }
        final String text = syntax.document().unit().text().asString();
        final SyntaxNode body = key.offset() > text.length() ? null
                : bodyAround(syntax.tree().root(), text, key.offset());
        if (body == null) {
            return CaretTypes.NONE;
        }
        final CaretRepair repair = CaretRepair.of(text, body, key.offset(), context.cancellation());
        final SyntaxNode root = ScriptProviders.structured(syntax.document(),
                SourceUnit.standalone(SourceText.of(syntax.document().unit().name(), repair.text())),
                context.cancellation()).tree().root();
        final int start = body.range().start();
        final SyntaxNode copy = bodyAt(root, start, XiniKind.of(body.kind()));
        final SyntaxToken anchor = root.tokenAtOffset(repair.anchor()).preferRight();
        if (copy == null || anchor == null || anchor.range().start() != repair.anchor()
                || !copy.range().contains(anchor.range())) {
            return CaretTypes.NONE;
        }
        return check(context, key, body, copy, CaretPlace.of(anchor, repair.behind()));
    }

    /**
     * Checks the completed copy of a body.
     *
     * @param context active query context
     * @param key the caret
     * @param body the body in the file
     * @param copy the body in the copy
     * @param place the caret in the copy
     * @return what is known there
     */
    @NotNull
    private static CaretTypes check(@NotNull final QueryContext context, @NotNull final CaretKey key,
                                    @NotNull final SyntaxNode body, @NotNull final SyntaxNode copy,
                                    @NotNull final CaretPlace place) {
        final CaretRecorder recorder = place.recorder();
        final Diagnostics dropped = Diagnostics.create();
        final Budget budget = Budget.builder().limits(BudgetLimits.defaults().withMaxSteps(MAX_STEPS))
                .cancellation(context.cancellation()).build();
        final int start = body.range().start();
        try {
            final boolean checked;
            if (XiniKind.of(body.kind()) == XiniKind.FN_DECL || XiniKind.of(body.kind()) == XiniKind.CONST_DECL) {
                final ItemRef item = item(key, body);
                checked = item != null
                        && ItemChecks.caret(context, item, start, copy, place.receiver(), recorder, dropped, budget);
            } else {
                checked = KeyChecks.caret(context, key.file(), start, copy, place.receiver(), recorder, dropped,
                        budget);
            }
            return checked ? recorder.result() : CaretTypes.NONE;
        } catch (final BudgetExceededException exceeded) {
            // what was noted before the limit is still right
            return recorder.result();
        }
    }

    /**
     * Names the item that a declaration declares.
     *
     * @param key the caret
     * @param declaration the declaration
     * @return the item, or {@code null} if a name is missing
     */
    @Nullable
    private static ItemRef item(@NotNull final CaretKey key, @NotNull final SyntaxNode declaration) {
        final SyntaxToken name = XiniKind.of(declaration.kind()) == XiniKind.CONST_DECL
                ? new ConstDeclView(declaration).nameToken() : new FnDeclView(declaration).nameToken();
        if (name == null) {
            return null;
        }
        final SyntaxNode parent = declaration.parent();
        if (parent == null || XiniKind.of(parent.kind()) != XiniKind.IMPL_DECL) {
            return new ItemRef(key.file(), ScriptIdentifiers.normalize(name.text()));
        }
        final SyntaxToken owner = new ImplDeclView(parent).typeNameToken();
        return owner == null ? null : new ItemRef(key.file(), ScriptIdentifiers.normalize(owner.text()),
                ScriptIdentifiers.normalize(name.text()));
    }

    /**
     * Finds the innermost body around a caret.
     *
     * @param root root of the file
     * @param text text of the file
     * @param caret offset of the caret
     * @return the node that holds the body, or {@code null}
     */
    @Nullable
    private static SyntaxNode bodyAround(@NotNull final SyntaxNode root, @NotNull final String text,
                                         final int caret) {
        final SyntaxNode body = innermostBody(root, caret);
        if (body != null) {
            return body;
        }
        // a body that ends with its line has the caret behind it
        int offset = caret - 1;
        while (offset > 0 && (text.charAt(offset) == ' ' || text.charAt(offset) == '\t')) {
            offset--;
        }
        return offset < 0 ? null : innermostBody(root, offset);
    }

    /**
     * Finds the innermost body that contains an offset.
     *
     * @param root root of the file
     * @param offset the offset
     * @return the node that holds the body, or {@code null}
     */
    @Nullable
    private static SyntaxNode innermostBody(@NotNull final SyntaxNode root, final int offset) {
        SyntaxNode found = null;
        for (SyntaxNode node = root; node != null; node = ScriptNodes.childAt(node, offset)) {
            if (BODIES.contains(XiniKind.of(node.kind()))) {
                found = node;
            }
        }
        return found;
    }

    /**
     * Finds the body that starts at an offset.
     *
     * @param root root of the copy
     * @param start start of the body
     * @param kind kind of its node
     * @return the node, or {@code null}
     */
    @Nullable
    private static SyntaxNode bodyAt(@NotNull final SyntaxNode root, final int start, @NotNull final XiniKind kind) {
        for (SyntaxNode node = root; node != null; node = ScriptNodes.childAt(node, start)) {
            if (node.range().start() == start && XiniKind.of(node.kind()) == kind) {
                return node;
            }
        }
        return null;
    }
}
