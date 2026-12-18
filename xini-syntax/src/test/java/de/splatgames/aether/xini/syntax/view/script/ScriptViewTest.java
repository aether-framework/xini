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

package de.splatgames.aether.xini.syntax.view.script;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.parse.ScriptParseSupport;
import org.jetbrains.annotations.NotNull;

/**
 * Provides structured syntax nodes shared by script-view tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptViewTest {

    /**
     * Prevents construction of the stateless utility.
     */
    private ScriptViewTest() {
    }

    /**
     * Parses one computed body and casts its first matching descendant.
     *
     * @param <V> requested view type
     * @param body script body source
     * @param type view descriptor
     * @return first matching view
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static <V extends AstView> V view(@NotNull final String body, @NotNull final ViewType<V> type) {
        final SyntaxNode node = node(body, type);
        return type.cast(node);
    }

    /**
     * Parses one computed body and returns its first matching descendant node.
     *
     * @param <V> requested view type
     * @param body script body source
     * @param type view descriptor
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static <V extends AstView> SyntaxNode node(@NotNull final String body, @NotNull final ViewType<V> type) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("x = ${ " + body + " }\n");
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (type.accepts(node.kind())) {
                return node;
            }
        }
        throw new AssertionError("test tree has no node accepted by the requested view type");
    }

    /**
     * Finds the first node with one declaration kind.
     *
     * @param body script body source
     * @param kind expected declaration kind
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static SyntaxNode node(@NotNull final String body, @NotNull final XiniKind kind) {
        return documentNode("x = ${ " + body + " }\n", kind);
    }

    /**
     * Parses one complete structured document and casts its first matching descendant.
     *
     * @param <V> requested view type
     * @param source complete XINI source
     * @param type view descriptor
     * @return first matching view
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static <V extends AstView> V documentView(@NotNull final String source, @NotNull final ViewType<V> type) {
        return type.cast(documentNode(source, type));
    }

    /**
     * Parses one complete structured document and returns its first matching descendant node.
     *
     * @param <V> requested view type
     * @param source complete XINI source
     * @param type view descriptor
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static <V extends AstView> SyntaxNode documentNode(@NotNull final String source,
            @NotNull final ViewType<V> type) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(source);
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (type.accepts(node.kind())) {
                return node;
            }
        }
        throw new AssertionError("test tree has no node accepted by the requested view type");
    }

    /**
     * Parses one complete structured document and finds the first node with one kind.
     *
     * @param source complete XINI source
     * @param kind expected node kind
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static SyntaxNode documentNode(@NotNull final String source, @NotNull final XiniKind kind) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(source);
        return descendant(parsed.tree().root(), kind);
    }

    /**
     * Parses one complete document with the public opaque default and finds the first node with one kind.
     *
     * @param source complete XINI source
     * @param kind expected node kind
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    public static SyntaxNode opaqueNode(@NotNull final String source, @NotNull final XiniKind kind) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("view-test.xini", source));
        return descendant(XiniLanguage.xini().parse(unit).tree().root(), kind);
    }

    /**
     * Finds the first descendant of one kind.
     *
     * @param root search root
     * @param kind expected node kind
     * @return first matching syntax node
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    private static SyntaxNode descendant(@NotNull final SyntaxNode root, @NotNull final XiniKind kind) {
        for (final SyntaxNode node : root.descendants()) {
            if (node.kind().equals(kind.kind())) {
                return node;
            }
        }
        throw new AssertionError("test tree has no " + kind.name() + " node");
    }
}
