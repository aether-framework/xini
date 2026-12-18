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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Warns about each {@code mut fn} whose writes the host does not grant.
 *
 * <p>A file may declare a {@code mut fn} that the host never lets write; the load goes on, and each call is denied
 * when it runs. Without any write grant the warning stands at the name of the function, otherwise at its first write
 * that no granted prefix covers. A function that calls a {@code mut fn} that reaches such a write, through any number
 * of calls, is warned at that call, unless it has a write of its own that is not covered.
 *
 * <p>The grants are read here and by the bindings of host functions only, so a changed grant checks no body again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WriteGrants {

    /**
     * Prevents instances.
     */
    private WriteGrants() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks every {@code mut fn} of the files that run scripts, also a definition that a later file overrides.
     *
     * @param context active query context
     * @param load the load
     * @return {@code true}; the warnings are diagnostics of the query
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Boolean check(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final HostGrants granted = context.inputOrNull(XiniScriptQueries.HOST_GRANTS, load);
        final HostGrants grants = granted == null ? HostGrants.NONE : granted;
        final List<EffectNodes.Node> nodes = context.get(KeyQueries.EFFECT_NODES, load).nodes();
        final List<EffectNodes.Entry> entries = new ArrayList<>(nodes.size());
        for (int slice = 0; slice * EffectNodes.SLICE < nodes.size(); slice++) {
            entries.addAll(context.get(KeyQueries.EFFECT_SLICE, new EffectNodes.SliceKey(load, slice)).entries());
        }
        final Map<KeyDefinition, Integer> numbers = new HashMap<>();
        final BitSet reaching = grants.grantsAnyWrite() ? reaching(context, grants, nodes, entries, numbers)
                : new BitSet();
        for (int node = 0; node < entries.size(); node++) {
            context.checkCancelled();
            if (nodes.get(node).kind() != KeyTable.Kind.MUT_FUNCTION) {
                continue;
            }
            final KeyDefinition definition = Objects.requireNonNull(nodes.get(node).definition(), "definition");
            final EffectNodes.Entry entry = entries.get(node);
            if (!grants.grantsAnyWrite()) {
                if (entry.name() != null) {
                    warn(context, definition, Diagnostic.builder(XiniScriptCodes.WRITE_NOT_GRANTED,
                            message(definition)).primary(entry.name(), null));
                }
                continue;
            }
            final BodyEffects.Write write = uncovered(grants, entry.effects());
            if (write != null) {
                warn(context, definition, Diagnostic.builder(XiniScriptCodes.WRITE_NOT_GRANTED,
                                message(definition))
                        .primary(write.span(), "no granted prefix covers this key"));
                continue;
            }
            for (final BodyEffects.Call call : entry.effects().calls()) {
                final Integer target = numbers.get(call.target());
                if (target != null && reaching.get(target)) {
                    warn(context, definition, Diagnostic.builder(XiniScriptCodes.WRITE_NOT_GRANTED,
                                    message(definition))
                            .primary(call.span(), "calls `" + ReadCollector.shown(call.target().path().segments())
                                    + "`, which writes a key no granted prefix covers"));
                    break;
                }
            }
        }
        return Boolean.TRUE;
    }

    /**
     * Finds every {@code mut fn} that writes a key that no granted prefix covers, itself or through the {@code mut fn}
     * that it calls, also in a ring of calls.
     *
     * @param context active query context
     * @param grants the grants
     * @param nodes the scripts of the load
     * @param entries the facts of each script
     * @param numbers receives the number of each {@code mut fn}
     * @return the numbers of the functions that reach such a key
     */
    @NotNull
    private static BitSet reaching(@NotNull final QueryContext context, @NotNull final HostGrants grants,
                                   @NotNull final List<EffectNodes.Node> nodes,
                                   @NotNull final List<EffectNodes.Entry> entries,
                                   @NotNull final Map<KeyDefinition, Integer> numbers) {
        for (int node = 0; node < nodes.size(); node++) {
            if (nodes.get(node).kind() == KeyTable.Kind.MUT_FUNCTION) {
                numbers.put(nodes.get(node).definition(), node);
            }
        }
        final List<List<Integer>> callers = new ArrayList<>(nodes.size());
        for (int node = 0; node < nodes.size(); node++) {
            callers.add(new ArrayList<>());
        }
        final BitSet reached = new BitSet();
        final ArrayDeque<Integer> open = new ArrayDeque<>();
        for (final Map.Entry<KeyDefinition, Integer> entry : numbers.entrySet()) {
            final int node = entry.getValue();
            context.checkCancelled();
            if (uncovered(grants, entries.get(node).effects()) != null) {
                reached.set(node);
                open.add(node);
            }
            for (final BodyEffects.Call call : entries.get(node).effects().calls()) {
                final Integer target = numbers.get(call.target());
                if (target != null) {
                    callers.get(target).add(node);
                }
            }
        }
        while (!open.isEmpty()) {
            context.checkCancelled();
            for (final int caller : callers.get(open.remove())) {
                if (!reached.get(caller)) {
                    reached.set(caller);
                    open.add(caller);
                }
            }
        }
        return reached;
    }

    /**
     * Finds the first write of a body that no granted prefix covers.
     *
     * @param grants the grants
     * @param effects what the body does itself
     * @return the write, or {@code null} if every write is covered
     */
    @Nullable
    private static BodyEffects.Write uncovered(@NotNull final HostGrants grants, @NotNull final BodyEffects effects) {
        for (final BodyEffects.Write write : effects.writes()) {
            if (!grants.grantsWrite(write.path())) {
                return write;
            }
        }
        return null;
    }

    /**
     * Renders the message for one function.
     *
     * @param definition the function
     * @return the message
     */
    @NotNull
    private static Message message(@NotNull final KeyDefinition definition) {
        return XiniScriptCodes.WRITE_NOT_GRANTED.message(Arg.code("path",
                ReadCollector.shown(definition.path().segments())));
    }

    /**
     * Emits one warning.
     *
     * @param context active query context
     * @param definition the function
     * @param builder the warning
     */
    private static void warn(@NotNull final QueryContext context, @NotNull final KeyDefinition definition,
                             @NotNull final Diagnostic.Builder builder) {
        context.diagnostics().emit(builder.help("grant writes with `ScriptPolicy.allowWrites`, or below a prefix of `"
                + ReadCollector.shown(definition.path().segments()) + "` with `allowWritesBelow`").build());
    }
}
