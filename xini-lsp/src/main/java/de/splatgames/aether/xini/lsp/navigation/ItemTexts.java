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
import de.splatgames.aether.xini.lsp.internal.DocPage;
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
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.script.body.FunctionBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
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
     * Detail of the size unit {@code KB}, which reads as 1000 bytes and warns with {@code XINI1034}.
     */
    private static final String DECIMAL_KILOBYTE = "1000 bytes; write kB or KiB";

    /**
     * Blanks and line breaks inside a type that is written over several lines.
     */
    @NotNull
    private static final Pattern BREAKS = Pattern.compile("\\s+");

    /**
     * Items that declare a type.
     */
    @NotNull
    private static final Set<ItemKind> TYPES = EnumSet.of(ItemKind.STRUCT, ItemKind.ENUM, ItemKind.TYPE_ALIAS);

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
            case "#elifdef" -> "reads the lines below when no branch above was taken and a symbol is defined";
            case "#elifndef" -> "reads the lines below when no branch above was taken and a symbol is not defined";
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
     * Says what a directive does.
     *
     * @param directive the directive
     * @return the text
     */
    @NotNull
    private static String summary(@NotNull final Site.Directive directive) {
        return HoverText.directive(directive);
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
        return HoverPages.quantityHead(Objects.requireNonNull(declaration, "declaration"));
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
        final QuantityDeclaration quantity = declared.quantity();
        final XiniType builtIn = QuantitySites.builtIn(declared.type());
        if (quantity != null && declared.type() != null
                && declared.type().nonOptional().kind() == XiniValueKind.QUANTITY) {
            return units(quantity);
        }
        return builtIn == null ? Map.of() : units(builtIn);
    }

    /**
     * Lists the units of a quantity type.
     *
     * @param quantity the declaration
     * @return what each unit is worth by the name of the unit, in the order of the declaration, or an empty text when
     *         that is not known
     * @throws NullPointerException if {@code quantity} is {@code null}
     */
    @NotNull
    public static @Unmodifiable Map<String, String> units(@NotNull final QuantityDeclaration quantity) {
        final Map<String, String> units = new LinkedHashMap<>();
        final String base = HoverText.baseUnit(Objects.requireNonNull(quantity, "quantity"));
        for (final QuantityDeclaration.UnitSite unit : quantity.units()) {
            units.putIfAbsent(unit.name(), Objects.requireNonNullElse(HoverText.worth(unit, base), ""));
        }
        return Collections.unmodifiableMap(units);
    }

    /**
     * Lists the units of a built-in type.
     *
     * @param type a duration or a size
     * @return what each unit is worth by the name of the unit, from the largest to the smallest
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static @Unmodifiable Map<String, String> units(@NotNull final XiniType type) {
        final Map<String, String> units = new LinkedHashMap<>();
        final UnitLiterals literals = UnitLiterals.of(Objects.requireNonNull(type, "type"));
        for (final String unit : literals.units()) {
            units.put(unit, discouraged(type, unit) ? DECIMAL_KILOBYTE
                    : Objects.requireNonNullElse(HoverText.worth(literals, unit), "1 " + unit));
        }
        return Collections.unmodifiableMap(units);
    }

    /**
     * Returns whether a unit and its detail belong to a spelling that loads with a warning.
     *
     * <p>Only {@code KB} of a size is such a spelling: it means 1000 bytes, but many programs read it as 1024, so
     * completion marks it as discouraged and names {@code kB} and {@code KiB} in its detail.</p>
     *
     * @param unit the unit name
     * @param detail the detail that {@link #units(XiniType)} or {@link #units(XiniEditorLoad, Declaration)} gave it
     * @return whether the item is to be marked as discouraged
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean discouraged(@NotNull final String unit, @NotNull final String detail) {
        return "KB".equals(Objects.requireNonNull(unit, "unit"))
                && DECIMAL_KILOBYTE.equals(Objects.requireNonNull(detail, "detail"));
    }

    /**
     * Returns whether a unit of a built-in type is a spelling that loads with a warning.
     *
     * @param type a duration or a size
     * @param unit the unit name
     * @return whether the unit is {@code KB} of a size
     */
    private static boolean discouraged(@NotNull final XiniType type, @NotNull final String unit) {
        return type.kind() == XiniValueKind.SIZE && "KB".equals(unit);
    }

    /**
     * Writes a variant of an enum with what it holds.
     *
     * @param variant the variant
     * @return the text, such as {@code Rgb(int, int, int)}
     * @throws NullPointerException if {@code variant} is {@code null}
     */
    @NotNull
    public static String variant(@NotNull final TypeTable.Variant variant) {
        return Objects.requireNonNull(variant, "variant").name() + NavigationLoad.payload(variant);
    }

    /**
     * Reports whether the declared type of a key takes a literal as its value.
     *
     * @param load the load of the key
     * @param key the key
     * @param literal the text that would be the value
     * @return whether the key has a quantity type, or a built-in type with units, and the literal is a value of it
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean takes(@NotNull final XiniEditorLoad load, @NotNull final Declaration key,
                                @NotNull final String literal) {
        final DeclaredType declared = QuantitySites.declaredType(load, key);
        final XiniType type = declared.quantity() != null && declared.type() != null
                ? declared.type().nonOptional() : QuantitySites.builtIn(declared.type());
        if (type == null) {
            return false;
        }
        final XiniValue classified = LiteralClassifier.classify(literal).value();
        final XiniValue value = classified == null ? new XiniValue.Text(literal, XiniType.STRING, literal) : classified;
        return LiteralClassifier.conform(value, type).conforms();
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
        return sectionFunctions(load, file, path).stream()
                .max(Comparator.comparingInt(found -> found.syntax().range().start())).orElse(null);
    }

    /**
     * Finds every function that the sections of a file declare under one path.
     *
     * @param load the load that read the file
     * @param file the declaring file
     * @param path the path of the function
     * @return the functions that are in force, with the parts of their scripts, in no particular order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<FunctionItemView> sectionFunctions(@NotNull final XiniEditorLoad load,
                                                           @NotNull final ResourceId file,
                                                           @NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final FileKey key = new FileKey(Objects.requireNonNull(load, "load").key(),
                Objects.requireNonNull(file, "file"));
        final SyntaxTree tree = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, key).tree();
        if (tree == null) {
            return List.of();
        }
        final ActiveItems active = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, key);
        final Map<Integer, XiniPath> headers =
                XiniPaths.headers(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, key));
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(tree.root());
        final List<FunctionItemView> found = new ArrayList<>();
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            if (node.kind().equals(XiniKind.FN_ITEM.kind())) {
                final FunctionItemView view = new FunctionItemView(node);
                if (active.isActive(node.range().start()) && path.equals(XiniPaths.item(node, view.name(), headers))) {
                    found.add(view);
                }
            } else if (!OPAQUE.contains(XiniKind.of(node.kind()))) {
                node.children().forEach(pending::push);
            }
        }
        return found;
    }

    /**
     * Finds the function in a section that a script names.
     *
     * @param load the load that read the script
     * @param target the name of the function in the script
     * @return the function that a call of the name runs, with the parts of its script, or {@code null} when the name
     *         stands for no function in a section
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static FunctionItemView sectionFunction(@NotNull final XiniEditorLoad load,
                                                   @NotNull final ConfigurationTarget.Key target) {
        return sectionFunction(load, definingFile(load, target), target.path());
    }

    /**
     * Finds the function in a section that a script names, unless its file defines the same path more than once.
     *
     * @param load the load that read the script
     * @param target the name of the function in the script
     * @return the function, or {@code null} when the name stands for none or another function or key has its path
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static FunctionItemView onlySectionFunction(@NotNull final XiniEditorLoad load,
                                                @NotNull final ConfigurationTarget.Key target) {
        final ResourceId file = definingFile(load, target);
        final List<FunctionItemView> found = sectionFunctions(load, file, target.path());
        return found.size() == 1 && load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), file))
                .find(target.path()).stream()
                .allMatch(key -> key.effectiveModifiers().contains(XiniModifier.LOCAL)) ? found.getFirst() : null;
    }

    /**
     * Returns the file whose definition of a key a script reads.
     *
     * @param load the load that read the script
     * @param target the name of the key in the script
     * @return the file that the name states, otherwise the one whose definition wins in the load
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ResourceId definingFile(@NotNull final XiniEditorLoad load,
                                          @NotNull final ConfigurationTarget.Key target) {
        Objects.requireNonNull(load, "load");
        final ResourceId named = Objects.requireNonNull(target, "target").definingFile();
        return named != null ? named
                : load.evaluator().get(XiniScriptQueries.KEY_TYPE, new KeyRef(load.key(), target.path())).file();
    }

    /**
     * Returns the parameters that a function in a section declares.
     *
     * @param item the function, with the parts of its script
     * @return the parameters in written order, empty when the declaration is not complete
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<ParamView> parameters(@NotNull final FunctionItemView item) {
        final FunctionBodyView body = FunctionBodyView.find(Objects.requireNonNull(item, "item"));
        return body == null || body.parameters() == null ? List.of() : body.parameters().parameters();
    }

    /**
     * Returns the path of a function or a check that stands in a section.
     *
     * @param load the load that read the file
     * @param file the declaring file
     * @param item the node of the function or check in the script syntax of the file
     * @return its path, or {@code null} when the section or the name gives none
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static XiniPath sectionItemPath(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                           @NotNull final SyntaxNode item) {
        final FileKey key = new FileKey(Objects.requireNonNull(load, "load").key(),
                Objects.requireNonNull(file, "file"));
        final String name = Objects.requireNonNull(item, "item").kind().equals(XiniKind.CHECK_ITEM.kind())
                ? new CheckItemView(item).name() : new FunctionItemView(item).name();
        return XiniPaths.item(item, name, XiniPaths.headers(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, key)));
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
     * Builds the documentation of what the language declares, as its hover shows it.
     *
     * @param context the context of the request
     * @param name the name of a type or constructor, or the id of a function, method or constant
     * @return the documentation, or {@code null} when the language has no such declaration
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Markup builtInDocumentation(@NotNull final FeatureContext context, @NotNull final String name) {
        Objects.requireNonNull(context, "context");
        final BuiltinSignatures standard = BuiltinSignatures.standard();
        final BuiltinSignature signature = standard.find(Objects.requireNonNull(name, "name"));
        final BuiltinDeclaration type = standard.typeDeclaration(name);
        final BuiltinDeclaration declaration = signature != null ? signature.declaration()
                : type != null ? type : standard.constructorDeclaration(name);
        return declaration == null ? null : markup(
                NavigationLoad.libraryHover(context, declaration, signature == null ? 0 : signature.minor()));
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
                    // The list names the file of a key, but not the section that holds it.
                    final DocPage page = XiniHover.key(load, declaration);
                    return page == null ? null : Markup.markdown(page.markdown());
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
        Objects.requireNonNull(name, "name");
        try (NavigationLoad load = open(context, file)) {
            if (load == null) {
                return null;
            }
            final QuantityDeclaration quantity = load.load().evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                    new FileKey(load.load().key(), file)).find(name);
            if (quantity != null) {
                return markup(new DocView(load).declaration(new HoverPages(load).quantity(quantity), file,
                        quantity.nameSpan()));
            }
            return declared(load, file, name, TYPES);
        }
    }

    /**
     * Builds the documentation of a function or constant that a script declares, as its hover shows it.
     *
     * @param context the context of the request
     * @param file the declaring file
     * @param name the name of the item
     * @return the documentation, or {@code null} when the load no longer has the item
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static Markup itemDocumentation(@NotNull final FeatureContext context, @NotNull final ResourceId file,
                                           @NotNull final String name) {
        Objects.requireNonNull(name, "name");
        try (NavigationLoad load = open(context, file)) {
            return load == null ? null
                    : declared(load, file, name, EnumSet.of(ItemKind.FN, ItemKind.CONST, ItemKind.EXTERN_FN));
        }
    }

    /**
     * Builds the documentation of a field, method or variant, as its hover shows it.
     *
     * @param context the context of the request
     * @param file the file that declares the type
     * @param path the name of the type and the name of the member with {@code ::} between them
     * @return the documentation, or {@code null} when the load no longer has the member
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public static Markup memberDocumentation(@NotNull final FeatureContext context, @NotNull final ResourceId file,
                                             @NotNull final String path) {
        final int separator = Objects.requireNonNull(path, "path").indexOf("::");
        if (separator < 0) {
            return null;
        }
        final String name = path.substring(separator + 2);
        try (NavigationLoad load = open(context, file)) {
            final ScriptItems.Declaration owner = load == null ? null
                    : find(load, file, path.substring(0, separator), TYPES);
            if (owner == null) {
                return null;
            }
            for (final Site site : List.of(
                    new Site.FieldName(owner.symbol(), null, name, false, false, false, null, owner.nameSpan(), file),
                    new Site.MethodName(owner.symbol(), name, true, false, owner.nameSpan(), file),
                    new Site.VariantName(owner.symbol(), name, false, owner.nameSpan(), file))) {
                final Site declared = load.declared(site);
                final DocPage hover = declared == null ? null : switch (site) {
                    case final Site.FieldName field -> load.fieldHover(field);
                    case final Site.MethodName method -> load.methodHover(method);
                    case final Site.VariantName variant -> load.variantHover(variant);
                    default -> null;
                };
                if (hover != null) {
                    return markup(new DocView(load).item(hover, file, declared.span()));
                }
            }
            return null;
        }
    }

    /**
     * Opens the load of a request when it holds a file.
     *
     * @param context the context of the request
     * @param file the file
     * @return the load, or {@code null} when it has no such file
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    private static NavigationLoad open(@NotNull final FeatureContext context, @NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        final NavigationLoad load = NavigationLoad.open(context);
        if (load != null && load.load().graph().find(file) == null) {
            load.close();
            return null;
        }
        return load;
    }

    /**
     * Builds the documentation of an item.
     *
     * @param load the open load
     * @param file the declaring file
     * @param name the name of the item
     * @param kinds the kinds that count
     * @return the documentation, or {@code null} when the file declares no such item
     */
    @Nullable
    private static Markup declared(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                                   @NotNull final String name, @NotNull final Set<ItemKind> kinds) {
        final ScriptItems.Declaration declaration = find(load, file, name, kinds);
        return declaration == null ? null
                : markup(new DocView(load).item(load.itemHover(declaration.symbol()), file, declaration.nameSpan()));
    }

    /**
     * Writes a page for the list of completions, which begins with the declaration.
     *
     * @param page the page, or {@code null}
     * @return the page as Markdown, or {@code null} without one
     */
    @Nullable
    private static Markup markup(@Nullable final DocPage page) {
        return page == null ? null : Markup.markdown(page.withoutPlace().markdown());
    }

    /**
     * Finds an item of a file.
     *
     * @param load the open load
     * @param file the file
     * @param name the name of the item
     * @param kinds the kinds that count
     * @return the first declaration, or {@code null}
     */
    @Nullable
    private static ScriptItems.Declaration find(@NotNull final NavigationLoad load, @NotNull final ResourceId file,
                                                @NotNull final String name, @NotNull final Set<ItemKind> kinds) {
        for (final ScriptItems.Declaration declaration : load.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(load.load().key(), file)).declarations()) {
            if (kinds.contains(declaration.symbol().kind())
                    && name.equals(declaration.symbol().name().text())) {
                return declaration;
            }
        }
        return null;
    }
}
