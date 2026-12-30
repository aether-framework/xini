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

package de.splatgames.aether.xini.script.internal.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Forwards only diagnostics introduced by a structured script reparse.
 *
 * <p>Inactive-branch demotion intentionally mirrors the model condition reporter because that implementation is
 * package-private. The original labels and fixes are retained under {@code XINI1716}; code, severity, and anchor form a
 * multiset key so equal diagnostics from the document are not emitted twice.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SyntaxForwarding {
    /**
     * Maximum diagnostics that are no errors, or no longer, emitted by one reparse forwarding operation.
     */
    private static final int MAX_FORWARDED_DIAGNOSTICS = 4_096;
    /**
     * Codes whose structural or authority meaning remains an error in inactive content.
     */
    @NotNull private static final Set<String> NOT_DEMOTABLE = Set.of(
            "XINI0040", "XINI0210", "XINI0211", "XINI0212", "XINI1710", "XINI1711", "XINI1712", "XINI1713",
            "XINI1715");

    /**
     * Prevents construction of the static helper.
     */
    private SyntaxForwarding() {
        throw new AssertionError("no instances");
    }

    /**
     * Emits only diagnostics introduced by the structured reparse. Every one that stays an error is emitted; the
     * number of the others is bounded.
     *
     * @param context active query context
     * @param document original loaded document
     * @param structured structured reparse
     * @param active active-branch index
     */
    public static void forward(@NotNull final QueryContext context, @NotNull final XiniDocument document,
                        @NotNull final XiniParse structured, @NotNull final ActiveItems active) {
        final Map<Identity, Integer> originals = new HashMap<>();
        int visited = 0;
        for (final Diagnostic diagnostic : document.diagnostics()) {
            if ((visited++ & 0xff) == 0) {
                context.checkCancelled();
            }
            originals.merge(identityOf(diagnostic), 1, Integer::sum);
        }
        int emitted = 0;
        for (final Diagnostic diagnostic : structured.diagnostics()) {
            if ((visited++ & 0xff) == 0) {
                context.checkCancelled();
            }
            final Identity identity = identityOf(diagnostic);
            final Integer remaining = originals.get(identity);
            if (remaining != null && remaining > 0) {
                if (remaining == 1) {
                    originals.remove(identity);
                } else {
                    originals.put(identity, remaining - 1);
                }
                continue;
            }
            final boolean demoted = isDemotable(diagnostic)
                    && !MissingPieces.counts(diagnostic, active::isActive);
            if (diagnostic.severity() == Severity.ERROR && !demoted) {
                // an error decides whether the file loads, so no number of other reports holds it back
                context.diagnostics().emit(diagnostic);
                continue;
            }
            if (emitted >= MAX_FORWARDED_DIAGNOSTICS) {
                continue;
            }
            if (demoted) {
                emitDemoted(context, diagnostic);
            } else {
                context.diagnostics().emit(diagnostic);
            }
            emitted++;
        }
    }

    /**
     * Builds the multiset identity used to suppress a document diagnostic.
     *
     * @param diagnostic diagnostic to identify
     * @return stable identity of code, severity, and anchor span
     */
    @NotNull
    @SuppressWarnings("EnumOrdinal")
    private static Identity identityOf(@NotNull final Diagnostic diagnostic) {
        final String code = diagnostic.code() == null ? "" : diagnostic.code().id();
        return new Identity(code, diagnostic.anchorSpan(), diagnostic.severity().ordinal());
    }

    /**
     * Reports whether an inactive diagnostic may become the inactive-branch warning.
     *
     * @param diagnostic original structured-parse diagnostic
     * @return whether demotion is permitted
     */
    static boolean isDemotable(@NotNull final Diagnostic diagnostic) {
        return diagnostic.severity() == Severity.ERROR && diagnostic.code() != null
                && diagnostic.code().id().startsWith("XINI") && !NOT_DEMOTABLE.contains(diagnostic.code().id());
    }

    /**
     * Rebuilds one inactive syntax error as a warning while retaining labels and suggestions.
     *
     * @param context active query context
     * @param original original structured-parse diagnostic
     */
    @SuppressWarnings("CheckReturnValue")
    private static void emitDemoted(@NotNull final QueryContext context, @NotNull final Diagnostic original) {
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.INACTIVE_BRANCH,
                        XiniPreprocessCodes.INACTIVE_BRANCH.message(
                                Arg.text("message", original.message().toPlainString())))
                .note("reported as " + diagnosticId(original) + " in an active branch");
        for (final Label label : original.labels()) {
            builder.label(label);
        }
        for (final Suggestion suggestion : original.suggestions()) {
            builder.suggest(suggestion);
        }
        context.diagnostics().emit(builder.build());
    }

    /**
     * Returns the original code id or a bounded fallback for a code-less framework diagnostic.
     *
     * @param diagnostic original diagnostic
     * @return code id or {@code diagnostic}
     */
    @NotNull
    private static String diagnosticId(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code() == null ? "diagnostic" : diagnostic.code().id();
    }

    /**
     * Identifies one diagnostic without rendering its source span.
     *
     * @param code diagnostic code id, or an empty string when absent
     * @param anchor anchor span, or {@code null}
     * @param severity stable severity ordinal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Identity(@NotNull String code, @Nullable Span anchor, int severity) {
    }
}
