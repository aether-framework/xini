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

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What can stand behind {@code ::} in a script: the names of a type, of a module, of the host or of the language.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PathItems {

    /**
     * Module of the functions that the host offers.
     */
    @NotNull
    static final String HOST = "host";

    /**
     * Prevents construction of the source.
     */
    private PathItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds what a path can go on with.
     *
     * @param caret the caret
     * @param items receives the names
     * @param path the path before the last {@code ::}
     * @param own path of the computed value that holds the caret, or {@code null}
     */
    static void add(@NotNull final ScriptCaret caret, @NotNull final ItemList items, @NotNull final String path,
                    @Nullable final XiniPath own) {
        final CheckType type = caret.type(path);
        final ResourceId module = type == null ? caret.module(path) : null;
        if (type != null) {
            type(caret, items, type);
        } else if (module != null) {
            exports(caret, items, module);
            if (!caret.constant() && !caret.place().isWritten()) {
                MemberItems.keys(caret, items, module, XiniPath.root(), own);
            }
        } else if (path.equals(ScriptModuleNames.PRELUDE)) {
            for (final BuiltinSignature function : BuiltinSignatures.standard().functions(caret.minor())) {
                DeclaredItems.builtIn(caret, items, function, function.name());
            }
            items.closeByName();
        } else if (!caret.constant()) {
            host(caret, items, path);
        }
    }

    /**
     * Adds the functions of the host or of a capability that the file declares.
     *
     * @param caret the caret
     * @param items receives the functions
     * @param module the written module
     */
    private static void host(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                             @NotNull final String module) {
        final ScriptItems declared = caret.at().own(XiniScriptQueries.SCRIPT_ITEMS);
        if (module.equals(HOST)) {
            for (final ScriptItems.Declaration declaration : declared.declarations()) {
                if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.EXTERN_FN) {
                    DeclaredItems.add(caret, items, declaration.symbol(), declaration.symbol().name().text(),
                            List.of());
                }
            }
        } else if (declared.capabilities().stream()
                .anyMatch(capability -> capability.symbol().name().text().equals(module))) {
            DeclaredItems.capability(caret, items, module);
        }
        items.closeByName();
    }

    /**
     * Adds the public items of a module.
     *
     * @param caret the caret
     * @param items receives the items
     * @param module the file of the module
     */
    private static void exports(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                @NotNull final ResourceId module) {
        for (final XiniSymbol symbol : caret.scopes().exports(module)) {
            caret.at().context().cancellation().checkCancelled();
            if (symbol instanceof final XiniSymbol.Item item) {
                DeclaredItems.add(caret, items, item, item.name().text(), List.of());
            }
        }
        items.closeByName();
    }

    /**
     * Adds the constants, variants, units and associated functions of a type.
     *
     * @param caret the caret
     * @param items receives the names
     * @param type the type
     */
    private static void type(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                             @NotNull final CheckType type) {
        final boolean pattern = caret.place().kind() == ScriptPlace.Kind.PATTERN;
        final QuantityDeclaration quantity = caret.quantity(type);
        if (quantity != null) {
            if (!pattern) {
                quantity(caret, items, quantity, type);
            }
            return;
        }
        if (type.declaration() == null) {
            for (final BuiltinSignature constant : BuiltinSignatures.standard().constants(type)) {
                items.add(new ItemData(ItemData.Kind.BUILT_IN, null, constant.id()).addTo(
                        CompletionItem.of(constant.name(), CompletionKind.CONSTANT).withDetail(constant.text())),
                        caret.fits(type));
            }
            items.close();
            return;
        }
        final TypeTable.EnumType variants = caret.table().enumType(type.declaration());
        if (variants != null) {
            DeclaredItems.variants(caret, items, variants, "");
            items.close();
        }
        if (pattern || caret.constant()) {
            return;
        }
        for (final TypeTable.MethodType method : caret.table().methods(type.declaration())) {
            final FunctionSignature signature = method.signature();
            if (!method.hasSelf() && (!signature.isMutating() || caret.types().mutating())) {
                items.add(caret.call(new ItemData(ItemData.Kind.MEMBER, type.declaration().file(),
                                type.declaration().name().text() + DeclaredItems.SEPARATOR + method.name()).addTo(
                                CompletionItem.of(method.name(), CompletionKind.FUNCTION)
                                        .withDetail(CalleeSignatures.text(method))), method.name(),
                        !signature.parameters().isEmpty()), caret.fits(signature.result()));
            }
        }
        items.closeByName();
    }

    /**
     * Adds the units of a quantity type, which make a value of a number, and its constants.
     *
     * @param caret the caret
     * @param items receives the names
     * @param quantity the declaration
     * @param type the type
     */
    private static void quantity(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                 @NotNull final QuantityDeclaration quantity, @NotNull final CheckType type) {
        for (final Map.Entry<String, String> unit : ItemTexts.units(quantity).entrySet()) {
            final CompletionItem item = CompletionItem.of(unit.getKey(), CompletionKind.UNIT);
            items.add(caret.call(unit.getValue().isEmpty() ? item : item.withDetail(unit.getValue()), unit.getKey(),
                    true), false);
        }
        items.close();
        for (final String constant : List.of("ZERO", "MIN", "MAX")) {
            if (BuiltinSignatures.standard().quantityMember(constant) != null) {
                items.add(CompletionItem.of(constant, CompletionKind.CONSTANT).withDetail(type.name()), false);
            }
        }
        items.close();
    }

    /**
     * Adds the modules that the file sees.
     *
     * @param caret the caret
     * @param items receives the modules
     * @param parts the parts of the name before the caret with a dot behind each, or an empty text
     * @param place the place of the caret
     */
    static void modules(@NotNull final LoadedCaret caret, @NotNull final ItemList items,
                        @NotNull final String parts, @NotNull final ScriptPlace place) {
        visible(caret, parts).forEach((name, file) -> items.add(CompletionItem.of(name, CompletionKind.MODULE)
                .withInsertText(place.isQualifier() ? name : name + DeclaredItems.SEPARATOR)
                .withDetail("module" + ItemTexts.in(file)), false));
        items.close();
    }

    /**
     * Adds the parts of module names that can stand in front of a dot.
     *
     * @param caret the caret
     * @param items receives the parts
     * @param parts the parts of a module name in front of the caret, each with a dot behind it
     */
    static void moduleParts(@NotNull final LoadedCaret caret, @NotNull final ItemList items,
                            @NotNull final String parts) {
        final Set<String> next = new TreeSet<>();
        for (final String rest : visible(caret, parts).keySet()) {
            final int dot = rest.indexOf('.');
            if (dot > 0) {
                next.add(rest.substring(0, dot));
            }
        }
        next.forEach(name -> items.add(CompletionItem.of(name, CompletionKind.MODULE).withDetail("module"), false));
        items.close();
    }

    /**
     * Finds the modules that the file of the caret sees under a prefix.
     *
     * @param caret the caret
     * @param parts the parts of a module name, each with a dot behind it
     * @return the files by the rest of their module name, in its order
     */
    @NotNull
    static Map<String, ResourceId> visible(@NotNull final LoadedCaret caret, @NotNull final String parts) {
        final Map<String, ResourceId> modules = new TreeMap<>();
        for (final Map.Entry<ModuleName, ResourceId> module : caret.load().evaluator()
                .get(XiniScriptQueries.SCOPES, caret.load().key()).visibleModules(caret.file().resource())
                .entrySet()) {
            if (module.getKey().text().startsWith(parts) && !module.getValue().equals(caret.file().resource())) {
                modules.put(module.getKey().text().substring(parts.length()), module.getValue());
            }
        }
        return modules;
    }

    /**
     * Adds what a {@code use} can import: the modules, or the public items of the written one that the file has not
     * imported yet.
     *
     * @param at the caret
     * @param place what stands in front of the caret
     * @param items receives the names
     */
    static void imports(@NotNull final LoadedCaret at, @NotNull final ScriptPlace place,
                        @NotNull final ItemList items) {
        final String path = place.qualifier();
        if (path == null) {
            modules(at, items, place.parts(), place);
            return;
        }
        final ScriptItems own = at.own(XiniScriptQueries.SCRIPT_ITEMS);
        final ModuleName named = ModuleName.lookup(path);
        final ResourceId module = named == null ? null
                : at.load().evaluator().get(XiniScriptQueries.SCOPES, at.load().key())
                        .module(at.file().resource(), named);
        if (module == null) {
            return;
        }
        for (final XiniSymbol symbol : at.load().evaluator().get(XiniScriptQueries.SCOPES, at.load().key())
                .exports(module)) {
            if (symbol instanceof final XiniSymbol.Item item && own.uses().stream().noneMatch(use ->
                    use.module().text().equals(path) && use.name().text().equals(item.name().text()))) {
                items.add(DeclaredItems.imported(item), false);
            }
        }
        items.closeByName();
    }
}
