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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LocalKeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapEntryView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Finds the quantity-type and unit sites of one file outside its scripts, and resolves quantity names and unit
 * literals for the script sites.
 *
 * <p>A file's own quantity declarations give the type's name, every unit entry and every unit part of a factor; key
 * annotations give the type's name; the written value of a key whose declared type is a quantity type gives one unit
 * site per unit part, a duration or size value one built-in unit per part. Quantity types exist in every script mode,
 * so these sites need no script analysis. Identity is nominal: a name resolves to the declaration of one file, never
 * to a structurally equal type of another.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantitySites {

    /**
     * Steps between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents instances of the static helper.
     *
     * @throws AssertionError always
     */
    private QuantitySites() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects the quantity and unit sites of one file outside its scripts.
     *
     * @param load the load of the provider call
     * @param file the file
     * @param document the parsed file
     * @param entries the model's entries of the file
     * @param secrets masked ranges of the file
     * @param ambiguous start offsets of key paths recovered from malformed secret entries
     * @return the sites, in no particular order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site> of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                         @NotNull final XiniDocument document, @NotNull final FileEntries entries,
                         @NotNull final SecretView secrets, @NotNull final Set<Integer> ambiguous) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(ambiguous, "ambiguous");
        final Cancellation cancellation = load.cancellation();
        final SourceId unit = document.unit().id();
        final String text = document.text();
        final List<Site> found = new ArrayList<>();
        int steps = 0;
        for (final QuantityDeclaration declaration : load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                new FileKey(load.key(), file)).declarations()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            found.add(new Site.QuantityName(declaration, null, declaration.nameSpan(), file));
            for (final QuantityDeclaration.UnitSite entry : declaration.units()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                found.add(new Site.UnitName(declaration, entry, entry.nameSpan(), file, null, null, null));
                final String factor = textOf(text, unit, entry.factorSpan());
                if (factor != null) {
                    for (final Site part : literal(declaration, null, entry.factorSpan(), factor, file)) {
                        if (part instanceof final Site.UnitName name) {
                            found.add(new Site.UnitName(declaration, name.unit(), name.span(), file, null, null,
                                    name.amount()));
                        }
                    }
                }
            }
        }
        final Map<Integer, SyntaxNode> containers = new HashMap<>();
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (node.kind().equals(XiniKind.LIST_VALUE.kind()) || node.kind().equals(XiniKind.MAP_VALUE.kind())) {
                containers.putIfAbsent(node.range().start(), node);
            }
        }
        final TreeMap<Integer, Integer> annotations = new TreeMap<>();
        for (final Declaration declaration : SiteIndex.lines(entries)) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (!declaration.resource().equals(file) || ambiguous.contains(declaration.keySpan().start())) {
                continue;
            }
            final Span annotation = declaration.typeSpan();
            if (annotation != null && annotation.unit().equals(unit)) {
                annotations.merge(annotation.start(), annotation.end(), Math::max);
            }
            final Span value = declaration.valueSpan();
            if (value != null && !secrets.valueOpaque(value.start(), value.end())) {
                found.addAll(value(load, file, declaration, document, containers));
            }
        }
        if (!annotations.isEmpty()) {
            final AnnotationNames names = names(load, file);
            for (final SyntaxNode node : document.syntax().root().descendants()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (!node.kind().equals(XiniKind.TYPE_REFERENCE.kind()) || ScriptSites.inScript(node)) {
                    continue;
                }
                final Map.Entry<Integer, Integer> around = annotations.floorEntry(node.range().start());
                if (around == null || node.range().end() > around.getValue()) {
                    continue;
                }
                final NamedTypeView view = new NamedTypeView(node);
                moduleParts(load, file, view, found);
                final SyntaxToken token = view.nameToken();
                if (token == null) {
                    continue;
                }
                final Site site = annotation(load, file, names, qualifier(view), token);
                if (site != null) {
                    found.add(site);
                }
            }
        }
        final List<Site> result = new ArrayList<>(found.size());
        for (final Site site : found) {
            final Span span = site.span();
            if (span.unit().equals(unit) && span.end() <= text.length() && !secrets.opaque(span.start(), span.end())) {
                result.add(site);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the meanings that a file gives to the type names of its keys.
     *
     * @param load the load of the provider call
     * @param file a file the load read
     * @return the meanings, none for a file of a version in which the built-in types come first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static AnnotationNames names(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        final FileKey key = new FileKey(load.key(), file);
        return load.evaluator().get(XiniModelQueries.HEADER, key).versionMinor() < PreludeNames.RANKED_SINCE
                ? AnnotationNames.NONE : load.evaluator().get(XiniModelQueries.ANNOTATION_NAMES, key);
    }

    /**
     * Finds the type of a file that a name in the annotation of a key means.
     *
     * @param load the load of the provider call
     * @param file the file that writes the name
     * @param names the meanings that the file gives to the type names of its keys
     * @param qualifier the written module, or {@code null} for a name that stands alone
     * @param token the name
     * @return the use of a quantity type or of an item of a script, or {@code null} for a built-in type and for a name
     *         that names no type
     */
    @Nullable
    private static Site annotation(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                   @NotNull final AnnotationNames names, @Nullable final String qualifier,
                                   @NotNull final SyntaxToken token) {
        if (SyntaxPaint.builtInType(token, names) != null) {
            return null;
        }
        final String written = ScriptIdentifiers.normalize(token.text());
        final AnnotationNames.Meaning meaning = qualifier == null ? names.find(written) : null;
        final String module = meaning == null ? qualifier : meaning.module();
        final String name = meaning == null ? written : meaning.name();
        final Span alias = name.equals(written) ? null : alias(load, file, written);
        final QuantityDeclaration quantity = resolve(load, file, module, name);
        if (quantity != null) {
            return new Site.QuantityName(quantity, alias, token.span(), file);
        }
        final ResourceId declaring = module == null ? file : moduleFile(load, file, module);
        final ScriptItems.Declaration item = declaring == null ? null : load.evaluator()
                .get(XiniScriptQueries.SCRIPT_ITEMS, new FileKey(load.key(), declaring))
                .find(name, XiniNamespace.TYPE);
        return item == null || !item.isPublic() && !declaring.equals(file) ? null
                : new Site.ItemUse(item.symbol(), alias, token.span(), file);
    }

    /**
     * Finds where an import gives a type another name.
     *
     * @param load the load of the provider call
     * @param file the file with the import
     * @param name the normalized other name
     * @return the span of the name in the import, or {@code null} when no import gives the name
     */
    @Nullable
    private static Span alias(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                              @NotNull final String name) {
        for (final ScriptItems.UseItem use : load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                new FileKey(load.key(), file)).uses()) {
            if (use.aliasSpan() != null && use.localName().text().equals(name)) {
                return use.aliasSpan();
            }
        }
        return null;
    }

    /**
     * Finds the file of a module that another file sees.
     *
     * @param load the load of the provider call
     * @param viewer the file that writes the module
     * @param module the written module
     * @return the file, or {@code null} when no visible file has the name
     */
    @Nullable
    private static ResourceId moduleFile(@NotNull final XiniEditorLoad load, @NotNull final ResourceId viewer,
                                         @NotNull final String module) {
        if (ModuleName.check(module) != null) {
            return null;
        }
        final ResourceId target = load.evaluator().get(XiniModelQueries.MODULE_TABLE, load.key())
                .find(ModuleName.of(module));
        return target == null || !load.graph().visibleFrom(viewer).contains(target) ? null : target;
    }

    /**
     * Resolves a quantity-type name the way a key annotation does: a bare name to a type of the file itself, a
     * qualified name to a public type of the uniquely named file it names, when the viewer includes that file.
     *
     * @param load the load of the provider call
     * @param viewer the file that writes the name
     * @param module the written module qualifier, or {@code null} for a bare name
     * @param name the written type name
     * @return the declaration, or {@code null} when the name names no quantity type
     * @throws NullPointerException if {@code load}, {@code viewer} or {@code name} is {@code null}
     */
    @Nullable
    static QuantityDeclaration resolve(@NotNull final XiniEditorLoad load, @NotNull final ResourceId viewer,
                                       @Nullable final String module, @NotNull final String name) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(name, "name");
        if (module == null) {
            return load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, new FileKey(load.key(), viewer)).find(name);
        }
        final ResourceId target = moduleFile(load, viewer, module);
        if (target == null) {
            return null;
        }
        final QuantityDeclaration found = load.evaluator()
                .get(XiniModelQueries.QUANTITY_TYPES, new FileKey(load.key(), target)).find(name);
        return found != null && (found.isPublic() || target.equals(viewer)) ? found : null;
    }

    /**
     * Returns the declaration of the quantity type a script type names by its origin.
     *
     * @param load the load of the provider call
     * @param origin the declaring file of the quantity atom
     * @param name the type's name
     * @return the declaration, or {@code null} when the file declares no such type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static QuantityDeclaration declared(@NotNull final XiniEditorLoad load, @NotNull final ResourceId origin,
                                        @NotNull final String name) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(name, "name");
        if (load.graph().find(origin) == null) {
            return null;
        }
        return load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, new FileKey(load.key(), origin)).find(name);
    }

    /**
     * Returns the type a key's declaration path is declared with.
     *
     * @param load the load of the provider call
     * @param declaration the declaration
     * @return the declared type of the path, of the file's own entry for a {@code local} key
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static DeclaredType declaredType(@NotNull final XiniEditorLoad load, @NotNull final Declaration declaration) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(declaration, "declaration");
        return declaration.effectiveModifiers().contains(XiniModifier.LOCAL)
                ? load.evaluator().get(XiniModelQueries.LOCAL_DECLARED_TYPE,
                        new LocalKeyRef(new FileKey(load.key(), declaration.resource()), declaration.path()))
                : load.evaluator().get(XiniModelQueries.DECLARED_TYPE, new KeyRef(load.key(), declaration.path()));
    }

    /**
     * Splits one unit literal into its unit sites.
     *
     * <p>A part whose unit the quantity type does not declare, or that is no unit of the built-in type, yields no site;
     * text that is no unit literal yields none at all. The units of a quantity literal carry the whole literal's count
     * when it evaluates.
     *
     * @param quantity the quantity type of the literal, or {@code null} for a built-in type
     * @param builtIn {@link XiniType#DURATION} or {@link XiniType#SIZE} when {@code quantity} is {@code null}
     * @param span the literal's span
     * @param text the literal as written
     * @param file the file that holds the literal
     * @return the unit sites in order
     * @throws NullPointerException if {@code span}, {@code text} or {@code file} is {@code null}
     */
    @NotNull
    @Unmodifiable
    static List<Site> literal(@Nullable final QuantityDeclaration quantity, @Nullable final XiniType builtIn,
                              @NotNull final Span span, @NotNull final String text, @NotNull final ResourceId file) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(file, "file");
        final UnitLiteralShape shape = text.length() == span.length() ? UnitLiteralShape.split(text) : null;
        if (shape == null || (quantity == null && builtIn == null)) {
            return List.of();
        }
        BigInteger count = null;
        if (quantity != null && quantity.type() != null) {
            final UnitLiterals.Evaluation evaluation = UnitLiterals.of(quantity.type()).evaluate(shape);
            count = evaluation.outcome() == UnitLiterals.Outcome.VALUE ? evaluation.count() : null;
        }
        final List<Site> sites = new ArrayList<>(shape.size());
        for (int index = 0; index < shape.size(); index++) {
            final String name = shape.unit(index);
            final Span part = Span.of(span.unit(), span.start() + shape.unitStart(index),
                    span.start() + shape.unitEnd(index));
            final int from = index == 0 && shape.signed() ? 0 : shape.amountStart(index);
            final Span amount = Span.of(span.unit(), span.start() + from,
                    span.start() + shape.unitStart(index));
            if (quantity != null) {
                final QuantityDeclaration.UnitSite entry = unit(quantity, name);
                if (entry != null) {
                    sites.add(new Site.UnitName(quantity, entry, part, file, count, count == null ? null : text,
                            amount));
                }
            } else if (XiniType.DURATION.equals(builtIn) ? UnitLiteralShape.isDurationUnit(name)
                    : UnitLiteralShape.isSizeUnit(name)) {
                sites.add(new Site.BuiltInUnit(name, builtIn, part, file, amount));
            }
        }
        return List.copyOf(sites);
    }

    /**
     * Finds a unit entry of a quantity declaration by its case-exact name.
     *
     * @param quantity the declaration
     * @param name the unit name
     * @return the first entry of that name, or {@code null}
     */
    @Nullable
    static QuantityDeclaration.UnitSite unit(@NotNull final QuantityDeclaration quantity, @NotNull final String name) {
        for (final QuantityDeclaration.UnitSite entry : quantity.units()) {
            if (entry.name().equals(name)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Returns the built-in unit type of a type, ignoring optionality.
     *
     * @param type a type, or {@code null}
     * @return {@link XiniType#DURATION} or {@link XiniType#SIZE}, else {@code null}
     */
    @Nullable
    static XiniType builtIn(@Nullable final XiniType type) {
        if (type == null) {
            return null;
        }
        final XiniType required = type.nonOptional();
        return XiniType.DURATION.equals(required) || XiniType.SIZE.equals(required) ? required : null;
    }

    /**
     * Collects the unit sites of one key's written value, the elements of lists and the values of maps included.
     *
     * @param load the load of the provider call
     * @param file the file
     * @param declaration the key's declaration
     * @param document the parsed file
     * @param containers the list and map values of the file by start offset
     * @return the unit sites of the value; empty when it holds no unit literal of the key's type
     */
    @NotNull
    private static List<Site> value(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                    @NotNull final Declaration declaration, @NotNull final XiniDocument document,
                                    @NotNull final Map<Integer, SyntaxNode> containers) {
        final Span span = declaration.valueSpan();
        final XiniValue value = declaration.value();
        if (span == null || value instanceof XiniValue.Script || value instanceof XiniValue.Secret
                || declaration.isSecret() || !span.unit().equals(document.unit().id())) {
            return List.of();
        }
        final SyntaxNode container = containers.get(span.start());
        final String written = textOf(document.text(), span.unit(), span);
        if (written == null || container == null && (value == null || UnitLiteralShape.split(written) == null)) {
            return List.of();
        }
        final DeclaredType declared = declaredType(load, declaration);
        final XiniType type = declared.isDeclared() ? declared.type()
                : value == null ? null : value.type();
        if (container == null) {
            return leaf(declared, type, span, written, file);
        }
        final List<Site> sites = new ArrayList<>();
        final Deque<TypedValue> open = new ArrayDeque<>();
        open.push(new TypedValue(container, type));
        int steps = 0;
        while (!open.isEmpty()) {
            if (++steps % POLL_INTERVAL == 0) {
                load.cancellation().checkCancelled();
            }
            final TypedValue next = open.pop();
            final XiniType known = next.type() == null ? null : next.type().nonOptional();
            if (known == null) {
                continue;
            }
            final SyntaxNode node = next.node();
            if (node.kind().equals(XiniKind.LIST_VALUE.kind())) {
                if (known.kind() == XiniValueKind.LIST) {
                    for (final ValueView element : new ListValueView(node).elements()) {
                        open.push(new TypedValue(element.syntax(), known.elementType()));
                    }
                }
            } else if (node.kind().equals(XiniKind.MAP_VALUE.kind())) {
                if (known.kind() == XiniValueKind.MAP) {
                    for (final MapEntryView entry : new MapValueView(node).entries()) {
                        if (entry.value() != null) {
                            open.push(new TypedValue(entry.value().syntax(), known.valueType()));
                        }
                    }
                }
            } else {
                final Span part = node.span();
                final String text = textOf(document.text(), span.unit(), part);
                if (text != null) {
                    sites.addAll(leaf(declared, known, part, text, file));
                }
            }
        }
        return sites;
    }

    /**
     * Collects the unit sites of one unit literal of a value.
     *
     * @param declared the declared type of the key
     * @param type the type of the literal itself, or {@code null} when it is not known
     * @param span the span of the literal
     * @param text the literal as written
     * @param file the file
     * @return the unit sites, empty when the type has no units
     */
    @NotNull
    private static List<Site> leaf(@NotNull final DeclaredType declared, @Nullable final XiniType type,
                                   @NotNull final Span span, @NotNull final String text,
                                   @NotNull final ResourceId file) {
        if (declared.quantity() != null && type != null && type.nonOptional().kind() == XiniValueKind.QUANTITY) {
            return literal(declared.quantity(), null, span, text, file);
        }
        final XiniType builtIn = builtIn(type);
        return builtIn == null ? List.of() : literal(null, builtIn, span, text, file);
    }

    /**
     * A part of a written value with its type.
     *
     * @param node the syntax node of the part
     * @param type the type of the part, or {@code null} when it is not known
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TypedValue(@NotNull SyntaxNode node, @Nullable XiniType type) {
    }

    /**
     * Adds a site for every name of the module path in front of an annotated type.
     *
     * @param load the load of the provider call
     * @param file the file with the annotation
     * @param view the type reference
     * @param found the sites so far
     */
    private static void moduleParts(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                    @NotNull final NamedTypeView view, @NotNull final List<Site> found) {
        final String module = qualifier(view);
        if (module == null) {
            return;
        }
        final ResourceId target = moduleFile(load, file, module);
        for (final SyntaxToken part : view.qualifier()) {
            if (part.kind().equals(XiniKind.IDENT.kind())) {
                found.add(new Site.ModulePart(module, target, part.span(), file, false, true));
            }
        }
    }

    /**
     * Joins the qualifier of a type name into a module name.
     *
     * @param view the type reference
     * @return the dotted module name, or {@code null} for a bare name
     */
    @Nullable
    private static String qualifier(@NotNull final NamedTypeView view) {
        final List<SyntaxToken> parts = view.qualifier();
        if (parts.isEmpty()) {
            return null;
        }
        final StringBuilder module = new StringBuilder();
        for (final SyntaxToken part : parts) {
            module.append(module.isEmpty() ? "" : ".").append(part.text());
        }
        return module.toString();
    }

    /**
     * Reads the text of a span of a file.
     *
     * @param text the file's text
     * @param unit the file's model unit
     * @param span a span
     * @return the text, or {@code null} when the span lies elsewhere
     */
    @Nullable
    static String textOf(@NotNull final String text, @NotNull final SourceId unit, @NotNull final Span span) {
        if (!span.unit().equals(unit) || span.end() > text.length()) {
            return null;
        }
        return text.substring(span.start(), span.end());
    }
}
