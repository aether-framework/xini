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
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.internal.graph.HirMentions;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyFactsBuilder;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.KeyFacts;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds what one body does itself, with the place of each fact.
 *
 * <p>The facts are direct: a function that the body names is listed, what that function does is not. The analysis of
 * the whole load follows the names, once for all bodies. Every list is in the order of the text.
 *
 * <p>A key counts as read when the read set of the body has it, also where the checker found an error, so a broken
 * expression cannot hide a secret. A write counts only where the checker accepted it; a refused write has its report.
 * A section function counts as called where the body reads its path; the call reaches the definition that supplies
 * the path in the whole load.
 *
 * @param uses functions and methods of {@code script} blocks that the body names
 * @param calls section functions that the body calls
 * @param secrets reads of {@code secret} keys, section functions included
 * @param writes accepted writes to keys
 * @param hosts names of the host functions that the body calls, each once
 * @param capabilities the capabilities that the body uses, each once: {@code clock}, {@code random}, or {@code env:}
 *                     followed by the name of the variable that it reads
 * @param isVolatile whether a call of the body may give another result each time
 * @param lookups where the body looks up a key by name at run time
 * @param symbols the names of the preprocessor symbols that the body reads, each once and sorted by name
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BodyEffects(@NotNull List<Use> uses, @NotNull List<Call> calls, @NotNull List<Read> secrets,
                   @NotNull List<Write> writes, @NotNull List<String> hosts, @NotNull List<String> capabilities,
                   boolean isVolatile, @NotNull List<Span> lookups, @NotNull List<String> symbols) {

    /**
     * The facts of a body that does nothing, and of a script that is not checked.
     */
    @NotNull static final BodyEffects NONE = new BodyEffects(List.of(), List.of(), List.of(), List.of(), List.of(),
            List.of(), false, List.of(), List.of());

    /**
     * Copies the lists.
     *
     * @throws NullPointerException if a list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BodyEffects {
        uses = List.copyOf(uses);
        calls = List.copyOf(calls);
        secrets = List.copyOf(secrets);
        writes = List.copyOf(writes);
        hosts = List.copyOf(hosts);
        capabilities = List.copyOf(capabilities);
        lookups = List.copyOf(lookups);
        symbols = List.copyOf(symbols);
    }

    /**
     * Finds the facts of a computed value, section function or check.
     *
     * @param context active query context
     * @param definition the file and the path of the script
     * @return the facts; {@link #NONE} for a definition without a script or in a file that runs none
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static BodyEffects ofKey(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final LoadKey load = definition.file().load();
        if (context.get(KeyQueries.KEY_SCRIPT, definition).node() == null
                || context.get(XiniScriptQueries.SCOPES, load).fileScope(definition.file().resource()) == null) {
            return NONE;
        }
        final CheckedScript checked = context.get(XiniScriptQueries.CHECKED_KEY, definition);
        return collect(context, load, checked.reads(), checked.facts(), checked.body().body());
    }

    /**
     * Finds the facts of a function or method of a {@code script} block.
     *
     * @param context active query context
     * @param item the item
     * @return the facts; {@link #NONE} for a constant, for an item that is not declared and in a file that runs no
     *     script
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static BodyEffects ofItem(@NotNull final QueryContext context, @NotNull final ItemRef item) {
        final LoadKey load = item.file().load();
        if (context.get(XiniScriptQueries.SCOPES, load).fileScope(item.file().resource()) == null) {
            return NONE;
        }
        final ScriptItems items = context.get(XiniScriptQueries.SCRIPT_ITEMS, item.file());
        final HirExpr body;
        if (item.owner() == null) {
            final ScriptItems.Declaration declaration = items.find(item.name(), XiniNamespace.VALUE);
            if (declaration == null || !declaration.isAccepted() || declaration.symbol().kind() != ItemKind.FN) {
                return NONE;
            }
            body = context.get(XiniScriptQueries.FUNCTION_BODY, item).body();
        } else {
            final ScriptItems.Declaration type = items.find(item.owner(), XiniNamespace.TYPE);
            if (type == null || (type.symbol().kind() != ItemKind.STRUCT && type.symbol().kind() != ItemKind.ENUM)
                    || items.findMethod(item.owner(), item.name()) == null) {
                return NONE;
            }
            body = context.get(XiniScriptQueries.METHOD_BODY, item).body();
        }
        final ReadSet reads = context.get(XiniScriptQueries.ITEM_READS, item);
        return collect(context, load, reads, KeyChecks.facts(context, load, reads).known(), body);
    }

    /**
     * Collects the facts of one checked body.
     *
     * @param context active query context
     * @param load the load
     * @param reads read set of the body
     * @param facts facts of every key that the body reads or writes
     * @param body the checked body
     * @return the facts
     */
    @NotNull
    private static BodyEffects collect(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                       @NotNull final ReadSet reads,
                                       @NotNull final Map<ConfigurationTarget.Key, KeyFacts> facts,
                                       @NotNull final HirExpr body) {
        final Budget budget = KeyChecks.budget(context);
        final KeyFactsBuilder.Winners winners = new KeyFactsBuilder.Winners(context, load);
        final List<Call> calls = new ArrayList<>();
        final List<Read> secrets = new ArrayList<>();
        for (final ReadSite site : reads.sites()) {
            budget.step();
            if (!(site.target() instanceof final ConfigurationTarget.Key key) || facts.get(key) == null) {
                continue;
            }
            final KeyFacts known = facts.get(key);
            if (known.secret()) {
                secrets.add(new Read(key.path(), site.span()));
            }
            if (known.form() == KeyFacts.Form.FUNCTION || known.form() == KeyFacts.Form.MUT_FUNCTION) {
                calls.add(new Call(winners.definitionOf(key), site.span()));
            }
        }
        final HirMentions.Walk walk = HirMentions.walk(body, budget);
        final List<Use> uses = new ArrayList<>();
        for (final HirMentions.Mention mention : walk.mentions()) {
            final FileKey file = new FileKey(load, mention.item().file());
            final String name = mention.item().name().text();
            if (mention.method() != null) {
                uses.add(new Use(new ItemRef(file, name, mention.method()), mention.span()));
            } else if (mention.item().kind() == ItemKind.FN) {
                uses.add(new Use(new ItemRef(file, name), mention.span()));
            }
        }
        final List<Write> writes = new ArrayList<>();
        for (final HirStmt.WriteKey write : walk.writes()) {
            final KeyFacts known = facts.get(write.target());
            writes.add(new Write(write.target().path(), known != null && known.secret(), write.span()));
        }
        final Set<String> hosts = new LinkedHashSet<>();
        final Set<String> capabilities = new LinkedHashSet<>();
        boolean changing = false;
        for (final HirExpr.CallHost call : walk.hosts().stream()
                .sorted(Comparator.comparingInt(call -> call.span().start())).toList()) {
            hosts.add(call.function().name().text());
            changing |= call.isVolatile();
        }
        for (final HirExpr.CallCapability call : walk.capabilities().stream()
                .sorted(Comparator.comparingInt(call -> call.span().start())).toList()) {
            capabilities.add(call.function() == CapabilityFunction.ENV_GET
                    && call.arguments().getFirst() instanceof final HirExpr.Literal literal
                    && literal.value() instanceof final XiniValue.Text name
                    ? call.function().module() + ":" + name.value() : call.function().module());
            changing |= call.function().isVolatile();
        }
        uses.sort(Comparator.comparingInt(use -> use.span().start()));
        calls.sort(Comparator.comparingInt(call -> call.span().start()));
        secrets.sort(Comparator.comparingInt(read -> read.span().start()));
        writes.sort(Comparator.comparingInt(write -> write.span().start()));
        return new BodyEffects(uses, calls, secrets, writes, List.copyOf(hosts), List.copyOf(capabilities), changing,
                walk.lookups().stream().sorted(Comparator.comparingInt(Span::start)).toList(),
                List.copyOf(new TreeSet<>(walk.symbols())));
    }

    /**
     * Names a function or method of a {@code script} block.
     *
     * @param item the item
     * @param span where the body names it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Use(@NotNull ItemRef item, @NotNull Span span) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Use {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Calls a section function.
     *
     * @param target the definition that supplies the function in the whole load
     * @param span where the body reads the path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Call(@NotNull KeyDefinition target, @NotNull Span span) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Call {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Reads a {@code secret} key.
     *
     * @param path path of the key
     * @param span where the body reads it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Read(@NotNull XiniPath path, @NotNull Span span) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Read {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Writes a key.
     *
     * @param path path of the key
     * @param secret whether the key is {@code secret}
     * @param span the write
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Write(@NotNull XiniPath path, boolean secret, @NotNull Span span) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Write {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(span, "span");
        }
    }
}
