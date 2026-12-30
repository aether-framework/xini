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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A caret in a script together with what the checker knows there.
 *
 * @param at the caret
 * @param place what the grammar allows at the caret
 * @param types the types and names at the caret
 * @param table the types that the scripts of the load declare
 * @param scopes the names that each file sees
 * @param minor the minor version of the language that the file is written in
 * @param constant whether the caret stands in the value of a constant, which reads no key and calls no function of a
 *        file or of the host
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ScriptCaret(@NotNull LoadedCaret at, @NotNull ScriptPlace place, @NotNull CaretTypes types,
                   @NotNull TypeTable table, @NotNull ScriptScopes scopes, int minor, boolean constant) {

    /**
     * Rejects a missing component.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ScriptCaret {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(scopes, "scopes");
    }

    /**
     * Asks the checker about a caret.
     *
     * @param at the caret
     * @param place what the grammar allows there
     * @return the caret with its types
     */
    @NotNull
    static ScriptCaret of(@NotNull final LoadedCaret at, @NotNull final ScriptPlace place) {
        return new ScriptCaret(at, place,
                at.load().evaluator().get(XiniScriptQueries.CARET_TYPES, new CaretKey(at.file(), at.offset())),
                at.load().evaluator().get(XiniScriptQueries.TYPE_TABLE, at.load().key()),
                at.load().evaluator().get(XiniScriptQueries.SCOPES, at.load().key()),
                at.own(XiniModelQueries.HEADER).versionMinor(), place.isIn(Set.of(XiniKind.CONST_DECL)));
    }

    /**
     * Returns the file of the caret.
     *
     * @return the file
     */
    @NotNull
    ResourceId file() {
        return this.at.file().resource();
    }

    /**
     * Reports whether a value has the type that the place asks for. Where the place asks for a function, a part of
     * that function type that the arguments of a generic call have not settled allows any type.
     *
     * @param type the type of the value, or {@code null} when it is not known
     * @return whether the place asks for that type
     */
    boolean fits(@Nullable final CheckType type) {
        final CheckType expected = this.types.expected();
        if (type == null || expected == null) {
            return false;
        }
        if (expected.form() == CheckType.Form.FUNCTION) {
            return matches(expected, type);
        }
        return !expected.hasError() && expected.equals(type);
    }

    /**
     * Compares a type with one that has parts that are not settled.
     *
     * @param expected the type with its unsettled parts as error types
     * @param type the type to compare
     * @return whether the two agree wherever the first one says something
     */
    private static boolean matches(@NotNull final CheckType expected, @NotNull final CheckType type) {
        if (expected.form() == CheckType.Form.ERROR) {
            return true;
        }
        if (!expected.hasError()) {
            return expected.equals(type);
        }
        if (expected.form() != type.form() || !Objects.equals(expected.declaration(), type.declaration())
                || expected.arguments().size() != type.arguments().size()) {
            return false;
        }
        for (int index = 0; index < expected.arguments().size(); index++) {
            if (!matches(expected.arguments().get(index), type.arguments().get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a built-in function returns the type that the place asks for.
     *
     * @param signature the function
     * @param bound the types that the receiver of a method settles
     * @return whether the result fits; a result that depends on the arguments does not
     */
    boolean fits(@NotNull final BuiltinSignature signature, @NotNull final Map<String, CheckType> bound) {
        return this.types.expected() != null && signature.typeParameters().isEmpty()
                && this.fits(signature.result().instantiate(bound));
    }

    /**
     * Finds the file of a module that the file sees.
     *
     * @param name the written name
     * @return the file, or {@code null} when no visible module has the name
     */
    @Nullable
    ResourceId module(@NotNull final String name) {
        final ModuleName named = ModuleName.lookup(name);
        return named == null ? null : this.scopes.module(this.file(), named);
    }

    /**
     * Finds a public item of a file.
     *
     * @param file the file
     * @param name the name of the item
     * @return the item, or {@code null} when other files cannot name one
     */
    @Nullable
    XiniSymbol.Item exported(@Nullable final ResourceId file, @NotNull final String name) {
        if (file != null) {
            for (final XiniSymbol symbol : this.scopes.exports(file)) {
                if (symbol instanceof final XiniSymbol.Item item && item.name().text().equals(name)) {
                    return item;
                }
            }
        }
        return null;
    }

    /**
     * Finds the type that a path names.
     *
     * @param path the name of a type, with its module or without
     * @return the type, or {@code null} when the path names none
     */
    @Nullable
    CheckType type(@NotNull final String path) {
        final int separator = path.lastIndexOf("::");
        if (separator >= 0) {
            return this.typeOf(this.exported(this.module(path.substring(0, separator)),
                    path.substring(separator + 2)));
        }
        for (final ScriptItems.Declaration declaration : this.at.own(XiniScriptQueries.SCRIPT_ITEMS).declarations()) {
            final XiniSymbol.Item item = declaration.symbol();
            if (declaration.isAccepted() && item.name().text().equals(path) && this.typeOf(item) != null) {
                return this.typeOf(item);
            }
        }
        final QuantityDeclaration quantity = this.at.own(XiniModelQueries.QUANTITY_TYPES).find(path);
        if (quantity != null) {
            return quantity.isPoisoned() ? null : CheckType.quantity(quantity);
        }
        for (final ScriptItems.UseItem use : this.at.own(XiniScriptQueries.SCRIPT_ITEMS).uses()) {
            if (use.localName().text().equals(path)) {
                return this.typeOf(this.exported(this.module(use.module().text()), use.name().text()));
            }
        }
        final String prelude = this.scopes.preludeImport(this.file(), path);
        return CheckType.builtIn(prelude == null ? path : prelude);
    }

    /**
     * Returns the type that an item declares.
     *
     * @param item the item, or {@code null}
     * @return the type, or {@code null} when the item is no type or is broken
     */
    @Nullable
    private CheckType typeOf(@Nullable final XiniSymbol.Item item) {
        if (item == null || item.kind() != ItemKind.STRUCT && item.kind() != ItemKind.ENUM
                && item.kind() != ItemKind.TYPE_ALIAS && item.kind() != ItemKind.QUANTITY) {
            return null;
        }
        final CheckType type = this.table.typeOf(item);
        return type.hasError() ? null : type;
    }

    /**
     * Finds the declaration of a quantity type.
     *
     * @param type the type, or {@code null}
     * @return the declaration, or {@code null} for any other type
     */
    @Nullable
    QuantityDeclaration quantity(@Nullable final CheckType type) {
        if (type != null && type.origin() != null) {
            for (final QuantityDeclaration declaration
                    : this.at.of(XiniModelQueries.QUANTITY_TYPES, type.origin()).declarations()) {
                if (!declaration.isPoisoned() && CheckType.quantity(declaration).equals(type)) {
                    return declaration;
                }
            }
        }
        return null;
    }

    /**
     * Writes a name that a path goes on behind.
     *
     * @param written the name
     * @return the name with {@code ::} behind it unless that is there already
     */
    @NotNull
    String qualifier(@NotNull final String written) {
        return this.place.isQualifier() ? written : written + DeclaredItems.SEPARATOR;
    }

    /**
     * Lets an item write a call.
     *
     * @param item the item
     * @param written the function as the place names it
     * @param parameters whether the function takes arguments
     * @return the item, which writes the parentheses unless they are there and puts the caret between them when
     *         something belongs there
     */
    @NotNull
    CompletionItem call(@NotNull final CompletionItem item, @NotNull final String written, final boolean parameters) {
        if (this.place.isCalled()) {
            return item.withInsertText(written);
        }
        final CompletionItem call = item.withInsertText(written + "()");
        return parameters ? call.withCaret(written.length() + 1) : call;
    }

    /**
     * Lets an item write a struct or a variant with fields.
     *
     * @param item the item
     * @param written the struct or variant as the place names it
     * @param fields whether it has fields
     * @return the item, which writes the braces unless they are there and puts the caret between them
     */
    @NotNull
    CompletionItem literal(@NotNull final CompletionItem item, @NotNull final String written, final boolean fields) {
        if (this.place.isBraced()) {
            return item.withInsertText(written);
        }
        return fields ? item.withInsertText(written + " {  }").withCaret(written.length() + 3)
                : item.withInsertText(written + " {}");
    }
}
