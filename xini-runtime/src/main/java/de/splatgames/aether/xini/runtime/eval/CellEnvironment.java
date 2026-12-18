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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.KeyWrites;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Environment of one run against the memo cells of one published state.
 *
 * <p>A read of a data key returns the value of the view and charges nothing. A read of a computed key charges one
 * step, then checks in this order: a secret key read by an evaluation that is neither secret nor a check traps with
 * {@code XINI3020}; a key of a file whose scripts do not run traps with {@code XINI3019}; a key that is being evaluated
 * on this run traps with {@code XINI3010}. Then a settled cell answers, or the body is evaluated on the reading thread
 * inside one guest call level, with its own frame.
 *
 * <p>The result of a nested evaluation is not written into the cells at once. It is kept in this run and committed by
 * {@link #settle()}, which the executor calls on the calling thread after the run ended; the calling thread holds the
 * evaluation lock of the configuration then. A run whose thread had to be given up is never settled, so its thread
 * cannot write a cell. A value trap is kept in the cell that raised it and in every cell it passed; a limit, a
 * deadline, a cancellation or a native-stack abort passes the nested reads without being caught, so the cells that
 * were being evaluated stay empty, and the cells that completed before stay kept.
 *
 * <p>A run with an overlay neither reads nor settles cells: its data differ from the state the cells belong to.
 *
 * <p>A call of a mutating function reads through the cells until its first write. From then on its data differ from
 * the state as well: a cell, settled or kept by this run, that no written key reaches, directly or through the paths of
 * other reached cells, still answers; every other computed key is evaluated for this run alone. Those values answer
 * later reads of the run until the next write drops them, and they are never settled.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CellEnvironment implements RunEnvironment {

    /**
     * Cells of the state this run reads.
     */
    @NotNull
    private final ComputedCells cells;

    /**
     * Scripts of the computed keys.
     */
    @NotNull
    private final ScriptProgram program;

    /**
     * Request of the run, with its overlay and limits.
     */
    @NotNull
    private final ExecutionRequest request;

    /**
     * Whether cells answer reads and nested results are kept, which a run with an overlay does not do.
     */
    private final boolean memo;

    /**
     * Whether {@link #settle()} commits the kept results: only if the opening thread holds the evaluation lock.
     */
    private final boolean committing;

    /**
     * Frame of the target.
     */
    @NotNull
    private final Frame target;

    /**
     * Frames in evaluation, the innermost first.
     */
    @NotNull
    private final Deque<Frame> frames = new ArrayDeque<>();

    /**
     * Cells whose definition is being evaluated on this run.
     */
    @NotNull
    private final Set<ComputedCells.CellKey> active = new HashSet<>();

    /**
     * Results of nested evaluations, committed by {@link #settle()}.
     */
    @NotNull
    private final Map<ComputedCells.CellKey, ComputedCell> kept = new LinkedHashMap<>();

    /**
     * Counter of the active levels of this top-level evaluation.
     */
    @NotNull
    private final ActiveLevels levels = new ActiveLevels();

    /**
     * Writes of the mutating function call this environment serves; empty for every other run.
     */
    @NotNull
    private final WriteLog writeLog = new WriteLog();

    /**
     * Results of the evaluations since the last write, dropped by every write and never settled.
     */
    @NotNull
    private final Map<ComputedCells.CellKey, ComputedCell> local = new HashMap<>();

    /**
     * Cells, settled or kept, that the writes of this run reach; {@code null} before the first write.
     */
    @Nullable
    private Set<ComputedCells.CellKey> dirty;

    /**
     * The written paths and the paths of the {@link #dirty} cells.
     */
    @NotNull
    private final Set<XiniPath> dirtyPaths = new HashSet<>();

    /**
     * Number of writes so far; an evaluation that began before a write keeps nothing.
     */
    private int epoch;

    /**
     * Opens the environment of one target.
     *
     * @param cells cells of the state
     * @param program scripts of the computed keys
     * @param request request with exactly one target
     * @param committing whether {@link #settle()} commits
     */
    CellEnvironment(@NotNull final ComputedCells cells, @NotNull final ScriptProgram program,
                    @NotNull final ExecutionRequest request, final boolean committing) {
        this.cells = cells;
        this.program = program;
        this.request = request;
        this.memo = request.overlay().isEmpty();
        this.committing = committing && this.memo;
        final XiniPath path = request.targets().getFirst();
        this.target = switch (request.kind()) {
            case EVALUATE -> {
                final ConfigurationView.Entry entry = cells.view().entry(path);
                final CompiledScript script = program.computed(path);
                final ComputedCells.CellKey key = new ComputedCells.CellKey(path, entry == null ? null : entry.file());
                this.active.add(key);
                cells.log().evaluated(path);
                yield new Frame(key, (entry != null && entry.secret()) || (script != null && script.isSecret()), false,
                        script != null && script.isVolatile());
            }
            case CHECK -> new Frame(null, false, true, false);
            case CALL -> new Frame(null, program.isSecretFunction(path), false, false);
        };
        this.frames.push(this.target);
    }

    /**
     * Reads one path from the state of the run.
     *
     * @param context active evaluation context used for charging, nesting and cancellation
     * @param path path to record and read
     * @param definingFile file whose definition is read, or {@code null} for the winning definition
     * @return the real unmasked value, or {@code null} when the path has no value
     * @throws NullPointerException if {@code context} or {@code path} is {@code null}
     * @throws XiniTrap if a secret key is read by an evaluation that may not, a script of a file whose scripts do not
     *         run is read, the read cycles, or the read key fails with a value trap
     */
    @Nullable
    @Override
    public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                          @Nullable final ResourceId definingFile) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(path, "path");
        final Frame frame = Objects.requireNonNull(this.frames.peek(), "frame");
        frame.read(path);
        final ConfigurationView view = this.cells.view();
        final ConfigurationView.Entry entry = definingFile == null ? view.entry(path) : view.entry(path, definingFile);
        // the overlay replaces the published value of a path: a read of one file's own definition, a local key above
        // all, is never answered from it
        final boolean overlaid = this.request.overlay().containsKey(path)
                && (definingFile == null || this.isWinner(path, definingFile));
        if (entry == null) {
            return overlaid ? this.request.overlay().get(path) : null;
        }
        final boolean computed = entry.isComputed() && !overlaid;
        if (computed) {
            context.step();
        }
        if (entry.secret()) {
            if (!frame.readsSecrets()) {
                throw trap(context, XiniRuntimeCodes.SECRET_READ, path);
            }
            frame.becomeSecret();
        }
        final KeyWrite written = this.writeLog.find(path);
        if (written != null && (definingFile == null || this.isWinner(path, definingFile))) {
            // the call reads what it wrote, from the winning definition only
            return written.value();
        }
        if (!computed) {
            return overlaid ? this.request.overlay().get(path) : entry.payload();
        }
        if (!entry.scriptsRun()) {
            throw trap(context, XiniRuntimeCodes.SCRIPT_DENIED, path);
        }
        final ComputedCells.CellKey key = new ComputedCells.CellKey(path, entry.file());
        if (this.active.contains(key)) {
            this.inheritVolatility(key, frame);
            final List<XiniPath> cycle = this.cycle(key);
            final XiniPath first = canonicalStart(cycle);
            throw XiniTrap.of(context, XiniRuntimeCodes.EVALUATION_CYCLE, Arg.code("path", first.toString()),
                    Arg.text("chain", chain(cycle, first)));
        }
        final ComputedCell cell = this.memo ? this.answering(key) : null;
        if (cell instanceof final ComputedCell.Value value) {
            this.cells.log().hit(path);
            if (value.isSecret()) {
                frame.becomeSecret();
            }
            return value.value();
        }
        if (cell instanceof final ComputedCell.Failed failed && failed.trap() != null) {
            this.cells.log().hit(path);
            if (failed.isSecret()) {
                frame.becomeSecret();
            }
            throw failed.trap().within(path);
        }
        // No cell, or the failure of a host request, which is evaluated again under the budget of this reader.
        return this.evaluate(context, key, entry, definingFile, frame);
    }

    /**
     * Returns the counter of this top-level evaluation.
     *
     * @return the counter, the same on every call
     */
    @NotNull
    @Override
    public ActiveLevels levels() {
        return this.levels;
    }

    /**
     * Returns the maximum length of the request's limits.
     *
     * @return the positive length cap
     */
    @Override
    public int maxLength() {
        return this.request.limits().maxLength();
    }

    /**
     * Lists the keys of a section and records the section as read.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return the names in file order, without functions and checks; empty if the path is no section
     * @throws NullPointerException if {@code context} or {@code section} is {@code null}
     */
    @NotNull
    @Override
    public List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(this.frames.peek(), "frame").read(section);
        return this.cells.view().keys(section);
    }

    /**
     * Lists the sections directly below a section and records the section as read.
     *
     * @param context active evaluation context
     * @param section absolute path of the section
     * @return the names in file order; empty if the path is no section
     * @throws NullPointerException if {@code context} or {@code section} is {@code null}
     */
    @NotNull
    @Override
    public List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(this.frames.peek(), "frame").read(section);
        return this.cells.view().sections(section);
    }

    /**
     * Reports whether a path names a key with a value, without reading the value.
     *
     * <p>A secret key answers like any other, because its name is not secret. The path is recorded when it names a
     * key or a section; otherwise the nearest section above it is, so that a key added there later is seen.
     *
     * @param context active evaluation context
     * @param path absolute path of the key
     * @return {@code true} for a data or computed key and for a path of the overlay
     * @throws NullPointerException if {@code context} or {@code path} is {@code null}
     */
    @Override
    public boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(path, "path");
        final ConfigurationView.Entry entry = this.record(path);
        return this.request.overlay().containsKey(path) || entry != null
                && (entry.form() == KeyFacts.Form.DATA || entry.form() == KeyFacts.Form.COMPUTED);
    }

    /**
     * Reads a key that a script names at run time.
     *
     * <p>A path that names no key with a value is recorded like a question of {@link #has} and gives {@code null};
     * any other is read with every rule of {@link #read}.
     *
     * @param context active evaluation context
     * @param path absolute path of the key
     * @return the real unmasked value, or {@code null} when the path names no key with a value
     * @throws NullPointerException if {@code context} or {@code path} is {@code null}
     * @throws XiniTrap if {@link #read} traps
     */
    @Nullable
    @Override
    public XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
        if (!this.has(context, path)) {
            return null;
        }
        return this.read(context, path, null);
    }

    /**
     * Records the path, or the nearest section above it when it names neither a key nor a section.
     *
     * @param path absolute path
     * @return the winning definition of the path, or {@code null}
     */
    @Nullable
    private ConfigurationView.Entry record(@NotNull final XiniPath path) {
        final Frame frame = Objects.requireNonNull(this.frames.peek(), "frame");
        final ConfigurationView view = this.cells.view();
        final ConfigurationView.Entry entry = view.entry(path);
        XiniPath recorded = path;
        if (entry == null && !this.request.overlay().containsKey(path)) {
            // bounded by the length of the path; the root is a section of every view
            while (!recorded.isRoot() && !view.isSection(recorded)) {
                recorded = Objects.requireNonNull(recorded.parent(), "parent");
            }
        }
        frame.read(recorded);
        return entry;
    }

    /**
     * Reports whether a file defines the winning definition of a path.
     *
     * @param path absolute path
     * @param file defining file
     * @return {@code true} if the winning definition of {@code path} comes from {@code file}
     */
    private boolean isWinner(@NotNull final XiniPath path, @NotNull final ResourceId file) {
        final ConfigurationView.Entry winner = this.cells.view().entry(path);
        return winner != null && winner.file().equals(file);
    }

    /**
     * Records a write of one key for the mutating function call this environment serves.
     *
     * <p>The write is checked before it is logged: the run must be a call, its capabilities must grant the key, the
     * key must still be a data key of the view, and the view must accept a write of it. Later reads of the run see the
     * written value; a second write of the key replaces the value and keeps the position of the first.
     *
     * @param context active evaluation context
     * @param key absolute key to write
     * @param value plain value of the key's type, or {@code null} to leave an optional key absent
     * @throws NullPointerException if {@code context} or {@code key} is {@code null}
     * @throws IllegalStateException if the run is no call or the run does not hold a grant of the key; each is a
     *         defect of the wiring, not of the script
     * @throws XiniTrap if the key is no data key any more, because the host removed it or turned it computed after
     *         the load checked the write, or if the file that defines the key cannot be written
     */
    @Override
    public void write(@NotNull final ExecutionContext context, @NotNull final XiniPath key,
                      @Nullable final XiniValue value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        if (this.request.kind() != ExecutionRequest.Kind.CALL) {
            throw new IllegalStateException("only a call of a mutating function writes keys");
        }
        final KeyWrites grant = context.capabilities().find(KeyWrites.class);
        if (grant == null || !grant.covers(key)) {
            throw new IllegalStateException("the run holds no grant to write " + key);
        }
        final ConfigurationView view = this.cells.view();
        final ConfigurationView.Entry entry = view.entry(key);
        if (entry == null || entry.form() != KeyFacts.Form.DATA) {
            // the load checked the target as a data key; the host removed it or turned it computed since then
            throw XiniTrap.of(context, XiniRuntimeCodes.WRITE_REFUSED, Arg.code("path", key.toString()),
                    Arg.text("reason", entry == null ? "the key does not exist any more" : "it is no data key"));
        }
        if (!view.acceptsWrite(key)) {
            throw XiniTrap.of(context, XiniRuntimeCodes.WRITE_REFUSED, Arg.code("path", key.toString()),
                    Arg.text("reason", '`' + entry.file().displayName() + "` cannot be written"));
        }
        this.writeLog.put(new KeyWrite(key, value, entry.secret()));
        this.written(key);
    }

    /**
     * Drops the values evaluated for this run alone and adds the cells a written key reaches to the dirty ones.
     *
     * <p>A key written before reached its cells then; the cells and the kept results do not change while the run holds
     * the evaluation lock, so only a first write of a key walks the cells.
     *
     * @param key the written key
     */
    private void written(@NotNull final XiniPath key) {
        this.epoch++;
        this.local.clear();
        if (this.dirty == null) {
            this.dirty = new HashSet<>();
        }
        if (this.dirtyPaths.add(key)) {
            for (final ComputedCells.CellKey reached : this.cells.dependants(List.of(key), this.kept)) {
                this.dirty.add(reached);
                this.dirtyPaths.add(reached.path());
            }
        }
    }

    /**
     * Returns the writes of the call, in the order of their first write.
     *
     * @return the writes; empty for every run that is not a call of a mutating function
     */
    @NotNull
    @Override
    public @Unmodifiable List<KeyWrite> writes() {
        return this.writeLog.writes();
    }

    /**
     * Returns the paths the target read itself.
     *
     * @return the paths in the order of their first read; the reads of nested evaluations are not repeated
     */
    @NotNull
    @Override
    public List<XiniPath> reads() {
        return List.copyOf(this.target.reads());
    }

    /**
     * Reports whether the target read a volatile value.
     *
     * @return {@code true} if a value it read, directly or through other keys, was volatile
     */
    @Override
    public boolean isVolatile() {
        return this.target.isVolatile();
    }

    /**
     * Reports whether the target read a secret entry or a secret value.
     *
     * @return {@code true} if its outcome, and the message of a trap, are secret as a whole
     */
    @Override
    public boolean isSecret() {
        return this.target.isSecret();
    }

    /**
     * Commits the results of the nested evaluations of this run into the cells of its state.
     *
     * <p>Nothing is committed for a run with an overlay or one opened without the evaluation lock.
     */
    @Override
    public void settle() {
        if (this.committing) {
            this.cells.commit(this.kept);
        }
        this.kept.clear();
    }

    /**
     * Evaluates the body of a computed key for a nested read and keeps its result.
     *
     * @param context active evaluation context
     * @param key cell of the definition
     * @param entry entry of the definition
     * @param definingFile file named by the read, or {@code null}
     * @param reader frame of the reading evaluation
     * @return the value, or {@code null} for an absent optional result
     * @throws XiniTrap if the body raises a value trap, with {@code key}'s path in front of its chain
     * @throws IllegalStateException if the program has no script for the definition the view names
     */
    @Nullable
    private XiniValue evaluate(@NotNull final ExecutionContext context, @NotNull final ComputedCells.CellKey key,
                               @NotNull final ConfigurationView.Entry entry, @Nullable final ResourceId definingFile,
                               @NotNull final Frame reader) {
        final XiniPath path = key.path();
        final CompiledScript script = this.script(path, entry, definingFile);
        final Frame inner = new Frame(key, entry.secret() || script.isSecret(), false, script.isVolatile());
        final int began = this.epoch;
        context.enterCall(new GuestCallSite(path.toString(), null));
        try {
            this.cells.log().evaluated(path);
            this.frames.push(inner);
            this.active.add(key);
            final XiniValue value;
            try {
                value = script.evaluate(context, this);
            } catch (final XiniTrap trap) {
                this.keep(key, inner, null, trap, began);
                throw trap.within(path);
            } finally {
                this.active.remove(key);
                this.frames.pop();
                if (inner.isVolatile()) {
                    reader.becomeVolatile();
                }
                if (inner.isSecret()) {
                    reader.becomeSecret();
                }
            }
            this.keep(key, inner, value, null, began);
            return value;
        } finally {
            context.exitCall();
        }
    }

    /**
     * Finds the script of a definition.
     *
     * @param path path of the key
     * @param entry entry of the definition
     * @param definingFile file named by the read, or {@code null}
     * @return the script
     * @throws IllegalStateException if the program has none
     */
    @NotNull
    private CompiledScript script(@NotNull final XiniPath path, @NotNull final ConfigurationView.Entry entry,
                                  @Nullable final ResourceId definingFile) {
        CompiledScript script = definingFile == null ? null : this.program.computed(path, definingFile);
        if (script == null) {
            final ConfigurationView.Entry winner = definingFile == null ? entry : this.cells.view().entry(path);
            if (winner != null && winner.file().equals(entry.file())) {
                script = this.program.computed(path);
            }
        }
        if (script == null) {
            throw new IllegalStateException("the program has no script for the computed key " + path + " of "
                    + entry.file());
        }
        return script;
    }

    /**
     * Keeps the result of a nested evaluation for {@link #settle()}, unless it is volatile or the run keeps nothing.
     *
     * <p>After the first write of a call the result is kept for this run alone, until the next write; a result whose
     * evaluation began before the latest write is not kept at all.
     *
     * @param key cell of the definition
     * @param frame frame of the evaluation
     * @param value value, or {@code null}
     * @param trap value trap the body raised, or {@code null} for a value
     * @param began number of writes when the evaluation began
     */
    private void keep(@NotNull final ComputedCells.CellKey key, @NotNull final Frame frame,
                      @Nullable final XiniValue value, @Nullable final XiniTrap trap, final int began) {
        if (!this.memo || frame.isVolatile() || began != this.epoch) {
            return;
        }
        final Map<ComputedCells.CellKey, ComputedCell> into = this.dirty == null ? this.kept : this.local;
        if (trap != null && trap.code() == XiniRuntimeCodes.ALLOCATION_LIMIT) {
            // The limit is the request's; the next request may run under another.
            return;
        }
        if (trap == null) {
            into.put(key, new ComputedCell.Value(value, frame.reads(), frame.isSecret()));
            return;
        }
        final ScriptFailure described = Failures.trap(trap, key.path());
        final ScriptFailure failure = frame.isSecret() ? described.redacted() : described;
        final ScriptOutcome.Trapped outcome = ScriptOutcome.trapped(failure, ScriptStats.none())
                .withReads(frame.reads()).withSecret(frame.isSecret());
        into.put(key, new ComputedCell.Failed(outcome, trap, frame.reads(), frame.isSecret()));
    }

    /**
     * Finds the cell that answers a read of this run.
     *
     * <p>Before the first write that is a result of this run or a settled cell. After it, a value evaluated for this
     * run since the last write answers, or a cell that no write reaches; a cell that reads a dirty path, directly or
     * through the cells it read, is never taken, even if it was settled after the writes were walked.
     *
     * @param key cell key
     * @return the cell, or {@code null} if the key has to be evaluated
     */
    @Nullable
    private ComputedCell answering(@NotNull final ComputedCells.CellKey key) {
        final Set<ComputedCells.CellKey> reached = this.dirty;
        if (reached == null) {
            return this.settled(key);
        }
        final ComputedCell own = this.local.get(key);
        if (own != null || reached.contains(key)) {
            return own;
        }
        final ComputedCell cell = this.settled(key);
        if (cell == null) {
            return null;
        }
        // The same transitive walk as the derivation of a state: a cell settled after the writes were walked reads
        // a dirty path directly or through the cells it read, which only a fresh walk over the cells now settled sees.
        return this.cells.dependants(this.dirtyPaths, this.kept).contains(key) ? null : cell;
    }

    /**
     * Looks up a cell among the results of this run, then among the cells of the state.
     *
     * @param key cell key
     * @return the cell, or {@code null}
     */
    @Nullable
    private ComputedCell settled(@NotNull final ComputedCells.CellKey key) {
        final ComputedCell own = this.kept.get(key);
        return own != null ? own : this.cells.cell(key);
    }

    /**
     * Makes a frame that cycles back into a key under evaluation volatile when any evaluation of the cycle is.
     *
     * <p>A completed read passes the volatility of the key it read to the reader. A read that cycles has no completed
     * result to take it from, yet a fresh evaluation of the reader would pass through every key of the cycle, from the
     * key read again to the reader. So the reader takes the volatility of those evaluations; otherwise it would be kept
     * although its result depends on a volatile key.
     *
     * @param key cell being evaluated and read again
     * @param reader frame of the read that cycles
     */
    private void inheritVolatility(@NotNull final ComputedCells.CellKey key, @NotNull final Frame reader) {
        for (final Frame frame : this.frames) {
            if (frame.isVolatile()) {
                reader.becomeVolatile();
                return;
            }
            if (key.equals(frame.cell())) {
                return;
            }
        }
    }

    /**
     * Lists the keys of a dynamic cycle, from the evaluation of {@code key} to the read that reached it again.
     *
     * @param key cell being evaluated and read again
     * @return the keys of the cycle in the order of the reads
     */
    @NotNull
    private List<XiniPath> cycle(@NotNull final ComputedCells.CellKey key) {
        final List<XiniPath> cycle = new ArrayList<>();
        boolean inside = false;
        final Iterator<Frame> outermostFirst = this.frames.descendingIterator();
        while (outermostFirst.hasNext()) {
            final ComputedCells.CellKey cell = outermostFirst.next().cell();
            inside = inside || key.equals(cell);
            if (inside && cell != null) {
                cycle.add(cell.path());
            }
        }
        return cycle;
    }

    /**
     * Picks the key a cycle is named from: the smallest path, so that the message does not depend on which key of the
     * cycle was read first.
     *
     * @param cycle keys of the cycle
     * @return the smallest path by its text
     */
    @NotNull
    private static XiniPath canonicalStart(@NotNull final List<XiniPath> cycle) {
        XiniPath first = cycle.getFirst();
        for (final XiniPath candidate : cycle) {
            if (candidate.toString().compareTo(first.toString()) < 0) {
                first = candidate;
            }
        }
        return first;
    }

    /**
     * Names the keys of a cycle in canonical order, starting and ending at {@code first}.
     *
     * @param cycle keys of the cycle in the order of the reads
     * @param first the key to start at, one of {@code cycle}
     * @return the chain, such as {@code a -> b -> a}
     */
    @NotNull
    private static String chain(@NotNull final List<XiniPath> cycle, @NotNull final XiniPath first) {
        final int start = cycle.indexOf(first);
        final StringBuilder chain = new StringBuilder();
        for (int offset = 0; offset < cycle.size(); offset++) {
            chain.append(cycle.get((start + offset) % cycle.size())).append(" -> ");
        }
        return chain.append(first).toString();
    }

    /**
     * Creates a trap whose message names one path.
     *
     * @param context active evaluation context
     * @param code trap code with a {@code path} argument
     * @param path path to name
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final ExecutionContext context, @NotNull final XiniRuntimeCodes code,
                                 @NotNull final XiniPath path) {
        return XiniTrap.of(context, code, Arg.code("path", path.toString()));
    }

    /**
     * Describes the environment.
     *
     * @return the number of frames and kept results
     */
    @NotNull
    @Override
    public String toString() {
        return "CellEnvironment[frames=" + this.frames.size() + ", kept=" + this.kept.size() + ']';
    }
}
