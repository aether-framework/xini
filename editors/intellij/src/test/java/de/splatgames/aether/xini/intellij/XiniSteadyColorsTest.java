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

import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.psi.tree.IElementType;
import com.intellij.testFramework.LightVirtualFile;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests that nothing changes its colour when the answer of the server arrives, except where only the server can know
 * the meaning.
 *
 * <p>The colours of the server lie above those of the lexer. So a character keeps its colour when both give it the same
 * one or when the server gives it none.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The colours of the lexer and the server together")
class XiniSteadyColorsTest {

    /**
     * Text with each place at which the server knows more than the lexer.
     */
    private static final String MEANINGS = """
            #xini 1
            #scripts allow
            unit Ticks: long { t = 1, sec = 20t }
            wait: Ticks = 40sec
            script {
                /// Picks.
                @deprecated
                fn pick(n: int) -> int {
                    let pause = 40sec;
                    match n { small @ 1 => small, _ => n }
                }
            }
            """;

    /**
     * Lines whose first look misleads: amounts, numbers that look like amounts, and words that look like modifiers.
     */
    private static final String LOOKALIKES = """
            timeout = 30s
            size = 10px
            id = 1a2b3c
            mode = 0x1F
            mask = -0b1010
            big: int = 1e5
            name: string = 3rd
            other: int? = 3rd
            mut\tfn a() = 1
            mut fn\tb() = 1
            secret -k = 1
            secret _k = 1
            @deprecated a = 1
            """;

    /**
     * Documentation comments with names that refer to something and brackets that do not.
     */
    private static final String DOCUMENTATION = """
            #xini 1.1
            //! About [a], `[b]` and [List::push].
            /// Of [a], see <https://example.org/[c]> and [text](https://example.org).
            /// - [x] done, \\[d] and [1]
            /// @see a
            /// @param x the [a]
            /// ```
            /// [a]
            /// ```
            a = 1
            """;

    /**
     * Built-in types whose values are never amounts, as alternatives of a pattern.
     */
    private static final String WITHOUT_AMOUNTS = "string|char|bool|boolean|i8|i16|i32|int|i64|long|u8|u16|u32|u64"
            + "|f32|float|f64|double|bigint|decimal|period|date|time|datetime|offsetdatetime|path|uri";

    /**
     * Colours that the server gives to a name, which the lexer cannot know.
     */
    private static final Set<TextAttributesKey> NAMES = Set.of(XiniColors.BUILTIN_TYPE, XiniColors.CONSTANT,
            XiniColors.DECORATOR, XiniColors.ENUM, XiniColors.ENUM_MEMBER, XiniColors.FIELD,
            XiniColors.FUNCTION_CALL, XiniColors.FUNCTION_DECLARATION, XiniColors.KEY, XiniColors.LOCAL_VARIABLE,
            XiniColors.METHOD_CALL, XiniColors.MODULE, XiniColors.NUMBER, XiniColors.PARAMETER, XiniColors.SECTION,
            XiniColors.STRUCT, XiniColors.TYPE, XiniColors.TYPE_PARAMETER, XiniColors.UNIT);

    /**
     * Server for all tests.
     */
    private static ServerProcess server;

    /**
     * Starts the server.
     *
     * @throws IOException if it does not start
     */
    @BeforeAll
    static void start() throws IOException {
        server = new ServerProcess();
    }

    /**
     * Ends the server.
     */
    @AfterAll
    static void stop() {
        if (server != null) {
            server.close();
        }
    }

    @Test
    @DisplayName("agree on lines that look like something else")
    void agreeOnLookalikes() throws IOException {
        final Map<String, List<String>> flickers = new TreeMap<>();
        for (final String text : List.of("#xini 1\n" + LOOKALIKES, "#xini 1.1\n" + LOOKALIKES,
                "#xini 1\n//! About.\n/// Of a.\na = 1\n", DOCUMENTATION)) {
            compare("x.xini", text, new TreeMap<>(), new EnumMap<>(XiniKind.class), flickers);
        }
        compare("x.ini", LOOKALIKES, new TreeMap<>(), new EnumMap<>(XiniKind.class), flickers);
        assertEquals(Map.of(), flickers);
    }

