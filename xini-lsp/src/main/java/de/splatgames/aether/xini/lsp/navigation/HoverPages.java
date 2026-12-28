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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.WrittenTypes;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.lsp.internal.DocSignature;
import de.splatgames.aether.xini.lsp.internal.LibraryMarkdown;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the documentation page of each kind of name in a file, without the documentation comment.
 *
 * <p>A page starts with what holds the declaration and ends with its file and line. The declaration is written as in
 * a file, so it can be read without a word in front of it that says what it is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see DocView
 */
final class HoverPages {

    /**
     * Items that a type name can stand for.
     */
    @NotNull
    private static final Set<ItemKind> TYPES = EnumSet.of(ItemKind.STRUCT, ItemKind.ENUM, ItemKind.TYPE_ALIAS);

    /**
     * Largest number of lines of a declaration that is shown with its body.
     */
    private static final int MAX_LINES = 12;

    /**
     * The load of the request.
     */
    @NotNull
    private final NavigationLoad load;

    /**
     * Creates a builder for the names of a load.
     *
     * @param load the load of the request
     * @throws NullPointerException if {@code load} is {@code null}
     */
    HoverPages(@NotNull final NavigationLoad load) {
        this.load = Objects.requireNonNull(load, "load");
    }

    /**
     * Describes a key.
     *
     * @param declaration the declaration
     * @param document the file of the declaration
     * @param lower the occurrences it overrides, nearest first
     * @param quantity the quantity type the key is declared with, or {@code null}
     * @return the page
     */
    @NotNull
    DocPage key(@NotNull final Declaration declaration, @NotNull final XiniDocument document,
                @NotNull final List<Declaration> lower, @Nullable final XiniType quantity) {
        final Holder holder = this.holder(declaration.resource(), declaration.path());
        final String type = HoverText.type(declaration, document.text(), document.level());
        final List<DocPage.Row> rows = new ArrayList<>();
        final DocPage.Entry value = HoverText.value(declaration, document.text(), quantity);
        if (value != null) {
            rows.add(DocPage.Row.of("Value", value));
        }
        if (type != null && !declaration.hasTypeAnnotation()) {
            rows.add(DocPage.Row.of("Type", DocPage.Entry.code(type)));
        }
        if (!lower.isEmpty()) {
            rows.add(new DocPage.Row("Overrides", lower.stream().limit(HoverText.MAX_OVERRIDES)
                    .map(each -> this.occurrence(each.resource(), each.keySpan(), each.line())).toList()));
        }
        return DocPage.of(DocPage.Kind.KEY, holder.place(),
                DocSignature.of(HoverText.modifiers(declaration.effectiveModifiers()), holder.name(),
                        HighlightKind.PROPERTY,
                        type != null && declaration.hasTypeAnnotation() ? ": " + type : "",
                        this.types(declaration.resource())),
                rows, this.foot(declaration.resource(), declaration.keySpan()));
    }

    /**
     * Describes a section.
     *
     * @param section the declaration
     * @return the page
     */
    @NotNull
    DocPage section(@NotNull final SectionDeclaration section) {
        return DocPage.of(DocPage.Kind.SECTION, this.holder(section.resource(), section.path()).place(),
                section(HoverText.modifiers(section.modifiers()), section.path()), List.of(),
                this.foot(section.resource(), section.pathSpan()));
    }

    /**
     * Describes a section that no loaded file declares.
     *
     * @param path the path of the section
     * @return the page
     */
    @NotNull
    static DocPage section(@NotNull final XiniPath path) {
        return DocPage.of(DocPage.Kind.SECTION, null, section("", path), List.of(), null);
    }

    /**
     * Writes the head of a section.
     *
     * @param modifiers the modifiers with a blank behind each
     * @param path the path
     * @return the declaration
     */
    @NotNull
    private static DocSignature section(@NotNull final String modifiers, @NotNull final XiniPath path) {
        return DocSignature.of(modifiers + "[", path.toString(), HighlightKind.NAMESPACE, "]",
                DocSignature.NO_PLACES);
    }

    /**
     * Describes a key that no loaded file declares.
     *
     * @param path the path of the key
     * @return the page
     */
    @NotNull
    static DocPage key(@NotNull final XiniPath path) {
        return DocPage.of(DocPage.Kind.KEY, null, DocSignature.of("", path.toString(), HighlightKind.PROPERTY, "",
                DocSignature.NO_PLACES), List.of(), null);
    }

