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

package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.LibraryAttributeView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.unit.UnitDeclarationView;
import de.splatgames.aether.xini.syntax.view.unit.UnitEntryView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeParamListView.TypeParam;
import de.splatgames.aether.xini.syntax.view.script.declaration.VariantView;
import de.splatgames.aether.xini.syntax.view.script.declaration.WhereClauseView;
import de.splatgames.aether.xini.syntax.view.script.type.FunctionTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.NamedTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TupleTypeView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the declarations of library parts and writes each as a row of the signature table.
 *
 * <p>The parts are text of this repository, so everything that has no row is a mistake of their author. It ends in an
 * {@link AssertionError} with the part and the offset, never in a declaration that is left out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LibraryDeclarations {

    /**
     * Modules whose declarations have their bodies in Java. They are always loaded, and their rows form the signature
     * table; every other module is written in XINI and reached by an include.
     */
    public static final Set<String> INTRINSIC_MODULES = Set.of("prelude", "clock", "env", "random");

    /**
     * Module whose names need no path.
     */
    private static final String PRELUDE = "prelude";

    /**
     * Receiver key of what every quantity type has.
     */
    private static final String QUANTITY = "quantity";
    /**
     * Attribute of an enum to which later versions add variants.
     */
    private static final String NON_EXHAUSTIVE = "non_exhaustive";

    /**
     * Bounds that stand for a group of types in front of a member.
     */
    private static final Set<String> GROUPS = Set.of("integer", "float", "numeric", "displayable", QUANTITY);

    /**
     * Versions that a declaration can name.
     */
    private static final Pattern VERSION = Pattern.compile("([1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})");

    /**
     * Part being read.
     */
    @NotNull private final LibraryPart part;

    /**
     * Declarations of all parts so far.
     */
    @NotNull private final List<Declared> result;

    /**
     * Starts a part.
     *
     * @param part part to read
     * @param result list that takes the declarations
     */
    private LibraryDeclarations(@NotNull final LibraryPart part, @NotNull final List<Declared> result) {
        this.part = part;
        this.result = result;
    }

    /**
     * Reads every declaration.
     *
     * @param parts parts to read
     * @return the declarations, in the order of the parts and of the text
     * @throws NullPointerException if {@code parts} is {@code null}
     * @throws AssertionError if a part has a diagnostic or a form without a row
     */
    @NotNull
    public static @Unmodifiable List<Declared> read(@NotNull final List<LibraryPart> parts) {
        Objects.requireNonNull(parts, "parts");
        final List<Declared> result = new ArrayList<>();
        for (final LibraryPart part : parts) {
            new LibraryDeclarations(part, result).file();
        }
        return List.copyOf(result);
    }

    /**
     * Reads the whole part, which may hold only a header.
     */
    private void file() {
        final XiniParse parse = XiniLanguage.library().parse(
                SourceUnit.standalone(SourceText.of(this.part.resource().canonical(), this.part.text())));
        if (!parse.diagnostics().isEmpty()) {
            final Diagnostic first = parse.diagnostics().get(0);
            throw this.refused(first.anchorSpan().start(), "the parser reports " + first.code().id());
        }
        final FileView file = new FileView(parse.tree().root());
        for (final SectionView section : file.sections()) {
            throw this.refused(section.syntax(), "a library file has no sections");
        }
        final SectionView root = file.rootSection();
        if (root == null) {
            return;
        }
        for (final SyntaxNode child : root.syntax().children()) {
            if (UnitDeclarationView.TYPE.accepts(child.kind()) && !this.intrinsicModule()) {
                this.quantity(new UnitDeclarationView(child));
                continue;
            }
            if (!ScriptBlockView.TYPE.accepts(child.kind())) {
                throw this.refused(child, "a library file holds only script blocks, and unit declarations outside the "
                        + "intrinsic modules");
            }
            final ItemBlockBodyView body = ItemBlockBodyView.find(new ScriptBlockView(child));
            if (body != null) {
                body.items().forEach(this::item);
            }
        }
    }

    /**
     * Reads one item of a script block.
     *
     * @param item the item
     */
    private void item(@NotNull final ScriptItemView item) {
        switch (item) {
            case final FnDeclView function -> this.function(function);
            case final TypeAliasDeclView type -> this.type(type);
            case final EnumDeclView type -> this.enumeration(type);
            case final ImplDeclView members -> this.members(members);
            default -> throw this.refused(item.syntax(), "this declaration has no row form");
        }
    }

    /**
     * Reads a free function.
     *
     * @param function the declaration
     */
    private void function(@NotNull final FnDeclView function) {
        final boolean intrinsic = function.libraryAttributes().stream().map(LibraryAttributeView::nameToken)
                .anyMatch(token -> token != null && "intrinsic".equals(token.text()));
        if (intrinsic || this.intrinsicModule()) {
            this.requireNoBody(function);
        } else if (function.block() == null && function.expression() == null) {
            throw this.refused(function.syntax(), "a function of a module that is written in XINI has a body");
        }
        final SyntaxToken name = this.name(function.nameToken(), function.syntax());
        final ParamListView parameters = function.parameters();
        if (parameters != null && parameters.selfToken() != null) {
            throw this.refused(function.syntax(), "only a method has `self`");
        }
        final String id = this.part.module() + (PRELUDE.equals(this.part.module()) ? "." : "::") + name.text();
        this.add(id, Kind.FUNCTION, id + this.signature(function), function.syntax(), name,
                this.minor(function.libraryAttributes(), List.of()), function.libraryAttributes());
    }

    /**
     * Reads a type or an alias.
     *
     * @param type the declaration
     */
    private void type(@NotNull final TypeAliasDeclView type) {
        final SyntaxToken name = this.name(type.nameToken(), type.syntax());
        final int minor = this.minor(type.libraryAttributes(), List.of());
        final TypeView target = type.target();
        if (target == null) {
            this.add(name.text(), Kind.TYPE, name.text(), type.syntax(), name, minor, type.libraryAttributes());
            return;
        }
        if (type.typeParameters() != null || !(target instanceof final NamedTypeView named)
                || !named.arguments().isEmpty() || named.optionalMarks() != 0) {
            throw this.refused(type.syntax(), "an alias names one type");
        }
        this.add(name.text(), Kind.ALIAS, name.text() + " = " + this.render(named), type.syntax(), name, minor,
                type.libraryAttributes());
    }

    /**
     * Reads a quantity type and its units.
     *
     * <p>The type has the version of its module; a unit has the version of its type.
     *
     * @param type the declaration
     */
    private void quantity(@NotNull final UnitDeclarationView type) {
        final SyntaxToken name = this.name(type.nameToken(), type.syntax());
        if (!type.isWellFormed() || !type.isPublic()) {
            throw this.refused(type.syntax(), "a quantity type of the library is public and well formed");
        }
        this.add(name.text(), Kind.QUANTITY, name.text(), type.syntax(), name, 0, List.of());
        for (final UnitEntryView entry : type.entries()) {
            final SyntaxToken unit = this.name(entry.nameToken(), entry.syntax());
            final String id = name.text() + '.' + unit.text();
            this.add(id, Kind.UNIT, id + " = " + entry.factor(), entry.syntax(), unit, 0, List.of());
        }
    }

    /**
     * Tells whether the part being read belongs to a module whose declarations have their bodies in Java.
     *
     * @return whether the module is intrinsic
     */
    private boolean intrinsicModule() {
        return INTRINSIC_MODULES.contains(this.part.module());
    }

    /**
     * Reads an enum and its variants.
     *
     * @param type the declaration
     */
    private void enumeration(@NotNull final EnumDeclView type) {
        final SyntaxToken name = this.name(type.nameToken(), type.syntax());
        final List<LibraryAttributeView> attributes = type.libraryAttributes();
        final int minor = this.minor(attributes, List.of());
        this.add(name.text(), Kind.ENUM, name.text(), type.syntax(), name, minor, attributes);
        for (final VariantView variant : type.variants()) {
            final SyntaxToken variantName = this.name(variant.nameToken(), variant.syntax());
            final String id = name.text() + '.' + variantName.text();
            this.add(id, Kind.VARIANT, id, type.syntax(), variantName, minor, attributes);
        }
    }

    /**
     * Reads the members of a type or of a group of types in text order.
     *
     * @param members the declaration
     */
    private void members(@NotNull final ImplDeclView members) {
        final String receiver = this.receiver(members);
        final boolean quantity = QUANTITY.equals(receiver);
        final List<ScriptItemView> items = new ArrayList<>(members.constants());
        items.addAll(members.methods());
        items.sort(Comparator.comparingInt(item -> item.syntax().range().start()));
        for (final ScriptItemView item : items) {
            if (item instanceof final ConstDeclView constant) {
                final SyntaxToken name = this.name(constant.nameToken(), constant.syntax());
                if (constant.value() != null) {
                    throw this.refused(constant.syntax(), "a built-in has no body or value");
                }
                final String id = receiver + '.' + name.text();
                this.add(id, Kind.CONSTANT, quantity ? id : receiver + ": const " + name.text() + ": "
                                + this.render(constant.type(), constant.syntax()), constant.syntax(), name,
                        this.minor(constant.libraryAttributes(), members.libraryAttributes()),
                        constant.libraryAttributes());
            } else if (item instanceof final FnDeclView method) {
                this.requireNoBody(method);
                final SyntaxToken name = this.name(method.nameToken(), method.syntax());
                final ParamListView parameters = method.parameters();
                if (parameters == null || parameters.selfToken() == null) {
                    throw this.refused(method.syntax(), "only a method has `self`, and every method has it");
                }
                final String id = receiver + '.' + name.text();
                this.add(id, Kind.METHOD, quantity ? id : (parameters.isMutSelf() ? "mut " : "") + id
                                + this.signature(method), method.syntax(), name,
                        this.minor(method.libraryAttributes(), members.libraryAttributes()),
                        method.libraryAttributes());
            }
        }
    }

    /**
     * Finds the key that stands for the receiver in an id.
     *
     * @param members the declaration
     * @return the name of the type, the bound of a group of types, or {@code Option}
     */
    @NotNull
    private String receiver(@NotNull final ImplDeclView members) {
        final List<TypeParam> declared = parameters(members.typeParameters());
        if (members.receiver() instanceof final NamedTypeView type && type.nameToken() != null
                && type.qualifier().isEmpty()) {
            final String name = type.nameToken().text();
            final List<String> arguments = type.arguments().stream()
                    .map(argument -> this.render(argument, members.syntax())).toList();
            if (declared.size() == 1 && declared.getFirst().name().equals(name) && arguments.isEmpty()) {
                final String bound = declared.getFirst().bound();
                if (bound == null && type.optionalMarks() == 1) {
                    return "Option";
                }
                if (bound != null && GROUPS.contains(bound) && type.optionalMarks() == 0) {
                    return bound;
                }
            } else if (type.optionalMarks() == 0 && arguments.equals(declared.stream().map(TypeParam::name).toList())
                    && declared.stream().allMatch(parameter -> parameter.bound() == null)) {
                return name;
            }
        }
        throw this.refused(members.syntax(), "this receiver has no row form");
    }

    /**
     * Rejects a function that is implemented in the library itself.
     *
     * @param function the declaration
     */
    private void requireNoBody(@NotNull final FnDeclView function) {
        if (function.block() != null || function.expression() != null) {
            throw this.refused(function.syntax(), "a built-in has no body or value");
        }
    }

    /**
     * Writes everything behind the name of a function or method.
     *
     * @param function the declaration
     * @return the type parameters, the parameters without {@code self}, the result and the bound
     */
    @NotNull
    private String signature(@NotNull final FnDeclView function) {
        final StringBuilder text = new StringBuilder();
        final List<TypeParam> declared = parameters(function.typeParameters());
        if (!declared.isEmpty()) {
            text.append(declared.stream()
                    .map(parameter -> parameter.name() + (parameter.bound() == null ? "" : ": " + parameter.bound()))
                    .collect(Collectors.joining(", ", "<", ">")));
        }
        final List<String> parameters = new ArrayList<>();
        if (function.parameters() != null) {
            for (final ParamView parameter : function.parameters().parameters()) {
                parameters.add(this.name(parameter.nameToken(), parameter.syntax()).text() + ": "
                        + this.render(parameter.type(), parameter.syntax()));
            }
        }
        text.append('(').append(String.join(", ", parameters)).append(") -> ")
                .append(function.returnType() == null ? "()" : this.render(function.returnType()));
        final WhereClauseView where = function.whereClause();
        if (where != null) {
            text.append(" where ").append(where.name()).append(": ").append(where.bound());
        }
        return text.toString();
    }

    /**
     * Writes a type that must be there.
     *
     * @param type the type, or {@code null}
     * @param owner declaration that needs it
     * @return the written form
     */
    @NotNull
    private String render(@Nullable final TypeView type, @NotNull final SyntaxNode owner) {
        if (type == null) {
            throw this.refused(owner, "a type is missing");
        }
        return this.render(type);
    }

    /**
     * Writes a type in the form of a row.
     *
     * <p>The mark behind {@code fn(T) -> U?} belongs to the result in a row and in a declaration, so it needs no
     * brackets. Behind a function without a result it has no row form.
     *
     * @param type the type
     * @return the written form
     */
    @NotNull
    private String render(@NotNull final TypeView type) {
        final String text;
        final int marks;
        switch (type) {
            case final NamedTypeView named when named.nameToken() != null && named.qualifier().isEmpty() -> {
                marks = named.optionalMarks();
                text = named.nameToken().text() + (named.arguments().isEmpty() ? ""
                        : named.arguments().stream().map(this::render).collect(Collectors.joining(", ", "<", ">")));
            }
            case final TupleTypeView tuple when tuple.elements().size() != 1 -> {
                marks = tuple.optionalMarks();
                text = tuple.elements().stream().map(this::render).collect(Collectors.joining(", ", "(", ")"));
            }
            case final FunctionTypeView function
                    when function.returnType() != null || function.optionalMarks() == 0 -> {
                marks = function.optionalMarks();
                text = function.parameters().stream().map(this::render).collect(Collectors.joining(", ", "(", ")"))
                        + " -> " + (function.returnType() == null ? "()" : this.render(function.returnType()));
            }
            default -> throw this.refused(type.syntax(), '`' + type.syntax().text().strip() + "` has no row form");
        }
        return text + "?".repeat(marks);
    }

    /**
     * Adds one declaration.
     *
     * @param id the id
     * @param kind the kind
     * @param row the row
     * @param syntax declaration that the range covers
     * @param name name token
     * @param minor minor version
     * @param attributes attributes of the declaration
     */
    private void add(@NotNull final String id, @NotNull final Kind kind, @NotNull final String row,
                     @NotNull final SyntaxNode syntax, @NotNull final SyntaxToken name, final int minor,
                     @NotNull final List<LibraryAttributeView> attributes) {
        final int end = syntax.range().end();
        final char last = this.part.text().charAt(end - 1);
        if (kind != Kind.UNIT && last != ';' && last != '}') {
            throw this.refused(syntax, "a declaration ends in `;` or `}`");
        }
        final boolean intrinsic = attributes.stream().map(LibraryAttributeView::nameToken)
                .anyMatch(token -> token != null && "intrinsic".equals(token.text()));
        final boolean nonExhaustive = attributes.stream().map(LibraryAttributeView::nameToken)
                .anyMatch(token -> token != null && NON_EXHAUSTIVE.equals(token.text()));
        if (nonExhaustive && kind != Kind.ENUM && kind != Kind.VARIANT) {
            throw this.refused(syntax, "only an enum can be `" + NON_EXHAUSTIVE + "`");
        }
        this.result.add(new Declared(id, kind, this.part, row, minor, intrinsic,
                nonExhaustive && kind == Kind.ENUM, TextRange.of(this.start(syntax.range().start()), end),
                name.range()));
    }

    /**
     * Finds the first doc or attribute line of a declaration.
     *
     * <p>Docs are trivia and belong to no node, so the lines of the text are read upwards.
     *
     * @param declaration offset at which the declaration begins
     * @return offset of the first character that is no blank in the topmost line
     */
    private int start(final int declaration) {
        final String text = this.part.text();
        int result = declaration;
        int line = text.lastIndexOf('\n', declaration - 1) + 1;
        if (!text.substring(line, declaration).isBlank()) {
            return declaration;
        }
        while (line > 0) {
            final int previous = text.lastIndexOf('\n', line - 2) + 1;
            final String content = text.substring(previous, line).stripLeading();
            final String trimmed = content.stripTrailing();
            final boolean doc = content.startsWith("///") && !content.startsWith("////");
            if (!doc && !(content.startsWith("#[") && trimmed.endsWith("]"))) {
                break;
            }
            result = line - content.length();
            line = previous;
        }
        return result;
    }

    /**
     * Finds the minor version that introduced a declaration.
     *
     * @param own attributes of the declaration
     * @param outer attributes of the declaration around it
     * @return the version of the nearest {@code stable}, or 0
     */
    private int minor(@NotNull final List<LibraryAttributeView> own,
                      @NotNull final List<LibraryAttributeView> outer) {
        for (final List<LibraryAttributeView> attributes : List.of(own, outer)) {
            for (final LibraryAttributeView attribute : attributes) {
                if (attribute.nameToken() != null && "stable".equals(attribute.nameToken().text())) {
                    final String version = attribute.argument("version");
                    final Matcher matcher = VERSION.matcher(version == null ? "" : version);
                    if (!matcher.matches()) {
                        throw this.refused(attribute.syntax(), "`stable` needs a version `major.minor`");
                    }
                    return (Integer.parseInt(matcher.group(1)) - 1) * LibraryTexts.MINORS_PER_MAJOR
                            + Integer.parseInt(matcher.group(2));
                }
            }
        }
        return 0;
    }

    /**
     * Returns the declared type parameters.
     *
     * @param list the list, or {@code null}
     * @return the parameters, none without a list
     */
    @NotNull
    private static List<TypeParam> parameters(@Nullable final TypeParamListView list) {
        return list == null ? List.of() : list.parameters();
    }

    /**
     * Requires a name.
     *
     * @param token the name token, or {@code null}
     * @param owner what it names
     * @return the token
     */
    @NotNull
    private SyntaxToken name(@Nullable final SyntaxToken token, @NotNull final SyntaxNode owner) {
        if (token == null) {
            throw this.refused(owner, "a name is missing");
        }
        return token;
    }

    /**
     * Describes a form that has no row.
     *
     * @param syntax where it stands
     * @param reason what is wrong
     * @return the error to throw
     */
    @NotNull
    private AssertionError refused(@NotNull final SyntaxNode syntax, @NotNull final String reason) {
        return this.refused(syntax.range().start(), reason);
    }

    /**
     * Describes a mistake in the part.
     *
     * @param offset where it stands
     * @param reason what is wrong
     * @return the error to throw
     */
    @NotNull
    private AssertionError refused(final int offset, @NotNull final String reason) {
        return new AssertionError(this.part.resource().canonical() + " at " + offset + ": " + reason);
    }

    /**
     * Tells what a declaration introduces.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Kind {
        /**
         * A free function of the prelude, of a capability or of a module that is written in XINI.
         */
        FUNCTION,
        /**
         * A method.
         */
        METHOD,
        /**
         * A constant of a type.
         */
        CONSTANT,
        /**
         * A type of its own.
         */
        TYPE,
        /**
         * A second name of a type.
         */
        ALIAS,
        /**
         * An enum.
         */
        ENUM,
        /**
         * A variant of an enum.
         */
        VARIANT,
        /**
         * A quantity type, declared with {@code unit} at the top of a part.
         */
        QUANTITY,
        /**
         * A unit of a quantity type, such as {@code Length.km}.
         */
        UNIT
    }

    /**
     * Holds one declaration.
     *
     * @param id name that no other declaration has, such as {@code List.push}, {@code prelude.min} or
     *        {@code clock::now}
     * @param kind what is declared
     * @param part part that holds the declaration
     * @param row the declaration as a row of the signature table; a member of every quantity type has only its id
     * @param minor minor version of the language that introduced it
     * @param intrinsic whether the declaration itself is marked {@code intrinsic}
     * @param nonExhaustive whether the declaration is an enum marked {@code non_exhaustive}, to which later versions
     *        add variants
     * @param range range from the first doc or attribute line to the closing mark; for a variant that of its enum
     * @param name range of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Declared(@NotNull String id, @NotNull Kind kind, @NotNull LibraryPart part, @NotNull String row,
                           int minor, boolean intrinsic, boolean nonExhaustive, @NotNull TextRange range,
                           @NotNull TextRange name) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if a reference is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Declared {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(row, "row");
            Objects.requireNonNull(range, "range");
            Objects.requireNonNull(name, "name");
        }
    }
}
