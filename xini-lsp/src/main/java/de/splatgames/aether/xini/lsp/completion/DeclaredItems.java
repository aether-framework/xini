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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.xini.lsp.analysis.WrittenTypes;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Items for functions, constants, types and variants in a script.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DeclaredItems {

    /**
     * Separator between a module or a type and a name.
     */
    @NotNull
    static final String SEPARATOR = "::";

    /**
     * Prevents construction of the source.
     */
    private DeclaredItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds an item of a file, if its place can use it.
     *
     * @param caret the caret
     * @param items receives the item
     * @param item the declaration
     * @param written the name as the place writes it
     * @param edits what else accepting the item changes
     */
    static void add(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                    @NotNull final XiniSymbol.Item item, @NotNull final String written,
                    @NotNull final List<TextReplacement> edits) {
        if ((caret.place().isQualifier() || caret.place().isBraced())
                && (item.kind() == ItemKind.FN || item.kind() == ItemKind.EXTERN_FN
                || item.kind() == ItemKind.CONST)) {
            return;
        }
        final CheckType type = switch (item.kind()) {
            case FN, EXTERN_FN -> {
                final FunctionSignature signature = caret.table().signature(item);
                if (signature != null && !caret.constant()
                        && (!signature.isMutating() || caret.types().mutating())) {
                    final boolean asValue = caret.fits(signature.functionType());
                    final CompletionItem function = item(caret, item, written,
                            CalleeSignatures.text(item, signature)).withAdditionalEdits(edits);
                    items.add(asValue ? function : caret.call(function, written, !signature.parameters().isEmpty())
                            .withAdditionalEdits(edits), asValue || caret.fits(signature.result()));
                }
                yield null;
            }
            case CONST -> {
                final CheckType constant = caret.table().constantType(item);
                items.add(item(caret, item, written, constant == null ? "constant"
                        : constant.name()).withAdditionalEdits(edits), caret.fits(constant));
                yield null;
            }
            case STRUCT, ENUM, TYPE_ALIAS, QUANTITY -> caret.table().typeOf(item);
            case EXTERN_CAPABILITY -> null;
        };
        // no type can be called, so none fits in front of parentheses
        if (type == null || caret.place().isCalled()) {
            return;
        }
        final TypeTable.StructType struct = type.declaration() == null ? null
                : caret.table().struct(type.declaration());
        if (caret.place().isBraced() && struct == null) {
            return;
        }
        final CompletionItem named = item(caret, item, written, item.kind().phrase() + ' ' + item.name().text());
        if (struct != null) {
            if (caret.place().isHead() && !caret.place().isQualifier() && caret.place().kind()
                    != ScriptPlace.Kind.PATTERN) {
                return;
            }
            items.add((caret.place().isQualifier() ? named.withInsertText(written)
                    : caret.literal(named, written, !struct.fields().isEmpty())).withAdditionalEdits(edits),
                    caret.fits(type));
        } else if (type.declaration() != null || caret.quantity(type) != null
                || !BuiltinSignatures.standard().constants(type).isEmpty()) {
            items.add(named.withInsertText(caret.qualifier(written)).withAdditionalEdits(edits), caret.fits(type));
        }
    }

    /**
     * Creates the item of a declaration at a place that uses it.
     *
     * @param caret the caret
     * @param item the declaration
     * @param label the name as the place writes it
     * @param detail what the declaration is, on one line
     * @return the item, which names the file unless it is the one of the caret
     */
    @NotNull
    private static CompletionItem item(@NotNull final ScriptCaret caret, @NotNull final XiniSymbol.Item item,
                                       @NotNull final String label, @NotNull final String detail) {
        return named(item, label, item.file().equals(caret.file()) ? detail : detail + ItemTexts.in(item.file()));
    }

    /**
     * Creates the item of a declaration.
     *
     * @param item the declaration
     * @param label the name as the place writes it
     * @param detail the text beside the name
     * @return the item
     */
    @NotNull
    private static CompletionItem named(@NotNull final XiniSymbol.Item item, @NotNull final String label,
                                        @NotNull final String detail) {
        final ItemData.Kind data = switch (item.kind()) {
            case STRUCT, ENUM, TYPE_ALIAS, QUANTITY -> ItemData.Kind.TYPE;
            default -> ItemData.Kind.ITEM;
        };
        return new ItemData(data, item.file(), item.name().text()).addTo(
                CompletionItem.of(label, kind(item)).withDetail(detail));
    }

    /**
     * Creates the item of a declaration that is only named, not used.
     *
     * @param item the declaration
     * @return the item
     */
    @NotNull
    static CompletionItem imported(@NotNull final XiniSymbol.Item item) {
        return named(item, item.name().text(), item.kind().phrase() + ' ' + item.name().text()
                + ItemTexts.in(item.file()));
    }

    /**
     * Returns the kind that an editor shows for a declaration.
     *
     * @param item the declaration
     * @return the kind of its item
     */
    @NotNull
    private static CompletionKind kind(@NotNull final XiniSymbol.Item item) {
        return switch (item.kind()) {
            case FN, EXTERN_FN -> CompletionKind.FUNCTION;
            case CONST -> CompletionKind.CONSTANT;
            case STRUCT -> CompletionKind.STRUCT;
            case ENUM -> CompletionKind.ENUM;
            case TYPE_ALIAS, QUANTITY -> CompletionKind.CLASS;
            case EXTERN_CAPABILITY -> CompletionKind.MODULE;
        };
    }

    /**
     * Adds a quantity type that the file declares, unless parentheses follow.
     *
     * @param caret the caret
     * @param items receives the item
     * @param quantity the declaration
     */
    static void quantity(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                         @NotNull final QuantityDeclaration quantity) {
        if (!quantity.isPoisoned() && !caret.place().isCalled()) {
            items.add(new ItemData(ItemData.Kind.TYPE, quantity.resource(), quantity.name()).addTo(
                    CompletionItem.of(quantity.name(), CompletionKind.CLASS).withDetail(ItemTexts.quantity(quantity))
                            .withInsertText(caret.qualifier(quantity.name()))),
                    caret.fits(CheckType.quantity(quantity)));
        }
    }

    /**
     * Adds the variants of an enum in the order of their declaration, those that a {@code match} does not name yet
     * first. Where parentheses or braces follow, only the variants that take them are offered.
     *
     * @param caret the caret
     * @param items receives the variants
     * @param type the enum
     * @param prefix the text before each name
     */
    static void variants(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                         @NotNull final TypeTable.EnumType type, @NotNull final String prefix) {
        final Set<String> written = caret.place().written();
        for (final TypeTable.Variant variant : type.variants()) {
            if (caret.place().isBraced() && variant.form() != TypeTable.Form.STRUCT
                    || caret.place().isCalled() && variant.form() != TypeTable.Form.TUPLE) {
                continue;
            }
            final String name = prefix + variant.name();
            final CompletionItem item = new ItemData(ItemData.Kind.MEMBER, type.symbol().file(),
                    type.symbol().name().text() + SEPARATOR + variant.name()).addTo(
                    CompletionItem.of(name, CompletionKind.ENUM_MEMBER).withDetail(variant.name()
                            + WrittenTypes.ofMember(caret.at().load(), type.symbol(), variant.name(),
                                    ItemTexts.variant(variant).substring(variant.name().length()))));
            if (variant.form() == TypeTable.Form.STRUCT && caret.place().isHead()
                    && caret.place().kind() != ScriptPlace.Kind.PATTERN) {
                continue;
            }
            items.add(switch (variant.form()) {
                case UNIT -> item;
                case TUPLE -> caret.call(item, name, true);
                case STRUCT -> caret.literal(item, name, !variant.fields().isEmpty());
            }, !written.contains(variant.name()));
        }
    }

    /**
     * Adds a built-in function.
     *
     * @param caret the caret
     * @param items receives the function
     * @param signature the function
     * @param written the name as the place writes it
     */
    static void builtIn(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                        @NotNull final BuiltinSignature signature, @NotNull final String written) {
        final CompletionItem item = new ItemData(ItemData.Kind.BUILT_IN, null, signature.id()).addTo(
                CompletionItem.of(written, CompletionKind.FUNCTION)
                        .withDetail(CalleeSignatures.text(signature, Map.of())));
        items.add(caret.call(item, written, !signature.parameters().isEmpty()), caret.fits(signature, Map.of()));
    }

    /**
     * Adds a constructor of an optional value or of a result.
     *
     * @param caret the caret
     * @param items receives the constructor
     * @param name its name
     * @param type the type of its value, or {@code null} when the place does not say it
     */
    static void constructor(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                            @NotNull final String name, @Nullable final CheckType type) {
        final CompletionItem item = new ItemData(ItemData.Kind.BUILT_IN, null, name).addTo(
                CompletionItem.of(name, CompletionKind.ENUM_MEMBER)
                        .withDetail(type == null ? "built-in constructor" : type.name()));
        items.add(name.equals("None") ? item : caret.call(item, name, true), type != null);
    }

    /**
     * Adds the functions of a capability.
     *
     * @param caret the caret
     * @param items receives the functions
     * @param module the name of the capability
     */
    static void capability(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                           @NotNull final String module) {
        for (final CapabilityFunction function : CapabilityFunction.values()) {
            if (function.module().equals(module)) {
                items.add(caret.call(CompletionItem.of(function.functionName(), CompletionKind.FUNCTION)
                                .withDetail(CalleeSignatures.text(function)),
                        function.functionName(), !function.parameterTypes().isEmpty()), caret.fits(function.result()));
            }
        }
    }
}
