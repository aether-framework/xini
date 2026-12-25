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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.lsp.analysis.ModuleDoors;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What can stand at a free place of a script, where no dot and no {@code ::} narrows the choice.
 *
 * <p>The nearest names come first: the locals, the values that the type of the place has, the names of the file, those
 * of the language, the keywords, the modules, and last the public names of included files that the file does not import
 * yet. Such a name brings its {@code use}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScopeItems {

    /**
     * Keywords that start a statement and need something behind them.
     */
    @NotNull
    private static final List<String> STATEMENTS = List.of("let", "for", "while", "loop");

    /**
     * Keywords that start a value and need something behind them.
     */
    @NotNull
    private static final List<String> VALUES = List.of("if", "match");

    /**
     * Prevents construction of the source.
     */
    private ScopeItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds the names that can start a value or a statement.
     *
     * @param caret the caret
     * @param items receives the items
     * @param part the part of the file that holds the script
     * @param start the start of the word under the caret
     * @param own path of the computed value that holds the caret, or {@code null} in a script block
     */
    static void add(@NotNull final ScriptCaret caret, @NotNull final ItemList items, @NotNull final SyntaxNode part,
                    final int start, @Nullable final XiniPath own) {
        final Set<String> taken = new HashSet<>();
        if (!caret.place().isWritten() && caret.place().isBehindIf()) {
            items.add(keyword(caret, "else"), true);
            items.close();
        }
        final List<CompletionItem> unfitting = locals(caret, items, taken);
        if (caret.place().isWritten()) {
            others(unfitting, items);
            if (!caret.constant() && caret.types().mutating() && !caret.place().isTarget()) {
                anchors(items, taken, own);
                items.close();
            }
            return;
        }
        final boolean braced = caret.place().isBraced();
        if (braced || caret.place().isQualifier()) {
            others(unfitting, items);
            file(caret, items, taken);
        } else {
            values(caret, items, "");
            others(unfitting, items);
            file(caret, items, taken);
            language(caret, items, taken);
            keywords(caret, items, taken, own);
        }
        if (!braced) {
            if (!caret.constant()) {
                hosted(caret, items);
            }
            PathItems.modules(caret.at(), items, "", caret.place());
        }
        others(caret, items, taken, part, start);
    }

    /**
     * Adds the locals that fit the place, the innermost and latest first, and holds the others back.
     *
     * @param caret the caret
     * @param items receives the locals that fit
     * @param taken receives the names of all locals
     * @return the items of the other locals that the place can name, in the same order
     */
    @NotNull
    private static List<CompletionItem> locals(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                               @NotNull final Set<String> taken) {
        final List<CompletionItem> unfitting = new ArrayList<>();
        for (final CaretTypes.Local local : caret.types().locals()) {
            taken.add(local.name());
            if (caret.place().isWritten() ? local.assignable()
                    : !caret.place().isQualifier() && !caret.place().isBraced()) {
                final CompletionItem item = CompletionItem.of(local.name(), CompletionKind.VARIABLE)
                        .withDetail(local.type().hasError() ? "local" : local.type().name());
                if (caret.fits(local.type())) {
                    items.add(item, true);
                } else {
                    unfitting.add(item);
                }
            }
        }
        items.close();
        return unfitting;
    }

    /**
     * Adds the locals that do not fit the place as one group.
     *
     * @param unfitting the locals
     * @param items receives them
     */
    private static void others(@NotNull final List<CompletionItem> unfitting, @NotNull final ItemList items) {
        unfitting.forEach(item -> items.add(item, false));
        items.close();
    }

    /**
     * Adds the values that a type lists: the variants of an enum, those of an optional value or of a result, and the
     * two of a truth value.
     *
     * @param caret the caret
     * @param items receives the values
     * @param rest what stands behind them for every other value, or an empty text
     */
    private static void values(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                               @NotNull final String rest) {
        final CheckType expected = caret.types().expected();
        if (expected == null) {
            return;
        }
        final TypeTable.EnumType variants = expected.declaration() == null ? null
                : caret.table().enumType(expected.declaration());
        final String name = variants == null ? null : visible(caret, variants.symbol());
        if (name != null) {
            DeclaredItems.variants(caret, items, variants, name + DeclaredItems.SEPARATOR);
        }
        final Set<String> written = caret.place().written();
        for (final String constructor : constructors(expected)) {
            DeclaredItems.constructor(caret, items, constructor, written.contains(constructor) ? null : expected);
        }
        if (expected.equals(CheckType.BOOLEAN)) {
            for (final String value : List.of("true", "false")) {
                items.add(CompletionItem.of(value, CompletionKind.KEYWORD), !written.contains(value));
            }
        }
        if (!rest.isEmpty()) {
            items.close();
            items.add(CompletionItem.of(rest, CompletionKind.KEYWORD).withDetail("every other value"), false);
        }
        items.close();
    }

    /**
     * Names the constructors of a type of the language.
     *
     * @param type the type
     * @return the constructors, empty for every other type
     */
    @NotNull
    private static List<String> constructors(@NotNull final CheckType type) {
        return switch (type.form()) {
            case OPTIONAL -> List.of("Some", "None");
            case RESULT -> List.of("Ok", "Err");
            default -> List.of();
        };
    }

    /**
     * Finds the shortest name under which the file sees a type.
     *
     * @param caret the caret
     * @param item the type
     * @return its name, the imported name or the name with its module, or {@code null} when the file cannot name it
     */
    @Nullable
    static String visible(@NotNull final ScriptCaret caret, @NotNull final XiniSymbol.Item item) {
        final String name = item.name().text();
        if (item.file().equals(caret.file())
                || ModuleDoors.siblings(caret.at().load(), caret.file()).contains(item.file())) {
            return name;
        }
        for (final ScriptItems.UseItem use : caret.at().own(XiniScriptQueries.SCRIPT_ITEMS).uses()) {
            if (use.name().text().equals(name) && item.file().equals(caret.module(use.module().text()))) {
                return use.localName().text();
            }
        }
        for (final Map.Entry<ModuleName, ResourceId> module
                : caret.scopes().visibleModules(caret.file()).entrySet()) {
            if (module.getValue().equals(item.file()) && item.equals(caret.exported(item.file(), name))) {
                return module.getKey().text() + DeclaredItems.SEPARATOR + name;
            }
        }
        return null;
    }

    /**
     * Adds the patterns that the type of the compared value has, or that type itself where {@code ::} follows.
     *
     * @param caret the caret
     * @param items receives the patterns
     */
    static void patterns(@NotNull final ScriptCaret caret, @NotNull final ItemList items) {
        if (!caret.place().isQualifier()) {
            values(caret, items, caret.place().isInMatch() ? "_" : "");
            return;
        }
        final CheckType expected = caret.types().expected();
        final XiniSymbol.Item type = expected == null || expected.declaration() == null
                || caret.table().enumType(expected.declaration()) == null ? null : expected.declaration();
        final String name = type == null ? null : visible(caret, type);
        if (name != null) {
            DeclaredItems.add(caret, items, type, name, List.of());
        }
    }

    /**
     * Adds the items that the file declares or imports.
     *
     * @param caret the caret
     * @param items receives the items
     * @param taken names of the locals, which hide an item; receives the names of the items
     */
    private static void file(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                             @NotNull final Set<String> taken) {
        final ScriptItems own = caret.at().own(XiniScriptQueries.SCRIPT_ITEMS);
        final Set<String> locals = Set.copyOf(taken);
        for (final ScriptItems.Declaration declaration : own.declarations()) {
            caret.at().context().cancellation().checkCancelled();
            final XiniSymbol.Item item = declaration.symbol();
            if (item.kind() == ItemKind.EXTERN_FN) {
                continue;
            }
            final String name = item.name().text();
            taken.add(name);
            final boolean inside = declaration.span().start() <= caret.at().offset()
                    && caret.at().offset() <= declaration.span().end();
            if (declaration.isAccepted() && !locals.contains(name) && !(caret.constant() && inside)) {
                DeclaredItems.add(caret, items, item, name, List.of());
            }
        }
        for (final QuantityDeclaration quantity
                : caret.at().own(XiniModelQueries.QUANTITY_TYPES).declarations()) {
            taken.add(quantity.name());
            if (!locals.contains(quantity.name()) && !caret.place().isBraced()) {
                DeclaredItems.quantity(caret, items, quantity);
            }
        }
        siblings(caret, items, taken, locals);
        items.closeByName();
        for (final ScriptItems.UseItem use : own.uses()) {
            final String name = use.localName().text();
            final XiniSymbol.Item item = caret.exported(caret.module(use.module().text()), use.name().text());
            if (item != null && taken.add(name)) {
                DeclaredItems.add(caret, items, item, name, List.of());
            }
        }
        for (final ScriptItems.PreludeUse use : own.preludeUses()) {
            final String name = use.localName().text();
            if (!name.equals(use.name().text()) && taken.add(name)) {
                for (final BuiltinSignature function : BuiltinSignatures.standard().functions(caret.minor())) {
                    if (function.name().equals(use.name().text())) {
                        DeclaredItems.builtIn(caret, items, function, name);
                    }
                }
            }
        }
        items.closeByName();
    }

    /**
     * Adds the items of the other files of the file's module, which the file sees without an import or a module name.
     *
     * @param caret the caret
     * @param items receives the items
     * @param taken names that the file declares; receives the names of the items
     * @param locals names of the locals, which hide an item
     */
    private static void siblings(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                 @NotNull final Set<String> taken, @NotNull final Set<String> locals) {
        for (final ResourceId sibling : ModuleDoors.siblings(caret.at().load(), caret.file())) {
            for (final ScriptItems.Declaration declaration
                    : caret.at().of(XiniScriptQueries.SCRIPT_ITEMS, sibling).declarations()) {
                caret.at().context().cancellation().checkCancelled();
                final XiniSymbol.Item item = declaration.symbol();
                final String name = item.name().text();
                if (item.kind() != ItemKind.EXTERN_FN && declaration.isAccepted() && !locals.contains(name)
                        && taken.add(name)) {
                    DeclaredItems.add(caret, items, item, name, List.of());
                }
            }
            for (final QuantityDeclaration quantity
                    : caret.at().of(XiniModelQueries.QUANTITY_TYPES, sibling).declarations()) {
                if (!locals.contains(quantity.name()) && taken.add(quantity.name()) && !caret.place().isBraced()) {
                    DeclaredItems.quantity(caret, items, quantity);
                }
            }
        }
    }

    /**
     * Adds the functions and constructors of the language.
     *
     * @param caret the caret
     * @param items receives the functions
     * @param taken names of the file, which hide a function
     */
    private static void language(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                 @NotNull final Set<String> taken) {
        for (final BuiltinSignature function : BuiltinSignatures.standard().functions(caret.minor())) {
            if (caret.constant() && function.name().equals("debug")) {
                continue;
            }
            if (!taken.contains(function.name())) {
                DeclaredItems.builtIn(caret, items, function, function.name());
            } else if (caret.minor() >= PreludeNames.RANKED_SINCE) {
                DeclaredItems.builtIn(caret, items, function,
                        ScriptModuleNames.PRELUDE + DeclaredItems.SEPARATOR + function.name());
            }
        }
        items.closeByName();
        final List<String> offered = caret.types().expected() == null ? List.of()
                : constructors(caret.types().expected());
        for (final String constructor : List.of("Some", "None", "Ok", "Err")) {
            if (!offered.contains(constructor) && !taken.contains(constructor)) {
                DeclaredItems.constructor(caret, items, constructor, null);
            }
        }
        items.close();
    }

    /**
     * Adds the keywords that can stand at the caret.
     *
     * @param caret the caret
     * @param items receives the keywords
     * @param taken names of the locals
     * @param own path of the computed value that holds the caret, or {@code null} in a script block
     */
    private static void keywords(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                 @NotNull final Set<String> taken, @Nullable final XiniPath own) {
        if (caret.place().kind() == ScriptPlace.Kind.STATEMENT) {
            STATEMENTS.forEach(word -> {
                items.add(keyword(caret, word), false);
                if (own == null) {
                    Skeletons.add(caret.at(), items, word);
                }
            });
            if (caret.place().isIn(Set.of(XiniKind.FN_DECL, XiniKind.FN_ITEM, XiniKind.CLOSURE_EXPR))) {
                items.add(CompletionItem.of("return", CompletionKind.KEYWORD), false);
            }
            if (caret.place().isIn(Set.of(XiniKind.LOOP_EXPR, XiniKind.WHILE_EXPR, XiniKind.FOR_EXPR))) {
                items.add(CompletionItem.of("break", CompletionKind.KEYWORD), false);
                items.add(CompletionItem.of("continue", CompletionKind.KEYWORD), false);
            }
        }
        VALUES.forEach(word -> {
            items.add(keyword(caret, word), false);
            if (own == null && caret.place().kind() == ScriptPlace.Kind.STATEMENT) {
                Skeletons.add(caret.at(), items, word);
                if (word.equals("match")) {
                    Skeletons.matches(caret, items);
                }
            }
        });
        if (caret.types().expected() == null || !caret.types().expected().equals(CheckType.BOOLEAN)) {
            items.add(CompletionItem.of("true", CompletionKind.KEYWORD), false);
            items.add(CompletionItem.of("false", CompletionKind.KEYWORD), false);
        }
        if (!caret.constant()) {
            anchors(items, taken, own);
        }
        items.close();
    }

    /**
     * Adds the words that name a section. A script block stands in no section, so it reads keys through {@code root}.
     *
     * @param items receives the words
     * @param taken names of the locals
     * @param own path of the computed value that holds the caret, or {@code null} in a script block
     */
    private static void anchors(@NotNull final ItemList items, @NotNull final Set<String> taken,
                                @Nullable final XiniPath own) {
        if (own != null && !taken.contains("self")) {
            items.add(CompletionItem.of("self", CompletionKind.KEYWORD).withDetail("the section of this script"),
                    false);
        }
        if (own != null && own.length() > 1) {
            items.add(CompletionItem.of("super", CompletionKind.KEYWORD)
                    .withDetail("the section around the section of this script"), false);
        }
        items.add(CompletionItem.of("root", CompletionKind.KEYWORD).withDetail("the top of the configuration"),
                false);
    }

    /**
     * Creates the item of a keyword that needs something behind it.
     *
     * @param caret the caret
     * @param word the keyword
     * @return the item, which writes a blank behind the word unless one is there
     */
    @NotNull
    static CompletionItem keyword(@NotNull final ScriptCaret caret, @NotNull final String word) {
        return keyword(caret.at(), word);
    }

    /**
     * Creates the item of a keyword that needs something behind it.
     *
     * @param at the caret
     * @param word the keyword
     * @return the item, which writes a blank behind the word unless one is there
     */
    @NotNull
    static CompletionItem keyword(@NotNull final LoadedCaret at, @NotNull final String word) {
        final String text = at.document().text();
        final boolean blank = at.offset() < text.length() && Character.isWhitespace(text.charAt(at.offset()))
                && text.charAt(at.offset()) != '\n' && text.charAt(at.offset()) != '\r';
        return CompletionItem.of(word, CompletionKind.KEYWORD).withInsertText(blank ? word : word + ' ');
    }

    /**
     * Adds the functions of the host and the capabilities that the file declares.
     *
     * @param caret the caret
     * @param items receives them
     */
    private static void hosted(@NotNull final ScriptCaret caret, @NotNull final ItemList items) {
        final ScriptItems own = caret.at().own(XiniScriptQueries.SCRIPT_ITEMS);
        for (final ScriptItems.Declaration declaration : own.declarations()) {
            if (declaration.isAccepted() && declaration.symbol().kind() == ItemKind.EXTERN_FN) {
                DeclaredItems.add(caret, items, declaration.symbol(),
                        PathItems.HOST + DeclaredItems.SEPARATOR + declaration.symbol().name().text(), List.of());
            }
        }
        items.closeByName();
        if (caret.place().isQualifier() && own.declarations().stream().anyMatch(declaration ->
                declaration.isAccepted() && declaration.symbol().kind() == ItemKind.EXTERN_FN)) {
            items.add(CompletionItem.of(PathItems.HOST, CompletionKind.MODULE).withDetail("functions of the host"),
                    false);
        }
        final Set<String> named = new HashSet<>();
        for (final ScriptItems.Declaration capability : own.capabilities()) {
            final String name = capability.symbol().name().text();
            if (named.add(name)) {
                items.add(CompletionItem.of(name, CompletionKind.MODULE).withDetail("capability")
                        .withInsertText(caret.qualifier(name)), false);
            }
        }
        items.closeByName();
    }

    /**
     * Adds the public names of included files that the file does not import.
     *
     * @param caret the caret
     * @param items receives the names
     * @param taken names that the file uses already, which an import must not hide
     * @param part the part of the file that holds the script
     * @param start the start of the word under the caret
     */
    private static void others(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                               @NotNull final Set<String> taken, @NotNull final SyntaxNode part, final int start) {
        final ScriptItems own = caret.at().own(XiniScriptQueries.SCRIPT_ITEMS);
        final Set<String> imported = new HashSet<>();
        for (final ScriptItems.UseItem use : own.uses()) {
            imported.add(use.module().text() + DeclaredItems.SEPARATOR + use.name().text());
        }
        taken.addAll(BuiltinSignatures.standard().preludeNames());
        ImportPlace place = null;
        final List<ResourceId> siblings = ModuleDoors.siblings(caret.at().load(), caret.file());
        for (final Map.Entry<ModuleName, ResourceId> module
                : caret.scopes().visibleModules(caret.file()).entrySet()) {
            // the file sees the items of its own module without an import
            if (module.getValue().equals(caret.file()) || siblings.contains(module.getValue())) {
                continue;
            }
            for (final XiniSymbol symbol : caret.scopes().exports(module.getValue())) {
                caret.at().context().cancellation().checkCancelled();
                if (!(symbol instanceof final XiniSymbol.Item item)) {
                    continue;
                }
                final String name = item.name().text();
                final String path = module.getKey().text() + DeclaredItems.SEPARATOR + name;
                if (imported.contains(path)) {
                    continue;
                }
                if (taken.contains(name)) {
                    DeclaredItems.add(caret, items, item, path, List.of());
                    continue;
                }
                if (place == null) {
                    place = ImportPlace.of(caret.at(), part, start);
                }
                DeclaredItems.add(caret, items, item, name,
                        List.of(place.edit(module.getKey().text(), name)));
            }
        }
        items.closeByName();
    }
}
