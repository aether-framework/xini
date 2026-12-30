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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

import static com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey;

/**
 * Declares the colour-scheme entries of XINI and maps the language server's semantic tokens onto them.
 *
 * <p>Every XINI element has an entry of its own, so a colour scheme or a user can colour it apart from other
 * languages. An entry that the scheme leaves unset inherits the colour of the Java element that plays the same role:
 * a section is coloured like a Java class name, a key like an instance field, a directive like an annotation, a
 * constant and a unit like a {@code static final} field, and so on. The inheritance names the Java entries by their
 * scheme names and with the same fallback the Java plugin gives them. A scheme that colours Java explicitly therefore
 * colours XINI the same way, while an IDE without Java still falls back to the language defaults of
 * {@link DefaultLanguageHighlighterColors}. No class of the Java plugin is loaded, so the plugin needs no dependency
 * on it.
 *
 * <p>The mapping is a pure function of the token type and modifiers, and the keys are immutable; both are safe for
 * concurrent highlighting passes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSemanticTokensSupport
 * @see XiniColorSettingsPage
 */
final class XiniColors {

    /**
     * Java keyword entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_KEYWORD =
            createTextAttributesKey("JAVA_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD);

    /**
     * Java string entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_STRING =
            createTextAttributesKey("JAVA_STRING", DefaultLanguageHighlighterColors.STRING);

    /**
     * Java number entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_NUMBER =
            createTextAttributesKey("JAVA_NUMBER", DefaultLanguageHighlighterColors.NUMBER);

    /**
     * Java line-comment entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_LINE_COMMENT =
            createTextAttributesKey("JAVA_LINE_COMMENT", DefaultLanguageHighlighterColors.LINE_COMMENT);

    /**
     * Java documentation-comment entry, with the Java plugin's fallback.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final TextAttributesKey JAVA_DOC_COMMENT =
            createTextAttributesKey("JAVA_DOC_COMMENT", DefaultLanguageHighlighterColors.DOC_COMMENT);

    /**
     * Java operator entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_OPERATION_SIGN =
            createTextAttributesKey("JAVA_OPERATION_SIGN", DefaultLanguageHighlighterColors.OPERATION_SIGN);

    /**
     * Java class-name entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_CLASS_NAME =
            createTextAttributesKey("CLASS_NAME_ATTRIBUTES", DefaultLanguageHighlighterColors.CLASS_NAME);

    /**
     * Java record-name entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_RECORD_NAME =
            createTextAttributesKey("RECORD_NAME_ATTRIBUTES", JAVA_CLASS_NAME);

    /**
     * Java enum-name entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_ENUM_NAME =
            createTextAttributesKey("ENUM_NAME_ATTRIBUTES", JAVA_CLASS_NAME);

    /**
     * Java instance-field entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_INSTANCE_FIELD =
            createTextAttributesKey("INSTANCE_FIELD_ATTRIBUTES", DefaultLanguageHighlighterColors.INSTANCE_FIELD);

    /**
     * Java static-field entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_STATIC_FIELD =
            createTextAttributesKey("STATIC_FIELD_ATTRIBUTES", DefaultLanguageHighlighterColors.STATIC_FIELD);

    /**
     * Java constant ({@code static final} field) entry, with the Java plugin's fallback; Java also colours enum
     * constants with it.
     */
    @NotNull
    private static final TextAttributesKey JAVA_STATIC_FINAL_FIELD =
            createTextAttributesKey("STATIC_FINAL_FIELD_ATTRIBUTES", JAVA_STATIC_FIELD);

