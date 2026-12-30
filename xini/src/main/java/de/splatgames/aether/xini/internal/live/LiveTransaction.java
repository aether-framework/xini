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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.edit.XiniTransaction;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.bind.Encoded;
import de.splatgames.aether.xini.internal.bind.KeyWrites;
import de.splatgames.aether.xini.internal.call.ScriptCalls;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.LiveSectionView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Implements one thread-confined edit workspace and its explicit-target views.
 *
 * <p>The primary object owns candidate state, diagnostics, path order, lifecycle flags, and the identity set of XINI
 * exceptions raised by transaction operations. An {@link #into(XiniFile)} view shares that primary state and differs
 * only in the image supplied for insertions. Candidate published states are rebuilt lazily after a mutation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveTransaction extends ReadView implements XiniTransaction {

    /**
     * Exact message for callback or thread confinement violations.
     */
    @NotNull
    private static final String CONFINEMENT_MESSAGE = "the transaction is confined to its edit callback";

    /**
     * Exact message for writes attempted after rollback.
     */
    @NotNull
    private static final String ROLLED_BACK_MESSAGE = "the transaction was rolled back";

    /**
     * Exact message for a change attempted while a function called through the transaction runs.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String CALLING_MESSAGE = "a transaction cannot be changed while a function called through"
            + " it runs, such as a mut fn; change it after the call returned";

    /**
     * Owning live configuration.
     */
    @NotNull
    private final LiveConfig config;

    /**
     * Primary transaction, or null when this object is primary.
     */
    @Nullable
    private final LiveTransaction parent;

    /**
     * Explicit insertion image for this view, or null for configured policy selection.
     */
    @Nullable
    private final XiniFileImage into;

    /**
     * Thread that runs the outer callback, meaningful on the primary object.
     */
    @NotNull
    private final Thread owner;

    /**
     * Published state captured when the outer transaction opened.
     */
    @NotNull
    private final PublishedState baseState;

    /**
     * Candidate live layer, meaningful on the primary object.
     */
    @NotNull
    private LiveLayer working;

    /**
     * Lazily rebuilt candidate state, meaningful on the primary object.
     */
    @Nullable
    private PublishedState candidate;

    /**
     * First-touch path order, meaningful on the primary object.
     */
    @NotNull
    private final Set<XiniPath> touched;

    /**
     * Planner warnings and notes in operation order, meaningful on the primary object.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Transaction-raised exception identities, meaningful on the primary object.
     */
    @NotNull
    private final Set<XiniException> thrown;

    /**
     * Callback lifecycle flag, meaningful on the primary object.
     */
    private boolean open;

    /**
     * Rollback flag, meaningful on the primary object.
     */
    private boolean rolledBack;

    /**
     * Whether a function called through this transaction runs, meaningful on the primary object.
     *
     * @since 0.2.0
     */
    private boolean calling;

    /**
     * Creates one outer transaction.
     *
     * @param config owning configuration
     * @param baseState captured published state
     * @throws NullPointerException if an argument is {@code null}
     */
    LiveTransaction(@NotNull final LiveConfig config, @NotNull final PublishedState baseState) {
        super(XiniPath.root());
        this.config = Objects.requireNonNull(config, "config");
        this.parent = null;
        this.into = null;
        this.owner = Thread.currentThread();
        this.baseState = Objects.requireNonNull(baseState, "baseState");
        this.working = baseState.live();
        this.candidate = baseState;
        this.touched = new LinkedHashSet<>();
        this.diagnostics = new ArrayList<>();
        this.thrown = Collections.newSetFromMap(new IdentityHashMap<>());
        this.open = true;
        this.rolledBack = false;
        this.calling = false;
    }

    /**
     * Creates one explicit insertion-target view.
     *
     * @param parent primary transaction
     * @param into loaded target image
     * @throws NullPointerException if {@code into} is {@code null}
     */
    private LiveTransaction(@NotNull final LiveTransaction parent, @NotNull final XiniFileImage into) {
        super(XiniPath.root());
        final LiveTransaction primary = parent.primary();
        this.config = primary.config;
        this.parent = primary;
        this.into = Objects.requireNonNull(into, "into");
        this.owner = primary.owner;
        this.baseState = primary.baseState;
        this.working = primary.working;
        this.candidate = null;
        this.touched = Set.of();
        this.diagnostics = List.of();
        this.thrown = Set.of();
        this.open = false;
        this.rolledBack = false;
        this.calling = false;
    }

    /**
     * Returns this target view as the root for its subsection views.
     *
     * @return this transaction view
     */
    @NotNull
    @Override
    public ReadView root() {
        return this;
    }

    /**
     * Returns the current candidate state after enforcing confinement.
     *
     * @return immutable candidate state
     */
    @NotNull
    @Override
    public PublishedState state() {
        return this.candidateState();
    }

    /**
     * Creates a live subsection anchored on this target view.
     *
     * @param absolute non-root absolute path
     * @return new live subsection
     */
    @NotNull
    @Override
    public ReadView view(@NotNull final XiniPath absolute) {
        this.checkReadable();
        return new LiveSectionView(this, absolute);
    }

    /**
     * Sets one key to text.
     *
     * @param path relative dotted key path
     * @param value text value
     */
    @Override
    public void set(@NotNull final String path, @NotNull final String value) {
        this.set(path, (Object) value);
    }

    /**
     * Sets one key to a boolean.
     *
     * @param path relative dotted key path
     * @param value boolean value
     */
    @Override
    public void set(@NotNull final String path, final boolean value) {
        this.set(path, Boolean.valueOf(value));
    }

    /**
     * Sets one key to an integer.
     *
     * @param path relative dotted key path
     * @param value integer value
     */
    @Override
    public void set(@NotNull final String path, final int value) {
        this.set(path, Integer.valueOf(value));
    }

    /**
     * Sets one key to a long integer.
     *
     * @param path relative dotted key path
     * @param value long value
     */
    @Override
    public void set(@NotNull final String path, final long value) {
        this.set(path, Long.valueOf(value));
    }

    /**
     * Sets one key to a float.
     *
     * @param path relative dotted key path
     * @param value float value
     */
    @Override
    public void set(@NotNull final String path, final float value) {
        this.set(path, Float.valueOf(value));
    }

    /**
     * Sets one key to a double.
     *
     * @param path relative dotted key path
     * @param value double value
     */
    @Override
    public void set(@NotNull final String path, final double value) {
        this.set(path, Double.valueOf(value));
    }

    /**
     * Sets one key from a Java carrier.
     *
     * @param path relative dotted key path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void set(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        this.set(XiniPath.parse(path), value);
    }

    /**
     * Sets one key from a parsed relative path.
     *
     * @param path relative path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void set(@NotNull final XiniPath path, @NotNull final Object value) {
        final XiniPath absolute = LiveConfig.requireKey(Objects.requireNonNull(path, "path"), XiniPath.root());
        final XiniValue converted = this.converted(absolute, value);
        this.setConverted(absolute, converted, this.into);
    }

    /**
     * Sets the key of a schema declaration after checking the value against it.
     *
     * @param <T> Java type of the key
     * @param key typed key declaration
     * @param value value of the key's Java type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public <T> void set(@NotNull final XiniKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(key, "key");
        this.setKey(key.path(), key, value);
    }

    /**
     * Sets the key of a schema declaration at an absolute path of this transaction.
     *
     * @param <T> Java type of the key
     * @param absolute absolute key path
     * @param key typed key declaration
     * @param value value of the key's Java type
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public <T> void setKey(@NotNull final XiniPath absolute, @NotNull final XiniKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final Encoded encoded;
        try {
            encoded = KeyWrites.encode(this.config, this.candidateState(), absolute, key, value);
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
        this.setEncoded(absolute, key, encoded);
    }

    /**
     * Writes an encoded value of a key: one value, or each key the codec wrote as a key of its own.
     *
     * <p>Keys are written one after the other through the ordinary planner and read back as a whole after the last
     * one. If any of them fails, the candidate is restored to its state before the first, so nothing of the value
     * stays.
     *
     * @param <T> Java type of the key
     * @param absolute absolute key path
     * @param key typed key declaration
     * @param encoded output of the key's codec
     * @throws XiniException if a key cannot be written or the key would not read the result
     */
    <T> void setEncoded(@NotNull final XiniPath absolute, @NotNull final XiniKey<T> key,
                        @NotNull final Encoded encoded) {
        final Consumer<PublishedState> verifier = KeyWrites.verifier(absolute, key);
        if (encoded instanceof final Encoded.Value single) {
            final XiniValue converted;
            try {
                converted = KeyWrites.convertValue(this.config, this.candidateState(), absolute, single, this.into);
            } catch (final XiniException failure) {
                this.remember(failure);
                throw failure;
            }
            this.setConverted(absolute, converted, this.into, verifier);
            return;
        }
        final LiveTransaction primary = this.primary();
        final LiveLayer workingBefore = primary.working;
        final PublishedState candidateBefore = primary.candidate;
        final Set<XiniPath> touchedBefore = new LinkedHashSet<>(primary.touched);
        final int diagnosticsBefore = primary.diagnostics.size();
        try {
            final List<KeyWrites.Leaf> leaves = KeyWrites.leaves(this.candidateState(), absolute,
                    (Encoded.Keys) encoded);
            for (int index = 0; index < leaves.size(); index++) {
                final KeyWrites.Leaf leaf = leaves.get(index);
                final XiniValue converted = this.config.convert(this.candidateState(), leaf.path(), leaf.carrier(),
                        this.into);
                this.setConverted(leaf.path(), converted, this.into, index == leaves.size() - 1 ? verifier : null);
            }
        } catch (final XiniException failure) {
            primary.working = workingBefore;
            primary.candidate = candidateBefore;
            primary.touched.clear();
            primary.touched.addAll(touchedBefore);
            primary.diagnostics.subList(diagnosticsBefore, primary.diagnostics.size()).clear();
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Tries one key set and captures a XINI failure.
     *
     * @param path relative dotted key path
     * @param value Java carrier
     * @return candidate result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniEditResult trySet(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), XiniPath.root());
        try {
            final XiniValue converted = this.converted(absolute, value);
            final List<Diagnostic> planned = this.setConverted(absolute, converted, this.into);
            return EditResults.edited(List.of(), planned, this.baseState.plan());
        } catch (final XiniException failure) {
            return EditResults.editFailed(failure);
        }
    }

    /**
     * Removes one key.
     *
     * @param path relative dotted key path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void remove(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        this.removeConverted(LiveConfig.requireKey(XiniPath.parse(path), XiniPath.root()));
    }

    /**
     * Resets one key.
     *
     * @param path relative dotted key path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void reset(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        this.resetConverted(LiveConfig.requireKey(XiniPath.parse(path), XiniPath.root()));
    }

    /**
     * Replaces one computed expression.
     *
     * @param path relative dotted key path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void replaceScript(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = LiveConfig.requireKey(XiniPath.parse(path), XiniPath.root());
        final XiniValue converted = this.converted(absolute, value);
        this.replaceConverted(absolute, converted);
    }

    /**
     * Returns planner writability for one key.
     *
     * @param path relative dotted key path
     * @return writability verdict
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniWritability writability(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        this.checkReadable();
        return this.config.writabilityAbsolute(
                LiveConfig.requireKey(XiniPath.parse(path), XiniPath.root()));
    }

    /**
     * Returns a live subsection from a dotted path.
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
     * Returns a live subsection from a parsed path.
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
     * Returns immediate candidate child sections.
     *
     * @return immutable live views
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<? extends XiniLiveSection> sections() {
        final List<XiniPath> children = this.candidateState().childSections(XiniPath.root());
        final List<XiniLiveSection> result = new ArrayList<>(children.size());
        for (final XiniPath child : children) {
            result.add((XiniLiveSection) this.view(child));
        }
        return List.copyOf(result);
    }

    /**
     * Returns a shared transaction view for an explicit insertion file.
     *
     * @param file loaded model file
     * @return explicit-target transaction view
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Override
    public XiniTransaction into(@NotNull final XiniFile file) {
        this.checkReadable();
        return new LiveTransaction(this.primary(), this.config.image(this, Objects.requireNonNull(file, "file")));
    }

    /**
     * Marks the shared transaction rolled back.
     */
    @Override
    public void rollback() {
        this.checkWritableNow();
        this.primary().rolledBack = true;
    }

    /**
     * Converts one Java carrier against the candidate state and records a refusal as raised here.
     *
     * @param path absolute key path
     * @param value Java carrier
     * @return immutable model value
     * @throws XiniException if a registered quantity record cannot be written at the key
     */
    @NotNull
    private XiniValue converted(@NotNull final XiniPath path, @NotNull final Object value) {
        final PublishedState state = this.candidateState();
        try {
            return this.config.convert(state, path, value, this.into);
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Applies one converted set and records its diagnostics.
     *
     * @param path absolute key path
     * @param value converted value
     * @param target explicit target or null
     * @return diagnostics from this plan
     */
    @NotNull
    List<Diagnostic> setConverted(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                  @Nullable final XiniFileImage target) {
        return this.setConverted(path, value, target, null);
    }

    /**
     * Applies one converted set, verifies the planned candidate, and records its diagnostics.
     *
     * @param path absolute key path
     * @param value converted value
     * @param target explicit target or null
     * @param verify check of the planned candidate state that throws to refuse, or {@code null}
     * @return diagnostics from this plan
     */
    @NotNull
    List<Diagnostic> setConverted(@NotNull final XiniPath path, @NotNull final XiniValue value,
                                  @Nullable final XiniFileImage target,
                                  @Nullable final Consumer<PublishedState> verify) {
        this.checkWritable();
        try {
            final LiveTransaction primary = this.primary();
            final PublishedState state = primary.candidateState();
            final LiveConfig.Mutation mutation = this.config.applySet(state, primary.working, path, value, target);
            if (verify != null) {
                verify.accept(state.withLive(mutation.next()));
            }
            primary.accept(path, mutation);
            return mutation.diagnostics();
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Applies one removal.
     *
     * @param path absolute key path
     */
    void removeConverted(@NotNull final XiniPath path) {
        this.checkWritable();
        try {
            final LiveTransaction primary = this.primary();
            primary.accept(path, this.config.applyRemove(primary.candidateState(), primary.working, path));
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Applies one reset.
     *
     * @param path absolute key path
     */
    void resetConverted(@NotNull final XiniPath path) {
        this.checkWritable();
        try {
            final LiveTransaction primary = this.primary();
            primary.accept(path, this.config.applyReset(primary.candidateState(), primary.working, path));
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Returns the configuration this transaction edits.
     *
     * @return the owning configuration
     * @since 0.2.0
     */
    @NotNull
    public LiveConfig config() {
        return this.config;
    }

    /**
     * Returns the candidate state for a call that joins this transaction, refusing a closed or rolled-back one.
     *
     * @return the candidate state
     * @throws IllegalStateException if called from another thread, after the callback, or after a rollback
     * @since 0.2.0
     */
    @NotNull
    PublishedState writableState() {
        this.checkWritable();
        return this.candidateState();
    }

    /**
     * Applies the writes of a joined call, all of them or none.
     *
     * <p>The writes go through the same planner as {@link #set}, in the order the function made them. If one is
     * refused, the candidate state, the touched paths and the diagnostics are restored to their state before the
     * first write, so the callback can catch the failure and continue.
     *
     * @param writes the writes of a call that returned
     * @param secret tells whether a key is secret, so that a refusal never shows its value
     * @return the refusal of the first write that failed, or {@code null} when every write was applied
     * @since 0.2.0
     */
    @Nullable
    ScriptFailure applyJoined(@NotNull final List<KeyWrite> writes, @NotNull final Predicate<XiniPath> secret) {
        final LiveTransaction primary = this.primary();
        final LiveLayer workingBefore = primary.working;
        final PublishedState candidateBefore = primary.candidate;
        final Set<XiniPath> touchedBefore = new LinkedHashSet<>(primary.touched);
        final int diagnosticsBefore = primary.diagnostics.size();
        for (final KeyWrite write : writes) {
            final XiniValue value = write.value();
            ScriptFailure refusal = null;
            try {
                if (value == null) {
                    this.removeConverted(write.path());
                } else {
                    this.setConverted(write.path(), value, this.into);
                }
            } catch (final XiniException refused) {
                refusal = ScriptCalls.writeRefused(write.path(), write.secret() || secret.test(write.path()), refused);
            } catch (final IllegalStateException bounded) {
                refusal = ScriptCalls.writeBounded(write.path());
            }
            if (refusal != null) {
                primary.working = workingBefore;
                primary.candidate = candidateBefore;
                primary.touched.clear();
                primary.touched.addAll(touchedBefore);
                primary.diagnostics.subList(diagnosticsBefore, primary.diagnostics.size()).clear();
                return refusal;
            }
        }
        return null;
    }

    /**
     * Applies one computed-expression replacement.
     *
     * @param path absolute key path
     * @param value converted value
     */
    void replaceConverted(@NotNull final XiniPath path, @NotNull final XiniValue value) {
        this.checkWritable();
        try {
            final LiveTransaction primary = this.primary();
            primary.accept(path, this.config.applyReplaceScript(primary.candidateState(), primary.working, path,
                    value));
        } catch (final XiniException failure) {
            this.remember(failure);
            throw failure;
        }
    }

    /**
     * Discards the candidate persistent log while retaining overlays.
     */
    void discardPending() {
        this.checkWritable();
        final LiveTransaction primary = this.primary();
        final List<XiniPath> paths = primary.working.pending().paths();
        final LiveLayer next = primary.working.withPending(ChangeLog.empty());
        if (!next.equals(primary.working)) {
            primary.working = next;
            primary.candidate = null;
            primary.touched.addAll(paths);
        }
    }

    /**
     * Applies one mutation to primary candidate state.
     *
     * @param path requested path
     * @param mutation mutation result
     */
    private void accept(@NotNull final XiniPath path, @NotNull final LiveConfig.Mutation mutation) {
        if (!mutation.next().equals(this.working)) {
            this.working = mutation.next();
            this.candidate = null;
            this.touched.add(path);
        }
        this.diagnostics.addAll(mutation.diagnostics());
    }

    /**
     * Returns the primary transaction object.
     *
     * @return primary shared workspace
     */
    @NotNull
    private LiveTransaction primary() {
        return this.parent == null ? this : this.parent;
    }

    /**
     * Enforces thread and callback lifetime for every read.
     *
     * <p>Thread identity is intentional: equal names or attributes never grant transaction ownership.
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @SuppressWarnings("ReferenceEquality")
    private void checkReadable() {
        final LiveTransaction primary = this.primary();
        if (Thread.currentThread() != primary.owner || !primary.open) {
            throw new IllegalStateException(CONFINEMENT_MESSAGE);
        }
    }

    /**
     * Enforces confinement and rollback for every write.
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    private void checkWritable() {
        this.checkWritableNow();
        if (this.primary().rolledBack) {
            throw new IllegalStateException(ROLLED_BACK_MESSAGE);
        }
    }

    /**
     * Enforces confinement and refuses a change while a function called through the transaction runs.
     *
     * @throws IllegalStateException if called from another thread, after the callback, or during such a call
     * @since 0.2.0
     */
    private void checkWritableNow() {
        this.checkReadable();
        if (this.primary().calling) {
            throw new IllegalStateException(CALLING_MESSAGE);
        }
    }

    /**
     * Runs one function called through this transaction.
     *
     * <p>Until it returns, every change of the transaction and every further call through it is refused, so that only
     * a function of the host could try either, and a failed call leaves the transaction as it was.
     *
     * @param <T> type of the result
     * @param call the call
     * @return what the call returned
     * @throws IllegalStateException if a call through this transaction runs already, or the transaction is not
     *                               usable by this thread
     * @since 0.2.0
     */
    @NotNull
    public <T> T whileCalling(@NotNull final Supplier<T> call) {
        this.checkReadable();
        final LiveTransaction primary = this.primary();
        if (primary.calling) {
            throw new IllegalStateException("a function cannot be called through a transaction while another function"
                    + " called through it runs; call it after the call returned");
        }
        primary.calling = true;
        try {
            return call.get();
        } finally {
            primary.calling = false;
        }
    }

    /**
     * Returns the current immutable candidate state.
     *
     * @return candidate state
     */
    @NotNull
    PublishedState candidateState() {
        this.checkReadable();
        final LiveTransaction primary = this.primary();
        if (primary.candidate == null) {
            primary.candidate = primary.baseState.withLive(primary.working);
        }
        return primary.candidate;
    }

    /**
     * Records one exception identity as raised by this transaction.
     *
     * @param failure transaction failure
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    public void remember(@NotNull final XiniException failure) {
        this.primary().thrown.add(Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether this transaction raised an exact exception instance.
     *
     * @param failure candidate exception
     * @return identity-membership flag
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    boolean wasThrown(@NotNull final XiniException failure) {
        return this.primary().thrown.contains(Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether rollback was requested.
     *
     * @return rollback flag
     */
    boolean isRolledBack() {
        return this.primary().rolledBack;
    }

    /**
     * Returns the candidate live layer for outer commit.
     *
     * @return immutable candidate layer
     */
    @NotNull
    LiveLayer layer() {
        return this.primary().working;
    }

    /**
     * Returns first-touch paths for outer commit.
     *
     * @return immutable path list
     */
    @NotNull
    List<XiniPath> touched() {
        return List.copyOf(this.primary().touched);
    }

    /**
     * Returns accumulated non-error diagnostics.
     *
     * @return immutable diagnostics
     */
    @NotNull
    List<Diagnostic> diagnostics() {
        return List.copyOf(this.primary().diagnostics);
    }

    /**
     * Closes the primary workspace after the callback.
     */
    void close() {
        this.primary().open = false;
    }

    /**
     * Returns candidate path and change counts without values.
     *
     * <p>Never throws: after the callback ended or on another thread it reports
     * the closed state instead, so logging and failure messages can format a leaked transaction.
     *
     * @return value-free transaction summary
     */
    @NotNull
    @Override
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final LiveTransaction primary = this.primary();
        if (Thread.currentThread() != primary.owner || !primary.open) {
            return "XiniTransaction[closed]";
        }
        return "XiniTransaction[" + primary.working.paths().size() + " live paths, "
                + primary.touched.size() + " touched]";
    }
}
