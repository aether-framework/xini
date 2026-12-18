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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Indexes section inheritance and same-file protective modifier union by path prefix.
 *
 * <p>The trie materializes only prefixes needed by a modified header or protected definition. Child maps are used only
 * for lookup and are never iterated into observable output. All walks are iterative and bounded by the path length.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModifierScope {

    /**
     * Override-control modifiers.
     */
    @NotNull
    private static final Set<XiniModifier> CONTROL = Set.of(XiniModifier.OPEN, XiniModifier.FINAL);
    /**
     * Root trie node.
     */
    @NotNull
    private final Node root;
    /**
     * Whether any indexed set mentions {@code secret}.
     */
    private final boolean mentionsSecret;

    /**
     * Stores one completed scope.
     *
     * @param root trie root
     * @param mentionsSecret whether any indexed set mentions secret
     */
    private ModifierScope(@NotNull final Node root, final boolean mentionsSecret) {
        this.root = root;
        this.mentionsSecret = mentionsSecret;
    }

    /**
     * Creates an empty mutable builder.
     *
     * @return a new builder
     */
    @NotNull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Reports whether the scope indexes no inheritable or protective modifier.
     *
     * @return whether the root has no children
     */
    boolean isEmpty() {
        return this.root.children.isEmpty() && this.root.below.isEmpty() && this.root.own.isEmpty();
    }

    /**
     * Reports whether any indexed header or entry mentions {@code secret}.
     *
     * @return whether secret-position scanning can be necessary
     */
    public boolean mentionsSecret() {
        return this.mentionsSecret;
    }

    /**
     * Returns the union written by headers of exactly one section path.
     *
     * @param section non-root section path
     * @return immutable united header modifiers, empty when no indexed header exists
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    public ModifierSet unitedAt(@NotNull final XiniPath section) {
        final Node node = this.node(Objects.requireNonNull(section, "section"));
        return node == null ? ModifierSet.empty() : node.below;
    }

    /**
     * Returns modifiers inherited from proper path prefixes.
     *
     * @param path key or section path
     * @return folded inherited modifiers
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public ModifierSet inheritedAbove(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        return this.fold(path, Math.max(0, path.length() - 1));
    }

    /**
     * Returns modifiers inherited by entries that stand in one section.
     *
     * @param section section path
     * @return folded modifiers through the section itself
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    public ModifierSet inheritedBy(@NotNull final XiniPath section) {
        Objects.requireNonNull(section, "section");
        if (section.length() == 0) {
            return apply(ModifierSet.empty(), this.root.below);
        }
        return this.fold(section, section.length());
    }

    /**
     * Returns protective modifiers written by definitions of exactly one key path.
     *
     * @param key absolute key path
     * @return first-written protective modifiers of other definitions and the supplied definition
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public ModifierSet ownAt(@NotNull final XiniPath key) {
        final Node node = this.node(Objects.requireNonNull(key, "key"));
        return node == null ? ModifierSet.empty() : node.own;
    }

    /**
     * Computes one definition's effective set within its file.
     *
     * <p>Written override control replaces inherited {@code open}; inherited {@code final} remains effective against a
     * written {@code open}. Definition modifiers are never inherited. Protective modifiers written by another
     * definition of the same path are sticky.
     *
     * @param key absolute key path
     * @param written modifiers written on this definition
     * @return effective set containing every written modifier
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public ModifierSet effective(@NotNull final XiniPath key, @NotNull final ModifierSet written) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(written, "written");
        final ModifierSet inherited = this.inheritedAbove(key);
        ModifierSet result = written.union(inherited.without(XiniModifier.OPEN).without(XiniModifier.FINAL));
        if (written.contains(XiniModifier.OPEN) || written.contains(XiniModifier.FINAL)) {
            if (written.contains(XiniModifier.OPEN) && !written.contains(XiniModifier.FINAL)
                    && inherited.contains(XiniModifier.FINAL)) {
                result = result.with(XiniModifier.FINAL,
                        Objects.requireNonNull(inherited.site(XiniModifier.FINAL), "inherited final site"));
            }
        } else {
            result = result.union(inherited.retain(CONTROL));
        }
        final Node exact = this.node(key);
        return exact == null ? result : result.union(exact.own);
    }

    /**
     * Folds header sets over the first {@code count} segments.
     *
     * @param path path whose prefix chain is traversed
     * @param count number of segments to include
     * @return inherited modifier state
     */
    @NotNull
    private ModifierSet fold(@NotNull final XiniPath path, final int count) {
        Node node = this.root;
        ModifierSet result = path.length() == 0 ? ModifierSet.empty() : apply(ModifierSet.empty(), node.below);
        for (int index = 0; index < count; index++) {
            node = node.children.get(path.segments().get(index));
            if (node == null) {
                break;
            }
            result = apply(result, node.below);
        }
        return result;
    }

    /**
     * Applies one header level to inherited state.
     *
     * @param inherited state inherited before this level
     * @param below united modifiers at this level
     * @return folded state
     */
    @NotNull
    private static ModifierSet apply(@NotNull final ModifierSet inherited, @NotNull final ModifierSet below) {
        ModifierSet result = inherited.union(below.without(XiniModifier.OPEN).without(XiniModifier.FINAL));
        if (result.contains(XiniModifier.FINAL)) {
            return result;
        }
        if (below.contains(XiniModifier.FINAL)) {
            result = result.without(XiniModifier.OPEN).with(XiniModifier.FINAL,
                    Objects.requireNonNull(below.site(XiniModifier.FINAL), "final site"));
        } else if (below.contains(XiniModifier.OPEN)) {
            result = result.without(XiniModifier.OPEN).union(below.retain(Set.of(XiniModifier.OPEN)));
        }
        return result;
    }

    /**
     * Looks up an exact trie node without allocation.
     *
     * @param path path to find
     * @return node, or {@code null} when a prefix is absent
     */
    @Nullable
    private Node node(@NotNull final XiniPath path) {
        Node node = this.root;
        for (final String segment : path.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                return null;
            }
        }
        return node;
    }

    /**
     * Builds one scope before the entry walk begins.
     *
     * <p>The builder is confined to one thread. Calling {@link #build()} does not copy the bounded trie; callers stop
     * mutating the builder after that call.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {
        /**
         * Mutable trie root.
         */
        @NotNull
        private final Node root = new Node();
        /**
         * Whether any supplied set contains secret.
         */
        private boolean mentionsSecret;

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Records a modifier list that can require value-position masking.
         *
         * <p>The list is recorded before its enclosing key or section path is decoded, because a malformed path can
         * still leave a secret-positioned value that must be masked.
         *
         * @param written modifiers read from one syntax item
         * @throws NullPointerException if {@code written} is {@code null}
         */
        public void observe(@NotNull final ModifierSet written) {
            Objects.requireNonNull(written, "written");
            this.mentionsSecret |= written.contains(XiniModifier.SECRET);
        }

        /**
         * Adds inheritable modifiers from one section header.
         *
         * @param path absolute section path
         * @param written modifiers written on the header
         * @throws NullPointerException if an argument is {@code null}
         */
        public void header(@NotNull final XiniPath path, @NotNull final ModifierSet written) {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(written, "written");
            final ModifierSet kept = written.without(XiniModifier.OVERRIDE).without(XiniModifier.REQUIRED);
            if (kept.isEmpty()) {
                return;
            }
            final Node node = this.create(path);
            node.below = node.below.union(kept);
            this.mentionsSecret |= kept.contains(XiniModifier.SECRET);
        }

        /**
         * Adds protective modifiers written by one definition.
         *
         * @param path absolute key path
         * @param written modifiers written on the definition
         * @throws NullPointerException if an argument is {@code null}
         */
        public void entry(@NotNull final XiniPath path, @NotNull final ModifierSet written) {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(written, "written");
            final ModifierSet kept = written.protective();
            if (kept.isEmpty()) {
                return;
            }
            final Node node = this.create(path);
            node.own = node.own.union(kept);
            this.mentionsSecret |= kept.contains(XiniModifier.SECRET);
        }

        /**
         * Completes the scope over the builder's trie.
         *
         * @return immutable-use scope
         */
        @NotNull
        public ModifierScope build() {
            return new ModifierScope(this.root, this.mentionsSecret);
        }

        /**
         * Creates missing nodes along a path.
         *
         * @param path path to materialize
         * @return exact path node
         */
        @NotNull
        private Node create(@NotNull final XiniPath path) {
            Node node = this.root;
            for (final String segment : path.segments()) {
                node = node.children.computeIfAbsent(segment, ignored -> new Node());
            }
            return node;
        }
    }

    /**
     * Stores child lookup and modifier facts for one materialized prefix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {
        /**
         * Child nodes by normalized segment.
         */
        @NotNull
        private final Map<String, Node> children = new HashMap<>();
        /**
         * United inheritable header modifiers at this path.
         */
        @NotNull
        private ModifierSet below = ModifierSet.empty();
        /**
         * United same-path protective definition modifiers.
         */
        @NotNull
        private ModifierSet own = ModifierSet.empty();

        /**
         * Creates one empty node.
         */
        private Node() {
        }
    }
}
