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

package de.splatgames.aether.xini.script.internal.effect;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.access.ScriptAccess;
import de.splatgames.aether.xini.script.internal.graph.DependencyGraph;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Follows the calls of all scripts of a load once, tells what each script may do, and reports the scripts that hide a
 * secret.
 *
 * <p>A body is tainted when its read set holds a {@code secret} key, or when it names a function or method of a
 * {@code script} block whose body is tainted. Items have no word to write, so the taint passes through them. A section
 * function has the word: who calls it reads a path that is {@code secret} or not, and a section function that hides a
 * secret is reported itself, not its callers. Each computed value and section function whose body is tainted and whose
 * own file does not say {@code secret} gets one {@code XINI2506}, with the shortest chain of names that leads to a
 * secret. A {@code check} gives no value and is exempt.
 *
 * <p>A function at a {@code secret} path that writes a key that is not {@code secret}, or calls a {@code mut fn} that
 * is not {@code secret} and does so, is {@code XINI2607}. A {@code secret} function passes no such write on; it has
 * its own report.
 *
 * <p>Every flag is found by one breadth-first search over the reversed names, which starts at all bodies that have
 * the effect themselves; the taint keeps the distance of each body as well, so that each report shows the shortest
 * chain. No set of keys or hosts is carried from body to body, so the work grows with the number of names. The
 * bodies are checked and read in slices, so that this execution records one dependency per slice, not per script.
 *
 * <h2>Thread safety</h2>
 * An instance serves one query on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SecretChecker {

    /**
     * Most reports of one code that an execution emits; the rest is counted in one more report, so the number of
     * reports stays below the bound of a query for every load.
     */
    static final int MAX_REPORTS = 250_000;

    /**
     * Active query context.
     */
    @NotNull private final QueryContext context;
    /**
     * The load.
     */
    @NotNull private final LoadKey load;
    /**
     * Budget stepped for every node and edge.
     */
    @NotNull private final Budget budget;
    /**
     * Section script of each node, {@code null} for an item.
     */
    @NotNull private final List<KeyDefinition> definitions = new ArrayList<>();
    /**
     * Item of each node, {@code null} for a section script.
     */
    @NotNull private final List<ItemRef> items = new ArrayList<>();
    /**
     * Kind of each section script, {@code null} for an item.
     */
    @NotNull private final List<KeyTable.Kind> kinds = new ArrayList<>();
    /**
     * Section scripts whose own file says {@code secret}.
     */
    @NotNull private final BitSet declared = new BitSet();
    /**
     * Section functions at a {@code secret} path.
     */
    @NotNull private final BitSet secretPaths = new BitSet();
    /**
     * Node of each section script.
     */
    @NotNull private final Map<KeyDefinition, Integer> keyNodes = new HashMap<>();
    /**
     * Node of each item.
     */
    @NotNull private final Map<ItemRef, Integer> itemNodes = new HashMap<>();
    /**
     * Direct facts of each node.
     */
    @NotNull private BodyEffects[] effects = new BodyEffects[0];
    /**
     * Node named by each use, {@code -1} for an item that is not analysed.
     */
    @NotNull private int[][] uses = new int[0][];
    /**
     * Node called by each call, {@code -1} for a definition that is not analysed.
     */
    @NotNull private int[][] calls = new int[0][];
    /**
     * Nodes that name each node.
     */
    @NotNull private int[][] users = new int[0][];
    /**
     * Nodes that call each node.
     */
    @NotNull private int[][] callers = new int[0][];

    /**
     * Stores the context.
     *
     * @param context active query context
     * @param load the load
     */
    private SecretChecker(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        this.context = context;
        this.load = load;
        this.budget = KeyChecks.budget(context);
    }

    /**
     * Analyses the scripts of a load and reports {@code XINI2506} and {@code XINI2607}.
     *
     * @param context active query context
     * @param load the load
     * @return the effects of every script of the files that run scripts
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ScriptEffects effects(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final SecretChecker checker = new SecretChecker(context, load);
        checker.nodes();
        checker.edges();
        return checker.analyse();
    }

    /**
     * Takes the section scripts and the items of every file that runs scripts from their list.
     */
    private void nodes() {
        for (final EffectNodes.Node node : this.context.get(KeyQueries.EFFECT_NODES, this.load).nodes()) {
            this.budget.step();
            final int number = this.definitions.size();
            if (node.definition() != null) {
                this.keyNodes.put(node.definition(), number);
            } else {
                this.itemNodes.put(Objects.requireNonNull(node.item(), "item"), number);
            }
            this.declared.set(number, node.declared());
            this.definitions.add(node.definition());
            this.items.add(node.item());
            this.kinds.add(node.kind());
        }
    }

    /**
     * Reads the direct facts of every node and links the names and calls in both directions.
     */
    private void edges() {
        final int size = this.definitions.size();
        this.effects = new BodyEffects[size];
        this.uses = new int[size][];
        this.calls = new int[size][];
        for (int slice = 0; slice * EffectNodes.SLICE < size; slice++) {
            final List<EffectNodes.Entry> entries = this.context.get(KeyQueries.EFFECT_SLICE,
                    new EffectNodes.SliceKey(this.load, slice)).entries();
            for (int index = 0; index < entries.size(); index++) {
                final int node = slice * EffectNodes.SLICE + index;
                this.effects[node] = entries.get(index).effects();
                this.secretPaths.set(node, entries.get(index).secretPath());
            }
        }
        for (int node = 0; node < size; node++) {
            final BodyEffects found = this.effects[node];
            this.uses[node] = new int[found.uses().size()];
            for (int index = 0; index < this.uses[node].length; index++) {
                this.budget.step();
                this.uses[node][index] = this.itemNodes.getOrDefault(found.uses().get(index).item(), -1);
            }
            this.calls[node] = new int[found.calls().size()];
            for (int index = 0; index < this.calls[node].length; index++) {
                this.budget.step();
                this.calls[node][index] = this.keyNodes.getOrDefault(found.calls().get(index).target(), -1);
            }
        }
        this.users = this.reverse(this.uses);
        this.callers = this.reverse(this.calls);
    }

    /**
     * Turns edges around.
     *
     * @param forward targets of each node, {@code -1} for none
     * @return sources of each node, without repeats
     */
    @NotNull
    private int[][] reverse(@NotNull final int[][] forward) {
        final int[] counts = new int[forward.length];
        for (final int[] targets : forward) {
            for (final int target : targets) {
                if (target >= 0) {
                    counts[target]++;
                }
            }
        }
        final int[][] result = new int[forward.length][];
        for (int node = 0; node < forward.length; node++) {
            result[node] = new int[counts[node]];
        }
        Arrays.fill(counts, 0);
        for (int node = 0; node < forward.length; node++) {
            for (final int target : forward[node]) {
                this.budget.step();
                if (target >= 0) {
                    result[target][counts[target]++] = node;
                }
            }
        }
        return result;
    }

    /**
     * Runs the searches, reports, and builds the result.
     *
     * @return the effects of every script
     */
    @NotNull
    private ScriptEffects analyse() {
        final int size = this.definitions.size();
        final BitSet direct = new BitSet();
        final BitSet lookups = new BitSet();
        final BitSet hosts = new BitSet();
        final BitSet changing = new BitSet();
        for (int node = 0; node < size; node++) {
            direct.set(node, !this.effects[node].secrets().isEmpty());
            lookups.set(node, !this.effects[node].lookups().isEmpty());
            hosts.set(node, !this.effects[node].hosts().isEmpty() || !this.effects[node].capabilities().isEmpty());
        }
        for (int node = 0; node < size; node++) {
            changing.set(node, this.effects[node].isVolatile());
        }
        final BitSet secretPaths = this.secretPaths;
        final Taint taint = this.taint(direct);
        final BodyEffects.Write[] writes = this.openWrites(secretPaths);
        this.reportHidden(taint);
        this.reportWrites(secretPaths, writes);
        final BitSet secrets = this.reach(direct);
        final BitSet dynamic = this.reach(lookups);
        final BitSet host = this.reach(hosts);
        final BitSet volatility = this.reach(changing);
        final Map<KeyDefinition, EffectSet> keys = new HashMap<>();
        final Map<ItemRef, EffectSet> found = new HashMap<>();
        final Set<KeyDefinition> marked = new HashSet<>();
        final Map<KeyDefinition, List<XiniPath>> written = new HashMap<>();
        final Map<KeyDefinition, List<KeyDefinition>> writingCalls = new HashMap<>();
        for (int node = 0; node < size; node++) {
            final EffectSet set = new EffectSet(secrets.get(node), dynamic.get(node), host.get(node),
                    volatility.get(node), writes[node] != null);
            final KeyDefinition definition = this.definitions.get(node);
            if (definition == null) {
                found.put(this.items.get(node), set);
            } else {
                keys.put(definition, set);
                if (this.declared.get(node)) {
                    marked.add(definition);
                }
                this.directWrites(node, written, writingCalls);
            }
        }
        return ScriptAccess.effects(keys, found, marked, written, writingCalls);
    }

    /**
     * Records the keys a section script writes itself and the {@code mut fn} it calls itself.
     *
     * @param node the node of the section script
     * @param written receives the written keys
     * @param writingCalls receives the called {@code mut fn}
     */
    private void directWrites(final int node, @NotNull final Map<KeyDefinition, List<XiniPath>> written,
                              @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
        final KeyDefinition definition = Objects.requireNonNull(this.definitions.get(node), "definition");
        final BodyEffects found = this.effects[node];
        if (!found.writes().isEmpty()) {
            final List<XiniPath> paths = new ArrayList<>(found.writes().size());
            for (final BodyEffects.Write write : found.writes()) {
                paths.add(write.path());
            }
            written.put(definition, paths);
        }
        List<KeyDefinition> callees = null;
        for (int index = 0; index < this.calls[node].length; index++) {
            this.budget.step();
            final int target = this.calls[node][index];
            if (target >= 0 && this.kinds.get(target) == KeyTable.Kind.MUT_FUNCTION) {
                if (callees == null) {
                    callees = new ArrayList<>();
                }
                callees.add(found.calls().get(index).target());
            }
        }
        if (callees != null) {
            writingCalls.put(definition, callees);
        }
    }

    /**
     * Finds every node that has an effect itself or calls one that has it.
     *
     * @param sources nodes that have the effect themselves
     * @return the nodes that have it
     */
    @NotNull
    private BitSet reach(@NotNull final BitSet sources) {
        final BitSet seen = (BitSet) sources.clone();
        final int[] queue = new int[this.definitions.size()];
        int tail = 0;
        for (int node = sources.nextSetBit(0); node >= 0; node = sources.nextSetBit(node + 1)) {
            queue[tail++] = node;
        }
        for (int head = 0; head < tail; head++) {
            final int current = queue[head];
            for (final int[] sourcesOf : new int[][] {this.users[current], this.callers[current]}) {
                for (final int source : sourcesOf) {
                    this.budget.step();
                    if (!seen.get(source)) {
                        seen.set(source);
                        queue[tail++] = source;
                    }
                }
            }
        }
        return seen;
    }

    /**
     * Finds the tainted nodes, each with its distance to a secret read and its next step on the shortest chain.
     *
     * @param direct nodes that read a secret themselves
     * @return the taint
     */
    @NotNull
    private Taint taint(@NotNull final BitSet direct) {
        final int size = this.definitions.size();
        final int[] distance = new int[size];
        Arrays.fill(distance, -1);
        final int[] order = new int[size];
        int count = 0;
        int head = 0;
        final int[] queue = new int[size];
        int tail = 0;
        for (int node = direct.nextSetBit(0); node >= 0; node = direct.nextSetBit(node + 1)) {
            distance[node] = 0;
            order[count++] = node;
            if (this.items.get(node) != null) {
                queue[tail++] = node;
            }
        }
        while (head < tail) {
            final int current = queue[head++];
            for (final int user : this.users[current]) {
                this.budget.step();
                if (distance[user] < 0) {
                    distance[user] = distance[current] + 1;
                    order[count++] = user;
                    if (this.items.get(user) != null) {
                        queue[tail++] = user;
                    }
                }
            }
        }
        final int[] next = new int[size];
        final BodyEffects.Read[] ends = new BodyEffects.Read[size];
        Arrays.fill(next, -1);
        for (int index = 0; index < count; index++) {
            final int node = order[index];
            if (distance[node] == 0) {
                ends[node] = this.effects[node].secrets().getFirst();
                continue;
            }
            for (int use = 0; use < this.uses[node].length; use++) {
                this.budget.step();
                final int target = this.uses[node][use];
                if (target >= 0 && distance[target] == distance[node] - 1) {
                    next[node] = use;
                    ends[node] = ends[target];
                    break;
                }
            }
        }
        return new Taint(distance, next, ends);
    }

    /**
     * Finds every node that writes a key that is not {@code secret}, itself or through {@code mut fn} calls that are
     * not {@code secret}.
     *
     * @param secretPaths section functions at a {@code secret} path
     * @return the first such write that each node reaches, {@code null} for a node that reaches none
     */
    @NotNull
    private BodyEffects.Write[] openWrites(@NotNull final BitSet secretPaths) {
        final int size = this.definitions.size();
        final BodyEffects.Write[] reached = new BodyEffects.Write[size];
        final int[] queue = new int[size];
        int tail = 0;
        for (int node = 0; node < size; node++) {
            for (final BodyEffects.Write write : this.effects[node].writes()) {
                if (!write.secret()) {
                    reached[node] = write;
                    queue[tail++] = node;
                    break;
                }
            }
        }
        for (int head = 0; head < tail; head++) {
            final int current = queue[head];
            if (secretPaths.get(current)) {
                continue;
            }
            for (final int caller : this.callers[current]) {
                this.budget.step();
                if (reached[caller] == null) {
                    reached[caller] = reached[current];
                    queue[tail++] = caller;
                }
            }
        }
        return reached;
    }

    /**
     * Reports each value and section function that is tainted and does not say {@code secret} in its own file.
     *
     * @param taint the taint
     */
    private void reportHidden(@NotNull final Taint taint) {
        int emitted = 0;
        int hidden = 0;
        for (int node = 0; node < this.definitions.size(); node++) {
            final KeyTable.Kind kind = this.kinds.get(node);
            if (kind == null || kind == KeyTable.Kind.CHECK || this.declared.get(node) || taint.distance[node] < 0) {
                continue;
            }
            this.budget.step();
            if (emitted >= MAX_REPORTS) {
                hidden++;
                continue;
            }
            emitted++;
            final BodyEffects.Read end = taint.ends[node];
            Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.DERIVED_FROM_SECRET,
                    XiniScriptCodes.DERIVED_FROM_SECRET.message(Arg.code("path", shown(end.path()))));
            if (taint.distance[node] == 0) {
                builder = builder.primary(end.span(), "the secret is read here");
                final Set<String> others = new LinkedHashSet<>();
                for (final BodyEffects.Read read : this.effects[node].secrets()) {
                    if (!read.path().equals(end.path())) {
                        others.add(shown(read.path()));
                    }
                }
                if (!others.isEmpty()) {
                    builder = builder.note("it also reads these secrets: "
                            + DependencyGraph.names(List.copyOf(others)));
                }
            } else {
                builder = this.chain(builder, node, taint);
            }
            this.context.diagnostics().emit(builder.help("write `secret` before `" + this.word(node) + "`").build());
        }
        if (hidden > 0) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.DERIVED_FROM_SECRET,
                    XiniScriptCodes.DERIVED_FROM_SECRET.message(Arg.code("path", "..."))).note("and " + hidden
                    + " more scripts are not shown").build());
        }
    }

    /**
     * Labels the shortest chain from a script to a secret read.
     *
     * @param start the diagnostic
     * @param node the script
     * @param taint the taint
     * @return the diagnostic with one label per step
     */
    @NotNull
    private Diagnostic.Builder chain(@NotNull final Diagnostic.Builder start, final int node,
                                     @NotNull final Taint taint) {
        Diagnostic.Builder builder = start;
        int current = node;
        int shown = 0;
        while (taint.distance[current] > 0 && shown < DependencyGraph.MAX_LABELS) {
            final int use = taint.next[current];
            final int target = this.uses[current][use];
            final Span span = this.effects[current].uses().get(use).span();
            final String label = "`" + this.name(current) + "` uses `" + this.name(target) + "`";
            builder = shown == 0 ? builder.primary(span, label) : builder.secondary(span, label);
            shown++;
            current = target;
        }
        if (taint.distance[current] == 0 && shown < DependencyGraph.MAX_LABELS) {
            final BodyEffects.Read read = this.effects[current].secrets().getFirst();
            builder = builder.secondary(read.span(), "`" + this.name(current) + "` reads the secret `"
                    + shown(read.path()) + "`");
        } else {
            final int rest = taint.distance[current] + 1;
            builder = builder.note("and " + rest + (rest == 1 ? " more step" : " more steps"));
        }
        return builder;
    }

    /**
     * Reports each key that a function at a {@code secret} path writes although the key is not {@code secret}, once per
     * function and key, at the first write, with the number of the others in a note. Calls of a {@code mut fn} that is
     * not {@code secret} and writes such a key are reported once per function called.
     *
     * @param secretPaths section functions at a {@code secret} path
     * @param reached the first open write that each node reaches
     */
    private void reportWrites(@NotNull final BitSet secretPaths, @NotNull final BodyEffects.Write[] reached) {
        int emitted = 0;
        int hidden = 0;
        for (int node = secretPaths.nextSetBit(0); node >= 0; node = secretPaths.nextSetBit(node + 1)) {
            final Map<Object, Group> groups = new LinkedHashMap<>();
            for (final BodyEffects.Write write : this.effects[node].writes()) {
                this.budget.step();
                if (!write.secret()) {
                    groups.compute(write.path(), (ignored, known) -> known != null ? known.more()
                            : new Group(write.span().start(), Diagnostic.builder(XiniScriptCodes.SECRET_WRITES_OPEN,
                                    XiniScriptCodes.SECRET_WRITES_OPEN.message())
                            .primary(write.span(), "this key is not `secret`")
                            .help("mark the key `secret`, or write it outside the secret function")));
                }
            }
            for (int index = 0; index < this.calls[node].length; index++) {
                this.budget.step();
                final int target = this.calls[node][index];
                if (target < 0 || this.kinds.get(target) != KeyTable.Kind.MUT_FUNCTION || secretPaths.get(target)
                        || reached[target] == null) {
                    continue;
                }
                final BodyEffects.Call call = this.effects[node].calls().get(index);
                groups.compute(call.target(), (ignored, known) -> known != null ? known.more()
                        : new Group(call.span().start(), Diagnostic.builder(XiniScriptCodes.SECRET_WRITES_OPEN,
                                XiniScriptCodes.SECRET_WRITES_OPEN.message())
                        .primary(call.span(), "this `mut fn` writes a key that is not `secret`")
                        .secondary(reached[target].span(), "the key that is not `secret` is written here")
                        .help("mark the called function `secret`, or do not call it here")));
            }
            final List<Group> sorted = new ArrayList<>(groups.values());
            sorted.sort(Comparator.comparingInt(group -> group.start));
            for (final Group group : sorted) {
                if (emitted >= MAX_REPORTS) {
                    hidden++;
                    continue;
                }
                emitted++;
                this.context.diagnostics().emit(group.build());
            }
        }
        if (hidden > 0) {
            this.context.diagnostics().emit(Diagnostic.builder(XiniScriptCodes.SECRET_WRITES_OPEN,
                    XiniScriptCodes.SECRET_WRITES_OPEN.message()).note("and " + hidden
                    + " more functions and keys are not shown").build());
        }
    }

    /**
     * Holds the first report of one function and key, and counts the further writes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Group {
        /**
         * Offset of the first write.
         */
        private final int start;
        /**
         * The report at the first write, without its note.
         */
        @NotNull private final Diagnostic.Builder builder;
        /**
         * Number of writes after the first.
         */
        private int others;

        /**
         * Starts a group.
         *
         * @param start offset of the first write
         * @param builder the report at it
         */
        private Group(final int start, @NotNull final Diagnostic.Builder builder) {
            this.start = start;
            this.builder = builder;
        }

        /**
         * Counts one more write.
         *
         * @return this group
         */
        @NotNull
        private Group more() {
            this.others++;
            return this;
        }

        /**
         * Builds the report.
         *
         * @return the report, with a note when there are further writes
         */
        @NotNull
        private Diagnostic build() {
            return (this.others == 0 ? this.builder : this.builder.note("and " + this.others + " more writes"))
                    .build();
        }
    }

    /**
     * Names a node in a label.
     *
     * @param node the node
     * @return the path of a section script, or the name of an item with parentheses
     */
    @NotNull
    private String name(final int node) {
        final KeyDefinition definition = this.definitions.get(node);
        if (definition != null) {
            final String path = shown(definition.path());
            return this.kinds.get(node).isFunction() ? path + "()" : path;
        }
        final ItemRef item = this.items.get(node);
        return (item.owner() == null ? "" : item.owner() + "::") + item.name() + "()";
    }

    /**
     * Names the word before which {@code secret} belongs.
     *
     * @param node a section script
     * @return the name of a value, or the keyword of a function
     */
    @NotNull
    private String word(final int node) {
        return switch (this.kinds.get(node)) {
            case FUNCTION -> "fn";
            case MUT_FUNCTION -> "mut fn";
            default -> ReadCollector.shown(List.of(this.definitions.get(node).path().last()));
        };
    }

    /**
     * Shows a path in a message.
     *
     * @param path the path
     * @return bounded text
     */
    @NotNull
    private static String shown(@NotNull final XiniPath path) {
        return ReadCollector.shown(path.segments());
    }

    /**
     * Holds the result of the taint search.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Taint {

        /**
         * Steps from each node to a secret read, {@code -1} for a node that is not tainted.
         */
        @NotNull private final int[] distance;
        /**
         * Index of the use that is the next step of each node, {@code -1} where there is none.
         */
        @NotNull private final int[] next;
        /**
         * The secret read at the end of the chain of each node, {@code null} where there is none.
         */
        @NotNull private final BodyEffects.Read[] ends;

        /**
         * Stores the arrays.
         *
         * @param distance steps from each node to a secret read
         * @param next index of the next use of each node
         * @param ends the secret read at the end of each chain
         */
        private Taint(@NotNull final int[] distance, @NotNull final int[] next,
                      @NotNull final BodyEffects.Read[] ends) {
            this.distance = distance;
            this.next = next;
            this.ends = ends;
        }
    }
}