    @Test
    @DisplayName("agree on an amount behind each built-in type")
    void agreeBehindBuiltInTypes() throws IOException {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        int key = 0;
        for (final String type : (WITHOUT_AMOUNTS + "|duration|size").split("\\|")) {
            text.append('k').append(key++).append(": ").append(type).append(" = 3d\n");
            text.append('k').append(key++).append(": ").append(type).append("? = 5s\n");
            text.append('k').append(key++).append(": ").append(type).append(" = 4KB\n");
        }
        final Map<String, List<String>> flickers = new TreeMap<>();
        compare("x.xini", text.toString(), new TreeMap<>(), new EnumMap<>(XiniKind.class), flickers);
        assertEquals(Map.of(), flickers);
    }

    @Test
    @DisplayName("agree in every sample file")
    void agreeInTheSampleFiles() throws IOException {
        final Map<String, Integer> found = new TreeMap<>();
        final Map<XiniKind, Integer> steady = new EnumMap<>(XiniKind.class);
        final Map<String, List<String>> flickers = new TreeMap<>();
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            compare(sample.name(), sample.text(), found, steady, flickers);
        }
        assertEquals(Map.of(), flickers);
        for (final XiniKind kind : List.of(XiniKind.KEY_TEXT, XiniKind.SECTION_TEXT, XiniKind.BARE_VALUE,
                XiniKind.STRING, XiniKind.INT_LITERAL, XiniKind.SEMI_COMMENT, XiniKind.HASH_COMMENT, XiniKind.LET,
                XiniKind.KW_INCLUDE, XiniKind.SECRET, XiniKind.TEMPLATE_TEXT)) {
            assertTrue(steady.getOrDefault(kind, 0) >= 5, kind + " was compared " + steady.get(kind) + " times");
        }
    }

    @Test
    @DisplayName("differ only where the meaning decides")
    void differWhereTheMeaningDecides() throws IOException {
        final Map<String, Integer> found = new TreeMap<>();
        final Map<String, List<String>> flickers = new TreeMap<>();
        compare("x.xini", MEANINGS, found, new EnumMap<>(XiniKind.class), flickers);
        assertEquals(Map.of(), flickers);
        assertTrue(found.keySet().containsAll(List.of("AT XINI_OPERATOR", "DOC_COMMENT XINI_COMMENT",
                "IDENT XINI_DECORATOR", "IDENT XINI_FUNCTION_DECLARATION", "UNDERSCORE XINI_WILDCARD",
                "UNIT_LITERAL XINI_UNIT")), found.toString());
        assertFalse(found.containsKey("IDENT XINI_BUILTIN_TYPE"), found.toString());
    }

    @Test
    @DisplayName("agree in the preview of the settings page")
    void agreeInThePreview() throws IOException {
        final Map<String, List<String>> flickers = new TreeMap<>();
        final String text = new XiniColorSettingsPage().getDemoText().replaceAll("</?[A-Za-z]+>", "");
        compare("demo.xini", text, new TreeMap<>(), new EnumMap<>(XiniKind.class), flickers);
        assertEquals(Map.of(), flickers);
    }

    @Test
    @DisplayName("agree in broken files, in INI files and in files without a character")
    void agreeInBrokenFiles() throws IOException {
        final Map<String, List<String>> flickers = new TreeMap<>();
        final Map<String, Integer> found = new TreeMap<>();
        final Map<XiniKind, Integer> steady = new EnumMap<>(XiniKind.class);
        for (final String text : List.of("", "\n", "#xini 1\na = \"open\nb = 1\n",
                "#xini 1\na = \"\"\"\nopen\nb = 1\n", "#xini 1\nscript {\n/* open\nlet a = 1;\n",
                "#xini 1\na = ${ 1 + \nb = 2\n", "#xini 1\n[open\na = 1\n", "#xini 1\n}{)( @ \\ = ]\n",
                "#xini 1\na = \"x \\{ \"y \\{ 1 } z\" } w\"\n", "; c\n# d\nkey: value\na = \"b\"\n",
                "[s]\nscript {\nfn = 1\n}\n#if x\nlet = 2 ; c\n")) {
            compare("x.xini", text, found, steady, flickers);
            compare("x.ini", text, found, steady, flickers);
        }
        assertEquals(Map.of(), flickers);
    }

    @Test
    @DisplayName("show no script and no directive in an INI file")
    void coloursOfAnIniFile() {
        final String text = "; text\n# text\n[s]\nkey: value\na = \"b\"\n#if x\nscript {\nlet = 1\n}\n"
                + "timeout = 30s\nsize = 10px\nid = 1a2b3c\nmode = 0x1F\n";
        final List<String> colours = new ArrayList<>();
        for (final Token token : tokens("x.ini", text)) {
            if (token.colour() != null) {
                colours.add(text.substring(token.start(), token.end()) + " " + token.colour().getExternalName());
            }
        }
        assertEquals(List.of("; text XINI_COMMENT", "# text XINI_COMMENT", "s XINI_SECTION", "key: value XINI_KEY",
                "a XINI_KEY", "= XINI_OPERATOR", "\"b\" XINI_STRING",
                "#if x XINI_COMMENT", "script { XINI_KEY", "let XINI_KEY", "= XINI_OPERATOR", "1 XINI_STRING",
                "} XINI_KEY", "timeout XINI_KEY", "= XINI_OPERATOR", "30s XINI_STRING", "size XINI_KEY",
                "= XINI_OPERATOR", "10px XINI_STRING", "id XINI_KEY", "= XINI_OPERATOR", "1a2b3c XINI_STRING",
                "mode XINI_KEY", "= XINI_OPERATOR", "0x1F XINI_STRING"), colours);
    }

    /**
     * Compares the colours of one text.
     *
     * @param name name of the file
     * @param text the text
     * @param found gets each allowed difference with its number
     * @param steady gets the number of equal colours for each kind
     * @param flickers gets the places of every other difference, a few of each sort
     * @throws IOException if the server does not answer
     */
    private static void compare(@NotNull final String name, @NotNull final String text,
                                @NotNull final Map<String, Integer> found,
                                @NotNull final Map<XiniKind, Integer> steady,
                                @NotNull final Map<String, List<String>> flickers) throws IOException {
        final List<Token> tokens = tokens(name, text);
        int first = 0;
        for (final ServerProcess.Part part : server.colours(name, text)) {
            while (first < tokens.size() && tokens.get(first).end() <= part.start()) {
                first++;
            }
            for (int position = first; position < tokens.size() && tokens.get(position).start() < part.end();
                    position++) {
                final Token token = tokens.get(position);
                if (token.kind() == null) {
                    continue;
                }
                if (token.colour() == part.colour()) {
                    steady.merge(token.kind(), 1, Integer::sum);
                    continue;
                }
                final String colour = part.colour() == null ? "none" : part.colour().getExternalName();
                if (onlyTheServerKnows(token.kind(), part.colour())
                        || plainAmount(name, text, token, part.colour())
                        || quotedMember(text, token, part.colour())
                        || inOpenList(text, token, part.colour())) {
                    found.merge(token.kind() + " " + colour, 1, Integer::sum);
                } else {
                    final List<String> places = flickers.computeIfAbsent(token.kind() + " " + colour,
                            sort -> new ArrayList<>());
                    if (places.size() < 5) {
                        places.add(name + ": " + text.substring(text.lastIndexOf('\n', token.start() - 1) + 1,
                                Math.min(text.length(), part.end() + 20)));
                    }
                }
            }
        }
    }

    /**
     * Tells whether a token is an amount that the lexer leaves plain and the server reads as a text, because nothing on
     * its line says whether it is one.
     *
     * @param name name of the file
     * @param text its text
     * @param token the token
     * @param colour colour of the server
     * @return whether only the declaration of a unit could tell
     */
    private static boolean plainAmount(@NotNull final String name, @NotNull final String text,
                                       @NotNull final Token token, @Nullable final TextAttributesKey colour) {
        final String value = text.substring(token.start(), token.end());
        final String before = text.substring(text.lastIndexOf('\n', token.start()) + 1, token.start());
        return token.kind() == XiniKind.IDENT && colour == XiniColors.STRING && !name.endsWith(".ini")
                && UnitLiteralShape.split(value) != null && !value.matches("[+-]?0[xob].*")
                && !before.matches(".*:\\s*(" + WITHOUT_AMOUNTS + ")\\??\\s*=\\s*");
    }

    /**
     * Tells whether a token is a quoted name behind a dot in a script, as in {@code self."max size"}. The lexer keeps it
     * a string, because typing and deleting quotes needs to see one, and the server knows that it names a key.
     *
     * @param text the text of the file
     * @param token the token
     * @param colour colour of the server
     * @return whether the token is such a name
     */
    private static boolean quotedMember(@NotNull final String text, @NotNull final Token token,
                                        @Nullable final TextAttributesKey colour) {
        final String before = text.substring(0, token.start());
        return (token.kind() == XiniKind.STRING || token.kind() == XiniKind.RAW_STRING) && colour == XiniColors.KEY
                && before.endsWith(".") && !before.endsWith("..");
    }

    /**
     * Tells whether a token is a name behind a list that is never closed, which the server reads as a part of its text.
     *
     * @param text the text of the file
     * @param token the token
     * @param colour colour of the server
     * @return whether the token is such a name
     */
    private static boolean inOpenList(@NotNull final String text, @NotNull final Token token,
                                      @Nullable final TextAttributesKey colour) {
        final String before = text.substring(0, token.start());
        return token.kind() == XiniKind.IDENT && colour == XiniColors.STRING
                && before.lastIndexOf("= [") > before.lastIndexOf(']');
    }

    /**
     * Tells whether the meaning of a file decides about a colour.
     *
     * @param kind kind of the lexer
     * @param colour colour of the server
     * @return whether the lexer cannot know the colour
     */
    private static boolean onlyTheServerKnows(@NotNull final XiniKind kind, @Nullable final TextAttributesKey colour) {
        return switch (kind) {
            case IDENT -> NAMES.contains(colour);
            case UNDERSCORE -> colour == XiniColors.WILDCARD;
            case UNIT_LITERAL, DURATION_LITERAL, SIZE_LITERAL -> colour == XiniColors.UNIT;
            case AT -> colour == XiniColors.OPERATOR;
            // The lexer reads documentation comments in every version, so changing the version leaves no stale tokens.
            case DOC_COMMENT -> colour == XiniColors.COMMENT;
            case DOC_LINE, INNER_DOC_LINE -> colour == XiniColors.KEY;
            default -> false;
        };
    }

    /**
     * Splits a text as an editor does before the server has answered.
     *
     * @param name name of the file
     * @param text the text
     * @return its tokens, which cover every character
     */
    @NotNull
    private static List<Token> tokens(@NotNull final String name, @NotNull final String text) {
        final SyntaxHighlighter highlighter = new XiniHighlighterFactory().getSyntaxHighlighter(null,
                new LightVirtualFile(name, XiniFileType.INSTANCE, text));
        final Lexer lexer = highlighter.getHighlightingLexer();
        final List<Token> tokens = new ArrayList<>();
        int end = 0;
        lexer.start(text);
        for (IElementType type = lexer.getTokenType(); type != null; type = lexer.getTokenType()) {
            assertEquals(end, lexer.getTokenStart(), text);
            end = lexer.getTokenEnd();
            final TextAttributesKey[] colours = highlighter.getTokenHighlights(type);
            final SyntaxKind kind = XiniElementTypes.kindOf(type);
            tokens.add(new Token(lexer.getTokenStart(), end, kind == null ? null : XiniKind.KINDS.require(kind),
                    colours.length == 0 ? null : colours[0]));
            lexer.advance();
        }
        assertEquals(text.length(), end, text);
        return tokens;
    }

    /**
     * A token of the lexer.
     *
     * @param start offset of its first character
     * @param end offset after its last character
     * @param kind its kind, or {@code null} for blanks
     * @param colour its colour, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Token(int start, int end, @Nullable XiniKind kind, @Nullable TextAttributesKey colour) {
    }
}
