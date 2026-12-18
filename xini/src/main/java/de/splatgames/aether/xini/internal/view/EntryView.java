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

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements an immutable entry view over a loaded entry or an in-memory insertion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EntryView implements XiniEntry {

    /**
     * State used to render a denied computed read.
     */
    @NotNull
    private final PublishedState state;

    /**
     * Absolute entry path.
     */
    @NotNull
    private final XiniPath path;

    /**
     * Loaded entry, or null for an in-memory insertion.
     */
    @Nullable
    private final ResolvedEntry entry;

    /**
     * Accessed value, or null when a computed value is denied.
     */
    @Nullable
    private final XiniValue value;

    /**
     * Value loaded from the file graph before live changes.
     */
    @Nullable
    private final XiniValue fileValue;

    /**
     * Visible loaded or synthetic origin.
     */
    @NotNull
    private final XiniOrigin origin;

    /**
     * Origins of non-winning definitions, nearest first.
     */
    @NotNull
    private final @Unmodifiable List<XiniOrigin> overridden;

    /**
     * Whether the visible value is a denied or text-mode computed expression.
     */
    private final boolean computed;

    /**
     * Whether the visible state differs from the loaded file graph.
     */
    private final boolean modified;

    /**
     * The computed read whose script runs on the first {@link #value()}, or {@code null} when the value is fixed.
     */
    @Nullable
    private final EntryRead pending;

    /**
     * Creates one entry view backed by a loaded entry.
     *
     * @param state published state
     * @param entry resolved entry
     * @param value accessed value, or null for a denied computed value
     * @throws NullPointerException if {@code state} or {@code entry} is {@code null}
     */
    public EntryView(@NotNull final PublishedState state, @NotNull final ResolvedEntry entry,
              @Nullable final XiniValue value) {
        this(state, Objects.requireNonNull(entry, "entry").path(), entry, value, computed(entry), null);
    }

    /**
     * Creates one entry view for a fixed published state.
     *
     * @param state published state
     * @param path absolute path
     * @param entry loaded entry or {@code null} for an in-memory insertion
     * @param value accessed value, or null for a denied computed value
     * @param computed whether the current value is computed
     * @param pending computed read evaluated by {@link #value()} against {@code state}, or {@code null}
     * @throws NullPointerException if {@code state} or {@code path} is {@code null}
     */
    public EntryView(@NotNull final PublishedState state, @NotNull final XiniPath path,
              @Nullable final ResolvedEntry entry, @Nullable final XiniValue value, final boolean computed,
              @Nullable final EntryRead pending) {
        this.state = Objects.requireNonNull(state, "state");
        this.pending = pending;
        this.path = Objects.requireNonNull(path, "path");
        this.entry = entry;
        this.value = value;
        this.computed = computed;
        this.modified = state.isModified(path);
        this.fileValue = state.fileValue(path);
        this.origin = state.origin(path);
        final List<XiniOrigin> origins = new ArrayList<>();
        if (entry != null) {
            final List<KeyProvenance> provenance = entry.provenance();
            for (int index = provenance.size() - 1; index >= 0; index--) {
                final KeyProvenance occurrence = provenance.get(index);
                if (!occurrence.isWinner()) {
                    origins.add(occurrence.origin());
                }
            }
        }
        this.overridden = List.copyOf(origins);
    }

    /**
     * Reports whether a loaded entry stores a script, including behind a secret wrapper.
     *
     * @param entry loaded entry
     * @return computed flag
     */
    private static boolean computed(@NotNull final ResolvedEntry entry) {
        final XiniValue stored = entry.value();
        final XiniValue revealed = SecretPayloads.unmask(stored);
        return revealed instanceof XiniValue.Script;
    }

    /**
     * Returns the resolved path.
     *
     * @return absolute non-root path
     */
    @NotNull
    @Override
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the terminal path segment.
     *
     * @return decoded key name
     */
    @NotNull
    @Override
    public String key() {
        return this.path.last();
    }

    /**
     * Returns the untyped value, evaluating a computed key against the state this entry was taken from.
     *
     * <p>The state memoises the result, so a second call evaluates nothing.
     *
     * @return accessed, possibly masked value
     * @throws XiniScriptDeniedException if the computed value is denied
     * @throws XiniScriptFailedException if the script of the computed value fails
     * @throws XiniMissingKeyException if the script of the computed value evaluates to {@code None}
     */
    @NotNull
    @Override
    public XiniValue value() {
        if (this.value != null) {
            return this.value;
        }
        if (this.pending != null) {
            final EntryRead read = ReadView.evaluate(this.state, XiniPath.root(), this.pending, "entry");
            if (read.kind() == EntryRead.Kind.ABSENT) {
                throw Exceptions.missingKey(
                        AccessFailures.computedNone(this.state, XiniPath.root(), this.path, "entry"), this.path, null);
            }
            return TypedReads.value(read);
        }
        final Failure failure = AccessFailures.scriptDenied(this.state, this.path, "entry");
        throw Exceptions.scriptDenied(failure, this.path, AccessFailures.scriptMode(this.state, this.path));
    }

    /**
     * Returns the declaration type or the accessed value type.
     *
     * @return immutable XINI type
     */
    @NotNull
    @Override
    public XiniType type() {
        if (this.entry != null && this.entry.declaredType() != null) {
            return Objects.requireNonNull(this.entry.declaredType(), "declaredType");
        }
        if (this.value != null) {
            return this.value.type();
        }
        final XiniValue stored = Objects.requireNonNull(Objects.requireNonNull(this.entry, "computed entry").value(),
                "computed value");
        return stored.type();
    }

    /**
     * Reports whether the visible value is a computed expression.
     *
     * @return computed flag
     */
    @Override
    public boolean isComputed() {
        return this.computed;
    }

    /**
     * Reports whether the entry differs from the loaded file graph.
     *
     * @return modification flag
     */
    @Override
    public boolean isModified() {
        return this.modified;
    }

    /**
     * Returns the value from the loaded file graph before live changes.
     *
     * @return immutable masked file value, or {@code null} for an insertion or value-less declaration
     */
    @Nullable
    @Override
    public XiniValue fileValue() {
        return this.fileValue;
    }

    /**
     * Returns the winning or synthetic origin.
     *
     * @return visible defining site
     */
    @NotNull
    @Override
    public XiniOrigin origin() {
        return this.origin;
    }

    /**
     * Returns non-winning origins nearest first.
     *
     * @return immutable origins
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniOrigin> overridden() {
        return this.overridden;
    }

    /**
     * Returns a bounded description that masks secrets and script source.
     *
     * @return non-secret entry description
     */
    @NotNull
    @Override
    public String toString() {
        final boolean secret = this.value instanceof XiniValue.Secret
                || this.fileValue instanceof XiniValue.Secret
                || (this.entry != null && this.entry.isSecret());
        final String shown;
        if (secret) {
            shown = XiniValue.MASK;
        } else if (this.computed) {
            shown = "${...}";
        } else {
            shown = Bounded.oneLine(Bounded.head(Objects.requireNonNull(this.value, "entry value").text()));
        }
        return Bounded.head(this.path.toString()) + " = " + shown + " ("
                + Bounded.tail(this.origin.toString()) + ')';
    }
}