    /**
     * Describes a quantity type with its units.
     *
     * @param declaration the declaration
     * @return the page
     */
    @NotNull
    DocPage quantity(@NotNull final QuantityDeclaration declaration) {
        final String base = HoverText.baseUnit(declaration);
        final List<DocPage.Entry> units = new ArrayList<>();
        for (final QuantityDeclaration.UnitSite unit : declaration.units()) {
            if (units.size() == HoverText.MAX_UNITS) {
                units.add(DocPage.Entry.text("..."));
                break;
            }
            units.add(DocPage.Entry.code(unit.name() + " = " + HoverText.factor(unit, base)));
        }
        return DocPage.of(DocPage.Kind.QUANTITY, this.holder(declaration.resource(), declaration.nameSpan()),
                DocSignature.of(quantityHead(declaration), this.types(declaration.resource())),
                units.isEmpty() ? List.of() : List.of(new DocPage.Row("Units", units)),
                this.foot(declaration.resource(), declaration.nameSpan()));
    }

    /**
     * Writes the head of a quantity type.
     *
     * @param declaration the declaration
     * @return the text, such as {@code unit Ticks: long}
     */
    @NotNull
    static String quantityHead(@NotNull final QuantityDeclaration declaration) {
        return "unit " + declaration.name()
                + (declaration.baseType() == null ? "" : ": " + declaration.baseType().name());
    }

    /**
     * Describes a unit of a quantity type, and in a literal the value of the literal.
     *
     * @param site the site of the unit
     * @return the page
     */
    @NotNull
    DocPage unit(@NotNull final Site.UnitName site) {
        final QuantityDeclaration declaration = site.declaration();
        final String base = HoverText.baseUnit(declaration);
        final String worth = HoverText.worth(site.unit(), base);
        final boolean isBase = ("1 " + site.unit().name()).equals(worth);
        final XiniType type = declaration.type();
        final List<DocPage.Row> rows = new ArrayList<>();
        if (site.count() != null && type != null && base != null) {
            final Set<String> forms = new LinkedHashSet<>();
            if (site.literal() != null) {
                forms.add(site.literal().replace(" ", ""));
            }
            forms.add(site.count() + base);
            forms.add(UnitLiterals.of(type).print(site.count()).replace(" ", ""));
            if (forms.size() > 1) {
                rows.add(DocPage.Row.of("Value", DocPage.Entry.code(forms.stream()
                        .map(form -> form.equals(site.count() + base) ? site.count() + " " + base : form)
                        .collect(Collectors.joining(" = ")))));
            }
        }
        return DocPage.of(DocPage.Kind.UNIT, inside(this.holder(declaration.resource(), declaration.nameSpan()),
                        declaration.name(), this.load.name(declaration.resource(), declaration.nameSpan())),
                unit(site.unit().name(), isBase ? "1" : worth), rows,
                this.foot(declaration.resource(), site.unit().nameSpan()));
    }

    /**
     * Describes a unit of a built-in type.
     *
     * @param site the site of the unit
     * @return the page
     */
    @NotNull
    DocPage builtInUnit(@NotNull final Site.BuiltInUnit site) {
        final BuiltinDeclaration type = BuiltinSignatures.standard().typeDeclaration(site.type().name());
        final FileRange target = type == null ? null : place(this.load.context(), type);
        return DocPage.of(DocPage.Kind.UNIT, type == null ? null
                        : new DocPage.Place(type.source().canonical().replace("/", " › "), target)
                                .with(site.type().name(), null),
                unit(site.unit(), HoverText.worth(UnitLiterals.of(site.type()), site.unit())), List.of(), null);
    }

    /**
     * Writes a unit and its worth.
     *
     * @param name the name of the unit
     * @param worth what it is worth, or {@code null} when that is not known
     * @return the declaration
     */
    @NotNull
    private static DocSignature unit(@NotNull final String name, @Nullable final String worth) {
        return DocSignature.of("", name, XiniSemanticTokens.UNIT, worth == null ? "" : " = " + worth,
                DocSignature.NO_PLACES);
    }