    /**
     * Java parameter entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_PARAMETER =
            createTextAttributesKey("PARAMETER_ATTRIBUTES", DefaultLanguageHighlighterColors.PARAMETER);

    /**
     * Java type-parameter entry, with the Java plugin's fallback.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final TextAttributesKey JAVA_TYPE_PARAMETER =
            createTextAttributesKey("TYPE_PARAMETER_NAME_ATTRIBUTES", DefaultLanguageHighlighterColors.PARAMETER);

    /**
     * Java local-variable entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_LOCAL_VARIABLE =
            createTextAttributesKey("LOCAL_VARIABLE_ATTRIBUTES", DefaultLanguageHighlighterColors.LOCAL_VARIABLE);

    /**
     * Java method-declaration entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_METHOD_DECLARATION = createTextAttributesKey(
            "METHOD_DECLARATION_ATTRIBUTES", DefaultLanguageHighlighterColors.FUNCTION_DECLARATION);

    /**
     * Java method-call entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_METHOD_CALL =
            createTextAttributesKey("METHOD_CALL_ATTRIBUTES", DefaultLanguageHighlighterColors.FUNCTION_CALL);

    /**
     * Java annotation-name entry, with the Java plugin's fallback.
     */
    @NotNull
    private static final TextAttributesKey JAVA_ANNOTATION_NAME =
            createTextAttributesKey("ANNOTATION_NAME_ATTRIBUTES", DefaultLanguageHighlighterColors.METADATA);

    /**
     * Section names and section reads, and the names of extern capabilities; inherits the Java class name.
     */
    @NotNull
    static final TextAttributesKey SECTION = createTextAttributesKey("XINI_SECTION", JAVA_CLASS_NAME);

    /**
     * Key names and key reads; inherits the Java instance field.
     */
    @NotNull
    static final TextAttributesKey KEY = createTextAttributesKey("XINI_KEY", JAVA_INSTANCE_FIELD);

    /**
     * Header and preprocessor directives such as {@code #xini}, {@code #include} and {@code #if}; inherits the Java
     * annotation name.
     */
    @NotNull
    static final TextAttributesKey DIRECTIVE = createTextAttributesKey("XINI_DIRECTIVE", JAVA_ANNOTATION_NAME);

    /**
     * Attributes such as {@code @deprecated}, their {@code @} and their name alike; inherits the Java annotation
     * name.
     */
    @NotNull
    static final TextAttributesKey DECORATOR = createTextAttributesKey("XINI_DECORATOR", JAVA_ANNOTATION_NAME);

    /**
     * Modifiers before keys, such as {@code secret} and {@code final}; inherits the Java keyword.
     */
    @NotNull
    static final TextAttributesKey MODIFIER = createTextAttributesKey("XINI_MODIFIER", JAVA_KEYWORD);

    /**
     * Keywords such as {@code unit}, {@code fn}, {@code check} and the script keywords; inherits the Java keyword.
     */
    @NotNull
    static final TextAttributesKey KEYWORD = createTextAttributesKey("XINI_KEYWORD", JAVA_KEYWORD);

    /**
     * Quoted strings, templates and bare values; inherits the Java string.
     */
    @NotNull
    static final TextAttributesKey STRING = createTextAttributesKey("XINI_STRING", JAVA_STRING);

    /**
     * Numbers, including the amount of a quantity literal; inherits the Java number.
     */
    @NotNull
    static final TextAttributesKey NUMBER = createTextAttributesKey("XINI_NUMBER", JAVA_NUMBER);

    /**
     * Unit names such as {@code sec} in {@code 2sec}, declared, used or built in; inherits the Java constant, the
     * colour Java gives enum constants.
     */
    @NotNull
    static final TextAttributesKey UNIT = createTextAttributesKey("XINI_UNIT", JAVA_STATIC_FINAL_FIELD);

    /**
     * Comments that are no documentation; inherits the Java line comment.
     */
    @NotNull
    static final TextAttributesKey COMMENT = createTextAttributesKey("XINI_COMMENT", JAVA_LINE_COMMENT);

    /**
     * Documentation comments, {@code ///} and {@code //!}; inherits the Java documentation comment.
     *
     * @since 0.2.0
     */
    @NotNull
    static final TextAttributesKey DOC_COMMENT = createTextAttributesKey("XINI_DOC_COMMENT", JAVA_DOC_COMMENT);

    /**
     * Names that a documentation comment refers to, as {@code [port]} or the name behind {@code @see}; inherits the
     * value of a tag in a documentation comment, as Java colours the target of {@code {@link}}.
     *
     * @since 0.2.0
     */
    @NotNull
    static final TextAttributesKey DOC_REFERENCE = createTextAttributesKey("XINI_DOC_REFERENCE",
            DefaultLanguageHighlighterColors.DOC_COMMENT_TAG_VALUE);

