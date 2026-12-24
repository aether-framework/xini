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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ExternFnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Lists what the scripts of a load declare and import under every condition.
 *
 * <p>A load knows one meaning of a name, the one that the present symbols give it. With other symbols the same name
 * can come from another branch, or from a file behind an include line that is not active, and a rename has to look at
 * all of them. Files behind such lines are opened once for each rename.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ConditionalItems {

    /**
     * Nodes visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * The context of the request.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * Tells whether the time for the search is over.
     */
    @NotNull
    private final BooleanSupplier spent;

    /**
     * What was found behind each include line that is not active.
     */
    @NotNull
    private final Map<VfsPath, Behind> known = new HashMap<>();

    /**
     * Creates a search that has opened nothing yet.
     *
     * @param context the context of the request
     * @param spent tells whether the time for the search is over
     */
    ConditionalItems(@NotNull final FeatureContext context, @NotNull final BooleanSupplier spent) {
        this.context = context;
        this.spent = spent;
    }

    /**
     * Lists the items of a load and of the files that other symbols would add to it.
     *
     * @param load the load
     * @return the items
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    Items of(@NotNull final NavigationLoad load) {
        final Map<ResourceId, FileItems> files = scan(load, false);
        final ArrayDeque<VfsPath> waiting = new ArrayDeque<>(InactiveIncludes.targets(load));
        final Set<VfsPath> asked = new HashSet<>();
        while (!waiting.isEmpty()) {
            final VfsPath file = waiting.remove();
            // the inactive lines of a file that the load reads are among the first ones
            if (files.containsKey(file.resource()) || !asked.add(file)) {
                continue;
            }
            Behind behind = this.known.get(file);
            if (behind == null) {
                if (this.known.size() == InactiveIncludes.MAX_FILES || this.spent.getAsBoolean()) {
                    return new Items(files.values(), false);
                }
                behind = this.open(file);
                this.known.put(file, behind);
            }
            behind.files().forEach(files::putIfAbsent);
            waiting.addAll(behind.further());
        }
        return new Items(files.values(), true);
    }

    /**
     * Joins the parts of the name of a module.
     *
     * @param parts the parts
     * @return the name as its header writes it
     */
    @NotNull
    static String module(@NotNull final List<SyntaxToken> parts) {
        return parts.stream().map(SyntaxToken::text).filter(part -> !part.equals("."))
                .map(ScriptIdentifiers::normalize).collect(Collectors.joining("."));
    }

    /**
     * Opens a file as the root of a load of its own, which reads what the file includes.
     *
     * @param file the file
     * @return what the files of the load declare, nothing for a file that cannot be read
     */
    @NotNull
    private Behind open(@NotNull final VfsPath file) {
        this.context.cancellation().checkCancelled();
        try (NavigationLoad load = NavigationLoad.openOther(this.context, file)) {
            return load == null ? new Behind(Map.of(), Set.of())
                    : new Behind(scan(load, true), InactiveIncludes.targets(load));
        }
    }

    /**
     * Lists the items of the files that a load reads.
     *
     * @param load the load
     * @param behind whether the files stand behind an include line that is not active
     * @return the items by file
     */
    @NotNull
    private static Map<ResourceId, FileItems> scan(@NotNull final NavigationLoad load, final boolean behind) {
        final Map<ResourceId, FileItems> files = new LinkedHashMap<>();
        for (final XiniDocument document : load.load().graph().documents()) {
            final ResourceId file = document.unit().resource();
            if (file != null) {
                load.cancellation().checkCancelled();
                files.put(file, scan(load, file, document, behind));
            }
        }
        return files;
    }

    /**
     * Lists the items of one file.
     *
     * @param load the load that reads the file
     * @param file the file
     * @param document the parsed file
     * @param behind whether the file stands behind an include line that is not active
     * @return the items
     */
    @NotNull
    private static FileItems scan(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                                  @NotNull final XiniDocument document, final boolean behind) {
        final FileItems items = new FileItems(file, load.moduleName(file), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>());
        final FileKey key = new FileKey(load.load().key(), file);
        final SyntaxTree tree = document.level() == XiniLevel.INI ? null
                : load.load().evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
        if (tree == null) {
            return items;
        }
        final ActiveItems branches = load.load().evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
        int visited = 0;
        for (final SyntaxNode node : tree.root().descendants()) {
            if (++visited % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == null) {
                continue;
            }
            final SyntaxToken name;
            boolean type = false;
            switch (kind) {
                case CONST_DECL -> {
                    final ConstDeclView view = new ConstDeclView(node);
                    final ExprView value = view.value();
                    if (view.nameToken() != null && value != null) {
                        items.constants().add(new Constant(file, items.module(),
                                ScriptIdentifiers.normalize(view.nameToken().text()), value.syntax(),
                                behind ? hosts(load, value.syntax()) : Map.of()));
                    }
                    continue;
                }
                case USE_DECL -> {
                    final UseDeclView view = new UseDeclView(node);
                    name = view.aliasToken() == null ? view.nameToken() : view.aliasToken();
                    if (name != null && view.nameToken() != null) {
                        items.imports().add(new Import(file, module(view.module()),
                                ScriptIdentifiers.normalize(view.nameToken().text()),
                                ScriptIdentifiers.normalize(name.text()),
                                !behind && branches.isActive(node.range().start())));
                    }
                    continue;
                }
                case STRUCT_DECL -> {
                    name = new StructDeclView(node).nameToken();
                    type = true;
                }
                case ENUM_DECL -> {
                    name = new EnumDeclView(node).nameToken();
                    type = true;
                }
                case TYPE_ALIAS_DECL -> {
                    name = new TypeAliasDeclView(node).nameToken();
                    type = true;
                }
                // the methods of two types can have one name
                case FN_DECL -> name = node.parent() != null && node.parent().kind().equals(XiniKind.IMPL_DECL.kind())
                        ? null : new FnDeclView(node).nameToken();
                case EXTERN_FN_DECL -> name = new ExternFnDeclView(node).nameToken();
                default -> {
                    continue;
                }
            }
            if (name != null) {
                items.items().add(new Item(ScriptIdentifiers.normalize(name.text()), type,
                        !behind && branches.isActive(node.range().start())));
            }
        }
        return items;
    }

    /**
     * Notes where the editor finds the tokens of a value, because the load that knows it is closed soon.
     *
     * @param load the load that reads the file
     * @param value the value
     * @return the places by the range in the file, without those that the editor does not know
     */
    @NotNull
    @Unmodifiable
    private static Map<TextRange, FileRange> hosts(@NotNull final NavigationLoad load,
                                                   @NotNull final SyntaxNode value) {
        final Map<TextRange, FileRange> hosts = new HashMap<>();
        for (final SyntaxToken token : value.descendantTokens()) {
            final FileRange host = load.load().locate(token.span());
            if (host != null) {
                hosts.put(token.range(), host);
            }
        }
        return Map.copyOf(hosts);
    }

    /**
     * What a load and the files behind its inactive include lines declare.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class Items {

        /**
         * The constants by their name.
         */
        @NotNull
        private final Map<String, List<Constant>> constants = new HashMap<>();

        /**
         * The imports by the name that they give.
         */
        @NotNull
        private final Map<String, List<Import>> imports = new HashMap<>();

        /**
         * The files by the name of their module.
         */
        @NotNull
        private final Map<String, Set<ResourceId>> modules = new HashMap<>();

        /**
         * The functions that another condition can replace.
         */
        @NotNull
        private final Set<String> functions = new HashSet<>();

        /**
         * Whether another condition can replace a type.
         */
        private final boolean changingType;

        /**
         * Whether every file could be read.
         */
        private final boolean complete;

        /**
         * Sorts the items of some files.
         *
         * @param files the files
         * @param complete whether they are all files
         */
        private Items(@NotNull final Collection<FileItems> files, final boolean complete) {
            this.complete = complete;
            final Set<String> types = new HashSet<>();
            final Map<String, List<Boolean>> declared = new HashMap<>();
            final Set<String> replaced = new HashSet<>();
            for (final FileItems file : files) {
                final String owner = file.module() == null ? file.file() + "#" : file.module() + "::";
                if (file.module() != null) {
                    this.modules.computeIfAbsent(file.module(), _ -> new HashSet<>()).add(file.file());
                }
                for (final Constant constant : file.constants()) {
                    this.constants.computeIfAbsent(constant.name(), _ -> new ArrayList<>()).add(constant);
                }
                for (final Item item : file.items()) {
                    if (item.type()) {
                        types.add(item.name());
                    }
                    if (isReplaced(declared, owner + item.name(), item.active())) {
                        replaced.add(item.name());
                    }
                }
            }
            for (final FileItems file : files) {
                final String owner = file.module() == null ? file.file() + "#" : file.module() + "::";
                for (final Import line : file.imports()) {
                    this.imports.computeIfAbsent(line.alias(), _ -> new ArrayList<>()).add(line);
                    if (isReplaced(declared, owner + line.alias(), line.active())) {
                        replaced.add(line.alias());
                        if (types.contains(line.name())) {
                            types.add(line.alias());
                        }
                    }
                }
            }
            this.changingType = replaced.stream().anyMatch(types::contains);
            this.functions.addAll(replaced);
        }

        /**
         * Notes a declaration and reports whether another one can take its place.
         *
         * @param declared the declarations so far, by owner and name
         * @param name the owner and the name
         * @param active whether the load knows the declaration
         * @return whether there are several and one of them is not active
         */
        private static boolean isReplaced(@NotNull final Map<String, List<Boolean>> declared,
                                          @NotNull final String name, final boolean active) {
            final List<Boolean> all = declared.computeIfAbsent(name, _ -> new ArrayList<>());
            all.add(active);
            return all.size() > 1 && all.contains(false);
        }

        /**
         * Reports whether every file behind the inactive include lines was searched.
         *
         * @return whether it was
         */
        boolean isComplete() {
            return this.complete;
        }

        /**
         * Reports whether another condition can replace a type.
         *
         * @return whether it can
         */
        boolean hasChangingType() {
            return this.changingType;
        }

        /**
         * Returns the functions and imports that another condition can replace.
         *
         * @return their names
         */
        @NotNull
        @Unmodifiable
        Set<String> changingFunctions() {
            return Set.copyOf(this.functions);
        }

        /**
         * Returns the files that have the name of a module, together or under different conditions.
         *
         * @param module the name
         * @return the files
         */
        @NotNull
        @Unmodifiable
        Set<ResourceId> files(@NotNull final String module) {
            return Set.copyOf(this.modules.getOrDefault(module, Set.of()));
        }

        /**
         * Returns the constants of a name in the files of a module.
         *
         * @param module the name of the module
         * @param name the name of the constant
         * @return the constants
         */
        @NotNull
        @Unmodifiable
        List<Constant> constants(@NotNull final String module, @NotNull final String name) {
            return this.constants.getOrDefault(name, List.of()).stream()
                    .filter(constant -> module.equals(constant.module())).toList();
        }

        /**
         * Returns the constants of a name in one file.
         *
         * @param file the file
         * @param name the name of the constant
         * @return the constants, several when each stands in a branch of its own
         */
        @NotNull
        @Unmodifiable
        List<Constant> constants(@NotNull final ResourceId file, @NotNull final String name) {
            return this.constants.getOrDefault(name, List.of()).stream()
                    .filter(constant -> constant.file().equals(file)).toList();
        }

        /**
         * Returns the lines of a file that import something under a name.
         *
         * @param file the file
         * @param alias the name in the file
         * @return the lines
         */
        @NotNull
        @Unmodifiable
        List<Import> imports(@NotNull final ResourceId file, @NotNull final String alias) {
            return this.imports.getOrDefault(alias, List.of()).stream()
                    .filter(line -> line.file().equals(file)).toList();
        }
    }

    /**
     * A line that imports a name.
     *
     * @param file the file that holds it
     * @param module the module that has the name
     * @param name the name in the module
     * @param alias the name in the file
     * @param active whether the load reads the line
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Import(@NotNull ResourceId file, @NotNull String module, @NotNull String name, @NotNull String alias,
                  boolean active) {
    }

    /**
     * A constant of a script.
     *
     * @param file the file that declares it
     * @param module the module of the file, or {@code null} when it has none
     * @param name the name
     * @param value the expression behind the name
     * @param hosts the places of the tokens of the value for a file that the load does not read, empty for the others
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Constant(@NotNull ResourceId file, @Nullable String module, @NotNull String name,
                    @NotNull SyntaxNode value, @NotNull @Unmodifiable Map<TextRange, FileRange> hosts) {
    }

    /**
     * A type or function of a script.
     *
     * @param name the name
     * @param type whether it is a type
     * @param active whether the load knows it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Item(@NotNull String name, boolean type, boolean active) {
    }

    /**
     * What one file declares and imports.
     *
     * @param file the file
     * @param module the module of the file, or {@code null} when it has none
     * @param constants the constants
     * @param imports the imports
     * @param items the types and functions
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record FileItems(@NotNull ResourceId file, @Nullable String module, @NotNull List<Constant> constants,
                             @NotNull List<Import> imports, @NotNull List<Item> items) {
    }

    /**
     * What stands behind an include line.
     *
     * @param files the items of the files
     * @param further the files that these files include in branches that are not active either
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Behind(@NotNull Map<ResourceId, FileItems> files, @NotNull @Unmodifiable Set<VfsPath> further) {
    }
}