    /**
     * Describes a symbol where it is read.
     *
     * @param use the site
     * @return the page
     */
    @NotNull
    DocPage symbol(@NotNull final Site.SymbolUse use) {
        final boolean own = use.state() == Site.SymbolState.FILE;
        final String value = use.value() == null ? ""
                : (use.type() == null ? "" : ": " + use.type()) + " = " + use.value();
        final DocPage page = DocPage.of(DocPage.Kind.SYMBOL, null,
                DocSignature.of("", use.name(), HighlightKind.VARIABLE, value, DocSignature.NO_PLACES), List.of(),
                own && use.define() != null ? this.foot(use.file(), use.define()) : null);
        return switch (use.state()) {
            case FILE -> page;
            case HOST -> note(page, "Set by the host.");
            case BUILT_IN -> note(page, "Built in.");
            case UNDEFINED -> note(page, "Not defined here.");
            case INACTIVE -> note(page, "In a branch that is not taken.");
        };
    }

    /**
     * Describes a word of the language.
     *
     * @param word the word as written
     * @param kind its colour
     * @param text Markdown that says what it does
     * @return the page
     */
    @NotNull
    static DocPage word(@NotNull final String word, @NotNull final HighlightKind kind, @NotNull final String text) {
        return note(DocPage.of(DocPage.Kind.WORD, null,
                DocSignature.of("", word, kind, "", DocSignature.NO_PLACES), List.of(), null), text);
    }

    /**
     * Describes the attribute {@code @allow}.
     *
     * @param lints the names in it
     * @return the page
     */
    @NotNull
    static DocPage allow(@NotNull final List<String> lints) {
        // An unknown name can be any text, so the declaration does not repeat it.
        final List<String> known = lints.stream().filter(HoverText.LINTS::contains).distinct().toList();
        final String names = known.isEmpty() ? ""
                : known.stream().map(lint -> '"' + lint + '"').collect(Collectors.joining(", ", "(", ")"));
        return note(DocPage.of(DocPage.Kind.WORD, null, DocSignature.of("", "@allow", HighlightKind.DECORATOR,
                names, DocSignature.NO_PLACES), List.of(), null),
                HoverText.allow(lints));
    }

    /**
     * Gives a page a text of the server itself.
     *
     * @param page the page
     * @param text one line of Markdown
     * @return the page with the text
     */
    @NotNull
    private static DocPage note(@NotNull final DocPage page, @NotNull final String text) {
        return page.withText(text, text);
    }

    /**
     * Describes a directive.
     *
     * @param word the site of the directive
     * @return the page
     */
    @NotNull
    DocPage directive(@NotNull final Site.DirectiveWord word) {
        final DocPage page = word('#' + word.directive().name().toLowerCase(Locale.ROOT), HighlightKind.MACRO,
                HoverText.sentence(HoverText.directive(word.directive())));
        return word.directive() != Site.Directive.SCRIPTS ? page
                : page.withRows(List.of(DocPage.Row.of("Mode", DocPage.Entry.code(this.load.load().evaluator()
                        .get(XiniModelQueries.HEADER, new FileKey(this.load.load().key(), word.file()))
                        .scriptRequest().keyword()))));
    }

    /**
     * Describes the word {@code override}.
     *
     * @param word the site of the word
     * @return the page
     */
    @NotNull
    DocPage override(@NotNull final Site.OverrideWord word) {
        if (word.what() == Site.Overriding.CHECK) {
            return word("override", HighlightKind.MODIFIER, "A check cannot be overridden.");
        }
        final NavigationLoad.Overridden found = this.load.overridden(word);
        final Integer line = found == null ? null : this.load.line(found.file(), found.name());
        if (found == null || line == null) {
            return word("override", HighlightKind.MODIFIER, "Overrides nothing.");
        }
        final boolean section = word.what() == Site.Overriding.SECTION;
        return DocPage.of(DocPage.Kind.WORD, null, DocSignature.of(section ? "override [" : "override ",
                found.path().toString(), section ? HighlightKind.NAMESPACE : HighlightKind.PROPERTY,
                section ? "]" : "", DocSignature.NO_PLACES),
                List.of(DocPage.Row.of("Overrides", this.occurrence(found.file(), found.name(), line))), null);
    }