    /**
     * Operators and the separators {@code :} and {@code =}; inherits the Java operator.
     */
    @NotNull
    static final TextAttributesKey OPERATOR = createTextAttributesKey("XINI_OPERATOR", JAVA_OPERATION_SIGN);

    /**
     * The name of a script function where it is declared; inherits the Java method declaration.
     */
    @NotNull
    static final TextAttributesKey FUNCTION_DECLARATION =
            createTextAttributesKey("XINI_FUNCTION_DECLARATION", JAVA_METHOD_DECLARATION);

    /**
     * The name of a script function where it is called; inherits the Java method call.
     */
    @NotNull
    static final TextAttributesKey FUNCTION_CALL = createTextAttributesKey("XINI_FUNCTION_CALL", JAVA_METHOD_CALL);

    /**
     * The name of a method where a value calls it, as {@code push} in {@code departures.push(at)}; inherits the Java
     * method call.
     */
    @NotNull
    static final TextAttributesKey METHOD_CALL = createTextAttributesKey("XINI_METHOD_CALL", JAVA_METHOD_CALL);

    /**
     * A name of the module path in front of {@code ::}, as {@code skyharbor.units} in {@code skyharbor.units::Ticks};
     * inherits the plain identifier, the colour Java gives package names.
     */
    @NotNull
    static final TextAttributesKey MODULE =
            createTextAttributesKey("XINI_MODULE", DefaultLanguageHighlighterColors.IDENTIFIER);

    /**
     * Script constants, declared or read; inherits the Java constant.
     */
    @NotNull
    static final TextAttributesKey CONSTANT = createTextAttributesKey("XINI_CONSTANT", JAVA_STATIC_FINAL_FIELD);

    /**
     * Quantity types and type aliases; inherits the Java class name.
     */
    @NotNull
    static final TextAttributesKey TYPE = createTextAttributesKey("XINI_TYPE", JAVA_CLASS_NAME);

    /**
     * Script structs; inherits the Java record name.
     */
    @NotNull
    static final TextAttributesKey STRUCT = createTextAttributesKey("XINI_STRUCT", JAVA_RECORD_NAME);

    /**
     * Script enums; inherits the Java enum name.
     */
    @NotNull
    static final TextAttributesKey ENUM = createTextAttributesKey("XINI_ENUM", JAVA_ENUM_NAME);

    /**
     * Built-in type names such as {@code int}, {@code u16}, {@code string} and {@code List}; inherits the Java
     * keyword, the colour Java gives its primitive types.
     */
    @NotNull
    static final TextAttributesKey BUILTIN_TYPE = createTextAttributesKey("XINI_BUILTIN_TYPE", JAVA_KEYWORD);

    /**
     * Enum variants, declared or used; inherits the Java constant, the colour Java gives enum constants.
     */
    @NotNull
    static final TextAttributesKey ENUM_MEMBER = createTextAttributesKey("XINI_ENUM_MEMBER", JAVA_STATIC_FINAL_FIELD);

    /**
     * Parameters of script functions, methods and closures, declared or read; inherits the Java parameter.
     */
    @NotNull
    static final TextAttributesKey PARAMETER = createTextAttributesKey("XINI_PARAMETER", JAVA_PARAMETER);

    /**
     * Type parameters such as {@code T} of library functions and types, declared or used; inherits the Java type
     * parameter.
     *
     * @since 0.2.0
     */
    @NotNull
    static final TextAttributesKey TYPE_PARAMETER =
            createTextAttributesKey("XINI_TYPE_PARAMETER", JAVA_TYPE_PARAMETER);

    /**
     * Local variables of scripts, declared or read; inherits the Java local variable.
     */
    @NotNull
    static final TextAttributesKey LOCAL_VARIABLE =
            createTextAttributesKey("XINI_LOCAL_VARIABLE", JAVA_LOCAL_VARIABLE);

    /**
     * A {@code _} in a script, a wildcard pattern or a placeholder; inherits the XINI parameter, the colour of names
     * that a script binds without declaring a variable.
     */
    @NotNull
    static final TextAttributesKey WILDCARD = createTextAttributesKey("XINI_WILDCARD", PARAMETER);

