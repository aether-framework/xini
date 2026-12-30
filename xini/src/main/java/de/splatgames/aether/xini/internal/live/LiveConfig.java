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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.diagnostic.XiniReloadCodes;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.edit.XiniTransaction;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.event.XiniChangeListener;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniCheckFailedException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.bridge.Cancellations;
import de.splatgames.aether.xini.internal.access.ReloadResults;
import de.splatgames.aether.xini.internal.bind.Encoded;
import de.splatgames.aether.xini.internal.bind.KeyWrites;
import de.splatgames.aether.xini.internal.bind.QuantityWrites;
import de.splatgames.aether.xini.internal.call.ScriptCalls;
import de.splatgames.aether.xini.internal.call.ScriptQuestions;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.failure.WriteFailures;
import de.splatgames.aether.xini.internal.load.ConfiguredLoader;
import de.splatgames.aether.xini.internal.load.SourceSpec;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.SnapshotReads;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.CommitChecks;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.internal.view.LiveSectionView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.internal.view.SnapshotView;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.CallFailures;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.EditPlanner;
import de.splatgames.aether.xini.store.PlanResult;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritability;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Implements a loaded live configuration with lock-free immutable reads and serialized writes.
 *
 * <p>The volatile snapshot view is the only publication point. The writer lock confines planner caches, transaction
 * state, and candidate construction; readers capture that view without locking. A planner is created lazily from the
 * evaluator and loaded model retained in the current state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveConfig extends ReadView implements XiniConfig {

    /**
     * Serializes planning, transaction callbacks, and publication.
     */
    @NotNull
    private final ReentrantLock writer = new ReentrantLock();

    /**
     * Message for a save inside a transaction.
     */
    private static final String SAVE_IN_EDIT = "a configuration cannot be saved inside edit(); save after it returned";

    /**
     * Message for a reload inside a transaction.
     */
    private static final String RELOAD_IN_EDIT =
            "a configuration cannot be reloaded inside edit(); reload after it returned";

    /**
     * Number of times a save or a reload starts again because the configuration changed while its files were checked.
     */
    private static final int MAX_ROUNDS = 16;

    /**
     * Selection of every change of the application, for operations that must not lose one.
     */
    private static final ReloadOptions EVERY_CHANGE = ReloadOptions.defaults().keepPending().keepVolatile();

    /**
     * Immutable loader settings retained for write planning and bounds.
     */
    @NotNull
    private final LoadSettings settings;

    /**
     * Current immutable publication and snapshot facade.
     */
    @NotNull
    private volatile SnapshotView current;

    /**
     * Held while files are written and the state that follows becomes current, always inside {@link #writer}.
     *
     * <p>No code of the application runs under it, so waiting for it is short and cannot end in a deadlock. A thread
     * that waited for {@link #writer} instead could wait for an {@code edit} callback that waits for that thread.
     */
    @NotNull
    private final ReentrantLock writing = new ReentrantLock();

    /**
     * Descriptions of files without a path that this configuration has had, guarded by itself.
     *
     * <p>Files in memory of two configurations can have the same name. An entry lives as long as the caller keeps the
     * description.
     */
    @NotNull
    private final Set<XiniFile> described = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * Lazily built planner guarded by {@link #writer}.
     */
    @Nullable
    private EditPlanner planner;

    /**
     * Loaded base for which {@link #planner} was built, guarded by {@link #writer}.
     */
    @Nullable
    private PublishedState plannerBase;

    /**
     * Whether a writing function of this configuration runs; written under {@link #writer}, read by waiting threads.
     *
     * <p>The thread that runs the call holds the writer lock meanwhile, so a change that takes the lock while this is
     * set comes from the call's own thread, from a function of the host the script called, and is refused.
     */
    private volatile boolean calling;

    /**
     * {@link System#nanoTime()} of the start of the running writing function, meaningful while {@link #calling}.
     *
     * @since 0.2.0
     */
    private volatile long callingSince;

    /**
     * Whether the checks of a change of this configuration run, guarded by {@link #writer}.
     *
     * <p>The thread that runs the checks holds the writer lock meanwhile, so a change that takes the lock while this
     * is set comes from a function of the host a check called, and is refused: the checks judge one state.
     */
    private boolean checking;

    /**
     * Open outer transaction guarded by {@link #writer}.
     */
    @Nullable
    private LiveTransaction open;

    /**
     * In-memory files that must not be written, as {@link #planner} knows them, guarded by {@link #writer}.
     */
    @NotNull
    private Set<ResourceId> plannerReadOnly = Set.of();

    /**
     * Way back to the files; saving through it is guarded by {@link #writer}.
     */
    @NotNull
    private final LiveSaves saves;

    /**
     * Change listeners and the publications that wait for them.
     */
    @NotNull
    private final ChangeNotifier notifier;

    /**
     * Creates a configuration with ordinary loader settings.
     *
     * @param state initial published state
     * @throws NullPointerException if {@code state} is {@code null}
     */
    public LiveConfig(@NotNull final PublishedState state) {
        this(state, LoadSettings.defaults());
    }

    /**
     * Creates a configuration from a state whose source is unknown.
     *
     * @param state initial published state
     * @param settings immutable loader settings
     * @throws NullPointerException if an argument is {@code null}
     */
    public LiveConfig(@NotNull final PublishedState state, @NotNull final LoadSettings settings) {
        this(state, new ConfiguredLoader(settings, null, UnknownKeys.ALLOW), null);
    }

    /**
     * Creates a configuration from one successful load.
     *
     * @param state initial published state
     * @param loader loader that produced the state
     * @param source source of the load, or null when it is unknown
     * @throws NullPointerException if {@code state} or {@code loader} is {@code null}
     */
    public LiveConfig(@NotNull final PublishedState state, @NotNull final ConfiguredLoader loader,
               @Nullable final SourceSpec source) {
        super(XiniPath.root());
        this.current = new SnapshotView(Objects.requireNonNull(state, "state"));
        this.describe(state);
        this.settings = Objects.requireNonNull(loader, "loader").settings();
        this.saves = new LiveSaves(loader, source, state);
        this.notifier = new ChangeNotifier(this.settings.listenerExecutor());
    }

    /**
     * Returns this configuration as its own root state source.
     *
     * @return this view
     */
    @NotNull
    @Override
    public ReadView root() {
        return this;
    }

    /**
     * Returns the state used by one lock-free read.
     *
     * @return current immutable state
     */
    @NotNull
    @Override
    public PublishedState state() {
        return this.current.state();
    }

    /**
     * Creates a live subsection anchored on this configuration.
     *
     * @param absolute non-root absolute path
     * @return new live subsection
     */
    @NotNull
    @Override
    public ReadView view(@NotNull final XiniPath absolute) {
        return new LiveSectionView(this, absolute);
    }

    /**
     * Returns the current immutable snapshot view.
     *
     * @return current snapshot
     */
    @NotNull
    @Override
    public XiniSnapshot snapshot() {
        return this.current;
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
     * Sets one key from a supported Java carrier.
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
     * Sets one key from a parsed relative path and Java carrier.
     *
     * @param path relative path
     * @param value Java carrier
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void set(@NotNull final XiniPath path, @NotNull final Object value) {
        final XiniPath absolute = requireKey(Objects.requireNonNull(path, "path"), XiniPath.root());
        final XiniValue converted = this.convert(absolute, value);
        this.write(absolute, converted, null);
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
     * Sets the key of a schema declaration at an absolute path, joining a transaction the calling thread holds.
     *
     * @param <T> Java type of the key
     * @param absolute absolute key path
     * @param key typed key declaration
     * @param value value of the key's Java type
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public <T> void setKey(@NotNull final XiniPath absolute, @NotNull final XiniKey<T> key, @NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final LiveTransaction transaction = this.writer.isHeldByCurrentThread() ? this.open : null;
        if (transaction != null) {
            transaction.setKey(absolute, key, value);
            return;
        }
        final Encoded encoded = KeyWrites.encode(this, this.current.state(), absolute, key, value);
        if (encoded instanceof final Encoded.Value single) {
            final XiniValue converted = KeyWrites.convertValue(this, this.current.state(), absolute, single, null);
            this.tryWrite(absolute, converted, null, KeyWrites.verifier(absolute, key)).orThrow();
            return;
        }
        this.edit(opened -> ((LiveTransaction) opened).setEncoded(absolute, key, encoded));
    }

    /**
     * Tries to set one key and captures XINI failures.
     *
     * @param path relative dotted key path
     * @param value Java carrier
     * @return edit result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniEditResult trySet(@NotNull final String path, @NotNull final Object value) {
        Objects.requireNonNull(path, "path");
        final XiniPath absolute = requireKey(XiniPath.parse(path), XiniPath.root());
        final XiniValue converted;
        try {
            converted = this.convert(absolute, value);
        } catch (final XiniException failure) {
            return EditResults.editFailed(failure);
        }
        return this.tryWrite(absolute, converted, null);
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
        this.removeAbsolute(requireKey(XiniPath.parse(path), XiniPath.root()));
    }

    /**
     * Resets one key to its loaded state.
     *
     * @param path relative dotted key path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Override
    public void reset(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        this.resetAbsolute(requireKey(XiniPath.parse(path), XiniPath.root()));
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
        final XiniPath absolute = requireKey(XiniPath.parse(path), XiniPath.root());
        final XiniValue converted = this.convert(absolute, value);
        this.replaceScriptAbsolute(absolute, converted);
    }

    /**
     * Returns one key's current planner writability.
     *
     * @param path relative dotted key path
     * @return writability verdict
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Override
    public XiniWritability writability(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return this.writabilityAbsolute(requireKey(XiniPath.parse(path), XiniPath.root()));
    }

    /**
     * Returns a live subsection for dotted text.
     *
     * @param path relative path
     * @return live subsection
     */
    @NotNull
    @Override
    public XiniLiveSection section(@NotNull final String path) {
        return (XiniLiveSection) super.section(path);
    }

    /**
     * Returns a live subsection for a parsed path.
     *
     * @param path relative path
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
        final List<XiniPath> children = this.state().childSections(XiniPath.root());
        final List<XiniLiveSection> result = new ArrayList<>(children.size());
        for (final XiniPath child : children) {
            result.add((XiniLiveSection) this.view(child));
        }
        return List.copyOf(result);
    }

    /**
     * Applies one atomic edit callback and rethrows every failure unchanged.
     *
     * @param changes callback
     * @throws NullPointerException if {@code changes} is {@code null}
     */
    @Override
    public void edit(@NotNull final Consumer<? super XiniTransaction> changes) {
        Objects.requireNonNull(changes, "changes");
        this.lockToChange();
        try {
            if (this.open != null) {
                changes.accept(this.open);
                return;
            }
            final PublishedState base = this.current.state();
            final LiveTransaction transaction = new LiveTransaction(this, base);
            this.open = transaction;
            try {
                changes.accept(transaction);
                if (!transaction.isRolledBack()) {
                    this.commit(transaction.layer(), transaction.touched(), XiniChange.Cause.EDIT);
                }
            } finally {
                transaction.close();
                this.open = null;
            }
        } finally {
            this.release();
        }
    }

    /**
     * Applies one atomic edit callback and captures escaping transaction failures.
     *
     * @param changes callback
     * @return edit result
     * @throws NullPointerException if {@code changes} is {@code null}
     */
    @NotNull
    @Override
    public XiniEditResult tryEdit(@NotNull final Consumer<? super XiniTransaction> changes) {
        Objects.requireNonNull(changes, "changes");
        this.lockToChange();
        try {
            if (this.open != null) {
                try {
                    changes.accept(this.open);
                    return EditResults.edited(List.of(), this.current.state().plan());
                } catch (final XiniException failure) {
                    if (this.open.wasThrown(failure)) {
                        return EditResults.editFailed(failure);
                    }
                    throw failure;
                }
            }
            final PublishedState base = this.current.state();
            final LiveTransaction transaction = new LiveTransaction(this, base);
            this.open = transaction;
            try {
                changes.accept(transaction);
                if (transaction.isRolledBack()) {
                    return EditResults.edited(List.of(), base.plan());
                }
                final List<XiniPath> changed;
                try {
                    changed = this.commit(transaction.layer(), transaction.touched(), XiniChange.Cause.EDIT);
                } catch (final XiniCheckFailedException refused) {
                    return EditResults.editFailed(refused);
                }
                return EditResults.edited(changed, transaction.diagnostics(), base.plan());
            } catch (final XiniException failure) {
                if (transaction.wasThrown(failure)) {
                    return EditResults.editFailed(failure);
                }
                throw failure;
            } finally {
                transaction.close();
                this.open = null;
            }
        } finally {
            this.release();
        }
    }

    /**
     * Registers a listener for every change without taking the writer lock.
     *
     * @param listener listener to call
     * @return new subscription
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NotNull
    @Override
    public XiniSubscription onChange(@NotNull final XiniChangeListener listener) {
        return this.notifier.subscribe(XiniPath.root(), Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Registers a listener for changes at or below a path without taking the writer lock.
     *
     * @param pathPrefix absolute dotted path
     * @param listener listener to call
     * @return new subscription
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code pathPrefix} is malformed
     */
    @NotNull
    @Override
    public XiniSubscription onChange(@NotNull final String pathPrefix, @NotNull final XiniChangeListener listener) {
        Objects.requireNonNull(pathPrefix, "pathPrefix");
        Objects.requireNonNull(listener, "listener");
        return this.notifier.subscribe(XiniPath.parse(pathPrefix), listener);
    }

    /**
     * Reports whether persistent changes await saving.
     *
     * @return pending-log state
     */
    @Override
    public boolean hasUnsavedChanges() {
        return !this.state().live().pending().isEmpty();
    }

    /**
     * Returns persistent changed paths.
     *
     * @return immutable first-change path list
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniPath> unsavedChanges() {
        return this.state().live().pending().paths();
    }

    /**
     * Discards persistent changes and retains the volatile overlay.
     */
    @Override
    public void discardChanges() {
        this.lockToChange();
        try {
            if (this.open != null) {
                this.open.discardPending();
                return;
            }
            final PublishedState state = this.current.state();
            final LiveLayer next = state.live().withPending(ChangeLog.empty());
            this.commit(next, state.live().pending().paths(), XiniChange.Cause.RESET);
        } finally {
            this.release();
        }
    }

    /**
     * Writes every unsaved change with the options of the loader.
     *
     * @throws XiniSaveException if a file could not be written
     */
    @Blocking
    @Override
    public void save() {
        this.trySave().orThrow();
    }

    /**
     * Writes every unsaved change.
     *
     * @param options save options
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws XiniSaveException if a file could not be written
     */
    @Blocking
    @Override
    public void save(@NotNull final XiniSaveOptions options) {
        this.trySave(options).orThrow();
    }

    /**
     * Writes every unsaved change with the options of the loader and returns failures as data.
     *
     * @return outcome of every file
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniSaveResult trySave() {
        return this.trySave(this.settings.saveOptions());
    }

    /**
     * Writes every unsaved change and returns failures as data.
     *
     * <p>The files are planned and checked without the writer lock, because a schema check is code of the application:
     * it may use this configuration, or wait for a thread that does. The lock is taken to write. If the state is not
     * the checked one any more, all starts again, at most {@value #MAX_ROUNDS} times.
     *
     * @param options save options
     * @return outcome of every file
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an open transaction
     * @throws XiniCancelledException if the operation is cancelled or the thread is interrupted while a file is in use
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniSaveResult trySave(@NotNull final XiniSaveOptions options) {
        Objects.requireNonNull(options, "options");
        try {
            PublishedState state = this.stateOutsideEdit(SAVE_IN_EDIT);
            for (int round = 0; round < MAX_ROUNDS; round++) {
                final XiniSaveResult result = this.saveOnce(state, options);
                if (result != null) {
                    return result;
                }
                state = this.stateOutsideEdit(SAVE_IN_EDIT);
            }
            return Exceptions.save(keepsChanging(state), List.of()).result();
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Plans, checks and writes one state.
     *
     * @param state current state
     * @param options save options of the caller
     * @return outcome of every file, or null when another state became current before the first file was written
     */
    @Nullable
    @Blocking
    private XiniSaveResult saveOnce(@NotNull final PublishedState state, @NotNull final XiniSaveOptions options) {
        final LiveSaves.Prepared prepared = this.saves.prepare(state, options);
        final boolean merges = options.conflict() == XiniSaveOptions.Conflict.MERGE;
        final XiniSaveResult refused = prepared.refused();
        if (refused != null) {
            return merges && this.saves.isStale(state) ? this.merge(state, options, refused) : refused;
        }
        final LiveSaves.Attempt attempt = this.write(state, prepared, options);
        if (attempt == null) {
            return null;
        }
        return merges && LiveSaves.isMergeable(attempt) ? this.merge(state, options, attempt.result())
                : attempt.result();
    }

    /**
     * Writes prepared files under the writer lock and makes the state that follows current.
     *
     * <p>No current value changes by a save, so nothing is reported. A state prepared from files that were loaded again
     * is the exception: it also holds what another program wrote, and is reported like a reload. It becomes current
     * only if a file was written or nothing had to be: after any other outcome the configuration still belongs to the
     * files of its last load, so that the next save finds the conflict again.
     *
     * <p>The next state is stored before an interruption is reported, because the files it describes are written.
     *
     * @param expected state that must still be current
     * @param prepared checked files of that state, or of its changes applied to files that were loaded again
     * @param options save options
     * @return outcome, or null when another state is current
     */
    @Nullable
    @Blocking
    @SuppressWarnings("ReferenceEquality")
    private LiveSaves.Attempt write(@NotNull final PublishedState expected,
                                    @NotNull final LiveSaves.Prepared prepared,
                                    @NotNull final XiniSaveOptions options) {
        this.lockToChange();
        try {
            this.requireNoTransaction(SAVE_IN_EDIT);
            if (this.current.state() != expected) {
                return null;
            }
            final LiveSaves.Attempt attempt;
            this.writing.lock();
            try {
                attempt = this.saves.write(prepared, options);
                if (prepared.state() == expected) {
                    if (attempt.next() != expected) {
                        this.describe(attempt.next());
                        this.current = new SnapshotView(attempt.next());
                    }
                } else if (attempt.result().changed() || !attempt.result().hasErrors() && !attempt.cancelled()) {
                    this.publish(attempt.next(), XiniChange.Cause.RELOAD);
                }
            } finally {
                this.writing.unlock();
            }
            if (attempt.cancelled()) {
                throw CancelledException.shared();
            }
            return attempt;
        } finally {
            this.release();
        }
    }

    /**
     * Applies the changes of this configuration to the files another program wrote, and saves the result.
     *
     * <p>A file that changes once more before it is written is a conflict.
     *
     * @param state current state
     * @param options save options of the caller
     * @param first outcome of the save that found the changed files
     * @return outcome of every file, which lists the changes a check of the new files made drop, or null when
     *         another state became current before the first file was written
     */
    @Nullable
    @Blocking
    private XiniSaveResult merge(@NotNull final PublishedState state, @NotNull final XiniSaveOptions options,
                                 @NotNull final XiniSaveResult first) {
        final LoadOutcome loaded = this.saves.load();
        if (!loaded.isLoaded()) {
            return LiveSaves.unmerged(first, previousKept(loaded.failure()));
        }
        final LiveReplay.Result replayed = this.replayEverything(state, loaded.state(), Set.of());
        if (!replayed.onlyChecksDropped()) {
            return LiveSaves.unmerged(first,
                    Failure.of(DiagnosticList.of(replayed.reports(Severity.ERROR)), state.plan()));
        }
        final PublishedState merged = replayed.continuing(Math.addExact(state.revision(), 1L));
        final XiniSaveOptions strict = options.withConflict(XiniSaveOptions.Conflict.FAIL);
        final LiveSaves.Prepared prepared = this.saves.prepare(merged, strict);
        final XiniSaveResult refused = prepared.refused();
        if (refused != null) {
            return EditResults.withDropped(refused, replayed.dropped(), replayed.reports(Severity.WARNING));
        }
        final LiveSaves.Attempt attempt = this.write(state, prepared, strict);
        return attempt == null ? null
                : EditResults.withDropped(attempt.result(), replayed.dropped(), replayed.reports(Severity.WARNING));
    }

    /**
     * Applies the changes of one state to files that were loaded again.
     *
     * @param state state that holds the changes
     * @param loaded newly loaded state
     * @param settled paths whose persistent change is left out
     * @return new layer and the changes that do not apply
     */
    @NotNull
    private LiveReplay.Result replayEverything(@NotNull final PublishedState state,
                                               @NotNull final PublishedState loaded,
                                               @NotNull final Set<XiniPath> settled) {
        this.lockToChange();
        try {
            this.saves.bind(loaded);
            return LiveReplay.replay(this, state, loaded, EVERY_CHANGE, settled);
        } finally {
            this.release();
        }
    }

    /**
     * Returns the current state for an operation that is not allowed in a transaction.
     *
     * @param message message of the refusal
     * @return current state
     * @throws IllegalStateException inside an open transaction
     */
    @NotNull
    private PublishedState stateOutsideEdit(@NotNull final String message) {
        this.lockToChange();
        try {
            this.requireNoTransaction(message);
            return this.current.state();
        } finally {
            this.release();
        }
    }

    /**
     * Describes an operation that started again too often.
     *
     * @param state current state
     * @return failure without a source position
     */
    @NotNull
    private static Failure keepsChanging(@NotNull final PublishedState state) {
        return Failure.of(DiagnosticList.of(List.of(Diagnostic.builder(XiniReloadCodes.KEEPS_CHANGING,
                XiniReloadCodes.KEEPS_CHANGING.message()).build())), state.plan());
    }

    /**
     * Plans a save of the current published state.
     *
     * @return planned edits and hashes of every file with changes
     */
    @NotNull
    @CheckReturnValue
    @Override
    public XiniSaveResult previewSave() {
        return this.saves.preview(this.state());
    }

    /**
     * Writes the root file with its unsaved changes to another file.
     *
     * @param file destination
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the destination cannot be used
     * @throws IllegalStateException inside an open transaction
     * @throws XiniSaveException if the destination could not be written
     * @throws XiniCancelledException if the operation is cancelled or the thread is interrupted while a file is in use
     */
    @Blocking
    @Override
    public void saveTo(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        try {
            this.saves.saveTo(this.stateOutsideEdit(SAVE_IN_EDIT), file);
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Reads the files again and forgets every change made by the application.
     */
    @Blocking
    @Override
    public void reload() {
        this.tryReload().orThrow();
    }

    /**
     * Reads the files again and replaces the state of this configuration.
     *
     * @param options changes of the application to keep
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @Blocking
    @Override
    public void reload(@NotNull final ReloadOptions options) {
        this.tryReload(options).orThrow();
    }

    /**
     * Reads the files again, forgets every change made by the application, and returns failures as data.
     *
     * @return what changed, or the diagnostics of the files
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniReloadResult tryReload() {
        return this.tryReload(ReloadOptions.defaults());
    }

    /**
     * Reads the files again and returns failures as data.
     *
     * <p>The files are loaded without the writer lock, because a schema check is code of the application. Changes made
     * meanwhile take part in the replay. If the files of this configuration were saved or reloaded meanwhile, the
     * loaded ones may be older, and all starts again, at most {@value #MAX_ROUNDS} times.
     *
     * @param options changes of the application to keep
     * @return what changed and which changes were not kept, or the diagnostics of the files
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws IllegalStateException inside an open transaction
     * @throws XiniCancelledException if the operation is cancelled or the thread is interrupted while a file is in use
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public XiniReloadResult tryReload(@NotNull final ReloadOptions options) {
        Objects.requireNonNull(options, "options");
        try {
            PublishedState state = this.stateOutsideEdit(RELOAD_IN_EDIT);
            for (int round = 0; round < MAX_ROUNDS; round++) {
                final LoadOutcome loaded = this.saves.load();
                if (!loaded.isLoaded()) {
                    return ReloadResults.failed(Exceptions.load(previousKept(loaded.failure())));
                }
                final XiniReloadResult result = this.replaceFiles(state, loaded.state(), options);
                if (result != null) {
                    return result;
                }
                state = this.stateOutsideEdit(RELOAD_IN_EDIT);
            }
            return ReloadResults.failed(Exceptions.load(previousKept(keepsChanging(state))));
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Compares the loaded files with what is stored now.
     *
     * <p>A difference can come from a save of this configuration that has written a file but not yet made its state
     * current. So a difference counts only if it is still there while no save writes.
     *
     * @return whether at least one file is no longer the one that was loaded or last saved
     * @throws XiniCancelledException if the operation is cancelled or the thread is interrupted while a file is in use
     */
    @Blocking
    @Override
    public boolean isStale() {
        try {
            if (!this.saves.isStale(this.state())) {
                return false;
            }
            try {
                this.writing.lockInterruptibly();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw CancelledException.shared();
            }
            try {
                return this.saves.isStale(this.state());
            } finally {
                this.writing.unlock();
            }
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Remembers the descriptions of the files without a path in a state that becomes current.
     *
     * @param state state of this configuration
     */
    private void describe(@NotNull final PublishedState state) {
        synchronized (this.described) {
            for (final XiniFile file : state.snapshot().files()) {
                if (file.path() == null) {
                    this.described.add(file);
                }
            }
        }
    }

    /**
     * Reports whether a description can belong to a file of this configuration.
     *
     * <p>A path names the same file everywhere. A file without one must have been described by this configuration.
     *
     * @param file description from the caller
     * @return whether its name may be compared
     */
    private boolean isDescribed(@NotNull final XiniFile file) {
        if (file.path() != null) {
            return true;
        }
        synchronized (this.described) {
            return this.described.contains(file);
        }
    }

    /**
     * Returns the root file with the unsaved changes.
     *
     * @return document of the root file
     */
    @NotNull
    @Override
    public XiniDocument document() {
        return this.document(this.state().snapshot().files().getFirst());
    }

    /**
     * Returns one loaded file with the unsaved changes.
     *
     * @param file file of this configuration
     * @return document of the file
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file does not belong to this configuration
     */
    @NotNull
    @Override
    public XiniDocument document(@NotNull final XiniFile file) {
        Objects.requireNonNull(file, "file");
        final PublishedState state = this.state();
        final List<XiniFile> files = state.snapshot().files();
        final XiniFile current = files.contains(file) ? file : this.sameFile(files, file);
        if (current == null) {
            throw new IllegalArgumentException("the file does not belong to this configuration");
        }
        return this.saves.document(state, state.snapshot().resource(current));
    }

    /**
     * Writes an edited document into its file.
     *
     * @param document edited document
     * @throws NullPointerException if {@code document} is {@code null}
     * @throws IllegalArgumentException if the document belongs to no file of this configuration
     * @throws IllegalStateException if called inside an edit
     * @throws XiniSaveException if the document is refused or cannot be written
     * @throws XiniCancelledException if the operation is cancelled or the thread is interrupted while a file is in use
     */
    @Blocking
    @Override
    public void saveDocument(@NotNull final XiniDocument document) {
        Objects.requireNonNull(document, "document");
        try {
            PublishedState state = this.stateOutsideEdit(SAVE_IN_EDIT);
            final ChangeLog known = state.live().pending();
            for (int round = 0; round < MAX_ROUNDS; round++) {
                final XiniSaveResult result = this.saveDocumentOnce(state, document, known);
                if (result != null) {
                    result.orThrow();
                    return;
                }
                state = this.stateOutsideEdit(SAVE_IN_EDIT);
            }
            throw Exceptions.save(keepsChanging(state), List.of());
        } catch (final CancelledException cancelled) {
            throw Exceptions.cancelled(cancelled);
        } catch (final RuntimeException failure) {
            throw Cancellations.unchanged(failure);
        }
    }

    /**
     * Checks a document with one state, applies the changes that stay, and writes the document.
     *
     * <p>Everything that can refuse the document happens before the file is written. The state that follows is ready
     * then, so no file has to be read again and no code of the application runs after the write.
     *
     * @param state current state
     * @param document edited document
     * @param known unsaved changes when the operation began
     * @return outcome, or null when another state became current before the file was written
     * @throws IllegalArgumentException if the document belongs to no file of the state
     */
    @Nullable
    @Blocking
    private XiniSaveResult saveDocumentOnce(@NotNull final PublishedState state, @NotNull final XiniDocument document,
                                            @NotNull final ChangeLog known) {
        final LiveSaves.Prepared prepared = this.saves.prepare(state, document);
        final PublishedState checked = prepared.checked();
        if (prepared.refused() != null || checked == null) {
            return prepared.refused() != null ? prepared.refused()
                    : EditResults.saved(List.of(), List.of(), state.plan());
        }
        final LiveSaves.Decision decision = this.saves.decide(state, checked, document, known);
        final LiveReplay.Result replayed = decision.conflicts().isEmpty()
                ? this.replayEverything(state, checked, decision.replaced())
                : new LiveReplay.Result(state.live(), decision.conflicts());
        if (!replayed.drops().isEmpty()) {
            return Exceptions.save(Failure.of(DiagnosticList.of(replayed.reports(Severity.ERROR)), state.plan()),
                    List.of()).result();
        }
        if (prepared.plan() == null && LiveReplay.sameLayers(state.live(), replayed.layer())) {
            return EditResults.saved(List.of(), List.of(), state.plan());
        }
        final PublishedState after = replayed.continuing(Math.addExact(state.revision(), 1L));
        final XiniSaveOptions saveOptions = this.settings.saveOptions();
        final XiniSaveOptions options = saveOptions.conflict() == XiniSaveOptions.Conflict.OVERWRITE
                && LiveSaves.isCurrent(state, document) ? saveOptions
                : saveOptions.withConflict(XiniSaveOptions.Conflict.FAIL);
        final LiveSaves.Attempt attempt = this.write(state, prepared.followedBy(after), options);
        return attempt == null ? null : attempt.result();
    }

    /**
     * Returns the loader that created this configuration.
     *
     * @return immutable loader
     */
    @NotNull
    @Override
    public XiniLoader loader() {
        return this.saves.loader();
    }

    /**
     * Continues with newly loaded files and the changes that are kept.
     *
     * <p>Nothing is published when the files and the changes are the same as before, so a listener of a reload that
     * found nothing new is not called.
     *
     * @param expected state whose files must still be the current ones
     * @param loaded new state without changes
     * @param options changes of the application to keep
     * @return what changed and which changes were not kept, or null when the files were replaced meanwhile
     */
    @Nullable
    @SuppressWarnings("ReferenceEquality")
    private XiniReloadResult replaceFiles(@NotNull final PublishedState expected,
                                          @NotNull final PublishedState loaded,
                                          @NotNull final ReloadOptions options) {
        this.lockToChange();
        try {
            this.requireNoTransaction(RELOAD_IN_EDIT);
            final PublishedState before = this.current.state();
            if (before.snapshot() != expected.snapshot()) {
                return null;
            }
            this.saves.bind(loaded);
            final LiveReplay.Result replayed = LiveReplay.replay(this, before, loaded, options, Set.of());
            final List<XiniPath> discarded = ReloadResults.keepsPending(options)
                    ? List.of() : before.live().pending().paths();
            final List<Diagnostic> diagnostics = new ArrayList<>();
            loaded.diagnostics().forEach(diagnostics::add);
            if (!discarded.isEmpty()) {
                diagnostics.add(Diagnostic.builder(XiniReloadCodes.UNSAVED_DROPPED,
                        XiniReloadCodes.UNSAVED_DROPPED.message(Arg.number("count", discarded.size()))).build());
            }
            diagnostics.addAll(replayed.reports(Severity.WARNING));
            final PublishedState after = replayed.continuing(Math.addExact(before.revision(), 1L));
            final List<XiniPath> changed = StateDiff.changedPaths(before, after);
            final boolean published = !changed.isEmpty() || !sameFiles(before, after)
                    || !LiveReplay.sameLayers(before.live(), after.live());
            if (published) {
                this.publish(after, XiniChange.Cause.RELOAD);
            }
            return ReloadResults.reloaded(published, changed, discarded, replayed.dropped(), diagnostics,
                    loaded.plan());
        } finally {
            this.release();
        }
    }

    /**
     * Compares the files of two states by name, order and content.
     *
     * @param first one state
     * @param second other state
     * @return whether both were loaded from the same text
     */
    private static boolean sameFiles(@NotNull final PublishedState first, @NotNull final PublishedState second) {
        final List<XiniDocument> before = LiveSaves.documents(first);
        final List<XiniDocument> after = LiveSaves.documents(second);
        if (before.size() != after.size()) {
            return false;
        }
        for (int index = 0; index < before.size(); index++) {
            final XiniFileImage one = Objects.requireNonNull(before.get(index).image(), "image of a loaded file");
            final XiniFileImage other = Objects.requireNonNull(after.get(index).image(), "image of a loaded file");
            if (!one.resource().equals(other.resource()) || !one.contentHash().equals(other.contentHash())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Puts the note in front of a failure that the configuration was left as it is.
     *
     * @param failure failure of a load
     * @return failure with the note
     */
    @NotNull
    private static Failure previousKept(@NotNull final Failure failure) {
        final List<Diagnostic> diagnostics = new ArrayList<>();
        diagnostics.add(Diagnostic.builder(XiniReloadCodes.PREVIOUS_KEPT, XiniReloadCodes.PREVIOUS_KEPT.message())
                .build());
        failure.diagnostics().forEach(diagnostics::add);
        return Failure.of(DiagnosticList.of(diagnostics), failure.plan());
    }

    /**
     * Refuses a file operation while the calling thread holds an open transaction.
     *
     * @param message refusal naming the operation
     * @throws IllegalStateException if a transaction is open
     */
    private void requireNoTransaction(@NotNull final String message) {
        if (this.open != null) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * Writes one already converted absolute value, joining an open transaction when applicable.
     *
     * @param path absolute key path
     * @param value converted model value
     * @param into explicit insertion target or {@code null}
     */
    void write(@NotNull final XiniPath path, @NotNull final XiniValue value,
               @Nullable final XiniFileImage into) {
        final XiniEditResult result = this.tryWrite(path, value, into);
        result.orThrow();
    }

    /**
     * Tries one already converted absolute write.
     *
     * @param path absolute key path
     * @param value converted model value
     * @param into explicit insertion target or {@code null}
     * @return edit result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    XiniEditResult tryWrite(@NotNull final XiniPath path, @NotNull final XiniValue value,
                            @Nullable final XiniFileImage into) {
        return this.tryWrite(path, value, into, null);
    }

    /**
     * Tries one already converted absolute write whose planned result is verified before it is published.
     *
     * @param path absolute key path
     * @param value converted model value
     * @param into explicit insertion target or {@code null}
     * @param verify check of the planned candidate state that throws to refuse, or {@code null}
     * @return edit result
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    XiniEditResult tryWrite(@NotNull final XiniPath path, @NotNull final XiniValue value,
                            @Nullable final XiniFileImage into, @Nullable final Consumer<PublishedState> verify) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
        this.lockToChange();
        try {
            if (this.open != null) {
                try {
                    final List<Diagnostic> diagnostics = this.open.setConverted(path, value, into, verify);
                    return EditResults.edited(List.of(), diagnostics, this.current.state().plan());
                } catch (final XiniException failure) {
                    return EditResults.editFailed(failure);
                }
            }
            final PublishedState state = this.current.state();
            try {
                final Mutation mutation = this.applySet(state, state.live(), path, value, into);
                if (verify != null) {
                    verify.accept(state.withLive(mutation.next()));
                }
                final List<XiniPath> changed = this.commit(mutation.next(), List.of(path), XiniChange.Cause.SET);
                return EditResults.edited(changed, mutation.diagnostics(), state.plan());
            } catch (final XiniException failure) {
                return EditResults.editFailed(failure);
            }
        } finally {
            this.release();
        }
    }

    /**
     * Removes one absolute key, joining an open transaction when present.
     *
     * @param path absolute key path
     */
    void removeAbsolute(@NotNull final XiniPath path) {
        this.lockToChange();
        try {
            if (this.open != null) {
                this.open.removeConverted(path);
                return;
            }
            final PublishedState state = this.current.state();
            final Mutation mutation = this.applyRemove(state, state.live(), path);
            this.commit(mutation.next(), List.of(path), XiniChange.Cause.SET);
        } finally {
            this.release();
        }
    }

    /**
     * Resets one absolute key, joining an open transaction when present.
     *
     * @param path absolute key path
     */
    void resetAbsolute(@NotNull final XiniPath path) {
        this.lockToChange();
        try {
            if (this.open != null) {
                this.open.resetConverted(path);
                return;
            }
            final PublishedState state = this.current.state();
            final Mutation mutation = this.applyReset(state, state.live(), path);
            this.commit(mutation.next(), List.of(path), XiniChange.Cause.RESET);
        } finally {
            this.release();
        }
    }

    /**
     * Replaces one absolute computed key, joining an open transaction when present.
     *
     * @param path absolute key path
     * @param value converted value
     */
    void replaceScriptAbsolute(@NotNull final XiniPath path, @NotNull final XiniValue value) {
        this.lockToChange();
        try {
            if (this.open != null) {
                this.open.replaceConverted(path, value);
                return;
            }
            final PublishedState state = this.current.state();
            final Mutation mutation = this.applyReplaceScript(state, state.live(), path, value);
            this.commit(mutation.next(), List.of(path), XiniChange.Cause.SET);
        } finally {
            this.release();
        }
    }

    /**
     * Returns writability for one absolute path under the writer lock.
     *
     * @param path absolute key path
     * @return current verdict
     */
    @NotNull
    XiniWritability writabilityAbsolute(@NotNull final XiniPath path) {
        this.writer.lock();
        try {
            final PublishedState state = this.open == null ? this.current.state() : this.open.candidateState();
            return this.planner(state).writability(path, Cancellation.NONE);
        } finally {
            this.writer.unlock();
        }
    }

    /**
     * Resolves a model file to its planner image and reports outside-graph files safely.
     *
     * @param transaction transaction that requested the target
     * @param file model file
     * @return loaded file image
     * @throws NullPointerException if {@code transaction} is {@code null}
     */
    @NotNull
    XiniFileImage image(@NotNull final LiveTransaction transaction, @NotNull final XiniFile file) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(file, "file");
        final PublishedState state = transaction.candidateState();
        final ResourceId resource;
        try {
            resource = state.snapshot().resource(file);
        } catch (final IllegalArgumentException failure) {
            final XiniFile current = this.sameFile(state.snapshot().files(), file);
            if (current != null) {
                return this.image(transaction, current);
            }
            final XiniWriteException mapped = this.outsideGraph(state, file);
            transaction.remember(mapped);
            throw mapped;
        }
        for (final XiniFileImage image : this.planner(state).files()) {
            if (image.resource().equals(resource)) {
                return image;
            }
        }
        final XiniWriteException mapped = this.outsideGraph(state, file);
        transaction.remember(mapped);
        throw mapped;
    }

    /**
     * Finds the current description of a file that was described before a save.
     *
     * <p>A description holds the hash of the content, so a save gives every written file a new one. Callers may keep
     * the one they asked for first. A description of a file in memory that comes from another configuration fits none.
     *
     * @param files files of the current state
     * @param file earlier description
     * @return current description of the same file, or null when none or more than one fits
     */
    @Nullable
    private XiniFile sameFile(@NotNull final List<XiniFile> files, @NotNull final XiniFile file) {
        if (!this.isDescribed(file)) {
            return null;
        }
        XiniFile found = null;
        for (final XiniFile candidate : files) {
            if (candidate.isRoot() == file.isRoot() && candidate.name().equals(file.name())
                    && Objects.equals(candidate.path(), file.path())) {
                if (found != null) {
                    return null;
                }
                found = candidate;
            }
        }
        return found;
    }

    /**
     * Applies a converted set to a candidate live layer.
     *
     * @param state candidate state
     * @param layer current candidate layer
     * @param path absolute key path
     * @param value converted value
     * @param into explicit insertion image or null
     * @return next layer and non-error diagnostics
     */
    @NotNull
    Mutation applySet(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                      @NotNull final XiniPath path, @NotNull final XiniValue value,
                      @Nullable final XiniFileImage into) {
        this.requireKeyBudget(state, layer, path);
        final LiveLayer.Overlay existing = layer.overlay(path);
        if (existing != null && existing.inserted() && existing.value() != null) {
            final XiniValue protectedValue = this.protect(
                    state, path, value, existing.value() instanceof XiniValue.Secret);
            return new Mutation(layer.withOverlay(path, new LiveLayer.Overlay(protectedValue, true)), List.of());
        }
        final PlanResult result = this.planner(state).planSet(path, value, layer.pending(), into, Cancellation.NONE);
        if (result.isRefused()) {
            throw this.refusal(state, path, value, result);
        }
        if (existing != null && !existing.inserted() && result.outcome() == PlanResult.Outcome.UNCHANGED) {
            return new Mutation(layer.withoutOverlay(path), result.diagnostics());
        }
        if (result.outcome() == PlanResult.Outcome.VOLATILE) {
            final XiniValue protectedValue = this.protect(state, path, value, false);
            final XiniValue fileValue = state.fileValue(path);
            final LiveLayer next = fileValue != null && sameRevealed(fileValue, protectedValue)
                    ? layer.withoutOverlay(path)
                    : layer.withOverlay(path, new LiveLayer.Overlay(protectedValue,
                    state.snapshot().find(path) == null));
            return new Mutation(next, result.diagnostics());
        }
        return new Mutation(this.applyPersistent(layer, result), result.diagnostics());
    }

    /**
     * Applies a removal to a candidate live layer.
     *
     * @param state candidate state
     * @param layer current candidate layer
     * @param path absolute key path
     * @return next layer and non-error diagnostics
     * @throws XiniWriteException if the planner refuses the change
     */
    @NotNull
    Mutation applyRemove(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                         @NotNull final XiniPath path) {
        final LiveLayer.Overlay existing = layer.overlay(path);
        if (existing != null && existing.inserted() && existing.value() != null) {
            return new Mutation(layer.withoutOverlay(path), List.of());
        }
        final ResolvedEntry entry = state.snapshot().find(path);
        if (entry != null && WriteFailures.isRequired(entry)) {
            throw Exceptions.write(WriteFailures.requiredFailure(state, entry, path), path, null);
        }
        final String reader = state.hasKey(path) ? ScriptQuestions.staticReader(state, path) : null;
        if (reader != null) {
            throw Exceptions.write(WriteFailures.staticReaderFailure(state, path, reader), path, null);
        }
        final PlanResult result = this.planner(state).planRemove(
                path, CommentPolicy.ATTACHED, layer.pending(), Cancellation.NONE);
        if (result.isRefused()) {
            throw this.refusal(state, path, null, result);
        }
        if (result.outcome() == PlanResult.Outcome.VOLATILE) {
            return new Mutation(layer.withOverlay(path, new LiveLayer.Overlay(null, false)), result.diagnostics());
        }
        return new Mutation(this.applyPersistent(layer, result), result.diagnostics());
    }

    /**
     * Applies a reset to a candidate live layer.
     *
     * @param state candidate state
     * @param layer current candidate layer
     * @param path absolute key path
     * @return next layer without either change at the path
     */
    @NotNull
    Mutation applyReset(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                        @NotNull final XiniPath path) {
        final EditPlanner currentPlanner = this.planner(state);
        if (currentPlanner.writability(path, Cancellation.NONE) == XiniWritability.READ_ONLY) {
            final PlanResult result = currentPlanner.planRemove(
                    path, CommentPolicy.ATTACHED, layer.pending(), Cancellation.NONE);
            if (result.isRefused()) {
                throw this.refusal(state, path, null, result);
            }
        }
        return new Mutation(layer.without(path), List.of());
    }

    /**
     * Applies a computed-expression replacement to a candidate live layer.
     *
     * @param state candidate state
     * @param layer current candidate layer
     * @param path absolute key path
     * @param value converted replacement
     * @return next layer and non-error diagnostics
     */
    @NotNull
    Mutation applyReplaceScript(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                                @NotNull final XiniPath path, @NotNull final XiniValue value) {
        if (!state.hasKey(path)) {
            final String suggestion = AccessFailures.suggestion(state.snapshot(), path);
            final Failure failure = AccessFailures.missingKey(
                    state, path, "replaceScript", state.hasSection(path), suggestion);
            throw Exceptions.missingKey(failure, path, suggestion);
        }
        final EditPlanner currentPlanner = this.planner(state);
        if (currentPlanner.writability(path, Cancellation.NONE) == XiniWritability.READ_ONLY) {
            final PlanResult refusal = currentPlanner.planRemove(
                    path, CommentPolicy.ATTACHED, layer.pending(), Cancellation.NONE);
            throw this.refusal(state, path, null, refusal);
        }
        final ResolvedEntry entry = state.snapshot().find(path);
        if (entry == null || SnapshotReads.classify(entry).kind() != EntryRead.Kind.COMPUTED) {
            throw this.notComputed(state, path, entry);
        }
        final PlanResult result;
        try {
            result = currentPlanner.planReplaceScript(path, value, layer.pending(), Cancellation.NONE);
        } catch (final IllegalArgumentException failure) {
            throw this.notComputed(state, path, entry);
        }
        if (result.isRefused()) {
            throw this.refusal(state, path, value, result);
        }
        if (result.outcome() == PlanResult.Outcome.VOLATILE) {
            final XiniValue protectedValue = this.protect(state, path, value, false);
            return new Mutation(layer.withOverlay(path, new LiveLayer.Overlay(protectedValue, false)),
                    result.diagnostics());
        }
        return new Mutation(this.applyPersistent(layer, result), result.diagnostics());
    }

    /**
     * Publishes one changed live layer and returns actual changed paths.
     *
     * <p>In a configuration whose scripts run, the checks the change affects run first, against the state after the
     * change; if one fails, nothing is published.
     *
     * @param next candidate layer
     * @param touched first-touch order
     * @param cause operation reported to listeners
     * @return changed paths, empty when no publication occurred
     * @throws XiniCheckFailedException if a check fails after the change
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    private List<XiniPath> commit(@NotNull final LiveLayer next, @NotNull final List<XiniPath> touched,
                                  @NotNull final XiniChange.Cause cause) {
        final Checked checked = this.checked(next, touched);
        if (checked.changed().isEmpty()) {
            return List.of();
        }
        final PublishedState after = checked.state();
        final Failure refusal = checked.refusal();
        if (after == null || refusal != null) {
            throw Exceptions.checkFailed(Objects.requireNonNull(refusal, "refusal"),
                    checked.changed().getFirst(), checked.failed());
        }
        this.publish(after, cause);
        return checked.changed();
    }

    /**
     * Runs the checks of one changed live layer without publishing it.
     *
     * @param next candidate layer
     * @param touched first-touch order
     * @return the state to publish, the changed paths and the refusal of the checks; no changed path and no state
     *         when the layer changes nothing
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    private Checked checked(@NotNull final LiveLayer next, @NotNull final List<XiniPath> touched) {
        final PublishedState before = this.current.state();
        final PublishedState after = before.withLive(next);
        if (after == before) {
            return new Checked(null, List.of(), null, List.of());
        }
        final Set<XiniPath> unique = new LinkedHashSet<>(touched);
        final List<XiniPath> changed = new ArrayList<>();
        for (final XiniPath path : unique) {
            if (!before.live().sameAt(next, path)) {
                changed.add(path);
            }
        }
        if (changed.isEmpty()) {
            throw new IllegalStateException("a changed live layer must identify at least one touched path");
        }
        final CommitChecks.Verdict verdict = this.runChecks(before, after);
        return new Checked(verdict.state(), changed, verdict.failure(), verdict.failed());
    }

    /**
     * Runs a writing function as one change of this configuration.
     *
     * <p>The call holds the writer lock from before it runs until its writes are published, so no other change
     * interleaves with it; the writer lock is taken before the evaluation lock, as every change takes them. The writes
     * of a call that returned are applied in the order the function made them and published as one change of cause
     * {@link XiniChange.Cause#SCRIPT} once the checks they affect passed. A call that failed, a write the files
     * refuse, a write over a bound of the configuration and a broken check publish nothing. A change that a
     * function of the host makes on the calling thread while the call runs is refused, so nothing commits in
     * between.
     *
     * @param function absolute path of the function
     * @param deadline how long the call waits for the writer lock, unless the executor bounds its requests itself
     * @param run runs the function against the state it is given
     * @return the outcome, the refusal that replaced it, and the paths the call changed
     * @throws IllegalStateException if the calling thread is inside a change of this configuration
     */
    @NotNull
    public ScriptCalls.Written callWriting(@NotNull final XiniPath function, @NotNull final Duration deadline,
                                    @NotNull final Function<PublishedState, ScriptOutcome> run) {
        if (this.writer.isHeldByCurrentThread()) {
            throw new IllegalStateException("a mut fn cannot be called through a handle of the configuration inside"
                    + " edit() or another change of it; inside edit, call tx.function(path)");
        }
        final Duration bound = this.current.state().scripts().requestBoundOrNull();
        try {
            if (!this.writer.tryLock((bound == null ? deadline : bound).toNanos(), TimeUnit.NANOSECONDS)) {
                return ScriptCalls.Written.refused(bound == null ? CallFailures.lockBusy(function, deadline)
                        : CallFailures.heldUp(function, bound));
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ScriptCalls.Written.refused(CallFailures.lockCancelled(function));
        }
        this.callingSince = System.nanoTime();
        this.calling = true;
        try {
            final PublishedState state = this.current.state();
            final ScriptOutcome outcome = run.apply(state);
            final boolean returned = outcome instanceof ScriptOutcome.Value || outcome instanceof ScriptOutcome.Nothing;
            if (!returned || outcome.writes().isEmpty()) {
                return new ScriptCalls.Written(outcome, null, List.of());
            }
            LiveLayer layer = state.live();
            final List<XiniPath> touched = new ArrayList<>(outcome.writes().size());
            for (final KeyWrite write : outcome.writes()) {
                final PublishedState candidate = state.withLive(layer);
                final XiniValue value = write.value();
                try {
                    layer = (value == null ? this.applyRemove(candidate, layer, write.path())
                            : this.applySet(candidate, layer, write.path(), value, null)).next();
                } catch (final XiniException refused) {
                    final boolean secret = write.secret() || this.isSecret(state, write.path());
                    return ScriptCalls.Written.refused(ScriptCalls.writeRefused(write.path(), secret, refused));
                } catch (final IllegalStateException bounded) {
                    return ScriptCalls.Written.refused(ScriptCalls.writeBounded(write.path()));
                }
                touched.add(write.path());
            }
            final Checked checked = this.checked(layer, touched);
            final Failure refusal = checked.refusal();
            if (refusal != null) {
                return ScriptCalls.Written.refused(ScriptCalls.checkFailed(refusal, checked.failed()));
            }
            final PublishedState after = checked.state();
            if (after != null) {
                this.publish(after, XiniChange.Cause.SCRIPT);
            }
            return new ScriptCalls.Written(outcome, null, checked.changed());
        } finally {
            this.calling = false;
            this.release();
        }
    }

    /**
     * Runs a writing function inside an open edit, writing into its transaction.
     *
     * <p>The edit holds the writer lock already, so the call takes no lock and cannot wait for its own edit. The
     * function runs against the transaction's candidate state, and the writes of a call that returned are applied to
     * the transaction in the order the function made them. Nothing is checked and nothing is published here: the
     * edit runs the checks once and publishes everything when it commits. A call that failed, a write the files
     * refuse and a write over a bound leave the transaction as it was before the call. A change of the configuration
     * or of the transaction that a function of the host makes on the calling thread while the function runs is refused.
     *
     * @param transaction the open transaction the call joins
     * @param run runs the function against the state it is given
     * @return the outcome, the refusal that replaced it, and the paths the call wrote into the transaction
     * @throws IllegalStateException if the transaction is closed, rolled back or used from another thread
     * @since 0.2.0
     */
    @NotNull
    public ScriptCalls.Written callJoined(@NotNull final LiveTransaction transaction,
                                          @NotNull final Function<PublishedState, ScriptOutcome> run) {
        final PublishedState state = transaction.writableState();
        final boolean outer = this.calling;
        if (!outer) {
            this.callingSince = System.nanoTime();
        }
        this.calling = true;
        try {
            final ScriptOutcome outcome = run.apply(state);
            final boolean returned = outcome instanceof ScriptOutcome.Value || outcome instanceof ScriptOutcome.Nothing;
            if (!returned || outcome.writes().isEmpty()) {
                return new ScriptCalls.Written(outcome, null, List.of());
            }
            final ScriptFailure refusal = transaction.applyJoined(outcome.writes(),
                    path -> this.isSecret(state, path));
            if (refusal != null) {
                return ScriptCalls.Written.refused(refusal);
            }
            final Set<XiniPath> written = new LinkedHashSet<>();
            for (final KeyWrite write : outcome.writes()) {
                written.add(write.path());
            }
            return new ScriptCalls.Written(outcome, null, List.copyOf(written));
        } finally {
            this.calling = outer;
        }
    }

    /**
     * Takes the writer lock for a change, refusing a change from inside a running writing function or check.
     *
     * <p>The call publishes its writes as one change once it returned, and the checks judge the state a change would
     * publish, so nothing may commit while either runs. A thread that waits for the lock while a writing function
     * holds it for longer than a quarter of the script deadline, or than a request of an executor that bounds its
     * requests itself, gives up, so a function of the host that hands a
     * change to another thread and waits for it ends by a failure and does not block for good. The time counted is that
     * of the one running call, so an edit that holds the lock for long and makes short calls fails no waiter. Every
     * other holder is waited for.
     *
     * @throws IllegalStateException if the calling thread runs a writing function or the checks of this
     *                               configuration, or waited too long for a writing function
     */
    private void lockToChange() {
        if (!this.writer.isHeldByCurrentThread()) {
            final ScriptState scripts = this.current.state().scripts();
            final Duration request = scripts.requestBoundOrNull();
            final long bound = request != null ? request.toNanos()
                    : Math.max(1L, scripts.deadline().toNanos() / 4L);
            boolean interrupted = false;
            try {
                while (true) {
                    try {
                        if (this.writer.tryLock(bound, TimeUnit.NANOSECONDS)) {
                            break;
                        }
                    } catch (final InterruptedException ignored) {
                        interrupted = true;
                        continue;
                    }
                    // the time of the call, not of this wait: an edit may hold the lock long between short calls
                    if (this.calling && System.nanoTime() - this.callingSince >= bound) {
                        throw new IllegalStateException("a writing function of this configuration did not end within "
                                + (request == null ? "a quarter of its deadline" : request)
                                + "; change the configuration after the call returned");
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        } else {
            this.writer.lock();
        }
        if (this.calling || this.checking) {
            this.writer.unlock();
            throw new IllegalStateException(this.calling
                    ? "a configuration cannot be changed while a mut fn of it runs; change it after the call returned"
                    : "a configuration cannot be changed while its checks run");
        }
    }

    /**
     * Runs the checks of a change, refusing every change that a function of the host starts meanwhile.
     *
     * @param before state the change starts from
     * @param after state the change would publish
     * @return the verdict of the checks
     * @throws IllegalStateException if the calling thread evaluates this configuration already
     */
    @NotNull
    CommitChecks.Verdict runChecks(@NotNull final PublishedState before, @NotNull final PublishedState after) {
        final boolean outer = this.checking;
        this.checking = true;
        try {
            return CommitChecks.run(before, after);
        } finally {
            this.checking = outer;
        }
    }

    /**
     * Makes a state current and queues it for the change listeners.
     *
     * <p>The caller holds the writer lock and leaves through {@link #release()}. The state is written before the
     * notifier reads its listeners: a thread that registers in between either sees the new state or is told about it.
     *
     * @param after state to publish
     * @param cause operation reported to listeners
     */
    private void publish(@NotNull final PublishedState after, @NotNull final XiniChange.Cause cause) {
        final SnapshotView before = this.current;
        final SnapshotView next = new SnapshotView(after);
        this.describe(after);
        this.current = next;
        this.notifier.publish(before, next, cause);
    }

    /**
     * Releases one hold of the writer lock and delivers queued changes after the outermost one.
     *
     * <p>Every operation that can publish leaves the lock here, also when it fails. A listener therefore never
     * runs under the writer lock.
     */
    private void release() {
        this.writer.unlock();
        if (!this.writer.isHeldByCurrentThread()) {
            this.notifier.deliver();
        }
    }

    /**
     * Returns or creates the planner for a state's loaded snapshot.
     *
     * <p>Snapshot identity is intentional because a planner retains the exact evaluator and load graph that produced
     * it. A planner also knows which in-memory files must not be written, and is replaced when that changes.
     *
     * @param state candidate state
     * @return writer-confined planner
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private EditPlanner planner(@NotNull final PublishedState state) {
        final Set<ResourceId> readOnly = Set.copyOf(this.saves.files().readOnly());
        if (this.planner == null || this.plannerBase == null
                || this.plannerBase.snapshot() != state.snapshot() || !this.plannerReadOnly.equals(readOnly)) {
            this.planner = EditPlanner.builder(state.evaluator(), state.snapshot().load())
                    .policy(this.settings.writePolicy())
                    .fileStore(this.saves.files())
                    .readOnly(readOnly)
                    .scriptItems(ScriptQuestions.itemPaths(state))
                    .build();
            this.plannerBase = state;
            this.plannerReadOnly = readOnly;
        }
        return this.planner;
    }

    /**
     * Reports whether the files of a state make a path secret.
     *
     * @param state state whose files decide
     * @param path key of the files, or a key that could be inserted
     * @return whether a value of the key is secret
     */
    public boolean isSecret(@NotNull final PublishedState state, @NotNull final XiniPath path) {
        return this.planner(state).isSecret(path);
    }

    /**
     * Applies a persistent planner result with a bounded-log message.
     *
     * @param layer candidate layer
     * @param result non-refused planner result
     * @return updated layer
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    private LiveLayer applyPersistent(@NotNull final LiveLayer layer, @NotNull final PlanResult result) {
        if (result.outcome() == PlanResult.Outcome.PLANNED && !layer.pending().contains(result.path())
                && layer.pending().size() == ChangeLog.MAX_SIZE) {
            throw new IllegalStateException("the pending change log cannot exceed " + ChangeLog.MAX_SIZE
                    + " paths; save or discard changes before adding another path");
        }
        return layer.withPending(result.applyTo(layer.pending()));
    }

    /**
     * Maps a refused plan to the public exception hierarchy.
     *
     * @param state captured state
     * @param path requested path
     * @param supplied supplied value or null for removal
     * @param result refused plan
     * @return exception to throw
     */
    @NotNull
    private XiniException refusal(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                  @Nullable final XiniValue supplied, @NotNull final PlanResult result) {
        if (WriteFailures.isReadOnly(result)) {
            return Exceptions.readOnly(WriteFailures.failure(result, state), path);
        }
        final String code = result.diagnostics().getFirst().code().id();
        if ("XINI4001".equals(code) && supplied != null) {
            final ResolvedEntry entry = state.snapshot().find(path);
            final XiniType expected = keyType(entry);
            final XiniValue foundValue = reveal(supplied);
            final String expectedName = expected == null ? "value" : expected.name();
            final String foundName = foundValue.type().name();
            if (expected != null && numeric(expected.kind()) && numeric(foundValue.type().kind())
                    && SecretValues.convert(foundValue, expected) instanceof XiniConversion.OutOfRange) {
                final Failure failure = WriteFailures.numericTypeFailure(state, entry, path, expectedName, foundName);
                return Exceptions.type(failure, path, expectedName, foundName);
            }
            return Exceptions.type(WriteFailures.failure(result, state), path, expectedName, foundName);
        }
        return Exceptions.write(WriteFailures.failure(result, state), path, WriteFailures.reason(result));
    }

    /**
     * Builds {@code XINI5008} for a non-computed path.
     *
     * @param state captured state
     * @param path requested path
     * @param entry loaded entry or null
     * @return type exception
     */
    @NotNull
    private XiniTypeException notComputed(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                          @Nullable final ResolvedEntry entry) {
        final String found = entry == null || entry.value() == null ? "absent"
                : reveal(entry.value()).type().name();
        return Exceptions.type(AccessFailures.notComputed(state, path), path, "computed value", found);
    }

    /**
     * Builds {@code XINI4008} for an unknown explicit insertion file.
     *
     * @param state captured state
     * @param file unknown file
     * @return write exception
     */
    @NotNull
    private XiniWriteException outsideGraph(@NotNull final PublishedState state, @NotNull final XiniFile file) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.OUTSIDE_GRAPH,
                XiniWriteCodes.OUTSIDE_GRAPH.message(Arg.path("file", Bounded.tail(file.name())))).build();
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.write(failure, XiniPath.root(), null);
    }

    /**
     * Preserves effective secret status around one volatile caller value.
     *
     * @param state captured state
     * @param path requested path
     * @param value caller value
     * @param alreadySecret whether an existing overlay is secret
     * @return protected caller value
     */
    @NotNull
    private XiniValue protect(@NotNull final PublishedState state, @NotNull final XiniPath path,
                              @NotNull final XiniValue value, final boolean alreadySecret) {
        final boolean secret = alreadySecret || value instanceof XiniValue.Secret
                || this.planner(state).isSecret(path);
        final XiniValue revealed = reveal(value);
        return secret ? XiniValue.secret(revealed) : revealed;
    }

    /**
     * Enforces the configured distinct-key budget before an insertion.
     *
     * @param state captured state
     * @param layer candidate layer
     * @param path requested path
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    private void requireKeyBudget(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                                  @NotNull final XiniPath path) {
        if (this.exceedsKeyBudget(state, layer, path)) {
            throw new IllegalStateException("the live configuration cannot exceed " + this.maxKeys()
                    + " keys; remove, save, or discard changes before inserting another key");
        }
    }

    /**
     * Reports whether a value at a path would be a new key above the configured number.
     *
     * @param state captured state
     * @param layer candidate layer
     * @param path requested path
     * @return whether the key does not fit
     */
    boolean exceedsKeyBudget(@NotNull final PublishedState state, @NotNull final LiveLayer layer,
                             @NotNull final XiniPath path) {
        return state.snapshot().find(path) == null && !state.hasKey(path)
                && state.snapshot().size() + layer.insertedCount() >= this.maxKeys();
    }

    /**
     * Returns the configured number of distinct keys.
     *
     * @return positive limit
     */
    int maxKeys() {
        return this.settings.loadLimits().maxKeys();
    }

    /**
     * Returns the images of the files a change can be written to.
     *
     * @param state loaded state
     * @return images of the loaded files
     */
    @NotNull
    List<XiniFileImage> images(@NotNull final PublishedState state) {
        return this.planner(state).files();
    }

    /**
     * Converts one Java carrier for one key before taking the writer lock.
     *
     * <p>A registered quantity record takes its type from the state the write will see: the candidate of a transaction
     * the calling thread holds, else the published state. A reload between this call and the write is caught by the
     * planner, which refuses a quantity of another type than the key's.
     *
     * @param path absolute key path
     * @param value Java carrier
     * @return immutable model value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws XiniException if a registered quantity record cannot be written at the key
     */
    @NotNull
    public XiniValue convert(@NotNull final XiniPath path, @NotNull final Object value) {
        final LiveTransaction transaction = this.writer.isHeldByCurrentThread() ? this.open : null;
        final PublishedState state = transaction != null ? transaction.candidateState() : this.current.state();
        return this.convert(state, path, value, null);
    }

    /**
     * Converts one Java carrier for one key of a given state.
     *
     * @param state state whose types, registrations and values decide
     * @param path absolute key path
     * @param value Java carrier
     * @param into explicit insertion file, or {@code null}
     * @return immutable model value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws XiniException if a registered quantity record cannot be written at the key
     */
    @NotNull
    public XiniValue convert(@NotNull final PublishedState state, @NotNull final XiniPath path,
                      @NotNull final Object value, @Nullable final XiniFileImage into) {
        return QuantityWrites.convert(state, path, Objects.requireNonNull(value, "value"), into,
                this.settings.loadLimits().maxFileBytes());
    }

    /**
     * Validates and resolves one non-empty relative key path.
     *
     * @param relative relative path
     * @param base absolute view path
     * @return absolute key path
     * @throws NullPointerException if {@code relative} is {@code null}
     * @throws IllegalArgumentException if the argument is not accepted
     */
    @NotNull
    public static XiniPath requireKey(@NotNull final XiniPath relative, @NotNull final XiniPath base) {
        Objects.requireNonNull(relative, "relative");
        Objects.requireNonNull(base, "base");
        if (relative.isRoot()) {
            throw new IllegalArgumentException("a key path must name a key below the view");
        }
        return base.resolve(relative);
    }

    /**
     * Reveals one model value for semantic comparison and type inspection only.
     *
     * @param value possibly secret value
     * @return revealed immutable value
     */
    @NotNull
    private static XiniValue reveal(@NotNull final XiniValue value) {
        return SecretValues.unmask(value);
    }

    /**
     * Compares two values semantically after removing at most one secret wrapper and source spelling.
     *
     * @param left first value
     * @param right second value
     * @return semantic equality
     */
    static boolean sameRevealed(@NotNull final XiniValue left, @NotNull final XiniValue right) {
        final XiniValue expected = reveal(left);
        final XiniValue candidate = reveal(right);
        final XiniConversion.Outcome expectedValue = SecretValues.convert(expected, expected.type());
        final XiniConversion.Outcome candidateValue = SecretValues.convert(candidate, expected.type());
        return expectedValue instanceof final XiniConversion.Converted expectedCarrier
                && candidateValue instanceof final XiniConversion.Converted candidateCarrier
                && expectedCarrier.value().equals(candidateCarrier.value());
    }

    /**
     * Resolves the type used by persistent set planning.
     *
     * <p>This mirrors the store planner's key-type rule because the facade must translate a numeric out-of-range
     * refusal
     * to its public access diagnostic without importing store internals.
     *
     * @param entry loaded entry or null
     * @return declared or inferred type, or null
     */
    @Nullable
    private static XiniType keyType(@Nullable final ResolvedEntry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.declaredType() != null) {
            return entry.declaredType();
        }
        final XiniValue written = entry.winner().declaration().value();
        if (entry.origin().file().level() != XiniLevel.XINI || written == null || written instanceof XiniValue.Script) {
            return null;
        }
        return written.type();
    }

    /**
     * Reports whether a value kind belongs to the three numeric families.
     *
     * @param kind value kind
     * @return numeric flag
     */
    private static boolean numeric(@NotNull final XiniValueKind kind) {
        return kind == XiniValueKind.INTEGER || kind == XiniValueKind.FLOAT || kind == XiniValueKind.DECIMAL;
    }

    /**
     * Returns root display, visible key count, and revision without values.
     *
     * @return bounded non-secret summary
     */
    @NotNull
    @Override
    public String toString() {
        final PublishedState state = this.current.state();
        final String root = Bounded.oneLine(Bounded.tail(this.current.files().getFirst().name()));
        return "XiniConfig[" + root + ", " + state.entriesBelow(XiniPath.root()).size()
                + " keys, revision " + state.revision() + ']';
    }

    /**
     * Carries the checks of one changed live layer.
     *
     * @param state the state to publish, or {@code null} if the checks refused the change or nothing changed
     * @param changed the changed paths in first-touch order, empty if nothing changed
     * @param refusal the refusal of the checks, or {@code null}
     * @param failed paths of the failed checks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Checked(@Nullable PublishedState state, @NotNull List<XiniPath> changed,
                           @Nullable Failure refusal, @NotNull List<XiniPath> failed) {

        /**
         * Copies the paths.
         *
         * @throws NullPointerException if a list is {@code null} or holds {@code null}
         */
        Checked {
            changed = List.copyOf(changed);
            failed = List.copyOf(failed);
        }
    }

    /**
     * Carries one candidate layer and non-error planner diagnostics.
     *
     * @param next candidate live layer
     * @param diagnostics warnings and notes in planning order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mutation(@NotNull LiveLayer next, @NotNull List<Diagnostic> diagnostics) {

        /**
         * Defensively copies mutation diagnostics.
         *
         * @throws NullPointerException if an argument or diagnostic is {@code null}
         */
        Mutation {
            Objects.requireNonNull(next, "next");
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        }
    }
}