    /**
     * Describes a function that a section declares.
     *
     * @param path the path of the function
     * @param function the site of its name
     * @return the page, or {@code null} when its file is not loaded
     */
    @Nullable
    DocPage function(@NotNull final XiniPath path, @NotNull final Site function) {
        final XiniDocument document = this.load.load().graph().find(function.file());
        if (document == null) {
            return null;
        }
        final FunctionItemView item = ItemTexts.sectionFunction(this.load.load(), function.file(), path);
        final String head = item == null ? "" : head(document.text(), item.syntax().range());
        final CheckType type = this.load.load().evaluator().get(XiniScriptQueries.KEY_FACTS,
                new KeyDefinition(new FileKey(this.load.load().key(), function.file()), path)).type();
        return DocPage.of(DocPage.Kind.FUNCTION, this.holder(function.file(), path).place(),
                DocSignature.of(!head.isEmpty() ? head
                        : "fn " + path.last() + (type.hasError() ? "" : type.name().replaceFirst("^fn", "")),
                        this.types(function.file())),
                List.of(), this.foot(function.file(), function.span()));
    }

    /**
     * Describes a function, method, type or constant of a script by its text.
     *
     * @param kind what is declared
     * @param text the declaration, without its body
     * @param owner the name of the type that holds it, or {@code null}
     * @param file the declaring file
     * @param name the span of the declared name
     * @return the page
     */
    @NotNull
    DocPage item(@NotNull final DocPage.Kind kind, @NotNull final String text, @Nullable final String owner,
                 @NotNull final ResourceId file, @NotNull final Span name) {
        return DocPage.of(kind, this.owner(file, owner, name), DocSignature.of(text, this.types(file)),
                List.of(), this.foot(file, name));
    }

    /**
     * Describes a name of a file by the texts around it.
     *
     * @param kind what is declared
     * @param name the name
     * @param colour the colour of the name
     * @param after the text behind the name
     * @param owner the name of the type that holds it, or {@code null}
     * @param file the declaring file
     * @param span the span of the declared name
     * @return the page
     */
    @NotNull
    DocPage member(@NotNull final DocPage.Kind kind, @NotNull final String name, @NotNull final HighlightKind colour,
                   @NotNull final String after, @Nullable final String owner, @NotNull final ResourceId file,
                   @NotNull final Span span) {
        return DocPage.of(kind, this.owner(file, owner, span),
                DocSignature.of("", name, colour, after, this.types(file)), List.of(), this.foot(file, span));
    }

    /**
     * Describes a check or a symbol by its word and its name.
     *
     * @param kind what is declared
     * @param word the word in front of the name, with a blank behind it
     * @param name the name
     * @param file the declaring file
     * @param span the span of the declared name
     * @return the page
     */
    @NotNull
    DocPage worded(@NotNull final DocPage.Kind kind, @NotNull final String word, @NotNull final String name,
                   @NotNull final ResourceId file, @NotNull final Span span) {
        return DocPage.of(kind, kind == DocPage.Kind.CHECK ? this.holder(file, span) : null, DocSignature.of(word, name,
                kind == DocPage.Kind.CHECK ? HighlightKind.FUNCTION : HighlightKind.VARIABLE, "",
                DocSignature.NO_PLACES), List.of(), this.foot(file, span));
    }

    /**
     * Describes a parameter or a local variable.
     *
     * @param local the site of the name
     * @return the page
     */
    @NotNull
    DocPage local(@NotNull final Site.LocalName local) {
        final String name = this.load.written(local);
        final String type = local.type() == null ? "" : WrittenTypes.at(": " + local.type(),
                this.load.text(local.file()), local.binding() + name.length());
        return DocPage.of(local.parameter() ? DocPage.Kind.PARAMETER : DocPage.Kind.VARIABLE, null,
                DocSignature.of("", name,
                        local.parameter() ? HighlightKind.PARAMETER : HighlightKind.VARIABLE,
                        type, this.types(local.file())), List.of(), null);
    }

    /**
     * Describes a module.
     *
     * @param name the name of the module
     * @param file the file of the module, or {@code null} when none is loaded for it
     * @return the page
     */
    @NotNull
    DocPage module(@NotNull final String name, @Nullable final ResourceId file) {
        return DocPage.of(DocPage.Kind.MODULE, null, DocSignature.of("#module ", name, XiniSemanticTokens.MODULE, "",
                DocSignature.NO_PLACES), List.of(), file == null ? null : this.file(file));
    }

