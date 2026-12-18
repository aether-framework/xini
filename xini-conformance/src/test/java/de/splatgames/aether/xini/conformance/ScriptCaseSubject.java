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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs the directory cases of the script groups: a load with host grants, checked by the model and the script
 * checker.
 *
 * <p>The kinds {@code tokens} and {@code tree} read the root file at the level of the manifest; {@code diagnostics},
 * {@code rendered}, {@code types} and {@code audit} read the checked load; {@code values} and {@code modes} are those
 * of the include cases, so a case that proves a data key unchanged by a script request uses the same snapshot as the
 * core cases. The execution kinds {@code results}, {@code counts} and {@code memo} run the load once per registered
 * execution tier and fail a case whose tiers differ or whose load has errors. The kind {@code facade} loads the case
 * through the public loader under the host ceiling and prints what its script accessors answer for every entry; the
 * kind {@code state} loads it with the policy of the host, runs its calls and prints what each call changed.
 * Every case asks for {@code diagnostics}, its root file round-trips through the tree, and its error mark equals the
 * presence of an error among the model and script diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptCaseSubject implements CaseSubject {

    /**
     * Snapshot kinds a script case may request, in lexical order.
     */
    static final @Unmodifiable List<String> KINDS = List.of(
            AuditSnapshots.AUDIT, ExecutionSnapshots.COUNTS, ScriptSnapshots.DIAGNOSTICS, FacadeSnapshots.FACADE,
            ExecutionSnapshots.MEMO,
            "modes", "rendered", ExecutionSnapshots.RESULTS, StateSnapshots.STATE, ScriptSnapshots.TOKENS,
            ScriptSnapshots.TREE, ScriptSnapshots.TYPES, "values");

    /**
     * Include-case subject that renders the data kinds.
     */
    private final LoadGraphSubject data = LoadGraphSubject.create();

    /**
     * Creates the stateless subject.
     */
    ScriptCaseSubject() {
    }

    /**
     * Allows a host object: script cases declare ceilings and grants.
     *
     * @return {@code true}
     */
    @Override
    public boolean acceptsHost() {
        return true;
    }

    /**
     * Produces one snapshot of a script case.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return deterministic snapshot text
     * @throws IllegalArgumentException if the kind is unknown or the root is not a file of the case
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        return switch (Objects.requireNonNull(kind, "kind")) {
            case ScriptSnapshots.TOKENS -> ScriptSnapshots.tokens(
                    subject.manifest().level(), subject.manifest().profile(), rootText(subject));
            case ScriptSnapshots.TREE -> ScriptSnapshots.tree(
                    subject.manifest().level(), subject.manifest().profile(), rootText(subject));
            case ScriptSnapshots.DIAGNOSTICS -> ScriptSnapshots.diagnostics(load(subject));
            case ScriptSnapshots.TYPES -> ScriptSnapshots.types(load(subject));
            case AuditSnapshots.AUDIT -> AuditSnapshots.audit(load(subject));
            case "rendered" -> ScriptSnapshots.rendered(load(subject));
            case "modes", "values" -> this.data.snapshot(subject, kind);
            case ExecutionSnapshots.RESULTS, ExecutionSnapshots.COUNTS, ExecutionSnapshots.MEMO ->
                    ExecutionSnapshots.ofCase(subject, kind);
            case FacadeSnapshots.FACADE -> FacadeSnapshots.ofCase(subject);
            case StateSnapshots.STATE -> StateSnapshots.ofCase(subject);
            default -> throw new IllegalArgumentException("unknown snapshot kind '" + kind + "'");
        };
    }

    /**
     * Reports whether the model or script check produced an error.
     *
     * @param subject case and parsed manifest
     * @return error presence
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return ScriptSnapshots.hasErrors(load(subject));
    }

    /**
     * Checks the snapshot kinds, the round trip of the root file and the error mark.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if a rule of the script cases is broken
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        final List<String> snapshots = subject.manifest().snapshots();
        if (!snapshots.contains(ScriptSnapshots.DIAGNOSTICS) || !KINDS.containsAll(snapshots)) {
            throw new AssertionError(subject.name() + ": script cases require a diagnostics snapshot and may add "
                    + "only " + KINDS);
        }
        final String root = rootText(subject);
        final XiniParseOptions options = ScriptSnapshots.structured(subject.manifest().profile());
        final XiniParse parse = subject.manifest().level() == XiniLevel.XINI
                ? XiniSyntax.parse(options, root) : IniSyntax.parse(options, root);
        SyntaxChecks.lossless(subject.name(), parse, root);
        if (this.hasErrors(subject) != subject.manifest().expectErrors()) {
            throw new AssertionError(subject.name() + ": error mark does not match diagnostics");
        }
    }

    /**
     * Decodes the root file of a case.
     *
     * @param subject case and parsed manifest
     * @return exact root text, byte-order mark included
     */
    @NotNull
    private static String rootText(@NotNull final ConformanceCase subject) {
        return subject.text(subject.manifest().root());
    }

    /**
     * Loads every content file of a case under its relative name with the manifest host.
     *
     * @param subject case and parsed manifest
     * @return completed load
     */
    @NotNull
    private static ScriptLoad load(@NotNull final ConformanceCase subject) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        return ScriptLoad.of(files, subject.manifest().root(), subject.manifest().profile(),
                subject.manifest().host());
    }
}
