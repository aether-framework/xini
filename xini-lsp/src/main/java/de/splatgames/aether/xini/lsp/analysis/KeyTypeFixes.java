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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.MistakeFixes.Proposal;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proposes what to do about the type of a key that does not exist.
 *
 * <p>A type of a similar name comes first, then the declaration of the type, then the type that the value
 * has on its own. The value decides what is declared: a word becomes a variant of an enum, a number with a unit belongs
 * to a quantity type, and a key without a value can have an enum, a struct or a quantity type. A struct has no value of
 * its own outside a script, and a type alias is no type for a key, so neither is proposed for a written value.
 *
 * <h2>Thread safety</h2>
 * An instance serves one request on one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class KeyTypeFixes {

    /**
     * A type by convention.
     */
    @NotNull
    private static final Pattern TYPE = Pattern.compile("[A-Z][A-Za-z0-9_]*");

    /**
     * A number with a unit.
     */
    @NotNull
    private static final Pattern QUANTITY = Pattern.compile("[-+]?\\d[\\d_.]*(\\p{L}+)");

    /**
     * A comment on a line of its own above a key.
     */
    @NotNull
    private static final Pattern COMMENT = Pattern.compile("[ \\t]*(?:;|//|#[ #])");

    /**
     * Digits of the longest number that is surely an {@code int}.
     */
    private static final int INT_DIGITS = 9;

    /**
     * Largest number of similar names.
     */
    private static final int MAX_NEAR = 2;

    /**
     * Makes the edits.
     */
    @NotNull
    private final MistakeFixes fixes;

    /**
     * The load that is asked for types.
     */
    @NotNull
    private final ChangeProof proof;

    /**
     * Creates the proposals of one request.
     *
     * @param fixes makes the edits
     * @param proof the load of the request
     * @throws NullPointerException if an argument is {@code null}
     */
    KeyTypeFixes(@NotNull final MistakeFixes fixes, @NotNull final ChangeProof proof) {
        this.fixes = Objects.requireNonNull(fixes, "fixes");
        this.proof = Objects.requireNonNull(proof, "proof");
    }

    /**
     * Proposes repairs for the type of a key.
     *
     * @param name the type that does not exist
     * @param annotation the annotation with the type
     * @param isNear whether to look for similar names
     * @param key the last part of the key, or {@code null} when it is unknown
     * @return the proposals, the best one first
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<@Nullable Proposal> of(@NotNull final SyntaxToken name, @NotNull final SyntaxNode annotation,
                                final boolean isNear, @Nullable final String key) {
        final String type = name.text();
        final SyntaxNode entry = annotation.parent();
        if (entry == null) {
            return List.of();
        }
        final SyntaxNode last = entry.children().getLast();
        final SyntaxNode value = last.equals(annotation) ? null : last;
        final String written = value == null ? "" : value.text().strip();
        final List<@Nullable Proposal> proposals = new ArrayList<>();
        if (isNear) {
            final Map<String, Included> read = this.proof.guard().one(this::included);
            final Map<String, Included> included = read == null ? Map.of() : read;
            for (final String existing : nearest(type, included.keySet())) {
                final Included found = Objects.requireNonNull(included.get(existing));
                proposals.add(new Proposal("Change to `" + MistakeFixes.shown(found.path()) + "` from '"
                        + MistakeFixes.shown(found.file()) + "'",
                        List.of(this.fixes.replace(name.range(), found.path())), key));
            }
            for (final String existing : nearest(type, this.existing())) {
                proposals.add(new Proposal("Change to `" + MistakeFixes.shown(existing) + "`",
                        List.of(this.fixes.replace(name.range(), existing)), key));
            }
        }
        final String whole = annotation.text().replaceAll("[\\s:?]", "");
        final String found = value == null ? null : this.literal(value);
        if (TYPE.matcher(type).matches()) {
            final Matcher quantity = QUANTITY.matcher(written);
            if (whole.equals(type) && value != null && value.kind().equals(XiniKind.PLAIN_VALUE.kind())
                    && TYPE.matcher(written).matches()) {
                proposals.add(this.item(name, title("enum", type) + " with '" + MistakeFixes.shown(written) + "'",
                        "enum " + type + " { " + written + " }", key));
            } else if (quantity.matches()) {
                proposals.add(this.quantity(type, quantity.group(1), key));
            } else if (found == null) {
                proposals.add(this.item(name, title("enum", type), "enum " + type + " { }", key));
                proposals.add(this.item(name, title("struct", type), "struct " + type + " { }", key));
                proposals.add(this.quantity(type, type.toLowerCase(Locale.ROOT), key));
            }
        }
        if (whole.equals(type) && found != null) {
            proposals.add(new Proposal("Change the type to `" + MistakeFixes.shown(found) + "`",
                    List.of(this.fixes.replace(name.range(), found)), key));
        }
        return proposals;
    }

    /**
     * Finds the types that a key can name by the module of an included file.
     *
     * @return the types by their names; of two with one name, that of the first file
     */
    @NotNull
    private Map<String, Included> included() {
        final XiniEditorLoad load = this.proof.load();
        final Map<String, Included> types = new TreeMap<>();
        for (final ModuleTable.Entry module : load.evaluator().get(XiniModelQueries.MODULE_TABLE,
                load.key()).named()) {
            if (module.name() == null || module.resource().equals(load.rootFile().resource())) {
                continue;
            }
            final FileKey file = new FileKey(load.key(), module.resource());
            final Set<String> names = new TreeSet<>();
            load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, file).declarations().stream()
                    .filter(QuantityDeclaration::isPublic).map(QuantityDeclaration::name).forEach(names::add);
            load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file).declarations().stream()
                    .filter(declaration -> declaration.isPublic() && isType(declaration))
                    .map(declaration -> declaration.symbol().name().text()).forEach(names::add);
            final String address = module.resource().canonical();
            for (final String name : names) {
                final Included _ = types.putIfAbsent(name, new Included(module.name().text() + "::" + name,
                        address.substring(address.lastIndexOf('/') + 1)));
            }
        }
        return types;
    }

    /**
     * Reports whether an item of a script is a struct or an enum that a key can have.
     *
     * @param declaration the item
     * @return whether it is one
     */
    private static boolean isType(@NotNull final ScriptItems.Declaration declaration) {
        final ItemKind kind = declaration.symbol().kind();
        return declaration.isAccepted() && (kind == ItemKind.STRUCT || kind == ItemKind.ENUM);
    }

    /**
     * Finds the types that this file can write without a module.
     *
     * @return the names
     */
    @NotNull
    private Set<String> existing() {
        final XiniEditorLoad load = this.proof.load();
        final Set<String> names = new TreeSet<>();
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, load.rootFile());
        for (final ScriptItems.Declaration declaration : items.declarations()) {
            if (isType(declaration)) {
                names.add(declaration.symbol().name().text());
            }
        }
        for (final ScriptItems.UseItem use : items.uses()) {
            if (TYPE.matcher(use.localName().text()).matches()) {
                names.add(use.localName().text());
            }
        }
        for (final QuantityDeclaration declaration : load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                load.rootFile()).declarations()) {
            names.add(declaration.name());
        }
        return names;
    }

    /**
     * Finds the names that may be meant.
     *
     * @param type the name that is written
     * @param names the names that exist
     * @return the similar names, the nearest first
     */
    @NotNull
    private static List<String> nearest(@NotNull final String type, @NotNull final Set<String> names) {
        final List<String> found = NearNames.nearest(type, names);
        return found.subList(0, Math.min(MAX_NEAR, found.size()));
    }

    /**
     * Finds the type that a value has on its own.
     *
     * @param value the value
     * @return the type, or {@code null} when it is unknown
     */
    @Nullable
    private String literal(@NotNull final SyntaxNode value) {
        final String text = value.text().strip();
        final List<SyntaxNode> parts = value.children();
        final String first = parts.isEmpty() ? null : switch (XiniKind.of(value.kind())) {
            case LIST_VALUE, MAP_VALUE, MAP_ENTRY -> this.literal(parts.getLast());
            case COMPUTED_VALUE -> this.proof.type(Objects.requireNonNull(parts.getLast().lastChild()).range());
            default -> null;
        };
        return switch (XiniKind.of(value.kind())) {
            case STRING_VALUE -> "string";
            case MAP_ENTRY -> first;
            case LIST_VALUE -> first == null ? null : "List<" + first + ">";
            case MAP_VALUE -> first == null ? null : "Map<string, " + first + ">";
            case COMPUTED_VALUE -> NameFixes.isValue(first) ? first : null;
            case PLAIN_VALUE -> text.matches("[-+]?\\d[\\d_]*") ? text.length() > INT_DIGITS ? "long" : "int"
                    : text.matches("[-+]?\\d[\\d_]*\\.\\d+") ? "double"
                    : text.equals("true") || text.equals("false") ? "boolean"
                    : QUANTITY.matcher(text).matches() ? "duration" : "string";
            default -> null;
        };
    }

    /**
     * Declares a type in a script block.
     *
     * @param use where the type is used
     * @param title the title
     * @param item the source of the declaration
     * @param key the last part of the key
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    private Proposal item(@NotNull final SyntaxToken use, @NotNull final String title, @NotNull final String item,
                          @Nullable final String key) {
        final Proposal created = this.fixes.item(use, title, item);
        return created == null ? null : new Proposal(title, created.edits(), key);
    }

    /**
     * Declares a quantity type above everything that follows the header.
     *
     * @param type the name of the type
     * @param unit the name of its unit
     * @param key the last part of the key
     * @return the proposal, or {@code null} without a place
     */
    @Nullable
    private Proposal quantity(@NotNull final String type, @NotNull final String unit, @Nullable final String key) {
        final SyntaxNode root = this.fixes.root();
        for (final SyntaxNode node : root == null ? List.<SyntaxNode>of() : root.descendants()) {
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.SECTION || node.parent() != null
                    && node.parent().kind().equals(XiniKind.ROOT_SECTION.kind())) {
                final String text = this.fixes.text();
                final int line = this.fixes.lineStart(node.range().start());
                final String end = TextFixes.terminatorAt(text, TextFixes.lineEnd(text, line));
                return new Proposal(title("quantity type", type), List.of(this.fixes.insert(
                        this.fixes.commented(line, COMMENT), "unit " + type + " { " + unit + " = 1 }" + end + end)),
                        key);
            }
        }
        return null;
    }

    /**
     * Writes a title.
     *
     * @param kind what is created
     * @param name its name
     * @return the title
     */
    @NotNull
    private static String title(@NotNull final String kind, @NotNull final String name) {
        return "Create " + kind + " '" + MistakeFixes.shown(name) + "'";
    }

    /**
     * A type of an included file.
     *
     * @param path the module and the name, as a key writes them
     * @param file the name of the file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Included(@NotNull String path, @NotNull String file) {
    }
}