    /**
     * Describes an included file.
     *
     * @param edge the include
     * @return the page
     */
    @NotNull
    DocPage include(@NotNull final IncludeEdgeInfo edge) {
        final ResourceId target = edge.isLoaded() ? edge.target() : null;
        final DocPage page = DocPage.of(DocPage.Kind.INCLUDE, null, DocSignature.of(
                edge.isOptional() ? "#include? \"" : "#include \"", edge.written(), HighlightKind.STRING, "\"",
                DocSignature.NO_PLACES), List.of(), target == null ? null : this.file(target));
        if (target != null) {
            return page;
        }
        final IncludeEdgeInfo.Failure failure = edge.failure();
        return note(page, edge.outcome() == IncludeEdgeInfo.Outcome.SKIPPED
                ? "Skipped, because the optional file does not exist."
                : failure == null ? "Not loaded."
                : HoverText.sentence(failure.name().toLowerCase(Locale.ROOT).replace('_', ' ')));
    }

    /**
     * Writes a declaration without its body.
     *
     * <p>A constant keeps a short value, and a struct or an enum a short body without comments.
     *
     * @param text the text of the file
     * @param range the range of the declaration
     * @return the declaration, empty when the range does not fit the text
     */
    @NotNull
    static String head(@NotNull final String text, @NotNull final TextRange range) {
        if (range.end() > text.length()) {
            return "";
        }
        final String written = LibraryDoc.head(text, range);
        final String declared = written.replaceFirst("^(?:pub\\s+)?(?:extern\\s+)?", "");
        final boolean data = declared.startsWith("enum ") || declared.startsWith("struct ");
        if (declared.lines().count() <= MAX_LINES && !declared.contains("//")
                && (data || declared.startsWith("const ") || declared.startsWith("type "))) {
            return written;
        }
        final int body = written.indexOf('{');
        return !data ? SourceLibrary.signature(written)
                : body < 0 ? written : written.substring(0, body).stripTrailing();
    }

    /**
     * Finds the declarations of types, for the names in a declaration.
     *
     * @param file the file whose types come first
     * @return finds the place of a type by its name, {@code null} for an unknown one
     */
    @NotNull
    private Function<String, FileRange> types(@NotNull final ResourceId file) {
        return name -> {
            final BuiltinDeclaration builtIn = BuiltinSignatures.standard().typeDeclaration(name);
            if (builtIn != null) {
                return place(this.load.context(), builtIn);
            }
            final FileRange own = this.type(file, name);
            if (own != null) {
                return own;
            }
            for (final XiniDocument other : this.load.load().graph().documents()) {
                this.load.cancellation().checkCancelled();
                final ResourceId resource = other.unit().resource();
                final FileRange found = resource == null || resource.equals(file) ? null : this.type(resource, name);
                if (found != null) {
                    return found;
                }
            }
            return null;
        };
    }

    /**
     * Locates a declaration of the library.
     *
     * @param context the context of the request
     * @param declaration the declaration
     * @return the place of its name, or {@code null} when the host has no equal text
     */
    @Nullable
    static FileRange place(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration) {
        final NavigationTarget target = NavigationLoad.library(context, declaration);
        return target == null ? null : target.focus();
    }

    /**
     * Finds a type that a file declares.
     *
     * @param file the file
     * @param name the name of the type
     * @return the place of its name, or {@code null}
     */
    @Nullable
    private FileRange type(@NotNull final ResourceId file, @NotNull final String name) {
        final FileKey key = new FileKey(this.load.load().key(), file);
        final QuantityDeclaration quantity =
                this.load.load().evaluator().get(XiniModelQueries.QUANTITY_TYPES, key).find(name);
        if (quantity != null) {
            return this.load.name(quantity.resource(), quantity.nameSpan());
        }
        for (final ScriptItems.Declaration item : this.load.load().evaluator().get(XiniScriptQueries.SCRIPT_ITEMS,
                key).declarations()) {
            if (TYPES.contains(item.symbol().kind()) && name.equals(item.symbol().name().text())) {
                return this.load.name(file, item.nameSpan());
            }
        }
        return null;
    }

