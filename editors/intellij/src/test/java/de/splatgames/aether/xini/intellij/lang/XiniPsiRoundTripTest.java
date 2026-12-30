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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.lang.ASTNode;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiBuilderFactory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.impl.source.tree.LeafElement;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenBuilder;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests that the platform's tree of a file has the text and the nodes of the parser's tree.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The platform's tree")
class XiniPsiRoundTripTest {

    /**
     * Kind of the nodes in the trees written by hand.
     */
    @NotNull
    private static final SyntaxKind ERROR = XiniKind.KINDS.kind(XiniKind.ERROR);

    /**
     * Kind of the visible tokens in the trees written by hand.
     */
    @NotNull
    private static final SyntaxKind BRACKET = XiniKind.KINDS.kind(XiniKind.L_BRACKET);

    /**
     * Project of all files.
     */
    private static PlatformProject platform;

    @BeforeAll
    static void start() {
        platform = new PlatformProject();
    }

    @AfterAll
    static void stop() {
        platform.close();
    }

    /**
     * Compares the tree of a file with the parser's.
     *
     * @param name name of the file
     * @param text text of the file
     * @param path name of the text for a failure
     */
    private static void assertSameTree(@NotNull final String name, @NotNull final String text,
                                       @NotNull final String path) {
        final PsiFile file = platform.file(name, text);
        final ASTNode tree = file.getNode();
        assertEquals(text, joined(tree), path);
        assertEquals(text.length(), tree.getTextLength(), path);
        ParserNodes.assertSame(XiniTreeSource.parse(text, name, false, () -> {
        }), below(tree, path), text, path);
    }

    /**
     * Joins the texts of the leaves, so that a gap cannot hide.
     *
     * @param tree tree of a file
     * @return the joined text
     */
    @NotNull
    private static String joined(@NotNull final ASTNode tree) {
        final StringBuilder text = new StringBuilder();
        ASTNode node = tree;
        while (node != null) {
            if (node.getFirstChildNode() != null) {
                node = node.getFirstChildNode();
                continue;
            }
            assertEquals(text.length(), node.getStartOffset());
            text.append(node.getText());
            node = behind(node, tree);
        }
        return text.toString();
    }

    /**
     * Returns the node behind a node and everything below it.
     *
     * @param node node to leave
     * @param tree tree not to leave
     * @return the next node, or {@code null} at the end of the tree
     */
    private static ASTNode behind(@NotNull final ASTNode node, @NotNull final ASTNode tree) {
        ASTNode current = node;
        while (current != tree && current.getTreeNext() == null) {
            current = current.getTreeParent();
        }
        return current == tree ? null : current.getTreeNext();
    }

    /**
     * Lists the nodes with children and the empty ones, and checks that there is one directly below the file.
     *
     * @param tree tree of a file
     * @param path name of the text for a failure
     * @return the nodes, each before those below it
     */
    @NotNull
    private static List<ParserNodes.Node> below(@NotNull final ASTNode tree, @NotNull final String path) {
        final List<ParserNodes.Node> nodes = new ArrayList<>();
        int top = 0;
        final Map<ASTNode, Integer> positions = new IdentityHashMap<>();
        for (ASTNode node = tree.getFirstChildNode(); node != null; ) {
            if (!(node instanceof LeafElement)) {
                final Integer parent = positions.get(node.getTreeParent());
                positions.put(node, nodes.size());
                top += node.getTreeParent() == tree ? 1 : 0;
                final SyntaxKind kind = XiniElementTypes.kindOf(node.getElementType());
                assertNotNull(kind, path);
                nodes.add(new ParserNodes.Node(kind.name(), parent == null ? -1 : parent, node.getStartOffset(),
                        node.getStartOffset() + node.getTextLength()));
            }
            node = node.getFirstChildNode() != null ? node.getFirstChildNode() : behind(node, tree);
        }
        assertEquals(1, top, path);
        return nodes;
    }