    /**
     * Fields of structs and enum variants, declared, read or assigned; inherits the Java instance field, the same
     * parent as {@link #KEY}, so that a scheme can colour keys without colouring fields.
     *
     * @since 0.2.0
     */
    @NotNull
    static final TextAttributesKey FIELD = createTextAttributesKey("XINI_FIELD", JAVA_INSTANCE_FIELD);

    /**
     * Every XINI entry, in the order the colour settings page lists them.
     */
    @NotNull
    static final @Unmodifiable List<TextAttributesKey> ALL = List.of(
            SECTION, KEY, DIRECTIVE, DECORATOR, MODIFIER, KEYWORD, STRING, NUMBER, UNIT, COMMENT, DOC_COMMENT,
            DOC_REFERENCE, OPERATOR, FUNCTION_DECLARATION, FUNCTION_CALL, METHOD_CALL, CONSTANT, PARAMETER,
            LOCAL_VARIABLE, WILDCARD, FIELD, MODULE, BUILTIN_TYPE, TYPE, TYPE_PARAMETER, STRUCT, ENUM, ENUM_MEMBER);

    /**
     * Standard token modifier of a declaration site.
     */
    @NotNull
    private static final String DECLARATION = "declaration";

    /**
     * Standard token modifier of a read-only binding.
     */
    @NotNull
    private static final String READONLY = "readonly";

    /**
     * Standard token modifier of a name the language itself defines.
     */
    @NotNull
    private static final String DEFAULT_LIBRARY = "defaultLibrary";

    /**
     * Standard token modifier of a comment that documents something.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String DOCUMENTATION = "documentation";

    /**
     * Prevents construction of the constant holder.
     */
    private XiniColors() {
    }

    /**
     * Returns the XINI entry of a semantic token.
     *
     * <p>The XINI server sends {@code namespace} for sections and extern capabilities, {@code property} for keys,
     * {@code macro} for directives, {@code comment} with {@code documentation} for documentation comments and
     * without it for others, {@code function} with {@code declaration} where a function or check is declared
     * and without it where a function is called, {@code method} for methods in the same way, {@code variable} with
     * {@code readonly} for constants and without it for local variables, {@code parameter} for parameters,
     * {@code enumMember} for enum variants, {@code type} with {@code defaultLibrary} for built-in type names, and its
     * own types {@code unit} for units, {@code module} for module paths, {@code wildcard} for {@code _} and
     * {@code field} for fields of structs and enum variants. Types the server does not send get no XINI entry.
     *
     * @param tokenType token type from the server's legend
     * @param modifiers token modifiers from the server's legend
     * @return the XINI entry, or {@code null} when the platform default should colour the token
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static TextAttributesKey forToken(@NotNull final String tokenType, @NotNull final List<String> modifiers) {
        Objects.requireNonNull(tokenType, "tokenType");
        Objects.requireNonNull(modifiers, "modifiers");
        return switch (tokenType) {
            case "namespace" -> SECTION;
            case "property" -> KEY;
            case "macro" -> DIRECTIVE;
            case "decorator" -> DECORATOR;
            case "modifier" -> MODIFIER;
            case "keyword" -> KEYWORD;
            case "string" -> STRING;
            case "number" -> NUMBER;
            case XiniTokenTypes.UNIT -> UNIT;
            case "comment" -> modifiers.contains(DOCUMENTATION) ? DOC_COMMENT : COMMENT;
            case "operator" -> OPERATOR;
            case "function" -> modifiers.contains(DECLARATION) ? FUNCTION_DECLARATION : FUNCTION_CALL;
            case "method" -> modifiers.contains(DECLARATION) ? FUNCTION_DECLARATION : METHOD_CALL;
            case XiniTokenTypes.MODULE -> MODULE;
            case XiniTokenTypes.WILDCARD -> WILDCARD;
            case XiniTokenTypes.FIELD -> FIELD;
            case "variable" -> modifiers.contains(READONLY) ? CONSTANT : LOCAL_VARIABLE;
            case "parameter" -> PARAMETER;
            case "type" -> modifiers.contains(DEFAULT_LIBRARY) ? BUILTIN_TYPE : TYPE;
            case "typeParameter" -> TYPE_PARAMETER;
            case "struct" -> STRUCT;
            case "enum" -> ENUM;
            case "enumMember" -> ENUM_MEMBER;
            default -> null;
        };
    }
}
