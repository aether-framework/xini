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
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/**
 * Texts of the items that completion offers, in the words of the hover.
 *
 * <h2>Thread safety</h2>
 * The class has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ItemTexts {

    /**
     * Blanks and line breaks inside a type that is written over several lines.
     */
    @NotNull
    private static final Pattern BREAKS = Pattern.compile("\\s+");

    /**
     * Parts of a file that hold no function of a section.
     */
    @NotNull
    private static final Set<XiniKind> OPAQUE = EnumSet.of(XiniKind.ENTRY, XiniKind.SCRIPT_BLOCK,
            XiniKind.CHECK_ITEM, XiniKind.SECTION_HEADER);

    /**
     * Prevents construction of the namespace.
     */
    private ItemTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Says on one line what a directive does.
     *
     * @param word the directive with its {@code #}
     * @return the text, empty for a word that is no directive in use
     * @throws NullPointerException if {@code word} is {@code null}
     */
    @NotNull
    public static String directive(@NotNull final String word) {
        return switch (Objects.requireNonNull(word, "word")) {
            case "#xini" -> summary(Site.Directive.XINI);
            case "#module" -> summary(Site.Directive.MODULE);
            case "#include" -> summary(Site.Directive.INCLUDE);
            case "#include?" -> summary(Site.Directive.INCLUDE) + " if it exists";
            case "#scripts" -> summary(Site.Directive.SCRIPTS);
            case "#define" -> summary(Site.Directive.DEFINE);
            case "#undef" -> summary(Site.Directive.UNDEF);
            case "#if" -> "reads the lines below only when a condition holds";
            case "#ifdef" -> "reads the lines below only when a symbol is defined";
            case "#ifndef" -> "reads the lines below only when a symbol is not defined";
            case "#elif" -> "reads the lines below when no branch above was taken and a condition holds";
            case "#else" -> "reads the lines below when no branch above was taken";
            case "#endif" -> "ends the branches of an #if";
            case "#error" -> "stops the load with a message";
            case "#warning" -> "reports a message and goes on";
            case "#region" -> "starts a part that an editor can fold";
            case "#endregion" -> "ends a part that an editor can fold";
            default -> "";
        };
    }

    /**
     * Returns the first line of a directive's hover without the directive.
     *
     * @param directive the directive
     * @return the text
     */
    @NotNull
    private static String summary(@NotNull final Site.Directive directive) {
        final String hover = HoverText.directive(directive, "").lines().findFirst().orElse("");
        return hover.substring(hover.indexOf(": ") + 2);
    }

    /**
     * Says on one line what a script mode does.
     *
     * @param mode the mode that a file asks for
     * @return the text
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @NotNull
    public static String scriptMode(@NotNull final ScriptMode mode) {
        return switch (Objects.requireNonNull(mode, "mode")) {
            case DENY -> "no script runs, and its text is not kept";
            case TEXT -> "no script runs, but the host can read its text";
            case ALLOW -> "scripts run when the host allows it too";
        };
    }

    /**
     * Says on one line what a modifier does.
     *
     * @param modifier the modifier
     * @return the text
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @NotNull
    public static String modifier(@NotNull final XiniModifier modifier) {
        return switch (Objects.requireNonNull(modifier, "modifier")) {
            case READ_ONLY -> "the program cannot change the value after loading";
            case VOLATILE -> "a change by the program is not saved";
            case SECRET -> "the value is masked in messages and exports";
            case FINAL -> "no other file may override the key";
            case OPEN -> "other files may override the key";
            case OVERRIDE -> "replaces the value of an included file";
            case DEPRECATED -> "the key should no longer be used";
            case REQUIRED -> "another file has to set the value";
            case LOCAL -> "only this file sees the key";
        };
    }

    /**
     * Says what a quantity type is.
     *
     * @param declaration the declaration
     * @return the head of its hover, such as {@code unit Ticks: long}
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @NotNull
    public static String quantity(@NotNull final QuantityDeclaration declaration) {
        return HoverText.quantity(declaration, 1).lines().findFirst().orElse("");
    }

    /**
     * Names a file behind the head of what it declares.
     *
     * @param file the file
     * @return the text with a leading blank, such as {@code  in world.xini}
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static String in(@NotNull final ResourceId file) {
        return " in " + HoverText.shown(file);
    }

    /**
     * Says what a key holds.
     *
     * @param load the load that read the files
     * @param key the declaration of the key
     * @param typed the declaration that writes the type of the key, or {@code key} when none does
     * @return the text, such as {@code secret string}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String key(@NotNull final XiniEditorLoad load, @NotNull final Declaration key,
                             @NotNull final Declaration typed) {
        Objects.requireNonNull(key, "key");
        final XiniDocument document = Objects.requireNonNull(load, "load").graph().find(
                Objects.requireNonNull(typed, "typed").resource());
        final StringJoiner result = new StringJoiner(" ");
        if (key.isSecret()) {
            result.add(XiniModifier.SECRET.keyword());
        }
        if (key.value() == null && key.modifiers().contains(XiniModifier.REQUIRED)) {
            result.add(XiniModifier.REQUIRED.keyword());
        }
        final String type = document == null ? null : HoverText.type(typed, document.text(), document.level());
        if (type != null) {
            result.add(BREAKS.matcher(type).replaceAll(" "));
        } else if (key.value() instanceof XiniValue.Script) {
            result.add("script");
        }
        return result.toString();
    }

    /**
     * Lists the units that the value of a key accepts.
     *
     * @param load the load that read the file
     * @param key the declaration of the key
     * @return what each unit is worth by the name of the unit, such as {@code 60 s} for {@code min}, or an empty text
     *         when that is not known; the units of a quantity type in the order of their declaration, those of a
     *         built-in type from the largest to the smallest, and nothing for a type without units
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable Map<String, String> units(@NotNull final XiniEditorLoad load,
                                                          @NotNull final Declaration key) {
        final DeclaredType declared = QuantitySites.declaredType(load, key);
        final Map<String, String> units = new LinkedHashMap<>();
        final QuantityDeclaration quantity = declared.quantity();
        final XiniType builtIn = QuantitySites.builtIn(declared.type());
        if (quantity != null && declared.type() != null
                && declared.type().nonOptional().kind() == XiniValueKind.QUANTITY) {
            final String base = HoverText.baseUnit(quantity);
            for (final QuantityDeclaration.UnitSite unit : quantity.units()) {
                units.putIfAbsent(unit.name(), Objects.requireNonNullElse(HoverText.worth(unit, base), ""));
            }
        } else if (builtIn != null) {
            final UnitLiterals literals = UnitLiterals.of(builtIn);
            for (final String unit : literals.units()) {
                units.put(unit, Objects.requireNonNullElse(HoverText.worth(literals, unit), "1 " + unit));
            }
        }
        return Collections.unmodifiableMap(units);
    }

    /**
     * Says where a file defines a symbol.
     *
     * @param file the file
     * @param line the one-based line of the definition
     * @return the text
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static String definedAt(@NotNull final ResourceId file,
                                   @Range(from = 1, to = Integer.MAX_VALUE) final int line) {
        return "defined in " + HoverText.shown(file) + ", line " + line;
    }

    /**
     * Says where a symbol comes from.
     *
     * @param origin the origin
     * @return the text
     * @throws NullPointerException if {@code origin} is {@code null}
     */
    @NotNull
    public static String origin(@NotNull final XiniSymbols.Origin origin) {
        return switch (Objects.requireNonNull(origin, "origin")) {
            case FILE -> "defined in this file";
            case HOST -> "set by the host";
            case BUILT_IN -> "built in";
        };
    }

    /**
     * Returns the name of a script item as its file declares it.
     *
     * @param load the load that read the file
     * @param item the item
     * @return the normalized name, or {@code null} when the declaration is not found
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String nameOf(@NotNull final XiniEditorLoad load, @NotNull final XiniSymbol.Item item) {
        return ScriptSites.nameOf(load, item);
    }

    /**
     * Finds a function that a section of a file declares.
     *
     * @param load the load that read the file
     * @param file the declaring file
     * @param path the path of the function
     * @return the last function of the path that is in force, with the parts of its script, or {@code null} without
     *         one
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static FunctionItemView sectionFunction(@NotNull final XiniEditorLoad load,
                                                   @NotNull final ResourceId file, @NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final FileKey key = new FileKey(Objects.requireNonNull(load, "load").key(),
                Objects.requireNonNull(file, "file"));
        final SyntaxTree tree = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
        if (tree == null) {
            return null;
        }
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
        final Map<Integer, XiniPath> headers =
                XiniPaths.headers(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, key));
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(tree.root());
        FunctionItemView found = null;
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            if (node.kind().equals(XiniKind.FN_ITEM.kind())) {
                final FunctionItemView view = new FunctionItemView(node);
                if (active.isActive(node.range().start()) && path.equals(XiniPaths.item(node, view.name(), headers))
                        && (found == null || found.syntax().range().start() < node.range().start())) {
                    found = view;
                }
            } else if (!OPAQUE.contains(XiniKind.of(node.kind()))) {
                node.children().forEach(pending::push);
            }
        }
        return found;
    }

    /**
     * Reads the documentation comment of a declaration as it is written.
     *
     * @param load the load that read the file
     * @param file the declaring file
     * @param name the span of the declared name
     * @return the documentation, or {@code null} for none
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static LibraryDoc documentation(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                           @NotNull final Span name) {
        return DocView.written(Objects.requireNonNull(load, "load"), Objects.requireNonNull(file, "file"),
                Objects.requireNonNull(name, "name"));
    }

    /**
     * Builds the documentation of a built-in type, as its hover shows it.
     *
     * @param name the name of the type
     * @return the documentation, or {@code null} when the language has no such type
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public static Markup builtInDocumentation(@NotNull final String name) {
        final BuiltinDeclaration declaration = BuiltinSignatures.standard().typeDeclaration(
                Objects.requireNonNull(name, "name"));
        final String hover = declaration == null ? null : NavigationLoad.libraryHover(declaration, 0);
        return hover == null ? null : Markup.markdown(hover);
    }

    /**
     * Builds the documentation of a key that a file declares, as its hover shows it.
     *
     * @param context the context of the request
     * @param file the declaring file
     * @param path the path of the key
     * @return the documentation, or {@code null} when the load no longer has the key
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static Markup keyDocumentation(@NotNull final FeatureContext context, @NotNull final ResourceId file,
                                          @NotNull final XiniPath path) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null || load.load().graph().find(file) == null) {
                return null;
            }
            final FileEntries entries = load.load().evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.load().key(), file));
            for (final Declaration declaration : entries.writtenKeys()) {
                if (declaration.path().equals(path)) {
                    return XiniHover.key(load, declaration);
                }
            }
            return null;
        }
    }

    /**
     * Builds the documentation of a type that a file declares, as its hover shows it.
     *
     * @param context the context of the request
     * @param file the declaring file
     * @param name the name of the type
     * @return the documentation, or {@code null} when the load no longer has the type
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static Markup typeDocumentation(@NotNull final FeatureContext context, @NotNull final ResourceId file,
                                           @NotNull final String name) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(name, "name");
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null || load.load().graph().find(file) == null) {
                return null;
            }
            final FileKey key = new FileKey(load.load().key(), file);
            final QuantityDeclaration quantity =
                    load.load().evaluator().get(XiniModelQueries.QUANTITY_TYPES, key).find(name);
            if (quantity != null) {
                final Integer line = load.line(file, quantity.nameSpan());
                return new DocView(load).declaration(line == null ? null : HoverText.quantity(quantity, line), file,
                        quantity.nameSpan(), false);
            }
            for (final ScriptItems.Declaration declaration
                    : load.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, key).declarations()) {
                final XiniSymbol.Item item = declaration.symbol();
                if ((item.kind() == ItemKind.STRUCT || item.kind() == ItemKind.ENUM
                        || item.kind() == ItemKind.TYPE_ALIAS) && name.equals(ScriptSites.nameOf(load.load(), item))) {
                    return new DocView(load).item(load.itemHover(item), file, declaration.nameSpan());
                }
            }
            return null;
        }
    }
}
