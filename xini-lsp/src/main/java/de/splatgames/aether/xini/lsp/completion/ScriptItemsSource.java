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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.navigation.WrittenTypes;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What may stand at a caret in a script.
 *
 * <p>The grammar says what kind of name the place takes, the checker which names and types are known there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptItemsSource {

    /**
     * Words that start an item of a script block, the common ones first.
     */
    @NotNull
    private static final List<String> ITEMS = List.of("fn", "const", "struct", "enum", "impl", "type", "use",
            "extern");

    /**
     * Words that start a public item.
     */
    @NotNull
    private static final List<String> PUBLIC_ITEMS = List.of("fn", "const", "struct", "enum", "type");

    /**
     * Prevents construction of the source.
     */
    private ScriptItemsSource() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists what may stand at the caret.
     *
     * @param at the caret
     * @param caret what stands around the caret
     * @return the items in their order
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@NotNull final LoadedCaret at,
                                                    @NotNull final CaretContext.ScriptName caret) {
        final XiniHeader header = at.own(XiniModelQueries.HEADER);
        final ScriptPlace place = ScriptPlace.of(at, caret);
        final TextRange word = caret.word();
        final ItemList items = new ItemList();
        if (place.isModulePart()) {
            PathItems.moduleParts(at, items, place.parts());
            return items.items();
        }
        if (place.isModuleBeforePath()
                || place.kind() == ScriptPlace.Kind.TYPE && !place.parts().isEmpty()) {
            PathItems.modules(at, items, place.parts(), place);
            return items.items();
        }
        if (isBehindElse(at, word.start())) {
            items.add(ScopeItems.keyword(at, "if"), false);
            Skeletons.add(at, items, "if");
            return items.items();
        }
        switch (place.kind()) {
            case NONE -> {
                // the name is new, or nothing can stand here
            }
            case ITEM -> starts(at, place, header.moduleName() != null, items);
            case METHOD -> {
                items.add(ScopeItems.keyword(at, "fn"), false);
                Skeletons.method(at, items);
            }
            case EXTERN -> {
                items.add(ScopeItems.keyword(at, "fn"), false);
                List.of("clock", "random", "env").forEach(name ->
                        items.add(CompletionItem.of(name, CompletionKind.MODULE).withDetail("capability"), false));
            }
            case IN -> items.add(ScopeItems.keyword(at, "in"), false);
            case ELSE -> items.add(ScopeItems.keyword(at, "else"), false);
            case IMPL -> implemented(at, items);
            case USE -> PathItems.imports(at, place, items);
            case TYPE -> {
                return TypeItems.items(at, new CaretContext.TypeName(word, place.qualifier(), place.hasArguments(),
                        false));
            }
            case EXPRESSION, STATEMENT, PATTERN, MEMBER, FIELD, UNIT -> names(at, place, caret, items);
        }
        return items.items();
    }

    /**
     * Reports whether the word under the caret follows {@code else}, behind which only {@code if} can be completed.
     *
     * @param at the caret
     * @param start the start of the word
     * @return whether the last token in front of the word is {@code else}
     */
    private static boolean isBehindElse(@NotNull final LoadedCaret at, final int start) {
        final String text = at.document().text();
        String last = "";
        for (SyntaxToken token = at.context().syntax().tree().root().firstToken();
                token != null && token.range().start() < start; token = token.nextToken()) {
            if (!token.kind().isTrivia() && !token.kind().isComment() && !token.kind().isDocComment()) {
                last = text.substring(token.range().start(), token.range().end());
            }
        }
        return last.equals("else");
    }

    /**
     * Adds the words that start an item.
     *
     * @param at the caret
     * @param place the place of the caret
     * @param module whether the file is a module, so that its items can be public
     * @param items receives the words
     */
    private static void starts(@NotNull final LoadedCaret at, @NotNull final ScriptPlace place,
                               final boolean module, @NotNull final ItemList items) {
        final List<String> words = place.isPublic() ? PUBLIC_ITEMS : ITEMS;
        words.forEach(word -> {
            items.add(ScopeItems.keyword(at, word), false);
            Skeletons.add(at, items, word);
        });
        if (module && !place.isPublic()) {
            items.add(ScopeItems.keyword(at, "pub"), false);
        }
    }

    /**
     * Adds the types of the file that can have methods.
     *
     * @param at the caret
     * @param items receives the types
     */
    private static void implemented(@NotNull final LoadedCaret at, @NotNull final ItemList items) {
        for (final ScriptItems.Declaration declaration : at.own(XiniScriptQueries.SCRIPT_ITEMS).declarations()) {
            final ItemKind kind = declaration.symbol().kind();
            if (declaration.isAccepted() && (kind == ItemKind.STRUCT || kind == ItemKind.ENUM)) {
                items.add(DeclaredItems.imported(declaration.symbol()), false);
            }
        }
        items.closeByName();
    }

    /**
     * Adds the names that a value, a pattern or a member can use.
     *
     * @param at the caret
     * @param place the place of the caret
     * @param word the word under the caret
     * @param items receives the names
     */
    private static void names(@NotNull final LoadedCaret at, @NotNull final ScriptPlace place,
                              @NotNull final CaretContext.ScriptName word, @NotNull final ItemList items) {
        final ScriptCaret caret = ScriptCaret.of(at, place);
        final SyntaxNode part = ScriptPlace.part(word);
        final XiniPath own = MemberItems.own(at, part);
        final String path = place.qualifier();
        switch (place.kind()) {
            case MEMBER -> {
                MemberItems.add(caret, items, own, !word.word().isEmpty());
                if (caret.types().receiver() == null && caret.types().section() == null
                        && !place.parts().isEmpty()) {
                    PathItems.modules(at, items, place.parts(), place);
                }
            }
            case FIELD -> fields(caret, items);
            case UNIT -> MemberItems.units(caret, items, !word.word().isEmpty());
            default -> {
                if (path != null) {
                    PathItems.add(caret, items, path, own);
                } else if (!place.parts().isEmpty()) {
                    PathItems.modules(at, items, place.parts(), place);
                } else if (place.kind() == ScriptPlace.Kind.PATTERN) {
                    ScopeItems.patterns(caret, items);
                } else {
                    ScopeItems.add(caret, items, part, word.word().start(), own);
                    qualifying(caret, items, own);
                }
            }
        }
    }

    /**
     * Keeps the names in front of {@code ::} that hold the name behind it, unless none does. A name that needs an
     * import is looked for in every module that the file sees.
     *
     * @param caret the caret
     * @param items the names
     * @param own path of the computed value that holds the caret, or {@code null} in a script block
     */
    private static void qualifying(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                   @Nullable final XiniPath own) {
        final String following = caret.place().following();
        if (following == null) {
            return;
        }
        final Set<String> modules = PathItems.visible(caret.at(), "").keySet();
        items.narrow(item -> Stream.concat(Stream.of(item.label()),
                        modules.stream().map(module -> module + DeclaredItems.SEPARATOR + item.label()))
                .anyMatch(path -> {
                    caret.at().context().cancellation().checkCancelled();
                    final ItemList members = new ItemList();
                    PathItems.add(caret, members, path, own);
                    return members.items().stream().anyMatch(member -> member.label().equals(following));
                }));
    }

    /**
     * Adds the fields that a literal does not set yet or that a pattern does not name yet.
     *
     * @param caret the caret
     * @param items receives the fields
     */
    private static void fields(@NotNull final ScriptCaret caret, @NotNull final ItemList items) {
        final String name = caret.place().struct();
        if (name == null) {
            return;
        }
        final CheckType type = caret.type(name);
        final TypeTable.StructType struct = type == null || type.declaration() == null ? null
                : caret.table().struct(type.declaration());
        final Set<String> written = caret.place().written();
        final boolean named = caret.place().isAssigned() || caret.place().isTakenApart();
        for (final TypeTable.Field field : struct == null ? variant(caret, name) : struct.fields()) {
            if (!written.contains(field.name())) {
                final CompletionItem item = CompletionItem.of(field.name(), CompletionKind.FIELD)
                        .withDetail(struct == null ? field.type().name()
                                : WrittenTypes.ofMember(caret.at().load(), struct.symbol(), field.name(),
                                        ": " + field.type().name()).substring(2))
                        .withInsertText(named ? field.name() : field.name() + ": ");
                items.add(struct == null ? item : new ItemData(ItemData.Kind.MEMBER, struct.symbol().file(),
                        struct.symbol().name().text() + DeclaredItems.SEPARATOR + field.name()).addTo(item), false);
            }
        }
    }

    /**
     * Finds the fields of a variant.
     *
     * @param caret the caret
     * @param path the variant with its enum, as written
     * @return its fields, empty when the path names no variant with fields
     */
    @NotNull
    private static @Unmodifiable List<TypeTable.Field> variant(@NotNull final ScriptCaret caret,
                                                               @NotNull final String path) {
        final int end = path.lastIndexOf(DeclaredItems.SEPARATOR);
        final CheckType type = end < 0 ? null : caret.type(path.substring(0, end).strip());
        final TypeTable.EnumType variants = type == null || type.declaration() == null ? null
                : caret.table().enumType(type.declaration());
        if (variants != null) {
            final String name = path.substring(end + DeclaredItems.SEPARATOR.length()).strip();
            for (final TypeTable.Variant variant : variants.variants()) {
                if (variant.name().equals(name) && variant.form() == TypeTable.Form.STRUCT) {
                    return variant.fields();
                }
            }
        }
        return List.of();
    }
}