    @Test
    @DisplayName("has the nodes and the text of every sample file")
    void copiesEverySample() {
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            assertSameTree(sample.name(), sample.text(), sample.path());
        }
    }

    @Test
    @DisplayName("has the nodes of a file that ends anywhere")
    void copiesEveryPrefix() {
        for (final SampleFiles.Sample sample : SampleFiles.ten()) {
            for (int length = 0; length < sample.text().length(); length += 3) {
                assertSameTree(sample.name(), sample.text().substring(0, length), sample.path() + " until " + length);
            }
        }
    }

    @ParameterizedTest
    @DisplayName("has one node below the file, also without anything in it")
    @ValueSource(strings = {"", " ", "\n\n", "  \n", "# only a comment", "\n# one\n\n; two\n", "a", "a = [1, , 2]",
            "a = {", "[", "a =  \nb = 1\n", "a = ${ }", "a\0b = \0", "f(", "a = [ # why\n"})
    void copiesRareTexts(@NotNull final String text) {
        assertSameTree("x.xini", text, text);
    }

    @ParameterizedTest
    @DisplayName("keeps carriage returns and a byte order mark")
    @ValueSource(strings = {"#xini 1\r\n[s]\r\na = [1,\r\n    2]\r\nscript {\r\n    fn f() {\r\n        1\r\n    }\r\n}\r\n",
            "a = 1\rb = 2\r", "\uFEFF", "\uFEFF#xini 1\n[s]\na = 1\n", "\uFEFF#xini 1\r\n[s]\r\na = 1\r\n"})
    void copiesWindowsTexts(@NotNull final String text) {
        assertSameTree("x.xini", text, text);
        assertSameTree("x.ini", text, text);
    }

    @Test
    @DisplayName("needs no deep stack for 5,000 open brackets")
    void copiesDeepNesting() {
        assertSameTree("x.xini", "a = " + "[".repeat(5_000), "brackets");
    }

    /**
     * Writes a tree {@code [ blanks (nothing) blanks ]} by hand and returns the range of its middle node.
     *
     * @param before kind and text of what precedes the middle node, or an empty text
     * @param after kind and text of what follows the middle node, or an empty text
     * @param last whether the text ends there, without a second bracket
     * @return range of the middle node, and the text of the tree
     */
    @NotNull
    private static String middle(@NotNull final String before, @NotNull final String after, final boolean last) {
        final GreenBuilder builder = GreenBuilder.create();
        builder.startNode(ERROR);
        builder.token(BRACKET, "[", List.of(), List.of());
        builder.startNode(ERROR);
        builder.token(BRACKET, "", trivia(before), trivia(after));
        builder.finishNode();
        if (!last) {
            builder.token(BRACKET, "[", List.of(), List.of());
        }
        builder.finishNode();
        final SyntaxNode root = SyntaxTree.detached(builder.finish()).root();
        final XiniTreeTokens tokens = XiniTreeTokens.of(root);
        final String text = "[" + before + after + (last ? "" : "[");
        final IElementType file = XiniFileElementType.INSTANCE;
        final PsiBuilder target = PsiBuilderFactory.getInstance().createBuilder(new XiniParserDefinition(),
                new XiniTreeLexer((@NotNull final CharSequence whole) -> tokens), text);
        final ASTNode tree = XiniPsiTree.build(target, root, tokens, file);
        assertEquals(text, tree.getText());
        final ParserNodes.Node node = below(tree, text).get(1);
        return node.start() + "-" + node.end();
    }

    /**
     * Makes a list of one blank or comment.
     *
     * @param text its text, or an empty text for none
     * @return the list
     */
    @NotNull
    private static List<GreenTrivia> trivia(@NotNull final String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        final XiniKind kind = text.startsWith("#") ? XiniKind.LINE_COMMENT : XiniKind.WHITESPACE;
        return List.of(new GreenTrivia(XiniKind.KINDS.kind(kind), text));
    }

    @Test
    @DisplayName("keeps a node without a character before a blank")
    void keepsBeforeABlank() {
        assertEquals("1-1", middle("", "  ", false));
    }

    @Test
    @DisplayName("keeps a node without a character behind a blank")
    void keepsBehindABlank() {
        assertEquals("3-3", middle("  ", "", false));
    }

    @Test
    @DisplayName("keeps a node without a character between two blanks")
    void keepsBetweenBlanks() {
        assertEquals("3-3", middle("  ", "   ", false));
    }

    @Test
    @DisplayName("keeps a node without a character before the end of a line")
    void keepsBeforeALineEnd() {
        assertEquals("1-1", middle("", "\n", false));
    }

    @Test
    @DisplayName("keeps a node without a character on either side of a comment")
    void keepsBesideAComment() {
        assertEquals("1-1", middle("", "# c", false));
        assertEquals("4-4", middle("# c", "", false));
        assertEquals("4-4", middle("# c", " ", false));
        assertEquals("2-2", middle(" ", "# c", false));
    }

    @Test
    @DisplayName("keeps a node without a character at the end of the file")
    void keepsAtTheEnd() {
        assertEquals("1-1", middle("", "", true));
        assertEquals("1-1", middle("", "  ", true));
        assertEquals("3-3", middle("  ", "", true));
        assertEquals("3-3", middle("  ", "  ", true));
    }

    @Test
    @DisplayName("reads a text without a file like a file")
    void parsesATextAlone() {
        final String text = "\n# why\na =  1  # one\n[s]\nb =\n";
        final XiniParserDefinition definition = new XiniParserDefinition();
        final PsiBuilder builder =
                PsiBuilderFactory.getInstance().createBuilder(definition, definition.createLexer(null), text);
        final ASTNode tree = definition.createParser(null).parse(XiniFileElementType.INSTANCE, builder);
        assertEquals(text, tree.getText());
        ParserNodes.assertSame(XiniTreeSource.parse(text, "x.xini", false, () -> {
        }), below(tree, text), text, text);
    }

    @Test
    @DisplayName("has no names, references or errors of its own and shows no text of the file")
    void leavesTheMeaningToTheServer() {
        final PsiFile file = platform.file("x.xini", "secret token = \"hunter2\"\n[s\nport = \n");
        final List<PsiElement> elements = new ArrayList<>();
        elements.add(file.getFirstChild());
        for (int position = 0; position < elements.size(); position++) {
            elements.addAll(List.of(elements.get(position).getChildren()));
        }
        assertFalse(elements.size() < 3, elements::toString);
        for (final PsiElement element : elements) {
            assertFalse(element instanceof PsiNamedElement, element::toString);
            assertFalse(element instanceof PsiErrorElement, element::toString);
            assertNull(element.getReference());
            assertEquals(0, element.getReferences().length);
            assertFalse(element.toString().contains("hunter2"));
        }
        assertFalse(file.toString().contains("hunter2"));
    }
}
