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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Offers the changes that need a look at the file: first those that a diagnostic carries and that are checked or laid
 * out, then the repairs of mistakes. Both share one load of the file, one limit of time and the results of the requests
 * before. A change that fails is left out, and the log names the exception and its place without its message, once for
 * each place, because an editor asks again at every move of the caret.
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
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniCodeActions(@NotNull final IncludingTexts including, @NotNull final LongSupplier clock) {
        this(including, clock, line -> System.err.println(line));
    }

    /**
     * Creates a provider with a log of its own.
     *
     * @param including looks into the closed files that can include the document
     * @param clock the clock that limits the checks of a request, in nanoseconds
     * @param log receives a line for each place in the code where a change failed; what it throws ends the request
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniCodeActions(@NotNull final IncludingTexts including, @NotNull final LongSupplier clock,
                           @NotNull final Consumer<String> log) {
        this.including = Objects.requireNonNull(including, "including");
        this.clock = Objects.requireNonNull(clock, "clock");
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
        if (!isFix && !isSelection) {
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
            boolean isObsolete = false;
            if (isFix) {
                final List<FileDiagnostic> shown = new ArrayList<>(diagnostics);
                isObsolete = guard.holds(() -> !proof.changedFiles().isEmpty()
                        && shown.removeIf(diagnostic -> ProvenActions.isObsolete(proof, diagnostic)));
                actions.addAll(guard.all(() -> ProvenActions.actions(current, proof, shown)));
                final List<CodeAction> repairs = guard.all(
                        () -> MistakeActions.actions(current, proof, this.including, shown));
                // with its enum the variant is what was meant, and without a use its name only looks like a variable
                actions.addAll(0, repairs.stream().filter(MistakeActions::isVariant).toList());
                actions.addAll(repairs.stream().filter(repair -> !MistakeActions.isVariant(repair)).toList());
                // last, so that they take no time from the others, but in front of them
                actions.addAll(0, guard.all(() -> ProvenActions.similar(current, proof, shown, actions)));
            }
            if (isSelection) {
                actions.addAll(guard.all(() -> SurroundActions.actions(current, proof, request.range())));
            }
            if (isFix && (isObsolete || actions.isEmpty())) {
                final List<CodeAction> again = guard.all(() -> reread(context, proof.changedFiles()));
                return again.isEmpty() ? List.copyOf(actions) : again;
            }
            return List.copyOf(actions);
        }
    }

    /**
     * Makes the host read closed files again that changed without a notice.
     *
     * <p>A provider cannot ask for that. But the host compares the closed files that an answer edits with the disk,
     * reads those again that differ, answers with nothing and publishes the new diagnostics, after which the editor
     * asks again. The edit itself writes what is there.
     *
     * @param context the context of the host
     * @param changed the names of the files
     * @return an action that edits them, or nothing when none is a file of the workspace that the host has
     */
    @NotNull
    private static List<CodeAction> reread(@NotNull final FeatureContext context, @NotNull final Set<String> changed) {
        final List<VfsPath> folders = context.folders();
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        boolean isEmpty = true;
        for (final String name : changed) {
            final VfsPath path = VfsPath.of(name);
            final boolean isWithin = folders.isEmpty() || folders.stream().map(VfsPath::value)
                    .anyMatch(folder -> name.startsWith(folder.endsWith("/") ? folder : folder + '/'));
            // a file that the host does not have yet cannot be named in an edit
            if (isWithin && context.resolver().load(path.resource(), context.cancellation())
                    instanceof final LoadResult.Loaded loaded) {
                final String written = loaded.text().asString();
                final int end = written.isEmpty() ? 0 : written.offsetByCodePoints(0, 1);
                final WorkspaceEdit.Builder _ = edit.replace(context.analysis().fileId(path), TextRange.of(0, end),
                        written.isEmpty() ? "\n" : written.substring(0, end));
                isEmpty = false;
            }
        }
        return isEmpty ? List.of() : List.of(CodeAction.of("Read the changed files again", CodeActionKind.QUICK_FIX,
                edit.build()));
    }
}