    /**
     * Returns the section that holds a key or a function, and the name of the key inside it.
     *
     * @param file the declaring file
     * @param path the path of the key
     * @return the innermost section of the file above the path, or the module of the file for a key outside of sections
     */
    @NotNull
    private Holder holder(@NotNull final ResourceId file, @NotNull final XiniPath path) {
        final DocPage.Place place = this.module(file);
        for (XiniPath parent = path.parent(); parent != null && !parent.isRoot(); parent = parent.parent()) {
            for (final SectionDeclaration section : this.load.sections(parent)) {
                if (section.resource().equals(file)) {
                    return new Holder(inside(place, "[" + parent + "]", this.load.name(file, section.pathSpan())),
                            path.relativeTo(parent).toString());
                }
            }
        }
        return new Holder(place, path.toString());
    }

    /**
     * Returns what holds an item of a file. The file itself stands at the foot, so it is never the answer.
     *
     * @param file the file
     * @param name the span of the name of the item
     * @return its module, or the script block around the item, or {@code null} when there is neither
     */
    @Nullable
    private DocPage.Place holder(@NotNull final ResourceId file, @NotNull final Span name) {
        final DocPage.Place module = this.module(file);
        final FileRange script = module == null ? this.load.script(file, name) : null;
        return script == null ? module : new DocPage.Place("script", script);
    }

    /**
     * Returns the module of a file.
     *
     * @param file the file
     * @return the module, or {@code null} when the file has no name
     */
    @Nullable
    private DocPage.Place module(@NotNull final ResourceId file) {
        final String module = this.load.moduleName(file);
        return module == null ? null : new DocPage.Place(module, this.load.module(file));
    }

    /**
     * Adds a name to the place that holds it.
     *
     * @param outer the place, or {@code null} when there is none
     * @param name the name
     * @param target where the name leads, or {@code null}
     * @return the inner place
     */
    @NotNull
    private static DocPage.Place inside(@Nullable final DocPage.Place outer, @NotNull final String name,
                                        @Nullable final FileRange target) {
        return outer == null ? new DocPage.Place(name, target) : outer.with(name, target);
    }

    /**
     * Returns what holds a member of a type.
     *
     * @param file the declaring file
     * @param owner the name of the type, or {@code null} for an item of the file
     * @param name the span of the declared name
     * @return the place, or {@code null} when only the file holds the item
     */
    @Nullable
    private DocPage.Place owner(@NotNull final ResourceId file, @Nullable final String owner,
                                @NotNull final Span name) {
        return owner == null ? this.holder(file, name)
                : inside(this.module(file), owner, this.type(file, owner.contains("::")
                        ? owner.substring(0, owner.indexOf("::")) : owner));
    }

    /**
     * Returns a file as a place.
     *
     * @param file the file
     * @return the place
     */
    @NotNull
    private DocPage.Place file(@NotNull final ResourceId file) {
        return new DocPage.Place(HoverText.shown(file), this.load.start(file));
    }

    /**
     * Returns the file and line of a declaration. A declaration of a module of the standard library is named by the
     * part that holds it and by its line in that part, not in the text that the parts are joined to.
     *
     * @param file the file
     * @param name the span of the declared name
     * @return the place, or {@code null} when the file is not loaded
     */
    @Nullable
    private DocPage.Place foot(@NotNull final ResourceId file, @NotNull final Span name) {
        final Integer line = this.load.line(file, name);
        if (line == null) {
            return null;
        }
        final String module = LibraryModules.moduleOf(file);
        final LibraryModules.PartPlace place = module == null ? null : LibraryModules.locate(module, name.start());
        final String shown = place == null
                ? HoverText.shown(file) + ", line " + line
                : HoverText.shown(place.part().resource()) + ", line "
                + (place.part().text().substring(0, place.offset()).chars().filter(c -> c == '\n').count() + 1);
        return new DocPage.Place(shown, this.load.name(file, name));
    }

    /**
     * Points to another occurrence of a key.
     *
     * @param file the file of the occurrence
     * @param name the span of its name
     * @param line its one-based line
     * @return the fact
     */
    @NotNull
    private DocPage.Entry occurrence(@NotNull final ResourceId file, @NotNull final Span name, final int line) {
        return new DocPage.Entry("", LibraryMarkdown.plain(HoverText.shown(file) + ", line " + line),
                this.load.name(file, name), false);
    }

    /**
     * What holds a key.
     *
     * @param place the section or file
     * @param name the name of the key inside it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Holder(@Nullable DocPage.Place place, @NotNull String name) {
    }
}
