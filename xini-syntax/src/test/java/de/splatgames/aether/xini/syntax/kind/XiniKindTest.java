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

package de.splatgames.aether.xini.syntax.kind;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies XINI kind registration and vocabulary policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniKindTest {

    @Test
    @DisplayName("every constant has one registered kind")
    void everyConstantHasOneRegisteredKind() {
        assertThat(XiniKind.KINDS.kinds()).hasSize(XiniKind.values().length);
        for (final XiniKind constant : XiniKind.values()) {
            final SyntaxKind kind = constant.kind();
            assertAll(
                    () -> assertThat(kind.declaration()).isSameAs(constant),
                    () -> assertThat(kind.name()).isEqualTo(constant.name()),
                    () -> assertThat(XiniKind.of(kind)).isSameAs(constant),
                    () -> assertThat(kind.isToken()).isNotEqualTo(kind.isNode()));
        }
    }

    @Test
    @DisplayName("the namespace is derived from the enum name")
    void namespaceIsDerivedFromEnumName() {
        assertThat(XiniKind.KINDS.namespace()).isEqualTo("xinikind");
    }

    @Test
    @DisplayName("end-of-input and error roles are unique")
    void rolesAreUnique() {
        assertAll(
                () -> assertThat(XiniKind.KINDS.kinds()).filteredOn(SyntaxKind::isEof)
                        .containsExactly(XiniKind.EOF.kind()),
                () -> assertThat(XiniKind.KINDS.kinds())
                        .filteredOn(kind -> kind.isError() && kind.isToken())
                        .containsExactly(XiniKind.ERROR_TOKEN.kind()),
                () -> assertThat(XiniKind.KINDS.kinds())
                        .filteredOn(kind -> kind.isError() && kind.isNode())
                        .containsExactly(XiniKind.ERROR.kind()),
                () -> assertThat(XiniKind.VOCABULARY.eof()).isSameAs(XiniKind.EOF.kind()),
                () -> assertThat(XiniKind.VOCABULARY.errorToken()).isSameAs(XiniKind.ERROR_TOKEN.kind()),
                () -> assertThat(XiniKind.VOCABULARY.errorNode()).isSameAs(XiniKind.ERROR.kind()));
    }

    @Test
    @DisplayName("the language vocabulary declares five bracket pairs in stable order")
    void vocabularyDeclaresFiveBracketPairs() {
        assertThat(XiniKind.VOCABULARY.brackets()).containsExactly(
                new BracketPair(XiniKind.L_PAREN.kind(), XiniKind.R_PAREN.kind()),
                new BracketPair(XiniKind.L_BRACKET.kind(), XiniKind.R_BRACKET.kind()),
                new BracketPair(XiniKind.L_BRACE.kind(), XiniKind.R_BRACE.kind()),
                new BracketPair(XiniKind.SCRIPT_OPEN.kind(), XiniKind.SCRIPT_CLOSE.kind()),
                new BracketPair(XiniKind.INTERPOLATION_OPEN.kind(), XiniKind.INTERPOLATION_CLOSE.kind()));
        assertAll(
                () -> assertThat(XiniKind.VOCABULARY.closerOf(XiniKind.SCRIPT_OPEN.kind()))
                        .isSameAs(XiniKind.SCRIPT_CLOSE.kind()),
                () -> assertThat(XiniKind.VOCABULARY.isCloseBracket(XiniKind.R_BRACE.kind().id())).isTrue());
    }

    @Test
    @DisplayName("the derived enum vocabulary lacks the script bracket pair")
    void derivedVocabularyLacksScriptPair() {
        assertAll(
                () -> assertThat(XiniKind.KINDS.vocabulary()).isNotSameAs(XiniKind.VOCABULARY),
                () -> assertThat(XiniKind.KINDS.vocabulary().brackets()).hasSize(3));
    }

    @Test
    @DisplayName("automatic lookup kinds have unique fixed text")
    void noTwoLookupKindsShareFixedText() {
        final Set<String> spellings = new HashSet<>();
        for (final XiniKind constant : XiniKind.values()) {
            final KindSpec spec = constant.spec();
            if (!spec.isContextual() && spec.fixedText() != null) {
                assertThat(spellings.add(spec.fixedText())).as(constant.name()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("punctuation has the specified spellings and longest match first")
    void punctuationSpellingsAreSpecified() {
        assertThat(XiniKind.VOCABULARY.punctuation()).extracting(SyntaxKind::fixedText)
                .containsExactly("#endregion", "#include?", "#elifndef", "#include", "#scripts", "#warning",
                        "#elifdef", "#require", "#feature", "#preview", "#module", "#define", "#ifndef", "#region",
                        "#pragma",
                        "#schema", "#strict", "#unsafe", "#undef", "#ifdef", "#endif", "#error", "#xini", "#elif",
                        "#else", "#open", "#once", "..=", "<<=", ">>=", "#if", "${", "->", "::", "..", "=>",
                        "==", "!=", "<=", "+%", "-%", "*%", "+|", "-|", "*|", "<<", "&&", "||", "??",
                        "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", ">=", ">>", "\\{", "[", "]", "(", ")", "{",
                        "}", ".", ",", "=", ":", "<", ">", "?", ";", "@", "_", "+", "-", "*", "/", "%",
                        "&", "|", "^", "!");
    }

    @Test
    @DisplayName("type syntax kinds are ordinary non-trivia tokens")
    void typeSyntaxKindsAreTokens() {
        final List<XiniKind> kinds = List.of(
                XiniKind.IDENT, XiniKind.LT, XiniKind.GT, XiniKind.QUESTION, XiniKind.ARROW, XiniKind.COLON_COLON);
        assertAll(
                () -> assertThat(kinds).allSatisfy(kind -> assertThat(kind.kind().isToken()).isTrue()),
                () -> assertThat(kinds).allSatisfy(kind -> assertThat(kind.kind().isTrivia()).isFalse()),
                () -> assertThat(XiniKind.IDENT.kind().display()).isEqualTo("identifier"),
                () -> assertThat(XiniKind.VOCABULARY.brackets()).hasSize(5));
    }

    @Test
    @DisplayName("all modifier spellings remain contextual key text")
    void modifiersStayKeyText() {
        final List<XiniKind> modifiers = List.of(
                XiniKind.READ_ONLY, XiniKind.VOLATILE, XiniKind.SECRET, XiniKind.FINAL, XiniKind.OPEN,
                XiniKind.OVERRIDE, XiniKind.DEPRECATED, XiniKind.REQUIRED, XiniKind.LOCAL);
        final List<String> spellings = List.of(
                "read-only", "volatile", "secret", "final", "open", "override", "deprecated", "required", "local");
        for (int index = 0; index < modifiers.size(); index++) {
            final XiniKind modifier = modifiers.get(index);
            final String spelling = spellings.get(index);
            assertAll(
                    () -> assertThat(modifier.kind().isContextual()).isTrue(),
                    () -> assertThat(modifier.kind().isKeyword()).isFalse(),
                    () -> assertThat(modifier.kind().fixedText()).isEqualTo(spelling),
                    () -> assertThat(XiniKind.VOCABULARY.keyword(spelling, 0, spelling.length())).isNull(),
                    () -> assertThat(XiniKind.VOCABULARY.punctuation()).doesNotContain(modifier.kind()));
        }
    }

    @Test
    @DisplayName("important kinds have stable user-facing displays")
    void displaysAreStable() {
        assertAll(
                () -> assertThat(XiniKind.EOF.kind().display()).isEqualTo("end of input"),
                () -> assertThat(XiniKind.KEY_TEXT.kind().display()).isEqualTo("key"),
                () -> assertThat(XiniKind.SECTION_TEXT.kind().display()).isEqualTo("section name"),
                () -> assertThat(XiniKind.BARE_VALUE.kind().display()).isEqualTo("value"),
                () -> assertThat(XiniKind.BYTE_ORDER_MARK.kind().display()).isEqualTo("byte-order mark"),
                () -> assertThat(XiniKind.EOF_CHARACTER.kind().display()).isEqualTo("end-of-file character"),
                () -> assertThat(XiniKind.STRAY_TEXT.kind().display()).isEqualTo("text"),
                () -> assertThat(XiniKind.STRING.kind().display()).isEqualTo("string"),
                () -> assertThat(XiniKind.RAW_TEXT_BLOCK.kind().display()).isEqualTo("raw text block"),
                () -> assertThat(XiniKind.SCRIPT_CLOSE.kind().display()).isEqualTo("`}`"),
                () -> assertThat(XiniKind.SCRIPT_OPEN.kind().display()).isEqualTo("`${`"),
                () -> assertThat(XiniKind.L_BRACKET.kind().display()).isEqualTo("`[`"),
                () -> assertThat(XiniKind.READ_ONLY.kind().display()).isEqualTo("`read-only`"));
    }

    @Test
    @DisplayName("stray text and lexical recovery are distinct ordinary and error tokens")
    void strayTextAndErrorTokenAreDistinctTokenKinds() {
        assertAll(
                () -> assertThat(XiniKind.STRAY_TEXT.kind().isToken()).isTrue(),
                () -> assertThat(XiniKind.STRAY_TEXT.kind().isError()).isFalse(),
                () -> assertThat(XiniKind.ERROR_TOKEN.kind().isToken()).isTrue(),
                () -> assertThat(XiniKind.ERROR_TOKEN.kind().isError()).isTrue(),
                () -> assertThat(XiniKind.STRAY_TEXT.kind()).isNotEqualTo(XiniKind.ERROR_TOKEN.kind()));
    }

    @Test
    @DisplayName("the script closer has no fixed text while the curly closer does")
    void scriptCloseHasNoFixedText() {
        assertAll(
                () -> assertThat(XiniKind.SCRIPT_CLOSE.kind().fixedText()).isNull(),
                () -> assertThat(XiniKind.R_BRACE.kind().fixedText()).isEqualTo("}"));
    }

    @Test
    @DisplayName("directive keyword tokens and directive nodes have their literal shapes")
    void directiveKindsHaveLiteralShapes() {
        final List<XiniKind> keywords = List.of(
                XiniKind.KW_XINI, XiniKind.KW_MODULE, XiniKind.KW_INCLUDE, XiniKind.KW_INCLUDE_OPTIONAL,
                XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF, XiniKind.KW_IF,
                XiniKind.KW_IFDEF, XiniKind.KW_IFNDEF, XiniKind.KW_ELIF, XiniKind.KW_ELSE,
                XiniKind.KW_ENDIF, XiniKind.KW_ERROR, XiniKind.KW_WARNING, XiniKind.KW_REGION,
                XiniKind.KW_ENDREGION, XiniKind.KW_ELIFDEF, XiniKind.KW_ELIFNDEF, XiniKind.KW_OPEN,
                XiniKind.KW_PRAGMA, XiniKind.KW_ONCE, XiniKind.KW_REQUIRE, XiniKind.KW_SCHEMA,
                XiniKind.KW_STRICT, XiniKind.KW_FEATURE, XiniKind.KW_PREVIEW, XiniKind.KW_UNSAFE);
        final List<String> spellings = List.of(
                "xini", "module", "include", "include?", "scripts", "define", "undef", "if", "ifdef",
                "ifndef", "elif", "else", "endif", "error", "warning", "region", "endregion", "elifdef",
                "elifndef", "open", "pragma", "once", "require", "schema", "strict", "feature", "preview", "unsafe");
        final List<XiniKind> nodes = List.of(
                XiniKind.HEADER, XiniKind.XINI_DIRECTIVE, XiniKind.MODULE_DIRECTIVE,
                XiniKind.INCLUDE_DIRECTIVE, XiniKind.SCRIPTS_DIRECTIVE, XiniKind.DEFINE_DIRECTIVE,
                XiniKind.UNDEF_DIRECTIVE, XiniKind.ERROR_DIRECTIVE, XiniKind.WARNING_DIRECTIVE,
                XiniKind.REGION_DIRECTIVE, XiniKind.ENDREGION_DIRECTIVE, XiniKind.RESERVED_DIRECTIVE);

        assertThat(keywords).allSatisfy(kind -> assertThat(kind.kind().isToken()).isTrue());
        assertThat(keywords).extracting(kind -> kind.spec().fixedText())
                .containsExactlyElementsOf(spellings.stream().map(spelling -> "#" + spelling).toList());
        assertThat(XiniKind.DIRECTIVE_ARGUMENT.kind().display()).isEqualTo("directive argument");
        assertThat(nodes).allSatisfy(kind -> assertThat(kind.kind().isNode()).isTrue());
    }

    @Test
    @DisplayName("XINI entry structure kinds are nodes")
    void xiniEntryKindsAreNodes() {
        assertThat(List.of(
                XiniKind.MODIFIER_LIST, XiniKind.MODIFIER, XiniKind.MODIFIER_ARGUMENT, XiniKind.KEY_PATH,
                XiniKind.SECTION_PATH, XiniKind.TYPE_ANNOTATION, XiniKind.TYPE_REFERENCE, XiniKind.TYPE_QUALIFIER,
                XiniKind.TYPE_ARGUMENTS, XiniKind.STRING_VALUE, XiniKind.LIST_VALUE, XiniKind.MAP_VALUE,
                XiniKind.MAP_ENTRY)).allSatisfy(kind -> assertThat(kind.kind().isNode()).isTrue());
    }

    @Test
    @DisplayName("script expression pattern and helper kinds are nodes")
    void scriptStructureKindsAreNodes() {
        assertAll(
                () -> assertThat(XiniKindSets.SCRIPT_EXPRESSIONS.toList())
                        .allSatisfy(kind -> assertThat(kind.isNode()).isTrue()),
                () -> assertThat(XiniKindSets.SCRIPT_PATTERNS.toList())
                        .allSatisfy(kind -> assertThat(kind.isNode()).isTrue()),
                () -> assertThat(List.of(
                        XiniKind.INTERPOLATION, XiniKind.MAP_ENTRY_EXPR, XiniKind.FIELD_INIT,
                        XiniKind.STRUCT_BASE, XiniKind.EXPR_STMT, XiniKind.EMPTY_STMT, XiniKind.IF_ARM,
                        XiniKind.ELSE_ARM, XiniKind.LET_CONDITION, XiniKind.MATCH_ARM, XiniKind.MATCH_GUARD,
                        XiniKind.RANGE_EXPR, XiniKind.CLOSURE_PARAM, XiniKind.ARG_LIST, XiniKind.FIELD_PATTERN,
                        XiniKind.LET_STMT, XiniKind.ASSIGN_STMT, XiniKind.FN_DECL, XiniKind.STRUCT_DECL,
                        XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.IMPL_DECL,
                        XiniKind.USE_DECL, XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL,
                        XiniKind.ATTRIBUTE, XiniKind.PARAM_LIST, XiniKind.PARAM, XiniKind.FIELD_DECL,
                        XiniKind.VARIANT, XiniKind.TUPLE_TYPE, XiniKind.PAREN_TYPE, XiniKind.FUNCTION_TYPE))
                        .allSatisfy(kind -> assertThat(kind.kind().isNode()).isTrue()));
    }

    @Test
    @DisplayName("conversion rejects null and returns null for a foreign kind")
    void ofRejectsNullAndReturnsNullForForeignKind() {
        final SyntaxKind foreign = KindRegistry.create().register("foreign", "TOKEN", KindSpec.token());
        assertAll(
                () -> assertThat(XiniKind.of(foreign)).isNull(),
                () -> assertThatThrownBy(() -> XiniKind.of(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("kind"));
    }

    @Test
    @DisplayName("file, INI structure and recovery error kinds are nodes")
    void iniStructureKindsAreNodes() {
        assertAll(
                () -> assertThat(XiniKind.FILE.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.ROOT_SECTION.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.SECTION.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.SECTION_HEADER.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.ENTRY.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.PLAIN_VALUE.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.ERROR.kind().isNode()).isTrue(),
                () -> assertThat(XiniKind.ERROR.kind().isError()).isTrue());
    }
}
