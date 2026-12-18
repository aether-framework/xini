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

import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.internal.live.LiveTransaction;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements one writable subsection anchored on a live configuration or transaction target view.
 *
 * <p>The view retains no published state. Reads capture state from the root on every operation, and writes resolve
 * their
 * key path once before delegating to that root. A transaction-target root is retained so explicit insertion targeting
 * also applies below subsections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveSectionView extends ReadView implements XiniLiveSection {

    /**
     * Root live state source and write delegate.
     */
    @NotNull
    private final ReadView root;

    /**
     * Creates one non-root live subsection.
     *
     * @param root root configuration or transaction view
     * @param base non-root absolute section path
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is root or the root is not a live root view
     */
    public LiveSectionView(@NotNull final ReadView root, @NotNull final XiniPath base) {
        super(checkedBase(root, base));
        this.root = root;
    }

    /**
     * Validates a live root and non-root subsection path.
     *
     * @param root possible root view
     * @param base possible subsection path
     * @return validated base
     * @throws NullPointerException if {@code root} is {@code null}
     * @throws IllegalArgumentException if the argument is not accepted
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private static XiniPath checkedBase(@NotNull final ReadView root, @NotNull final XiniPath base) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(base, "base");
        if (!(root instanceof XiniLiveSection) || root.root() != root) {
            throw new IllegalArgumentException("a live subsection must be anchored on a live root view");
        }
        if (base.isRoot()) {
            throw new IllegalArgumentException("a subsection path must not be root");
        }
        return base;
    }

    /**
     * Reads current state from the root.
     *
     * @return current or candidate state
     */
    @NotNull
    @Override
    public PublishedState state() {
        return this.root.state();
    }

    /**
     * Returns the retained root view.
     *
     * @return root configuration or transaction target view
     */
    @NotNull
    @Override
    public ReadView root() {
        return this.root;
    }

    /**
     * Creates another live subsection with the same root.
     *
     * @param absolute non-root absolute path
     * @return new live subsection
     */
    @NotNull
    @Override
    public ReadView view(@NotNull final XiniPath absolute) {
        return new LiveSectionView(this.root, absolute);
    }

    /**
     * Sets one relative key to text.
     *
     * @param path relative path
     * @param value text value
     */
    @Override
    public void set(@NotNull final String path, @NotNull final String value) {
        this.set(path, (Object) value);
    }

    /**
     * Sets one relative key to a boolean.
     *
     * @param path relative path
     * @param value boolean value
     */
    @Override
    public void set(@NotNull final String path, final boolean value) {
        this.set(path, Boolean.valueOf(value));
    }

    /**
     * Sets one relative key to an integer.
     *
     * @param path relative path
     * @param value integer value
     */
    @Override
    public void set(@NotNull final String path, final int value) {
        this.set(path, Integer.valueOf(value));
    }

    /**
     * Sets one relative key to a long integer.
     *
     * @param path relative path
     * @param value long value
     */
    @Override
    public void set(@NotNull final String path, final long value) {
        this.set(path, Long.valueOf(value));
    }

    /**
     * Sets one relative key to a float.
     *
     * @param path relative path
     * @param value float value
     */
    @Override
    public void set(@NotNull final String path, final float value) {
        this.set(path, Float.valueOf(value));
    }

    /**
     * Sets one relative key to a double.
     *
     * @param path relative path
     * @param value double value
     */
    @Override
    public void set(@NotNull final String path, final double value) {
        this.set(path, Double.valueOf(value));
    }

    /**
     * Sets one relative key from a Java carrier.
     *
     * @param path relative dotted path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void set(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        this.set(XiniPath.parse(path), value);
    }

    /**
     * Sets one relative key from a parsed path.
     *
     * @param path relative path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void set(@NotNull final XiniPath path, @NotNull final Object value) {
        this.live().set(LiveConfig.requireKey(Objects.requireNonNull(path, "path"), this.base()), value);
    }

    /**
     * Sets the key of a schema declaration whose path is relative to this view.
     *
     * @param <T> Java type of the key
     * @param key typed key declaration
     * @param value value of the key's Java type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public <T> void set(@NotNull final XiniKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(key, "key");
        final XiniPath absolute = LiveConfig.requireKey(key.path(), this.base());
        if (this.root instanceof final LiveTransaction transaction) {
            transaction.setKey(absolute, key, value);
        } else {
            ((LiveConfig) this.root).setKey(absolute, key, value);
        }
    }

    /**
     * Tries one relative set.
     *
     * @param path relative dotted path
     * @param value Java carrier
     * @return candidate or publication result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniEditResult trySet(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), this.base());
        return this.live().trySet(absolute.toString(), value);
    }

    /**
     * Removes one relative key.
     *
     * @param path relative dotted path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void remove(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), this.base());
        this.live().remove(absolute.toString());
    }

    /**
     * Resets one relative key.
     *
     * @param path relative dotted path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void reset(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), this.base());
        this.live().reset(absolute.toString());
    }

    /**
     * Replaces one relative computed expression.
     *
     * @param path relative dotted path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void replaceScript(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), this.base());
        this.live().replaceScript(absolute.toString(), value);
    }

    /**
     * Returns writability for one relative key.
     *
     * @param path relative dotted path
     * @return current verdict
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniWritability writability(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), this.base());
        return this.live().writability(absolute.toString());
    }

    /**
     * Returns a nested live subsection for dotted text.
     *
     * @param path relative section path
     * @return live subsection
     */
    @NotNull
    @Override
    public XiniLiveSection section(@NotNull final String path) {
        return (XiniLiveSection) super.section(path);
    }

    /**
     * Returns a nested live subsection for a parsed path.
     *
     * @param path relative section path
     * @return live subsection
     */
    @NotNull
    @Override
    public XiniLiveSection section(@NotNull final XiniPath path) {
        return (XiniLiveSection) super.section(path);
    }

    /**
     * Returns immediate live child sections.
     *
     * @return immutable live views
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<? extends XiniLiveSection> sections() {
        final List<XiniPath> children = this.state().childSections(this.base());
        final List<XiniLiveSection> result = new ArrayList<>(children.size());
        for (final XiniPath child : children) {
            result.add((XiniLiveSection) this.view(child));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the root as its live interface.
     *
     * @return live root view
     */
    @NotNull
    private XiniLiveSection live() {
        return (XiniLiveSection) this.root;
    }

    /**
     * Compares root identity and absolute path.
     *
     * @param other candidate value
     * @return whether both views share root and path
     */
    @Override
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LiveSectionView view
                && view.root == this.root && view.base().equals(this.base()));
    }

    /**
     * Hashes the absolute path deterministically.
     *
     * @return path hash
     */
    @Override
    public int hashCode() {
        return this.base().hashCode();
    }

    /**
     * Returns section path and root file without values.
     *
     * <p>Never throws: a section taken from a transaction that has ended, or read on another thread,
     * reports only its path.
     *
     * @return bounded section summary
     */
    @NotNull
    @Override
    public String toString() {
        final String path = Bounded.oneLine(Bounded.head(this.base().toString()));
        final PublishedState state;
        try {
            state = this.state();
        } catch (final IllegalStateException closed) {
            return "XiniSection[" + path + " closed]";
        }
        final String source = Bounded.oneLine(Bounded.tail(state.snapshot().files().getFirst().name()));
        return "XiniSection[" + path + " in " + source + ']';
    }
}
