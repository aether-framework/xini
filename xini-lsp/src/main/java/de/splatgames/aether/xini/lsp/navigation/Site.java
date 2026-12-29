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
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

/**
 * One named place in one file that a navigation request can start from.
 *
 * <p>A site's span is the model span of the name or value token, in the source unit of the file the model read. The
 * model's entries give the key, value, section and include sites; the checked script bodies of the file give the reads
 * and the item sites; quantity declarations, type annotations and unit literals give the quantity and unit sites;
 * directives, conditions and attributes give the rest.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface Site permits Site.KeyName, Site.KeyValue, Site.SectionName, Site.IncludePath, Site.KeyRead,
        Site.SectionRead, Site.ItemUse, Site.ItemName, Site.QuantityName, Site.UnitName, Site.BuiltInUnit,
        Site.VariantName, Site.LocalName, Site.KeyWrite, Site.BuiltInType, Site.CallName, Site.ModulePart,
        Site.Wildcard, Site.BuiltInName, Site.FieldName, Site.MethodName, Site.HeaderName, Site.SymbolUse,
        Site.DirectiveWord, Site.OverrideWord, Site.AllowAttribute {

    /**
     * Returns the model span of the site's token.
     *
     * @return the span in the file's model unit
     */
    @NotNull
    Span span();

    /**
     * Returns the file that holds the site.
     *
     * @return the canonical resource of the file
     */
    @NotNull
    ResourceId file();

    /**
     * Returns the span of the name itself: the last name of a path, otherwise the whole site.
     *
     * @return the span of the name in the file of the site
     */
    @NotNull
    default Span nameSpan() {
        return this.span();
    }

    /**
     * The key path of a declaration entry.
     *
     * @param declaration the declaration whose key the site names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeyName(@NotNull Declaration declaration) implements Site {

        /**
         * Checks the declaration.
         *
         * @throws NullPointerException if {@code declaration} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyName {
            Objects.requireNonNull(declaration, "declaration");
        }

        /**
         * Returns the key span of the declaration.
         *
         * @return the key span
         */
        @NotNull
        @Override
        public Span span() {
            return this.declaration.keySpan();
        }

        /**
         * Returns the file of the declaration.
         *
         * @return the declaration's resource
         */
        @NotNull
        @Override
        public ResourceId file() {
            return this.declaration.resource();
        }
    }

    /**
     * The written value of a declaration entry.
     *
     * @param declaration the declaration whose value the site covers; its value span is never {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeyValue(@NotNull Declaration declaration) implements Site {

        /**
         * Checks the declaration.
         *
         * @throws NullPointerException if {@code declaration} or its value span is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyValue {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(declaration.valueSpan(), "valueSpan");
        }

        /**
         * Returns the value span of the declaration.
         *
         * @return the value span
         */
        @NotNull
        @Override
        public Span span() {
            return Objects.requireNonNull(this.declaration.valueSpan(), "valueSpan");
        }

        /**
         * Returns the file of the declaration.
         *
         * @return the declaration's resource
         */
        @NotNull
        @Override
        public ResourceId file() {
            return this.declaration.resource();
        }
    }

    /**
     * The path of a section header.
     *
     * @param section the section declaration whose path the site names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SectionName(@NotNull SectionDeclaration section) implements Site {

        /**
         * Checks the section.
         *
         * @throws NullPointerException if {@code section} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SectionName {
            Objects.requireNonNull(section, "section");
        }

        /**
         * Returns the path span of the section header.
         *
         * @return the path span
         */
        @NotNull
        @Override
        public Span span() {
            return this.section.pathSpan();
        }

        /**
         * Returns the file of the section header.
         *
         * @return the section's resource
         */
        @NotNull
        @Override
        public ResourceId file() {
            return this.section.resource();
        }
    }

    /**
     * The path literal of an include directive.
     *
     * @param edge the include edge the literal requested
     * @param span the path literal including its quotes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record IncludePath(@NotNull IncludeEdgeInfo edge, @NotNull Span span) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IncludePath {
            Objects.requireNonNull(edge, "edge");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the including file.
         *
         * @return the includer's resource
         */
        @NotNull
        @Override
        public ResourceId file() {
            return this.edge.includer();
        }
    }

    /**
     * A key that a script reads.
     *
     * @param target the key the read names, with the file that has to define it when the read is qualified
     * @param span the span of the read path up to the key
     * @param nameSpan the span of the name that ends the path
     * @param file the file whose script holds the read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeyRead(@NotNull ConfigurationTarget.Key target, @NotNull Span span, @NotNull Span nameSpan,
                   @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyRead {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A section that a script reads, or a section on the way to the key or section that it reads.
     *
     * @param target the section the read names
     * @param definingFile the file whose own section a qualified read names, or {@code null} for the section of the
     *                     whole configuration
     * @param span the span of the read path up to the section; for a section on the way, the span of its name
     * @param nameSpan the span of the name that ends the path
     * @param file the file whose script holds the read
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SectionRead(@NotNull ConfigurationTarget.Section target, @Nullable ResourceId definingFile,
                       @NotNull Span span, @NotNull Span nameSpan, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SectionRead {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A name in a script that refers to an item of a {@code script} block.
     *
     * <p>Calls, function values, constants, struct and variant literals and patterns, host function calls, the target
     * name of a {@code use} item and its alias, and type names in script annotations are uses; the span is the name
     * token, also when the name is qualified.
     *
     * @param item the item the name resolves to; an imported name resolves to the item it imports
     * @param alias the span of the alias that a {@code use} item introduces and this name writes, or {@code null} when
     *              the name is the one of the declaration
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ItemUse(@NotNull XiniSymbol.Item item, @Nullable Span alias, @NotNull Span span, @NotNull ResourceId file)
            implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ItemUse {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name of an enum variant where the enum declares it or where a literal or pattern names it, such as
     * {@code Fast} in {@code Mode::Fast}.
     *
     * @param item the enum that declares the variant
     * @param name the normalized name of the variant
     * @param declaration whether the name declares the variant
     * @param span the span of the variant's name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record VariantName(@NotNull XiniSymbol.Item item, @NotNull String name, boolean declaration, @NotNull Span span,
                       @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public VariantName {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name of a parameter or a local variable in a script, where it is bound, read or assigned.
     *
     * <p>Two sites of a file name the same local exactly when their {@code binding} is equal; a local that shadows
     * another has a binding of its own.
     *
     * @param parameter whether the name is a parameter of a function, method or closure
     * @param declaration whether the name binds the parameter or variable
     * @param assigned whether a statement assigns the name, completely or in part
     * @param binding the start offset of the first name that binds the local
     * @param type the type of the local as a script writes it, or {@code null} when it is not known
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LocalName(boolean parameter, boolean declaration, boolean assigned, int binding,
                     @Nullable String type, @NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LocalName {
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The path of a key that a script assigns, such as {@code self.count} in {@code self.count = 0}.
     *
     * <p>A compound assignment also reads the key, so a {@code KeyRead} covers the same span.
     *
     * @param target the assigned key
     * @param span the span of the path in the script
     * @param nameSpan the span of the name that ends the path
     * @param file the file whose script holds the assignment
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record KeyWrite(@NotNull ConfigurationTarget.Key target, @NotNull Span span, @NotNull Span nameSpan,
                    @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyWrite {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * An unqualified type name that names a type the language defines, such as {@code int} or {@code List}.
     *
     * @param declaration where the library declares the type
     * @param annotation whether the name stands in the annotation of a key rather than in a script
     * @param span the span of the name token
     * @param file the file that holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BuiltInType(@NotNull BuiltinDeclaration declaration, boolean annotation, @NotNull Span span,
                       @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BuiltInType {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A name in a script that the standard library declares, such as {@code max}, {@code len} or {@code Some}.
     *
     * @param kind what the name is
     * @param declaration where the library declares the name
     * @param minor the minor version of the language that added the name
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record BuiltInName(@NotNull Kind kind, @NotNull BuiltinDeclaration declaration, int minor, @NotNull Span span,
                       @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BuiltInName {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }

        /**
         * What a built-in name is.
         *
         * @author Erik Pförtner
         * @since 0.2.0
         */
        enum Kind {

            /**
             * A function, called by its name alone or behind the name of a capability.
             */
            FUNCTION,

            /**
             * A method of a built-in type or of a quantity type.
             */
            METHOD,

            /**
             * A constant behind the name of its type.
             */
            CONSTANT,

            /**
             * A variant of a built-in enum, in an expression or a pattern.
             */
            CONSTRUCTOR
        }
    }

    /**
     * The name of an item in its own declaration.
     *
     * @param item the declared item
     * @param span the span of the declaration's name token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ItemName(@NotNull XiniSymbol.Item item, @NotNull Span span) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ItemName {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the file that declares the item.
         *
         * @return the item's resource
         */
        @NotNull
        @Override
        public ResourceId file() {
            return this.item.file();
        }
    }

    /**
     * The name of a quantity type: in its declaration, in a key annotation or in a script annotation.
     *
     * <p>Quantity types are nominal, so a site holds the declaration it names and two sites name the same type exactly
     * when their declarations share resource and name.
     *
     * @param declaration the declaration the name resolves to
     * @param alias the span of the alias that a {@code use} item introduces and this name writes, or {@code null} when
     *              the name is the one of the declaration
     * @param span the span of the name token, without a module qualifier
     * @param file the file that holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record QuantityName(@NotNull QuantityDeclaration declaration, @Nullable Span alias, @NotNull Span span,
                        @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public QuantityName {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }

        /**
         * Reports whether the site is the name in the type's own declaration.
         *
         * @return whether the span is the declaration's name span
         */
        boolean isDeclaration() {
            return this.file.equals(this.declaration.resource()) && this.span.equals(this.declaration.nameSpan());
        }
    }

    /**
     * The name of a declared unit: its entry in the declaration, a unit part of a factor, of a key literal or of a
     * script literal.
     *
     * @param declaration the quantity type that declares the unit
     * @param unit the unit's entry in the declaration
     * @param span the span of the unit name
     * @param file the file that holds the name
     * @param count the whole literal's count in base units, or {@code null} outside a literal or when the literal does
     *              not evaluate
     * @param literal the whole literal as written, or {@code null} together with {@code count}
     * @param amount the span of the amount written in front of the unit, or {@code null} outside a literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record UnitName(@NotNull QuantityDeclaration declaration, @NotNull QuantityDeclaration.UnitSite unit,
                    @NotNull Span span, @NotNull ResourceId file, @Nullable BigInteger count,
                    @Nullable String literal, @Nullable Span amount) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a required argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UnitName {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }

        /**
         * Reports whether the site is the unit's entry in its declaration.
         *
         * @return whether the span is the entry's name span
         */
        boolean isDeclaration() {
            return this.file.equals(this.declaration.resource()) && this.span.equals(this.unit.nameSpan());
        }
    }

    /**
     * A unit of the built-in {@code duration} or {@code size} type in a literal.
     *
     * @param unit the unit as written
     * @param type {@link XiniType#DURATION} or {@link XiniType#SIZE}
     * @param span the span of the unit name
     * @param file the file that holds the literal
     * @param amount the span of the amount written in front of the unit, or {@code null} for a unit applied by name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BuiltInUnit(@NotNull String unit, @NotNull XiniType type, @NotNull Span span, @NotNull ResourceId file,
                       @Nullable Span amount) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public BuiltInUnit {
            Objects.requireNonNull(unit, "unit");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name of a function or check that a section declares, or the name of a call that syntax alone finds: the
     * name after the dot of a method call or the name of a called function.
     *
     * <p>A site found by syntax alone is weak: it yields to any other script site of the same span, so
     * a call of a local closure stays a local and a resolved item keeps its own site.
     *
     * @param method whether the name is a method of a value
     * @param declaration whether the name declares the function, method or check
     * @param weak whether another script site of the same span replaces this one
     * @param key the path of the function that a section declares, or {@code null} for every other name
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CallName(boolean method, boolean declaration, boolean weak, @Nullable XiniPath key, @NotNull Span span,
                    @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallName {
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * One name of the module path in front of a {@code ::}, as {@code units} in {@code skyharbor.units::Ticks}.
     *
     * <p>The site is weak: a single name that another script site claims, such as an enum in front of its variant,
     * keeps that site.
     *
     * @param module the whole module path that the name belongs to
     * @param target the file that the module names, or {@code null} when none is loaded for it
     * @param span the span of the name token
     * @param file the file that holds the name
     * @param imported whether the name stands in a {@code use} declaration, which names a file that is loaded or the
     *                 prelude, and never a capability module
     * @param annotation whether the name stands in the annotation of a key instead of a script
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ModulePart(@NotNull String module, @Nullable ResourceId target, @NotNull Span span,
                      @NotNull ResourceId file, boolean imported, boolean annotation) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ModulePart {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A {@code _} in a script: a wildcard pattern or a placeholder for a name that is not bound.
     *
     * @param span the span of the underscore
     * @param file the file whose script holds it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Wildcard(@NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Wildcard {
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name that a {@code #module} or {@code #define} directive gives, in a file with documentation comments.
     *
     * <p>The site only answers a hover. It names no target: {@link PreprocessorSymbols} finds the uses of a symbol.
     *
     * @param module whether the directive names the module, otherwise it defines a symbol
     * @param name the name as written
     * @param span the span of the name
     * @param file the file of the directive
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record HeaderName(boolean module, @NotNull String name, @NotNull Span span, @NotNull ResourceId file)
            implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public HeaderName {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A symbol where it is read: in a condition, in {@code #ifdef}, {@code #ifndef} or {@code #undef}, or as the value
     * of a key.
     *
     * @param name the name of the symbol, its parts joined by dots
     * @param state where the symbol comes from
     * @param type the keyword of the symbol's type, or {@code null} when it is not known
     * @param value the value of the symbol, or {@code null} when there is none
     * @param define the span of the name in the {@code #define} in force, or {@code null} when no directive defines it
     * @param span the span of the name
     * @param file the file that reads the symbol
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record SymbolUse(@NotNull String name, @NotNull SymbolState state, @Nullable String type, @Nullable String value,
                     @Nullable Span define, @NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a required argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SymbolUse {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }

        /**
         * Describes the site without the value, so that no log and no exception message holds it.
         *
         * @return the name, the state and the span
         */
        @NotNull
        @Override
        public String toString() {
            return "SymbolUse[" + this.name + ", " + this.state + ", " + this.span + "]";
        }
    }

    /**
     * Where a symbol comes from at the place that reads it.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum SymbolState {
        /**
         * A {@code #define} of the file defines it.
         */
        FILE,
        /**
         * The application defines it.
         */
        HOST,
        /**
         * The language defines it.
         */
        BUILT_IN,
        /**
         * Nothing defines it, or an {@code #undef} removed it.
         */
        UNDEFINED,
        /**
         * The place stands in a branch that is not taken, so nothing reads the symbol.
         */
        INACTIVE
    }

    /**
     * The word of a directive or its argument, such as {@code #scripts} and {@code allow}.
     *
     * @param directive the directive
     * @param span the span of the word
     * @param file the file of the directive
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record DirectiveWord(@NotNull Directive directive, @NotNull Span span, @NotNull ResourceId file)
            implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DirectiveWord {
            Objects.requireNonNull(directive, "directive");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * A directive whose words have an answer.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Directive {
        /**
         * The marker {@code #xini} with the version of the language.
         */
        XINI,
        /**
         * The request {@code #scripts} with its mode.
         */
        SCRIPTS,
        /**
         * The directive {@code #define}, without the name it gives.
         */
        DEFINE,
        /**
         * The directives of a conditional group, {@code #if} to {@code #endif}.
         */
        IF,
        /**
         * The directive {@code #undef}, without the name it removes.
         */
        UNDEF,
        /**
         * The directive {@code #include}, without its path.
         */
        INCLUDE,
        /**
         * The directive {@code #module}, without the name it gives.
         */
        MODULE,
        /**
         * The directive {@code #feature}, without its arguments.
         */
        FEATURE
    }

    /**
     * What a word {@code override} stands in front of.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Overriding {
        /**
         * A key with its value.
         */
        KEY,
        /**
         * A section function, {@code fn} or {@code mut fn}.
         */
        FUNCTION,
        /**
         * A check, which cannot be overridden.
         */
        CHECK,
        /**
         * A section header.
         */
        SECTION
    }

    /**
     * The word {@code override} in front of a definition.
     *
     * @param what what the word stands in front of
     * @param path the path of the definition
     * @param declaration the declaration of a key, {@code null} for anything else
     * @param span the span of the word
     * @param file the file of the word
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record OverrideWord(@NotNull Overriding what, @NotNull XiniPath path, @Nullable Declaration declaration,
                        @NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OverrideWord {
            Objects.requireNonNull(what, "what");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The attribute {@code @allow} of a script, or one of its arguments.
     *
     * @param lints the names of the checks it silences: all of them on the word, one on an argument
     * @param span the span of the word or of the argument
     * @param file the file whose script holds the attribute
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record AllowAttribute(@NotNull @Unmodifiable List<String> lints, @NotNull Span span, @NotNull ResourceId file)
            implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a required argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AllowAttribute {
            lints = List.copyOf(lints);
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name of a field of a struct or of an enum variant's payload: where it is declared, after the dot of an
     * access or assignment, in a literal and in a pattern.
     *
     * <p>Two sites name the same field exactly when owner, variant and name are equal. In a shorthand such as
     * {@code Point { x }} the name also is a local; that name has a {@link LocalName} site as well, which comes first.
     *
     * @param owner the struct or enum that declares the field
     * @param variant the normalized name of the variant that declares the field, or {@code null} for a struct
     * @param name the normalized name of the field
     * @param declaration whether the name declares the field
     * @param shorthand whether the name also is the local that a literal reads or a pattern binds
     * @param assigned whether a statement assigns the field, completely or in part
     * @param documentation the text of the documentation comment in front of the declaration, otherwise {@code null}
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record FieldName(@NotNull XiniSymbol.Item owner, @Nullable String variant, @NotNull String name,
                     boolean declaration, boolean shorthand, boolean assigned, @Nullable String documentation,
                     @NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component that is never {@code null} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FieldName {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }

    /**
     * The name of a method or associated function of a struct or enum, where its implementation block declares it and
     * where a script calls it.
     *
     * <p>Two sites name the same method exactly when owner and name are equal.
     *
     * @param owner the struct or enum that the method belongs to
     * @param name the normalized name of the method
     * @param method whether the name is written as a method of a value: it takes {@code self} where it is declared, or
     * follows a dot where it is called
     * @param declaration whether the name declares the method
     * @param span the span of the name token
     * @param file the file whose script holds the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record MethodName(@NotNull XiniSymbol.Item owner, @NotNull String name, boolean method, boolean declaration,
                      @NotNull Span span, @NotNull ResourceId file) implements Site {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MethodName {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(file, "file");
        }
    }
}
