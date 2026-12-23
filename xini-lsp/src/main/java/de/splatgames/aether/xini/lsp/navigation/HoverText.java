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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Builds the plaintext of a hover.
 *
 * <p>Lines are separated by a line feed and omitted when empty. A secret declaration, and a value in an opaque range,
 * shows {@link XiniValue#MASK} in place of its value and never its classified type, so no response text holds any part
 * of a secret value. The whole text is capped at {@link #MAX_HOVER} characters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HoverText {

    /**
     * Largest number of characters of a hover text before the ellipsis.
     */
    static final int MAX_HOVER = 4_096;

    /**
     * Largest number of overridden occurrences a key hover lists.
     */
    static final int MAX_OVERRIDES = 8;

    /**
     * Largest number of units a quantity-type hover lists.
     */
    static final int MAX_UNITS = 16;

    /**
     * Value line of a key whose value a script computes.
     */
    static final String SCRIPT_VALUE = "value: computed by a script, not evaluated in the editor";

    /**
     * Prevents instances of the static helper.
     *
     * @throws AssertionError always
     */
    private HoverText() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the hover of a key declaration.
     *
     * @param declaration the declaration under the caret
     * @param text the text of the declaration's file
     * @param level the language level of the file
     * @param secrets masked ranges of the file
     * @param lower the occurrences the declaration overrides, nearest first
     * @param quantity the quantity type the key is declared with, or {@code null}
     * @param secretFacts whether the key's checked facts say it is secret, whatever this declaration says
     * @return the capped hover text
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String key(@NotNull final Declaration declaration, @NotNull final String text,
                      @NotNull final XiniLevel level, @NotNull final SecretView secrets,
                      @NotNull final List<Declaration> lower, @Nullable final XiniType quantity,
                      final boolean secretFacts) {
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(lower, "lower");
        final StringBuilder result = new StringBuilder("key ").append(declaration.path());
        final Span written = declaration.typeSpan();
        final String type = written != null && secrets.opaque(written.start(), written.end()) ? null
                : type(declaration, text, level);
        if (type != null) {
            result.append(": ").append(type);
        }
        line(result, valueLine(declaration, text, secrets, quantity, secretFacts));
        line(result, modifiers(declaration.effectiveModifiers()));
        line(result, "defined in " + shown(declaration.resource()) + ", line " + declaration.line());
        int listed = 0;
        for (final Declaration overridden : lower) {
            if (listed++ == MAX_OVERRIDES) {
                break;
            }
            line(result, "overrides " + shown(overridden.resource()) + ", line " + overridden.line());
        }
        return cap(result);
    }

    /**
     * Builds the value line of a key declaration.
     *
     * @param declaration the declaration
     * @param text the text of the declaration's file
     * @param secrets masked ranges of the file
     * @param quantity the quantity type the key is declared with, or {@code null}; a value that is a literal of it
     *                 shows its count in base units after the spelling
     * @return the value line, or the empty string when the declaration has no written value
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String valueLine(@NotNull final Declaration declaration, @NotNull final String text,
                            @NotNull final SecretView secrets, @Nullable final XiniType quantity) {
        return valueLine(declaration, text, secrets, quantity, false);
    }

    /**
     * Builds the value line of a key declaration.
     *
     * @param declaration the declaration
     * @param text the text of the declaration's file
     * @param secrets masked ranges of the file
     * @param quantity the quantity type the key is declared with, or {@code null}; a value that is a literal of it
     *                 shows its count in base units after the spelling
     * @param secretFacts whether the key's checked facts say it is secret, whatever the declaration says
     * @return the value line, or the empty string when the declaration has no written value
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String valueLine(@NotNull final Declaration declaration, @NotNull final String text,
                            @NotNull final SecretView secrets, @Nullable final XiniType quantity,
                            final boolean secretFacts) {
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(secrets, "secrets");
        final XiniValue value = declaration.value();
        if (secretFacts || declaration.isSecret() || value instanceof XiniValue.Secret) {
            return "value: " + XiniValue.MASK;
        }
        final Span span = declaration.valueSpan();
        if (span == null || span.end() > text.length()) {
            return "";
        }
        if (secrets.valueOpaque(span.start(), span.end())) {
            return "value: " + XiniValue.MASK;
        }
        if (value instanceof XiniValue.Script) {
            return SCRIPT_VALUE;
        }
        final String written = text.substring(span.start(), span.end());
        final String base = quantity == null ? null : baseUnit(quantity);
        if (base != null) {
            final UnitLiterals.Evaluation evaluation = UnitLiterals.of(quantity).evaluate(written);
            if (evaluation.outcome() == UnitLiterals.Outcome.VALUE && evaluation.count() != null) {
                return "value: " + written + " = " + evaluation.count() + " " + base;
            }
        }
        return "value: " + written;
    }

    /**
     * Builds the hover of a quantity type: its base type, its units with their factors in base units, and its place.
     *
     * @param declaration the declaration of the type
     * @param line the one-based line of the type's name
     * @return the capped hover text
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @NotNull
    static String quantity(@NotNull final QuantityDeclaration declaration, final int line) {
        Objects.requireNonNull(declaration, "declaration");
        final StringBuilder result = new StringBuilder("unit ").append(declaration.name());
        if (declaration.baseType() != null) {
            result.append(": ").append(declaration.baseType().name());
        }
        final String base = baseUnit(declaration);
        final StringBuilder units = new StringBuilder();
        int listed = 0;
        for (final QuantityDeclaration.UnitSite unit : declaration.units()) {
            if (listed++ == MAX_UNITS) {
                units.append(", ...");
                break;
            }
            units.append(units.isEmpty() ? "units: " : ", ").append(unit.name()).append(" = ")
                    .append(factor(unit, base));
        }
        line(result, units.toString());
        line(result, "defined in " + shown(declaration.resource()) + ", line " + line);
        return cap(result);
    }

    /**
     * Builds the hover of a unit of a quantity type.
     *
     * <p>A unit in a literal that evaluates shows the type, the literal's count in base units and the literal printed
     * in the largest unit that divides it; any other unit shows its factor in base units.
     *
     * @param site the unit site
     * @return the capped hover text
     * @throws NullPointerException if {@code site} is {@code null}
     */
    @NotNull
    static String unit(@NotNull final Site.UnitName site) {
        Objects.requireNonNull(site, "site");
        final QuantityDeclaration declaration = site.declaration();
        final String base = baseUnit(declaration);
        final XiniType type = declaration.type();
        if (site.count() != null && type != null && base != null) {
            return cap("" + declaration.name() + ": " + site.count() + " " + base + " = "
                    + UnitLiterals.of(type).print(site.count()));
        }
        final StringBuilder result = new StringBuilder("unit ").append(site.unit().name()).append(" of ")
                .append(declaration.name());
        final String worth = worth(site.unit(), base);
        if (worth != null) {
            result.append(" = ").append(worth);
        }
        return cap(result);
    }

    /**
     * Builds the hover of a unit of a built-in type: the unit, and what it is worth in the next smaller unit that
     * divides it.
     *
     * @param site the unit site
     * @return the hover text
     * @throws NullPointerException if {@code site} is {@code null}
     */
    @NotNull
    static String builtInUnit(@NotNull final Site.BuiltInUnit site) {
        Objects.requireNonNull(site, "site");
        final StringBuilder result = new StringBuilder("unit ").append(site.unit()).append(" of ")
                .append(site.type().name());
        final String worth = worth(UnitLiterals.of(site.type()), site.unit());
        if (worth != null) {
            result.append(" = ").append(worth);
        }
        return cap(result);
    }

    /**
     * Says what a unit of a built-in type is worth in the next smaller unit that divides it.
     *
     * @param literals the units of the type
     * @param unit the name of the unit
     * @return the text, such as {@code 60 s}, or {@code null} for the smallest and for an unknown unit
     * @since 0.2.0
     */
    @Nullable
    static String worth(@NotNull final UnitLiterals literals, @NotNull final String unit) {
        final BigInteger factor = literals.factor(unit);
        if (factor == null) {
            return null;
        }
        for (final String smaller : literals.units()) {
            final BigInteger other = Objects.requireNonNull(literals.factor(smaller), "factor");
            if (other.compareTo(factor) < 0) {
                final BigInteger[] parts = factor.divideAndRemainder(other);
                if (parts[1].signum() == 0) {
                    return parts[0] + " " + smaller;
                }
            }
        }
        return null;
    }

    /**
     * Says what a unit of a quantity type is worth in base units.
     *
     * @param unit the unit entry
     * @param base the base unit's name, or {@code null} when the type has none
     * @return the text, such as {@code 20 t}, or {@code null} when it is not known
     * @since 0.2.0
     */
    @Nullable
    static String worth(@NotNull final QuantityDeclaration.UnitSite unit, @Nullable final String base) {
        return unit.factor() == null || base == null ? null : unit.factor() + " " + base;
    }

    /**
     * Builds the hover of a symbol where it is read.
     *
     * @param use the site
     * @param hidden whether a secret uses the value, which then does not appear
     * @param line the one-based line of the {@code #define} in force, or {@code null} without one
     * @return the hover text
     * @throws NullPointerException if {@code use} is {@code null}
     */
    @NotNull
    static String symbol(@NotNull final Site.SymbolUse use, @Nullable final String hidden,
                         @Nullable final Integer line) {
        Objects.requireNonNull(use, "use");
        final StringBuilder result = new StringBuilder("symbol ").append(use.name());
        if (hidden != null) {
            line(result, "value: hidden, " + hidden);
        } else if (use.value() != null) {
            result.append(use.type() == null ? "" : ": " + use.type()).append(" = ").append(use.value());
        }
        line(result, switch (use.state()) {
            case FILE -> "defined in " + shown(use.file()) + (line == null ? "" : ", line " + line);
            case HOST -> "set by the host";
            case BUILT_IN -> "built in";
            case UNDEFINED -> "not defined here";
            case INACTIVE -> "in a branch not taken";
        });
        return cap(result);
    }

    /**
     * Builds the hover of a word of a directive.
     *
     * @param directive the directive
     * @param mode the mode in which the scripts of the file run, shown for {@code #scripts} only
     * @return the hover text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String directive(@NotNull final Site.Directive directive, @NotNull final String mode) {
        Objects.requireNonNull(mode, "mode");
        return switch (Objects.requireNonNull(directive, "directive")) {
            case XINI -> "#xini: the version of the language this file is written in";
            case SCRIPTS -> "#scripts: what the scripts of this file ask to do\neffective mode: " + mode;
            case DEFINE -> "#define: gives a name a value that conditions and values of this file read";
            case IF -> "#if and its branches: the lines of a branch are read only when its condition holds";
            case UNDEF -> "#undef: removes a symbol, so that the lines below no longer see it";
            case INCLUDE -> "#include: reads another file at this place";
            case MODULE -> "#module: names this file, so that scripts can use what it makes public";
        };
    }

    /**
     * Builds the hover of the word {@code override}.
     *
     * @param path the path of the definition that is overridden
     * @param file the file of that definition
     * @param line the one-based line of that definition, or {@code null} when it is not known
     * @return the hover text
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String override(@NotNull final XiniPath path, @NotNull final ResourceId file,
                           @Nullable final Integer line) {
        return cap("overrides " + Objects.requireNonNull(path, "path") + " in " + shown(file)
                + (line == null ? "" : ", line " + line));
    }

    /**
     * Builds the hover of an {@code @allow} attribute.
     *
     * @param lints the names of the checks that it silences, as written
     * @return the hover text, one line for each check that exists
     * @throws NullPointerException if {@code lints} is {@code null}
     */
    @NotNull
    static String allow(@NotNull final List<String> lints) {
        final StringJoiner result = new StringJoiner("\n");
        if (lints.contains("unused")) {
            result.add("@allow(\"unused\"): silences XINI2801, which reports an unused value or variable");
        }
        if (lints.contains(PreludeNames.SHADOWED_CHECK)) {
            result.add("@allow(\"" + PreludeNames.SHADOWED_CHECK
                    + "\"): silences XINI2814, which reports a name that hides a check function");
        }
        // An unknown name can be any text, so the answer does not repeat it.
        return result.length() == 0 ? "@allow: silences nothing" : result.toString();
    }

    /**
     * Spells a unit's factor in base units.
     *
     * @param unit the unit entry
     * @param base the base unit's name, or {@code null} when the type has none
     * @return {@code 1} for a factor of one, the factor and the base unit otherwise, {@code ?} when unresolved
     */
    @NotNull
    private static String factor(@NotNull final QuantityDeclaration.UnitSite unit, @Nullable final String base) {
        if (BigInteger.ONE.equals(unit.factor())) {
            return "1";
        }
        final String worth = worth(unit, base);
        return worth == null ? "?" : worth;
    }

    /**
     * Returns the name of a declaration's base unit, the first unit whose factor is one.
     *
     * @param declaration the declaration
     * @return the base unit's name, or {@code null} when no unit has factor one
     */
    @Nullable
    static String baseUnit(@NotNull final QuantityDeclaration declaration) {
        for (final QuantityDeclaration.UnitSite unit : declaration.units()) {
            if (BigInteger.ONE.equals(unit.factor())) {
                return unit.name();
            }
        }
        return null;
    }

    /**
     * Returns the name of a quantity type's base unit.
     *
     * @param type a quantity type, optional or not
     * @return the base unit's name, or {@code null} when the type is no quantity type with a base unit
     */
    @Nullable
    private static String baseUnit(@NotNull final XiniType type) {
        final XiniType required = type.nonOptional();
        if (required.kind() != XiniValueKind.QUANTITY) {
            return null;
        }
        for (final XiniUnit unit : required.units()) {
            if (unit.isBase()) {
                return unit.name();
            }
        }
        return null;
    }

    /**
     * Builds the hover of a script item.
     *
     * @param phrase what the item is, such as {@code function}
     * @param name the item's name
     * @param signature the signature of a function, or {@code null}
     * @param file the declaring file
     * @param line the one-based line of the item's name
     * @return the capped hover text
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @NotNull
    static String item(@NotNull final String phrase, @NotNull final String name,
                       @Nullable final String signature,
                       @NotNull final ResourceId file, final int line) {
        Objects.requireNonNull(phrase, "phrase");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(file, "file");
        final StringBuilder result = new StringBuilder(phrase).append(' ').append(name);
        if (signature != null) {
            line(result, signature);
        }
        line(result, "defined in " + shown(file) + ", line " + line);
        return cap(result);
    }

    /**
     * Describes a field of a struct or of an enum variant.
     *
     * @param field the site of the field's name
     * @param owner the written name of the struct or enum
     * @param type the type of the field
     * @param documentation the documentation of the field, or {@code null} for a field without one
     * @param line the one-based line of the declaration
     * @return the hover text
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String field(@NotNull final Site.FieldName field, @NotNull final String owner, @NotNull final String type,
                        @Nullable final String documentation, final int line) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(type, "type");
        final StringBuilder result = new StringBuilder("field ").append(field.name()).append(": ").append(type);
        line(result, field.variant() == null ? "in struct " + owner : "in variant " + owner + "::" + field.variant());
        line(result, documentation == null ? "" : documentation);
        line(result, "defined in " + shown(field.owner().file()) + ", line " + line);
        return cap(result);
    }

    /**
     * Describes a variant of an enum with its payload.
     *
     * @param signature the variant as written, such as {@code Shape::Circle(float)}
     * @param enumName the written name of the enum
     * @param documentation the documentation of the variant, or {@code null} for a variant without one
     * @param file the file of the enum
     * @param line the one-based line of the variant
     * @return the hover text
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    static String variant(@NotNull final String signature, @NotNull final String enumName,
                          @Nullable final String documentation, @NotNull final ResourceId file, final int line) {
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(enumName, "enumName");
        Objects.requireNonNull(file, "file");
        final StringBuilder result = new StringBuilder("variant ").append(signature);
        line(result, documentation == null ? "" : documentation);
        line(result, "in enum " + enumName);
        line(result, "defined in " + shown(file) + ", line " + line);
        return cap(result);
    }

    /**
     * Describes a parameter or a local variable.
     *
     * @param local the site of the name
     * @param name the written name
     * @return the hover text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String local(@NotNull final Site.LocalName local, @NotNull final String name) {
        Objects.requireNonNull(local, "local");
        Objects.requireNonNull(name, "name");
        return cap((local.parameter() ? "parameter " : "local ") + name
                + (local.type() == null ? "" : ": " + local.type()));
    }

    /**
     * Describes a module that a path names.
     *
     * @param part the site of one name of the module path
     * @return the hover text
     * @throws NullPointerException if {@code part} is {@code null}
     */
    @NotNull
    static String module(@NotNull final Site.ModulePart part) {
        Objects.requireNonNull(part, "part");
        return module(part.module(), part.target());
    }

    /**
     * Describes a module.
     *
     * @param name the name of the module
     * @param file the file of the module, or {@code null} when none is loaded for it
     * @return the hover text
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static String module(@NotNull final String name, @Nullable final ResourceId file) {
        final StringBuilder result = new StringBuilder("module ").append(Objects.requireNonNull(name, "name"));
        line(result, file == null ? "" : "defined in " + shown(file));
        return cap(result);
    }

    /**
     * Builds the hover of a section header.
     *
     * @param section the section declaration under the caret
     * @return the capped hover text
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    static String section(@NotNull final SectionDeclaration section) {
        Objects.requireNonNull(section, "section");
        final StringBuilder result = new StringBuilder("section ").append(section.path());
        line(result, modifiers(section.modifiers()));
        line(result, "defined in " + shown(section.resource()) + ", line " + section.line());
        return cap(result);
    }

    /**
     * Builds the hover of an include path.
     *
     * @param edge the include edge under the caret
     * @return the capped hover text
     * @throws NullPointerException if {@code edge} is {@code null}
     */
    @NotNull
    static String include(@NotNull final IncludeEdgeInfo edge) {
        Objects.requireNonNull(edge, "edge");
        final StringBuilder result = new StringBuilder("include ");
        if (edge.target() != null && (edge.outcome() == IncludeEdgeInfo.Outcome.ENTERED
                || edge.outcome() == IncludeEdgeInfo.Outcome.CACHED)) {
            result.append(shown(edge.target()));
        } else if (edge.outcome() == IncludeEdgeInfo.Outcome.SKIPPED) {
            result.append(edge.written()).append(": skipped, the optional file does not exist");
        } else {
            final IncludeEdgeInfo.Failure failure = edge.failure();
            result.append(edge.written()).append(": ").append(failure == null
                    ? "not loaded"
                    : failure.name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
        return cap(result);
    }

    /**
     * Returns the type shown after a key path.
     *
     * @param declaration the declaration
     * @param text the text of the declaration's file
     * @param level the language level of the file
     * @return the written annotation, else the classified kind; {@code null} for a secret, a script or a missing value
     */
    @Nullable
    static String type(@NotNull final Declaration declaration, @NotNull final String text,
                       @NotNull final XiniLevel level) {
        final Span annotation = declaration.typeSpan();
        if (annotation != null && annotation.unit().equals(declaration.keySpan().unit())
                && annotation.end() <= text.length()) {
            return text.substring(annotation.start(), annotation.end());
        }
        final XiniValue value = declaration.value();
        if (declaration.isSecret() || value == null || value instanceof XiniValue.Secret
                || value instanceof XiniValue.Script) {
            return null;
        }
        return level == XiniLevel.INI ? "text" : value.type().name();
    }

    /**
     * Builds the modifiers line.
     *
     * @param modifiers the modifiers to list
     * @return the line, or the empty string without modifiers
     */
    @NotNull
    private static String modifiers(@NotNull final ModifierSet modifiers) {
        final StringBuilder result = new StringBuilder();
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (modifiers.contains(modifier)) {
                result.append(result.isEmpty() ? "modifiers: " : " ").append(modifier.keyword());
            }
        }
        return result.toString();
    }

    /**
     * Appends a line unless it is empty.
     *
     * @param result the text so far
     * @param line the line to append
     */
    private static void line(@NotNull final StringBuilder result, @NotNull final String line) {
        if (!line.isEmpty()) {
            result.append('\n').append(line);
        }
    }

    /**
     * The name of a file as hover text shows it: its last path segment, never the URI of the workspace.
     *
     * @param resource the file
     * @return the last segment of the resource's path, or its canonical form when it has none
     */
    @NotNull
    static String shown(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        final int slash = canonical.lastIndexOf('/');
        return slash >= 0 && slash < canonical.length() - 1 ? canonical.substring(slash + 1) : canonical;
    }

    /**
     * Caps a text at {@link #MAX_HOVER} characters without splitting a surrogate pair.
     *
     * @param text the full text
     * @return the text, or its prefix followed by an ellipsis
     */
    @NotNull
    private static String cap(@NotNull final CharSequence text) {
        if (text.length() <= MAX_HOVER) {
            return text.toString();
        }
        int end = MAX_HOVER;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.subSequence(0, end) + "...";
    }
}
