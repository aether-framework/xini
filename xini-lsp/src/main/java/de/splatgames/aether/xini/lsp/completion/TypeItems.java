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
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Types that an annotation can name.
 *
 * <p>The types that the file declares or imports come first, sorted by name, then the built-in types in the order of
 * the language, then the public types of the modules that the file sees, written with their module.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class TypeItems {

    /**
     * First minor version in which a type of the file comes before a built-in type of the same name and in which
     * {@code xini.prelude} names the built-in one.
     */
    private static final int RANKED_SINCE = 1;

    /**
     * Built-in types that take arguments.
     */
    @NotNull
    private static final List<String> GENERIC = List.of("List", "Map");

    /**
     * Separator between a module and a name.
     */
    @NotNull
    private static final String SEPARATOR = "::";

    /**
     * Prevents construction of the source.
     */
    private TypeItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the types that the caret's place can name.
     *
     * @param at the caret, or {@code null} to get the built-in types only
     * @param caret the name of a type
     * @return the items in their order
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> items(@Nullable final LoadedCaret at,
                                                    @NotNull final CaretContext.TypeName caret) {
        final List<CompletionItem> items = new ArrayList<>();
        if (caret.base()) {
            for (final String name : XiniType.builtInNames()) {
                final XiniType type = XiniType.builtIn(name);
                if (type != null && type.kind() == XiniValueKind.INTEGER && type != XiniType.BIGINT) {
                    items.add(builtIn(name, name, name));
                }
            }
            return List.copyOf(items);
        }
        final boolean ranked = at == null || at.own(XiniModelQueries.HEADER).versionMinor() >= RANKED_SINCE;
        if (caret.module() != null) {
            if (caret.module().equals(AnnotationNames.PRELUDE)) {
                if (ranked) {
                    builtIn(caret, Set.of(), items);
                }
            } else if (at != null && ModuleName.lookup(caret.module()) instanceof final ModuleName qualified) {
                for (final ResourceId file : at.load().evaluator()
                        .get(XiniModelQueries.MODULE_TABLE, at.load().key())
                        .filesOf(qualified)) {
                    if (!file.equals(at.file().resource()) && at.load().graph().sees(at.file().resource(), file)) {
                        exported(at, file, "", items);
                    }
                }
            }
            return List.copyOf(items);
        }
        if (at == null) {
            builtIn(caret, Set.of(), items);
            return List.copyOf(items);
        }
        final Map<String, AnnotationNames.Meaning> own = new TreeMap<>(
                at.own(XiniModelQueries.ANNOTATION_NAMES).meanings());
        scripted(at, own);
        if (!ranked) {
            GENERIC.forEach(own::remove);
        }
        final ModuleTable modules = at.load().evaluator().get(XiniModelQueries.MODULE_TABLE, at.load().key());
        own(at, own, modules, items);
        builtIn(caret, own.keySet(), items);
        final Map<String, ModuleName> visible = new TreeMap<>();
        for (final ResourceId file : at.load().graph().visibleFrom(at.file().resource())) {
            final ModuleName name = modules.nameOf(file);
            if (name != null && !file.equals(at.file().resource()) && modules.isMember(name, file)) {
                visible.put(name.text(), name);
            }
        }
        for (final Map.Entry<String, ModuleName> module : visible.entrySet()) {
            for (final ResourceId file : modules.filesOf(module.getValue())) {
                if (!file.equals(at.file().resource())) {
                    exported(at, file, module.getKey() + SEPARATOR, items);
                }
            }
        }
        return List.copyOf(items);
    }

    /**
     * Lists the values of a key of an enum: the variants without fields, which alone are written bare.
     *
     * @param at the caret in the load
     * @param written the type as written
     * @return the variants in the order of their declaration, empty when the name is no enum the file sees
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> variants(@NotNull final LoadedCaret at, @NotNull final String written) {
        final int split = written.indexOf(SEPARATOR);
        final AnnotationNames.Meaning meaning;
        if (split < 0) {
            final Map<String, AnnotationNames.Meaning> names = new TreeMap<>(
                    at.own(XiniModelQueries.ANNOTATION_NAMES).meanings());
            scripted(at, names);
            meaning = names.get(written);
        } else {
            meaning = new AnnotationNames.Meaning(written.substring(0, split),
                    written.substring(split + SEPARATOR.length()));
        }
        if (meaning == null) {
            return List.of();
        }
        final String module = meaning.module();
        ResourceId file = at.file().resource();
        if (module != null) {
            final ModuleName named = ModuleName.lookup(module);
            file = named == null ? null : declaring(at, at.load().evaluator()
                    .get(XiniModelQueries.MODULE_TABLE, at.load().key()), named, meaning.name());
            if (file == null || !at.load().graph().sees(at.file().resource(), file)) {
                return List.of();
            }
            final Type declared = types(at, file).get(meaning.name());
            if (!file.equals(at.file().resource()) && (declared == null || !declared.isPublic())) {
                return List.of();
            }
        }
        final TypeResolver resolver = at.load().evaluator()
                .get(XiniScriptQueries.TYPE_TABLE, at.load().key()).resolver(file);
        List<String> variants = resolver.enumVariants(meaning.name());
        final XiniType aliased = variants == null ? resolver.resolve(meaning.name()) : null;
        if (aliased != null) {
            variants = resolver.enumVariants(aliased.name());
        }
        return variants == null ? List.of() : variants.stream()
                .map(variant -> CompletionItem.of(variant, CompletionKind.ENUM_MEMBER)
                        .withDetail("variant of " + written))
                .toList();
    }

    /**
     * Finds the file of a module that declares a type.
     *
     * @param at the caret
     * @param modules the modules of the load
     * @param module the module
     * @param name the name of the type
     * @return the first file of the module that declares it, else the file that stands for the module, or {@code null}
     *         when no module has the name
     */
    @Nullable
    private static ResourceId declaring(@NotNull final LoadedCaret at, @NotNull final ModuleTable modules,
                                        @NotNull final ModuleName module, @NotNull final String name) {
        for (final ResourceId file : modules.filesOf(module)) {
            if (types(at, file).containsKey(name)) {
                return file;
            }
        }
        return modules.find(module);
    }

    /**
     * Adds the types that the file declares or imports.
     *
     * @param at the caret
     * @param names the names of the file with their meanings
     * @param modules the modules of the load
     * @param items receives the items
     */
    private static void own(@NotNull final LoadedCaret at, @NotNull final Map<String, AnnotationNames.Meaning> names,
                            @NotNull final ModuleTable modules, @NotNull final List<CompletionItem> items) {
        for (final Map.Entry<String, AnnotationNames.Meaning> entry : names.entrySet()) {
            final String module = entry.getValue().module();
            final String name = entry.getValue().name();
            if (AnnotationNames.PRELUDE.equals(module)) {
                if (XiniType.builtIn(name) != null || GENERIC.contains(name)) {
                    items.add(builtIn(entry.getKey(), entry.getKey(), name));
                }
                continue;
            }
            final ModuleName named = module == null ? null : ModuleName.lookup(module);
            final ResourceId file = module == null ? at.file().resource()
                    : named == null ? null : declaring(at, modules, named, name);
            final Type type = file == null ? null : types(at, file).get(name);
            if (type != null) {
                items.add(type.item(entry.getKey(), file, module == null ? "" : ItemTexts.in(file)));
            }
        }
    }

    /**
     * Adds the names of the types that the scripts of the file declare or import. The names of the annotations leave
     * out a script block with a syntax error, which is the normal state of a block that someone is typing in.
     *
     * @param at the caret
     * @param names receives the meanings of the names
     */
    private static void scripted(@NotNull final LoadedCaret at,
                                 @NotNull final Map<String, AnnotationNames.Meaning> names) {
        if (!hasScript(at, at.file().resource())) {
            return;
        }
        for (final String name : types(at, at.file().resource()).keySet()) {
            names.putIfAbsent(name, new AnnotationNames.Meaning(null, name));
        }
        for (final ScriptItems.UseItem use : at.own(XiniScriptQueries.SCRIPT_ITEMS).uses()) {
            names.putIfAbsent(use.localName().text(),
                    new AnnotationNames.Meaning(use.module().text(), use.name().text()));
        }
    }

    /**
     * Adds the public types of a file.
     *
     * @param at the caret
     * @param file the file
     * @param prefix the text before each name
     * @param items receives the items
     */
    private static void exported(@NotNull final LoadedCaret at, @NotNull final ResourceId file,
                                 @NotNull final String prefix, @NotNull final List<CompletionItem> items) {
        at.context().cancellation().checkCancelled();
        for (final Type type : types(at, file).values()) {
            if (type.isPublic()) {
                items.add(type.item(prefix + type.name(), file, ItemTexts.in(file)));
            }
        }
    }

    /**
     * Collects the types that a file declares.
     *
     * @param at the caret
     * @param file the file
     * @return the types by their names
     */
    @NotNull
    private static Map<String, Type> types(@NotNull final LoadedCaret at, @NotNull final ResourceId file) {
        final Map<String, Type> types = new TreeMap<>();
        final List<ScriptItems.Declaration> scripted = hasScript(at, file)
                ? at.of(XiniScriptQueries.SCRIPT_ITEMS, file).declarations() : List.of();
        for (final ScriptItems.Declaration declaration : scripted) {
            final ItemKind kind = declaration.symbol().kind();
            if (declaration.isAccepted()
                    && (kind == ItemKind.STRUCT || kind == ItemKind.ENUM || kind == ItemKind.TYPE_ALIAS)) {
                final String name = declaration.symbol().name().text();
                types.putIfAbsent(name, new Type(name, declaration.isPublic(), switch (kind) {
                    case STRUCT -> CompletionKind.STRUCT;
                    case ENUM -> CompletionKind.ENUM;
                    default -> CompletionKind.CLASS;
                }, kind.phrase() + ' ' + name));
            }
        }
        for (final QuantityDeclaration declaration : at.of(XiniModelQueries.QUANTITY_TYPES, file).declarations()) {
            types.put(declaration.name(), new Type(declaration.name(), declaration.isPublic(), CompletionKind.CLASS,
                    ItemTexts.quantity(declaration)));
        }
        return types;
    }

    /**
     * Reports whether a file can declare a type in a script, which spares the items of a file without one.
     *
     * @param at the caret
     * @param file the file
     * @return whether its tree holds a script block, or the load has no tree of it
     */
    private static boolean hasScript(@NotNull final LoadedCaret at, @NotNull final ResourceId file) {
        final XiniDocument document = at.load().graph().find(file);
        if (document == null) {
            return true;
        }
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(document.syntax().root());
        while (!open.isEmpty()) {
            at.context().cancellation().checkCancelled();
            final SyntaxNode node = open.pop();
            for (int index = 0; index < node.elementCount(); index++) {
                if (node.element(index) instanceof final SyntaxNode child) {
                    final XiniKind kind = XiniKind.of(child.kind());
                    if (kind == XiniKind.SCRIPT_BLOCK) {
                        return true;
                    }
                    if (kind != XiniKind.ENTRY) {
                        open.push(child);
                    }
                }
            }
        }
        return false;
    }

    /**
     * Adds the built-in types.
     *
     * @param caret the name of a type
     * @param hidden the names that mean a type of the file
     * @param items receives the items
     */
    private static void builtIn(@NotNull final CaretContext.TypeName caret, @NotNull final Set<String> hidden,
                                @NotNull final List<CompletionItem> items) {
        for (final String name : XiniType.builtInNames()) {
            items.add(builtIn(name, name, name));
        }
        for (final String name : GENERIC) {
            final String written = hidden.contains(name) ? AnnotationNames.PRELUDE + SEPARATOR + name : name;
            items.add(builtIn(written + '<', caret.arguments() ? written : written + '<', name));
        }
    }

    /**
     * Creates the item of a built-in type.
     *
     * @param label the label
     * @param insert the text to insert
     * @param name the name of the type in the language
     * @return the item
     */
    @NotNull
    private static CompletionItem builtIn(@NotNull final String label, @NotNull final String insert,
                                          @NotNull final String name) {
        return new ItemData(ItemData.Kind.BUILT_IN_TYPE, null, name).addTo(
                CompletionItem.of(label, CompletionKind.CLASS).withInsertText(insert).withDetail("built-in type"));
    }

    /**
     * A type that a file declares.
     *
     * @param name the name
     * @param isPublic whether other files can name it
     * @param kind the kind of its item
     * @param head what it is, on one line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Type(@NotNull String name, boolean isPublic, @NotNull CompletionKind kind, @NotNull String head) {

        /**
         * Creates the item of the type.
         *
         * @param label the name as the file at the caret writes it
         * @param file the declaring file
         * @param place the text behind the head that names the file, or an empty text
         * @return the item
         */
        @NotNull
        CompletionItem item(@NotNull final String label, @NotNull final ResourceId file,
                            @NotNull final String place) {
            return new ItemData(ItemData.Kind.TYPE, file, this.name).addTo(
                    CompletionItem.of(label, this.kind).withDetail(this.head + place));
        }
    }
}
