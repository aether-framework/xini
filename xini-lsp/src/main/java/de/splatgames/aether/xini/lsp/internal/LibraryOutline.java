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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Builds the outline of a text of the standard library: types with their members, and free functions.
 *
 * <p>The methods and constants of a type are written in a block behind its declaration and belong to the symbol of the
 * type, whose range then ends with the block. A block for a group of types, such as {@code impl<T: integer> T}, is a
 * symbol named after the group. A declaration without a name is left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryOutline {

    /**
     * Nodes between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibraryOutline() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads the declarations of a library text.
     *
     * @param root root of its syntax tree
     * @param cancellation cancellation of the request
     * @return the symbols in the order of the text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<DocumentSymbol> symbols(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
        final List<Draft> drafts = new ArrayList<>();
        int steps = 0;
        int end = 0;
        for (final SyntaxNode node : root.descendants()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == null || node.range().start() < end) {
                continue;
            }
            final Draft draft = switch (kind) {
                case FN_DECL -> draft(new FnDeclView(node).nameToken(), SymbolKind.FUNCTION, node);
                case TYPE_ALIAS_DECL -> draft(new TypeAliasDeclView(node).nameToken(), SymbolKind.CLASS, node);
                case STRUCT_DECL -> draft(new StructDeclView(node).nameToken(), SymbolKind.STRUCT, node);
                case ENUM_DECL -> variants(new EnumDeclView(node));
                case IMPL_DECL -> members(new ImplDeclView(node));
                default -> null;
            };
            if (draft == null) {
                continue;
            }
            end = node.range().end();
            final Draft type = drafts.isEmpty() ? null : drafts.getLast();
            if (kind == XiniKind.IMPL_DECL && type != null && type.kind() != SymbolKind.FUNCTION
                    && type.name().equals(draft.name())) {
                final List<DocumentSymbol> children = new ArrayList<>(type.children());
                children.addAll(draft.children());
                drafts.set(drafts.size() - 1, new Draft(type.name(), type.kind(),
                        TextRange.of(type.range().start(), end), type.selection(), children));
            } else {
                drafts.add(draft);
            }
        }
        return drafts.stream().map(Draft::build).toList();
    }

    /**
     * Reads a declaration without members.
     *
     * @param name its name
     * @param kind its symbol kind
     * @param node its node
     * @return the symbol, or {@code null} without a name
     */
    @Nullable
    private static Draft draft(@Nullable final SyntaxToken name, @NotNull final SymbolKind kind,
                               @NotNull final SyntaxNode node) {
        return name == null || name.text().isBlank() ? null
                : new Draft(name.text(), kind, node.range(), name.range(), List.of());
    }

    /**
     * Reads an enum with its variants.
     *
     * @param view the enum
     * @return the symbol, or {@code null} without a name
     */
    @Nullable
    private static Draft variants(@NotNull final EnumDeclView view) {
        final Draft type = draft(view.nameToken(), SymbolKind.ENUM, view.syntax());
        if (type == null) {
            return null;
        }
        final List<DocumentSymbol> children = new ArrayList<>();
        view.variants().forEach(variant -> add(children,
                draft(variant.nameToken(), SymbolKind.ENUM_MEMBER, variant.syntax())));
        return new Draft(type.name(), type.kind(), type.range(), type.selection(), children);
    }

    /**
     * Reads a block of members.
     *
     * @param view the block
     * @return a symbol named after the type or the group of types, or {@code null} without a name
     */
    @Nullable
    private static Draft members(@NotNull final ImplDeclView view) {
        if (!(view.receiver() instanceof final NamedTypeView receiver)) {
            return null;
        }
        final Draft block = draft(receiver.nameToken(), SymbolKind.CLASS, view.syntax());
        if (block == null) {
            return null;
        }
        final String group = receiver.optionalMarks() > 0 ? null : bound(view.typeParameters(), block.name());
        final List<DocumentSymbol> children = new ArrayList<>();
        for (final ConstDeclView constant : view.constants()) {
            add(children, draft(constant.nameToken(), SymbolKind.CONSTANT, constant.syntax()));
        }
        for (final FnDeclView method : view.methods()) {
            add(children, draft(method.nameToken(), SymbolKind.METHOD, method.syntax()));
        }
        children.sort(Comparator.comparingInt(child -> child.range().start()));
        final String name = receiver.optionalMarks() > 0 ? "Option" : group == null ? block.name() : group;
        return new Draft(name, group == null ? SymbolKind.CLASS : SymbolKind.INTERFACE, block.range(),
                block.selection(), children);
    }

    /**
     * Returns the group of types that a type parameter stands for.
     *
     * @param parameters the type parameters, or {@code null}
     * @param name name of the parameter
     * @return the group, or {@code null} when there is no such parameter or it has no bound
     */
    @Nullable
    private static String bound(@Nullable final TypeParamListView parameters, @NotNull final String name) {
        if (parameters == null) {
            return null;
        }
        return parameters.parameters().stream()
                .filter(parameter -> parameter.name().equals(name) && parameter.bound() != null)
                .map(TypeParamListView.TypeParam::bound)
                .findFirst().orElse(null);
    }

    /**
     * Adds a member that has a name.
     *
     * @param children the members so far
     * @param member the member, or {@code null}
     */
    private static void add(@NotNull final List<DocumentSymbol> children, @Nullable final Draft member) {
        if (member != null) {
            children.add(member.build());
        }
    }

    /**
     * One symbol whose range can still grow.
     *
     * @param name its name
     * @param kind its kind
     * @param range the whole declaration
     * @param selection the name in the text
     * @param children its members in the order of the text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Draft(@NotNull String name, @NotNull SymbolKind kind, @NotNull TextRange range,
                         @NotNull TextRange selection, @NotNull List<DocumentSymbol> children) {

        /**
         * Builds the symbol.
         *
         * @return the symbol with its members
         */
        @NotNull
        private DocumentSymbol build() {
            return DocumentSymbol.builder(this.name, this.kind, this.range, this.selection)
                    .children(this.children).build();
        }
    }
}
