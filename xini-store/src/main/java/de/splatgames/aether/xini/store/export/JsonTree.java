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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The tree of path segments that a JSON export is written from.
 *
 * <p>A path in XINI is a key and a section at the same time: {@code a = 1} beside {@code a.b = 2} makes {@code a} a
 * value with children. A node therefore holds an optional content and ordered children; the sink writes a node with
 * both as an object whose first member is {@code "$value"}. Children keep the order in which they were inserted.
 *
 * <p>A segment becomes a member name through {@link #memberName(String)}: a segment that starts with {@code $} gets one
 * more {@code $}. That rule is total and injective, so the member {@code "$value"} can only be the content of its
 * node and two segments never share a name. Every node creation is charged to the budget before the node exists, so a
 * path of many segments cannot allocate past the output limit.
 *
 * <p>This type and {@link JsonSink} are the only files of the module that import the JSON library. Instances are
 * confined to one export.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonTree {

    /**
     * The member name of the content of a node that also has children.
     */
    static final String VALUE_MEMBER = "$value";

    /**
     * The root object.
     */
    @NotNull
    private final Node root = new Node();

    /**
     * The budget that node creation is charged to.
     */
    @NotNull
    private final ExportBudget budget;

    /**
     * Creates an empty tree.
     *
     * @param budget the budget that node creation is charged to
     */
    JsonTree(@NotNull final ExportBudget budget) {
        this.budget = budget;
    }

    /**
     * Returns the root object.
     *
     * @return the root node; it never holds content
     */
    @NotNull
    Node root() {
        return this.root;
    }

    /**
     * Maps a path segment to its member name.
     *
     * @param segment the segment
     * @return the segment, with one more {@code $} in front when it starts with {@code $}
     */
    @NotNull
    static String memberName(@NotNull final String segment) {
        return segment.startsWith("$") ? "$" + segment : segment;
    }

    /**
     * Inserts a key, or an empty section when {@code content} is {@code null}.
     *
     * @param path the path of the key or section
     * @param content what is written for the key, or {@code null} for a section without a key
     * @throws ExportBudget.Exceeded if a created node passes the output limit
     */
    void insert(@NotNull final XiniPath path, @Nullable final ExportContent content) {
        Node current = this.root;
        for (final String segment : path.segments()) {
            final String member = memberName(segment);
            Node child = current.children.get(member);
            if (child == null) {
                this.budget.charge(member.length() + 3L);
                child = new Node();
                current.children.put(member, child);
            }
            current = child;
        }
        if (content != null) {
            current.content = content;
            current.path = path;
        }
    }

    /**
     * One node of the tree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Node {

        /**
         * The children in insertion order, by member name.
         */
        @NotNull
        private final Map<String, Node> children = new LinkedHashMap<>();

        /**
         * The path of the key that gives the node its content, or {@code null}.
         */
        @Nullable
        private XiniPath path;

        /**
         * What is written for the node itself, or {@code null}.
         */
        @Nullable
        private ExportContent content;

        /**
         * Creates an empty node.
         */
        private Node() {
            // all state is assigned by the tree
        }

        /**
         * Returns the children.
         *
         * @return the children by member name, in insertion order
         */
        @NotNull
        Map<String, Node> children() {
            return this.children;
        }

        /**
         * Returns the content of the node itself.
         *
         * @return the content, or {@code null} for a node that is only a section
         */
        @Nullable
        ExportContent content() {
            return this.content;
        }

        /**
         * Returns the path of the key that gave the node its content.
         *
         * @return the path, or {@code null} when the node has no content
         */
        @Nullable
        XiniPath path() {
            return this.path;
        }
    }
}
