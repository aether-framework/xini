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
import de.splatgames.aether.xini.lsp.analysis.WrittenTypes;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.KeyChoice;
import de.splatgames.aether.xini.script.KeyPlace;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * What can stand behind a dot in a script: keys, sections, fields, methods and units.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MemberItems {

    /**
     * Prevents construction of the source.
     */
    private MemberItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds the members of the value before the caret, only the functions among them when arguments follow the name.
     *
     * <p>The keys and sections of a section come first, then the fields in the order of their declaration, the methods
     * that a script declares and the methods of the language.
     *
     * @param caret the caret
     * @param items receives the members
     * @param own path of the computed value that holds the caret, or {@code null}
     * @param named whether the member has a first letter already
     */
    static void add(@NotNull final ScriptCaret caret, @NotNull final ItemList items, @Nullable final XiniPath own,
                    final boolean named) {
        if (caret.place().isBehindNumber()) {
            units(caret, items, named);
            return;
        }
        final CaretTypes types = caret.types();
        if (types.section() != null) {
            final String module = caret.place().headQualifier();
            keys(caret, items, module == null ? null : caret.module(module), types.section(), own);
        }
        final CheckType receiver = types.receiver();
        if (receiver == null || receiver.form() == CheckType.Form.ERROR || receiver.form() == CheckType.Form.NEVER) {
            return;
        }
        final TypeTable.StructType struct = receiver.declaration() == null ? null
                : caret.table().struct(receiver.declaration());
        final boolean fields = !caret.place().isCalled()
                && (!caret.place().isWritten() || types.changeable());
        if (struct != null && fields) {
            for (final TypeTable.Field field : struct.fields()) {
                items.add(new ItemData(ItemData.Kind.MEMBER, struct.symbol().file(), struct.symbol().name().text()
                        + DeclaredItems.SEPARATOR + field.name()).addTo(CompletionItem.of(field.name(),
                        CompletionKind.FIELD).withDetail(WrittenTypes.ofMember(caret.at().load(), struct.symbol(),
                        field.name(), ": " + field.type().name()).substring(2))), caret.fits(field.type()));
            }
            items.close();
        }
        if (receiver.form() == CheckType.Form.TUPLE && fields) {
            for (int index = 0; index < receiver.arguments().size(); index++) {
                final CheckType part = receiver.arguments().get(index);
                items.add(CompletionItem.of(Integer.toString(index), CompletionKind.FIELD).withDetail(part.name()),
                        caret.fits(part));
            }
            items.close();
        }
        if (!caret.place().isWritten()) {
            methods(caret, items, receiver);
            if (TypeRules.isInteger(receiver) && !caret.place().isCalled()) {
                units(caret, items, true);
            }
        }
    }

    /**
     * Adds the methods of a type.
     *
     * @param caret the caret
     * @param items receives the methods
     * @param receiver the type
     */
    private static void methods(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                                @NotNull final CheckType receiver) {
        final Set<String> declared = new TreeSet<>();
        final boolean typed = caret.place().hasArguments();
        if (receiver.declaration() != null) {
            for (final TypeTable.MethodType method : caret.table().methods(receiver.declaration())) {
                declared.add(method.name());
                if (method.hasSelf() && !caret.constant() && !typed
                        && (!method.signature().isMutating() || caret.types().mutating())) {
                    final CompletionItem item = new ItemData(ItemData.Kind.MEMBER, receiver.declaration().file(),
                            receiver.declaration().name().text() + DeclaredItems.SEPARATOR + method.name()).addTo(
                            CompletionItem.of(method.name(), CompletionKind.METHOD)
                                    .withDetail(CalleeSignatures.text(method)));
                    items.add(caret.call(item, method.name(), !method.signature().parameters().isEmpty()),
                            caret.fits(method.signature().result()));
                }
            }
            items.closeByName();
        }
        final List<CompletionItem> rare = new ArrayList<>();
        for (final BuiltinSignature member : BuiltinSignatures.standard().members(receiver, caret.minor())) {
            if (declared.contains(member.name()) || member.isMutating() && !caret.types().changeable()
                    || typed && !isExplicit(member)) {
                continue;
            }
            final Map<String, CheckType> bound = member.receiver().bind(receiver);
            final BuiltinSignature.TypeParameter constraint = member.constraint();
            final CheckType constrained = constraint == null ? null : bound.get(constraint.name());
            if (constrained != null && !constrained.hasError()
                    && !constraint.bound().accepts(constrained, caret.table())) {
                continue;
            }
            final CompletionItem item = new ItemData(ItemData.Kind.BUILT_IN, null, member.id()).addTo(
                    CompletionItem.of(member.name(), CompletionKind.METHOD)
                            .withDetail(CalleeSignatures.text(member, bound)));
            final CompletionItem written = typed ? item : isExplicit(member) && !caret.place().isCalled()
                    ? item.withInsertText(member.name() + "<>()").withCaret(member.name().length() + 1)
                    : caret.call(item, member.name(), !member.parameters().isEmpty());
            final boolean fits = caret.fits(member, bound);
            if (!fits && isRare(member)) {
                rare.add(written);
            } else {
                items.add(written, fits);
            }
        }
        items.closeByName();
        rare.forEach(item -> items.add(item, false));
        items.closeByName();
    }

    /**
     * Reports whether a method is one that few scripts call: a checked operation or one on the bits of a number.
     *
     * @param method the method
     * @return whether it follows the other methods
     */
    private static boolean isRare(@NotNull final BuiltinSignature method) {
        final String name = method.name();
        return name.startsWith("checked_") || name.startsWith("count_") || name.startsWith("rotate_")
                || name.endsWith("_zeros") || name.equals("swap_bytes");
    }

    /**
     * Reports whether a method needs its type written.
     *
     * @param method the method
     * @return whether a type stands between its name and its arguments
     */
    private static boolean isExplicit(@NotNull final BuiltinSignature method) {
        for (final BuiltinSignature.TypeParameter parameter : method.typeParameters()) {
            if (parameter.explicit()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds the keys of a section and then the sections below it.
     *
     * @param caret the caret
     * @param items receives the keys and sections
     * @param module the file whose keys count, or {@code null} for every file that the script sees
     * @param section the path of the section
     * @param own path of the computed value that holds the caret, or {@code null}
     */
    static void keys(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                     @Nullable final ResourceId module, @NotNull final XiniPath section,
                     @Nullable final XiniPath own) {
        final boolean target = caret.place().isTarget();
        if (target && !caret.types().mutating()) {
            return;
        }
        final Iterable<KeyChoice> choices = caret.at().load().evaluator().get(XiniScriptQueries.KEY_CHOICES,
                new KeyPlace(caret.at().file(), module, section, own,
                        target ? KeyPlace.Use.WRITE : KeyPlace.Use.READ));
        for (final KeyChoice choice : choices) {
            caret.at().context().cancellation().checkCancelled();
            if (choice.key() != null) {
                key(caret, items, choice.name(), choice.key());
            }
        }
        items.closeByName();
        for (final KeyChoice choice : choices) {
            if (choice.key() == null && !target && !caret.place().isCalled()) {
                items.add(CompletionItem.of(choice.name(), CompletionKind.MODULE).withDetail("section")
                        .withInsertText(written(choice.name())), false);
            }
        }
        items.closeByName();
    }

    /**
     * Adds a key.
     *
     * @param caret the caret
     * @param items receives the key
     * @param name the last segment of its path
     * @param key the key
     */
    private static void key(@NotNull final ScriptCaret caret, @NotNull final ItemList items,
                            @NotNull final String name, @NotNull final ConfigurationTarget.Key key) {
        final KeyFacts facts = key.definingFile() == null
                ? caret.at().load().evaluator().get(XiniScriptQueries.KEY_TYPE,
                        new KeyRef(caret.at().load().key(), key.path()))
                : caret.at().load().evaluator().get(XiniScriptQueries.KEY_FACTS, new KeyDefinition(
                        new FileKey(caret.at().load().key(), key.definingFile()), key.path()));
        final boolean function = facts.form() == KeyFacts.Form.FUNCTION
                || facts.form() == KeyFacts.Form.MUT_FUNCTION;
        if (facts.form() == KeyFacts.Form.MUT_FUNCTION && !caret.types().mutating()
                || !function && caret.place().isCalled()) {
            return;
        }
        final CompletionItem item = new ItemData(ItemData.Kind.KEY, facts.file(), key.path().toString()).addTo(
                CompletionItem.of(name, function ? CompletionKind.FUNCTION : CompletionKind.PROPERTY)
                        .withDetail(facts.type().hasError() ? "key" : function ? facts.type().name()
                                : WrittenTypes.ofKey(caret.at().load(), facts.file(), key.path(),
                                        facts.type().name()))
                        .withDeprecated(facts.deprecated() != null));
        final String written = written(name);
        if (!function || facts.type().form() != CheckType.Form.FUNCTION) {
            items.add(item.withInsertText(written), caret.fits(facts.type()));
        } else if (caret.fits(facts.type())) {
            items.add(item.withInsertText(written), true);
        } else {
            final int results = facts.type().arguments().size() - 1;
            items.add(caret.call(item, written, results > 0), caret.fits(facts.type().arguments().get(results)));
        }
    }

    /**
     * Writes a segment of a path as a script names it.
     *
     * @param name the segment
     * @return the name, in quotes when it is a word of the language or holds other characters than a name may
     */
    @NotNull
    private static String written(@NotNull final String name) {
        return ScriptIdentifiers.isIdentifier(name) && !XiniKindSets.SCRIPT_RESERVED_WORDS.contains(name) ? name
                : '"' + name.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * Adds the units that a number can get. A name that several types declare says nothing without a type, so only
     * the type that the place asks for brings it.
     *
     * @param caret the caret
     * @param items receives the units
     * @param all whether units of types that the place does not ask for are added too
     */
    static void units(@NotNull final ScriptCaret caret, @NotNull final ItemList items, final boolean all) {
        final CheckType expected = caret.types().expected();
        final QuantityDeclaration asked = caret.quantity(expected);
        if (asked != null) {
            units(items, ItemTexts.units(asked));
        } else if (expected != null && expected.atom() != null && isMeasure(expected.atom())) {
            units(items, ItemTexts.units(expected.atom()));
        }
        if (all) {
            final List<QuantityDeclaration> declarations = caret.at().own(XiniModelQueries.QUANTITY_TYPES)
                    .declarations();
            final Map<String, Integer> types = new HashMap<>();
            declarations.forEach(declaration -> ItemTexts.units(declaration).keySet()
                    .forEach(unit -> types.merge(unit, 1, Integer::sum)));
            for (final QuantityDeclaration declaration : declarations) {
                if (asked == null || !asked.equals(declaration)) {
                    final Map<String, String> units = new LinkedHashMap<>(ItemTexts.units(declaration));
                    units.keySet().removeIf(unit -> types.get(unit) > 1);
                    units(items, units);
                }
            }
        }
    }

    /**
     * Reports whether a built-in type has units.
     *
     * @param type the type
     * @return whether it is a duration or a size
     */
    private static boolean isMeasure(@NotNull final XiniType type) {
        return type.kind() == XiniValueKind.DURATION || type.kind() == XiniValueKind.SIZE;
    }

    /**
     * Adds the units of one type in their order.
     *
     * @param items receives the units
     * @param units what each unit is worth, by its name
     */
    private static void units(@NotNull final ItemList items, @NotNull final Map<String, String> units) {
        for (final Map.Entry<String, String> unit : units.entrySet()) {
            final CompletionItem item = CompletionItem.of(unit.getKey(), CompletionKind.UNIT);
            final CompletionItem detailed = unit.getValue().isEmpty() ? item : item.withDetail(unit.getValue());
            items.add(detailed.withDeprecated(ItemTexts.discouraged(unit.getKey(), unit.getValue())), false);
        }
        items.close();
    }

    /**
     * Finds the computed value or function that holds a caret.
     *
     * @param at the caret
     * @param part the part of the file that holds the script
     * @return the path of its key, function or check, or {@code null} for a script block
     */
    @Nullable
    static XiniPath own(@NotNull final LoadedCaret at, @NotNull final SyntaxNode part) {
        final XiniKind kind = XiniKind.of(part.kind());
        if (kind == XiniKind.FN_ITEM || kind == XiniKind.CHECK_ITEM) {
            return ItemTexts.sectionItemPath(at.load(), at.file().resource(), part);
        }
        for (final Declaration key : at.own(XiniModelQueries.FILE_ENTRIES).writtenKeys()) {
            if (part.range().contains(key.keySpan().start())) {
                return key.path();
            }
        }
        return null;
    }
}
