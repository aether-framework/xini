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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.internal.condition.ConditionReader;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.internal.secret.SecretSpellings;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Builds load-wide protective modifier state without depending on per-file entry results.
 *
 * <p>The scan consumes only parsed trees and header facts, charges no load steps, and ignores locally scoped
 * contributions. INI files contribute nothing of their own; only the spellings they use for a secret name are added.
 * An unsupported XINI version or frontend-limited tree makes every file's mask proof incomplete. It polls the active
 * query cancellation token while traversing the finite graph and through the shared modifier scan.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProtectionScan {

    /**
     * Prevents construction of the static helper.
     */
    private ProtectionScan() {
        throw new AssertionError("no instances");
    }

    /**
     * Demands load protection only when the graph can have cross-file contributions.
     *
     * <p>Bypassing the load query for a zero- or one-document graph preserves the single-file query graph and its
     * load-step boundaries. The result is empty because a file's own modifier scope already covers every contribution.
     *
     * @param context active query context
     * @param key load key
     * @param graph source graph for the load
     * @return immutable load-wide protection
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LoadProtection demand(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                 @NotNull final XiniSourceGraph graph) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(graph, "graph");
        return graph.documents().size() <= 1
                ? LoadProtection.empty() : context.get(ModelQueries.PROTECTION, key);
    }

    /**
     * Scans every eligible document in ascending rank order.
     *
     * @param context active query context
     * @param key load key
     * @return immutable load-wide protection
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if an uncharged modifier scan unexpectedly exhausts a budget
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static LoadProtection scan(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        if (graph.documents().size() <= 1) {
            return LoadProtection.empty();
        }
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key);
        final LoadProtection.Builder result = new LoadProtection.Builder();
        final SecretSpellings spellings = new SecretSpellings(options.profile());
        for (int rank = 0; rank < graph.documents().size(); rank++) {
            if ((rank & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniDocument document = graph.documents().get(rank);
            if (document.level() == XiniLevel.INI) {
                continue;
            }
            if (ConditionReader.hasFrontendLimit(document, context.cancellation())) {
                result.markMasksIncomplete();
            }
            final XiniFileImage image = document.image();
            final FileView view = document.view();
            if (image == null || view == null) {
                continue;
            }
            final FileKey file = new FileKey(key, image.resource());
            final XiniHeader header = context.get(XiniModelQueries.HEADER, file);
            if (!header.isVersionSupported()) {
                result.markMasksIncomplete();
                continue;
            }
            final ActiveItems active = context.get(XiniModelQueries.ACTIVE_ITEMS, file);
            final ModifierScan.Result scan = ModifierScan.run(view, document, options, active, null,
                    context.cancellation(), ignored -> { });
            if (scan == null) {
                throw new IllegalStateException("an uncharged modifier scan cannot exhaust a budget");
            }
            int item = 0;
            for (final ModifierScan.Header contribution : scan.headers()) {
                if ((item & 1_023) == 0) {
                    context.checkCancelled();
                }
                if (!scan.scope().inheritedBy(contribution.path()).contains(XiniModifier.LOCAL)) {
                    result.header(rank, contribution.path(), contribution.written());
                    spellings.header(rank, contribution.path(), contribution.written());
                }
                item++;
            }
            for (final ModifierScan.Definition contribution : scan.definitions()) {
                if ((item & 1_023) == 0) {
                    context.checkCancelled();
                }
                if (!scan.scope().effective(contribution.path(), contribution.written())
                        .contains(XiniModifier.LOCAL)) {
                    result.definition(rank, contribution.path(), contribution.written());
                    spellings.definition(rank, contribution.path(), contribution.written());
                }
                item++;
            }
        }
        for (final XiniDocument document : graph.documents()) {
            if (document.level() == XiniLevel.INI) {
                spellings.spread(document, options.iniSectionSeparator(), result, context.cancellation());
            }
        }
        return result.build();
    }
}
