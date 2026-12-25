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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Offers the changes that need a look at the file: first those that a diagnostic carries and that are checked or laid
 * out, then the repairs of mistakes, then what can be done without a mistake. All share one load of the file, one limit
 * of time and the results of the requests before. A change that fails is left out, and the log names the exception and
 * its place without its message, once for each place, because an editor asks again at every move of the caret.
 *
 * <h2>Thread safety</h2>
 * Safe for use by several threads.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class XiniCodeActions implements CodeActionProvider {

    /**
     * Looks into the closed files that can include the document.
     */
    @NotNull
    private final IncludingTexts including;

    /**
     * The clock that limits the checks of a request, in nanoseconds.
     */
    @NotNull
    private final LongSupplier clock;

    /**
     * The results of the checks for the document asked last.
     */
    @NotNull
    private final CheckedChanges checked = new CheckedChanges();

    /**
     * Finds the mistakes that the changes repair.
     */
    @NotNull
    private final XiniDiagnostics check;

    /**
     * Receives a line for each place in the code where a change failed.
     */
    @NotNull
    private final Consumer<String> log;

    /**
     * The lines that the log has already. They name places in the code, so there are few.
     */
    @NotNull
    private final Set<String> written = ConcurrentHashMap.newKeySet();

    /**
     * Creates a provider that writes to the error stream, which is the log of the server.
     *
     * @param including looks into the closed files that can include the document
     * @param clock the clock that limits the checks of a request, in nanoseconds
     * @param check finds the mistakes of the documents, for which the changes are
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniCodeActions(@NotNull final IncludingTexts including, @NotNull final LongSupplier clock,
                           @NotNull final XiniDiagnostics check) {
        this(including, clock, check, line -> System.err.println(line));
    }

    /**
     * Creates a provider with a log of its own.
     *
     * @param including looks into the closed files that can include the document
     * @param clock the clock that limits the checks of a request, in nanoseconds
     * @param check finds the mistakes of the documents, for which the changes are
     * @param log receives a line for each place in the code where a change failed; what it throws ends the request
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniCodeActions(@NotNull final IncludingTexts including, @NotNull final LongSupplier clock,
                           @NotNull final XiniDiagnostics check, @NotNull final Consumer<String> log) {
        this.including = Objects.requireNonNull(including, "including");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.check = Objects.requireNonNull(check, "check");
        this.log = Objects.requireNonNull(log, "log");
    }

    /**
     * Collects the changes for a place.
     *
     * @param context the context of the request
     * @param request the place and the wanted kinds
     * @param diagnostics the diagnostics at the place
     * @return the changes, those that a diagnostic carries first
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<CodeAction> actions(@NotNull final FeatureContext context, @NotNull final CodeActionRequest request,
                                    @NotNull final List<FileDiagnostic> diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final boolean isFix = Objects.requireNonNull(request, "request").wants(CodeActionKind.QUICK_FIX)
                && !diagnostics.isEmpty();
        final boolean isSelection = !request.range().isEmpty() && request.wants(CodeActionKind.REFACTOR_REWRITE);
        final boolean isInline = request.wants(CodeActionKind.REFACTOR_INLINE)
                && InlineActions.isDeclared(context.text().asString(), request.range());
        if (!isFix && !isSelection && !isInline) {
            return List.of();
        }
        final FixGuard guard = new FixGuard(line -> {
            if (this.written.add(line)) {
                this.log.accept(line);
            }
        });
        final DiskContext current = new DiskContext(context);
        try (ChangeProof proof = new ChangeProof(current, new ProofTime(context.text().asString(), this.clock),
                this.checked, guard)) {
            final List<CodeAction> actions = new ArrayList<>();
            if (isFix) {
                final List<FileDiagnostic> shown = new ArrayList<>(diagnostics);
                // the editor still shows a message that its unnoticed change made wrong, and no fix can be right for it
                final boolean _ = guard.holds(() -> {
                    final Map<String, List<Integer>> remaining = ProvenActions.remaining(proof);
                    return shown.removeIf(diagnostic -> ProvenActions.isObsolete(remaining, diagnostic));
                });
                actions.addAll(guard.all(() -> ProvenActions.actions(current, proof, shown)));
                final List<CodeAction> repairs = guard.all(
                        () -> MistakeActions.actions(current, proof, this.including, shown,
                                this.check.isMarking()));
                // with its enum the variant is what was meant, and without a use its name only looks like a variable
                actions.addAll(0, repairs.stream().filter(MistakeActions::isVariant).toList());
                actions.addAll(repairs.stream().filter(repair -> !MistakeActions.isVariant(repair)).toList());
                actions.addAll(guard.all(() -> PrivateActions.actions(current, proof, shown)));
                actions.addAll(guard.all(() -> ModuleFunctions.actions(current, proof, shown,
                        this.check.isMarking())));
                // last, so that they take no time from the others, but in front of them
                actions.addAll(0, guard.all(() -> ProvenActions.similar(current, proof, shown, actions)));
            }
            if (isSelection) {
                actions.addAll(guard.all(() -> SurroundActions.actions(current, proof, request.range())));
            }
            // where the hint about the variable has the same change already, it is not listed twice
            if (isInline && actions.stream().noneMatch(one -> one.title().equals(RedundantVariables.TITLE))) {
                actions.addAll(guard.all(() -> InlineActions.actions(current, proof, request.range())));
            }
            return List.copyOf(actions);
        }
    }
}
