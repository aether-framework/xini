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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.diagnostic.XiniCommitCodes;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.PlanResult;
import de.splatgames.aether.xini.store.XiniWritability;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Maps planner refusals and write-time type faults to safe facade failure data.
 *
 * <p>The helper never inspects or renders a requested value. It preserves planner diagnostics verbatim and maps only
 * verdict-bearing refusal codes to {@link XiniWritability}; representation, charset, required-key, graph, and quantity
 * failures intentionally have no reason. Facade classes construct their public exception subtype from the returned
 * package-neutral data.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WriteFailures {

    /**
     * Prevents construction of the static mapper.
     *
     * @throws AssertionError always
     */
    private WriteFailures() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a safe failure from a refused planner result.
     *
     * @param result refused planner result
     * @param state state whose render plan masks the loaded graph
     * @return complete safe failure retaining planner diagnostic order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code result} is not refused
     */
    @NotNull
    public static Failure failure(@NotNull final PlanResult result, @NotNull final PublishedState state) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(state, "state");
        if (!result.isRefused()) {
            throw new IllegalArgumentException("only a refused plan has a write failure");
        }
        return Failure.of(DiagnosticList.of(result.diagnostics()), state.plan());
    }

    /**
     * Returns the public writability reason for a refused planner result.
     *
     * @param result refused planner result
     * @return verdict for read-only, computed, source, or policy refusals; otherwise {@code null}
     * @throws NullPointerException if {@code result} is {@code null}
     * @throws IllegalArgumentException if {@code result} is not refused
     */
    @Nullable
    public static XiniWritability reason(@NotNull final PlanResult result) {
        Objects.requireNonNull(result, "result");
        if (!result.isRefused()) {
            throw new IllegalArgumentException("only a refused plan has a write reason");
        }
        return switch (firstCode(result)) {
            case "XINI4000", "XINI4002", "XINI4003", "XINI4004" -> result.writability();
            default -> null;
        };
    }

    /**
     * Reports whether a refused planner result is the dedicated read-only case.
     *
     * @param result refused planner result
     * @return whether its leading code is {@code XINI4000}
     * @throws NullPointerException if {@code result} is {@code null}
     * @throws IllegalArgumentException if {@code result} is not refused
     */
    public static boolean isReadOnly(@NotNull final PlanResult result) {
        Objects.requireNonNull(result, "result");
        if (!result.isRefused()) {
            throw new IllegalArgumentException("only a refused plan can be read-only");
        }
        return "XINI4000".equals(firstCode(result));
    }

    /**
     * Reports whether any contributing declaration makes an entry required.
     *
     * <p>The resolved winner can fulfill a required declaration from an earlier file without retaining
     * {@link XiniModifier#REQUIRED} in its winner modifiers. Removal must therefore inspect all provenance.
     *
     * @param entry resolved loaded entry
     * @return whether a contributing declaration is required
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    public static boolean isRequired(@NotNull final ResolvedEntry entry) {
        Objects.requireNonNull(entry, "entry");
        for (final KeyProvenance provenance : entry.provenance()) {
            if (provenance.declaration().effectiveModifiers().contains(XiniModifier.REQUIRED)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds {@code XINI4007} for removal of a fulfilled required declaration.
     *
     * @param state captured state
     * @param entry resolved loaded entry with a required contributor
     * @param path requested absolute path
     * @return complete safe write failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the entry has no required contributor
     */
    @NotNull
    public static Failure requiredFailure(@NotNull final PublishedState state,
                                          @NotNull final ResolvedEntry entry,
                                          @NotNull final XiniPath path) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(path, "path");
        for (final KeyProvenance provenance : entry.provenance()) {
            if (provenance.declaration().effectiveModifiers().contains(XiniModifier.REQUIRED)) {
                final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.REQUIRED,
                                XiniWriteCodes.REQUIRED.message(Arg.code("path", Bounded.head(path.toString()))))
                        .primary(provenance.declaration().keySpan(), "required key")
                        .build();
                return Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
            }
        }
        throw new IllegalArgumentException("entry has no required contributor");
    }

    /**
     * Builds {@code XINI4011} for the removal of a key that a running script reads through a static path.
     *
     * @param state captured state
     * @param path requested absolute path
     * @param reader name of one script that reads the key
     * @return complete safe write failure
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Failure staticReaderFailure(@NotNull final PublishedState state, @NotNull final XiniPath path,
                                              @NotNull final String reader) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reader, "reader");
        Diagnostic.Builder builder = Diagnostic.builder(XiniCommitCodes.STATIC_READER,
                XiniCommitCodes.STATIC_READER.message(Arg.code("path", Bounded.head(path.toString())),
                        Arg.code("reader", Bounded.head(reader))));
        final ResolvedEntry entry = state.snapshot().find(path);
        if (entry != null && !entry.provenance().isEmpty()) {
            builder = builder.primary(entry.provenance().getFirst().declaration().keySpan(), "read by a script");
        }
        return Failure.of(DiagnosticList.of(List.of(builder.build())), state.plan());
    }

    /**
     * Builds {@code XINI5002} for a numeric value that does not fit a loaded declared type.
     *
     * @param state captured state
     * @param entry loaded entry, or {@code null} for an in-memory insertion
     * @param path requested absolute path
     * @param expected expected type name
     * @param found supplied type name
     * @return complete safe access failure
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    public static Failure numericTypeFailure(@NotNull final PublishedState state,
                                             @Nullable final ResolvedEntry entry,
                                             @NotNull final XiniPath path,
                                             @NotNull final String expected,
                                             @NotNull final String found) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(found, "found");
        final ReadOutcome.Fault<Object> fault = new ReadOutcome.Fault<>(XiniAccessCodes.NOT_REPRESENTABLE,
                expected, found, "", false, null);
        return AccessFailures.typeFault(state, entry, path, "set", fault);
    }

    /**
     * Returns the leading diagnostic code of a planner result.
     *
     * @param result planner result with at least one diagnostic
     * @return stable code identifier
     * @throws IllegalArgumentException if no diagnostic exists
     */
    @NotNull
    private static String firstCode(@NotNull final PlanResult result) {
        final List<Diagnostic> diagnostics = result.diagnostics();
        if (diagnostics.isEmpty()) {
            throw new IllegalArgumentException("a refused plan must carry a diagnostic");
        }
        return diagnostics.getFirst().code().id();
    }
}
