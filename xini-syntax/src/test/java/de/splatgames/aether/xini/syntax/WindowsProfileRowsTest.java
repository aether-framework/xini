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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the syntax of the Windows loader profile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("rows of the Windows profile")
final class WindowsProfileRowsTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    @DisplayName("each row has its independent tree and diagnostics")
    void profileRows(@NotNull final String id,
                         @NotNull final String input,
                         @NotNull final String expectedTree,
                         @NotNull final List<String> expectedCodes) {
        final XiniParse parse = ParserSupport.parse(XiniProfile.WINDOWS, input);

        assertThat(compact(parse.tree().root())).isEqualTo(expectedTree);
        assertThat(ParserSupport.codes(parse)).containsExactlyElementsOf(expectedCodes);
    }

    @Test
    @DisplayName("a repeated section points to the first header")
    void repeatedSectionPointsToTheFirstHeader() {
        final XiniParse named = ParserSupport.parse(XiniProfile.WINDOWS, "[Server]\n[t]\n[SERVER]\n[server]\n");
        final XiniParse unnamed = ParserSupport.parse(XiniProfile.WINDOWS, "[]\n[ ]\n");

        assertThat(named.diagnostics()).hasSize(2).allSatisfy(diagnostic -> {
            assertThat(diagnostic.labels().getLast().span().start()).isEqualTo(1);
            assertThat(diagnostic.labels().getLast().span().end()).isEqualTo(7);
            assertThat(diagnostic.labels().getLast().message().toPlainString()).isEqualTo("first defined here");
        });
        assertThat(named.diagnostics().get(0).message().toPlainString())
                .isEqualTo("section `SERVER` is repeated; only the first one counts");
        assertThat(unnamed.diagnostics().get(1).message().toPlainString())
                .isEqualTo("section `[]` is repeated; only the first one counts");
        assertThat(unnamed.diagnostics().get(1).labels().getLast().span().start()).isZero();
        assertThat(unnamed.diagnostics().get(1).labels().getLast().span().end()).isEqualTo(2);
    }

    @Test
    @DisplayName("the other profiles keep the last bracket and report no ignored text")
    void otherProfilesKeepTheirRules() {
        final XiniParse reference = ParserSupport.parse(XiniProfile.INI_1, "r=0\n[a]b]\n[a]b]\n[s] x\n[]\n[]\n");
        final XiniParse configparser = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[a]b]\n[s] x\n");

        assertThat(ParserSupport.codes(reference))
                .containsExactly("XINI0021@20..21", "XINI1218@22..24", "XINI1218@25..27");
        assertThat(ParserSupport.codes(configparser)).containsExactly("XINI0021@10..11");
    }

    /**
     * Supplies independent rules keyed by their observable behavior.
     *
     * @return input, tree and diagnostic rows
     */
    @NotNull
    private static Stream<Arguments> rows() {
        final String opened = "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>)";
        final String sectionEntry = "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                + "ENTRY(KEY_TEXT<a> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>))))";
        return Stream.of(
                Arguments.of("blank U+0001", "[s]\na\u0001=\u00011", sectionEntry, List.of()),
                Arguments.of("blank U+001C", "[s]\na\u001C=\u001C1", sectionEntry, List.of()),
                Arguments.of("blanks around a section name", "\u0001[\u0001s\u001F]\u001C\na=1", sectionEntry,
                        List.of()),
                Arguments.of("blank U+0009", "[s]\na\t=\t1", sectionEntry, List.of()),
                Arguments.of("blank U+000B", "[s]\na\u000B=\u000B1", sectionEntry, List.of()),
                Arguments.of("blank U+000C", "[s]\na\u000C=\u000C1", sectionEntry, List.of()),
                Arguments.of("blank U+001A", "[s]\na\u001A=\u001A1", sectionEntry, List.of()),
                Arguments.of("nonblank U+00A0", "[s]\na\u00A0=\u00A01",
                        opened + " ENTRY(KEY_TEXT<a\\u00A0> EQUALS<=> PLAIN_VALUE(BARE_VALUE<\\u00A01>))))",
                        List.of()),
                Arguments.of("nonblank U+007F", "[s]\na\u007F=\u007F1",
                        opened + " ENTRY(KEY_TEXT<a\\u007F> EQUALS<=> PLAIN_VALUE(BARE_VALUE<\\u007F1>))))",
                        List.of()),
                Arguments.of("end-of-file character beside a value", "[s]\na=1\u001A", sectionEntry, List.of()),
                Arguments.of("end-of-file character on a following line", "[s]\na=1\n\u001A", sectionEntry, List.of()),
                Arguments.of("end-of-file character before a following entry", "[s]\na=1\u001A\nb=2",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<a> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>)) "
                                + "ENTRY(KEY_TEXT<b> EQUALS<=> PLAIN_VALUE(BARE_VALUE<2>))))", List.of()),
                Arguments.of("semicolon comment and hash key", "; c\n[s]\n#debug = 1",
                        opened + " ENTRY(KEY_TEXT<#debug> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>))))",
                        List.of()),
                Arguments.of("unclosed section header", "[a\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<a>)))", List.of("XINI0020@0..1")),
                Arguments.of("text after a section header", "[t] ; note\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<t> R_BRACKET<]> "
                                + "STRAY_TEXT<; note>)))", List.of("XINI1220@4..10")),
                Arguments.of("null character behind a section header", "[t]\u0000",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<t> R_BRACKET<]> "
                                + "ERROR(STRAY_TEXT<\\u0000>))))", List.of("XINI0021@3..4")),
                Arguments.of("section name ends at the first bracket", "[a]b]",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> STRAY_TEXT<b]>)))",
                        List.of("XINI1220@3..5")),
                Arguments.of("section name with an opening bracket", "[*.[ch]]",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<*.[ch> R_BRACKET<]> "
                                + "STRAY_TEXT<]>)))", List.of("XINI1220@7..8")),
                Arguments.of("delimiter behind a section header", "[a] = 1",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<a> R_BRACKET<]> STRAY_TEXT<= 1>)))",
                        List.of("XINI1220@4..7")),
                Arguments.of("bracketed key text", "[x = 1\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<x = 1>)))",
                        List.of("XINI0020@0..1")),
                Arguments.of("empty section header", "[]\nk=1\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<k> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>))))",
                        List.of("XINI1218@0..2")),
                Arguments.of("repeated empty section header", "r = 0\n[]\nb = 2\n[ ]\nc = 3\n",
                        "FILE(ROOT_SECTION(ENTRY(KEY_TEXT<r> EQUALS<=> PLAIN_VALUE(BARE_VALUE<0>))) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<b> EQUALS<=> PLAIN_VALUE(BARE_VALUE<2>))) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<c> EQUALS<=> PLAIN_VALUE(BARE_VALUE<3>))))",
                        List.of("XINI1222@0..1", "XINI1218@6..8", "XINI1221@15..18")),
                Arguments.of("closed header repeats an unclosed one", "[s\n[S]\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s>)) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<S> R_BRACKET<]>)))",
                        List.of("XINI0020@0..1", "XINI1221@4..5")),
                Arguments.of("closed empty header repeats an unclosed one", "[\n[]\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[>)) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> R_BRACKET<]>)))",
                        List.of("XINI0020@0..1", "XINI1221@2..4")),
                Arguments.of("unclosed empty headers report the missing bracket alone", "[\n[\ns",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[>)) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[>) ENTRY(KEY_TEXT<s>)))",
                        List.of("XINI0020@0..1", "XINI0020@2..3")),
                Arguments.of("sharp s names another section", "[\u00DF]\n[\u1E9E]\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<\\u00DF> R_BRACKET<]>)) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<\\u1E9E> R_BRACKET<]>)))",
                        List.of()),
                Arguments.of("several entries before the first section", "; c\na=1\nb\n",
                        "FILE(ROOT_SECTION(ENTRY(KEY_TEXT<a> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>)) "
                                + "ENTRY(KEY_TEXT<b>)))", List.of("XINI1222@4..5")),
                Arguments.of("empty equals-delimited key", "[s]\n= x\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(EQUALS<=> PLAIN_VALUE(BARE_VALUE<x>))))", List.of("XINI0024@4..5")),
                Arguments.of("indented entry is not a continuation", "[s]\nlist = a\n    b\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<list> EQUALS<=> PLAIN_VALUE(BARE_VALUE<a>)) ENTRY(KEY_TEXT<b>)))",
                        List.of()),
                Arguments.of("section names retain case", "[s]\na=1\n[S]\nb=2\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<a> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>))) "
                                + "SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<S> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<b> EQUALS<=> PLAIN_VALUE(BARE_VALUE<2>))))",
                        List.of("XINI1221@9..10")),
                Arguments.of("key names retain case", "[s]\nPort=1\nport=2\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<Port> EQUALS<=> PLAIN_VALUE(BARE_VALUE<1>)) "
                                + "ENTRY(KEY_TEXT<port> EQUALS<=> PLAIN_VALUE(BARE_VALUE<2>))))", List.of()),
                Arguments.of("undelimited key has no value", "[s]\nflag\n",
                        "FILE(SECTION(SECTION_HEADER(L_BRACKET<[> SECTION_TEXT<s> R_BRACKET<]>) "
                                + "ENTRY(KEY_TEXT<flag>)))", List.of()));
    }

    /**
     * Renders nodes and significant tokens without trivia.
     *
     * @param element root or nested syntax element
     * @return one-line compact tree
     */
    @NotNull
    private static String compact(@NotNull final SyntaxElement element) {
        if (element instanceof SyntaxToken token) {
            return token.kind().name() + '<' + escape(token.text()) + '>';
        }
        final SyntaxNode node = (SyntaxNode) element;
        final StringBuilder result = new StringBuilder(node.kind().name()).append('(');
        boolean first = true;
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement child = node.element(index);
            if (child instanceof SyntaxToken token && token.kind().equals(XiniKind.EOF.kind())) {
                continue;
            }
            if (!first) {
                result.append(' ');
            }
            result.append(compact(child));
            first = false;
        }
        return result.append(')').toString();
    }

    /**
     * Escapes non-printable and non-ASCII units in token text.
     *
     * @param text exact token text
     * @return printable deterministic spelling
     */
    @NotNull
    private static String escape(@NotNull final String text) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit >= 0x20 && unit <= 0x7E) {
                result.append(unit);
            } else {
                final String hex = Integer.toHexString(unit).toUpperCase(Locale.ROOT);
                result.append("\\u").append("0".repeat(4 - hex.length())).append(hex);
            }
        }
        return result.toString();
    }
}
