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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Implements one subsection view anchored directly on a root configuration or snapshot.
 *
 * <p>The view retains no published state. A configuration subsection therefore observes the configuration's current
 * state, while a snapshot subsection remains immutable. Identity combines the root view by reference with the absolute
 * subsection path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionView extends ReadView {

    /**
     * Root configuration or snapshot that supplies every state read.
     */
    @NotNull
    private final ReadView root;

    /**
     * Creates one non-root subsection view.
     *
     * @param root root configuration or snapshot view
     * @param base non-root absolute section path
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code base} is root or {@code root} is itself a subsection
     */
    SectionView(@NotNull final ReadView root, @NotNull final XiniPath base) {
        super(checkedBase(root, base));
        this.root = root;
    }

    /**
     * Validates constructor arguments in declaration order before the superclass stores the path.
     *
     * @param root possible root view
     * @param base possible subsection path
     * @return the validated non-root path
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code base} is root or {@code root} is itself a subsection
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private static XiniPath checkedBase(@NotNull final ReadView root, @NotNull final XiniPath base) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(base, "base");
        if (base.isRoot()) {
            throw new IllegalArgumentException("a subsection path must not be root");
        }
        if (root.root() != root) {
            throw new IllegalArgumentException("a subsection must be anchored on a root view");
        }
        return base;
    }

    /**
     * Reads the root view's current or immutable state.
     *
     * @return one published state from the root
     */
    @NotNull
    @Override
    public PublishedState state() {
        return this.root.state();
    }

    /**
     * Returns the directly retained root state source.
     *
     * @return root configuration or snapshot view
     */
    @NotNull
    @Override
    public ReadView root() {
        return this.root;
    }

    /**
     * Compares root identity and absolute section path.
     *
     * @param other value to compare
     * @return whether both views have the identical root and equal path
     */
    @Override
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final SectionView view
                && view.root == this.root && view.base().equals(this.base()));
    }

    /**
     * Returns the deterministic path hash.
     *
     * @return absolute-path hash
     */
    @Override
    public int hashCode() {
        return this.base().hashCode();
    }

    /**
     * Returns a bounded single-line description without values or key counts.
     *
     * @return section path and root source name
     */
    @NotNull
    @Override
    public String toString() {
        final PublishedState state = this.state();
        final String path = Bounded.oneLine(Bounded.head(this.base().toString()));
        final String source = Bounded.oneLine(Bounded.tail(state.snapshot().files().getFirst().name()));
        return "XiniSection[" + path + " in " + source + ']';
    }
}
