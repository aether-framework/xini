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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Provides the load-wide module table and applies module script ceilings to the files of a module.
 *
 * <p>The provider retains no state. A table emits at most one conflict diagnostic per file, so a graph bounded at
 * 65,536 documents remains below the query engine's accumulated-value ceiling without another forwarding cap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleTables {

    /**
     * Prevents construction of the static provider helper.
     */
    private ModuleTables() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the complete module table in source-graph document order and reports its conflicts.
     *
     * @param context active query context
     * @param key load key
     * @return immutable module table, empty after a failed root read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ModuleTable table(@NotNull final QueryContext context, @NotNull final LoadKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final XiniSourceGraph graph = context.get(XiniModelQueries.SOURCE_GRAPH, key);
        if (graph.documents().isEmpty()) {
            return ModuleTable.empty();
        }
        final List<ModuleTable.Entry> entries = new ArrayList<>(graph.documents().size());
        for (int index = 0; index < graph.documents().size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniDocument document = graph.documents().get(index);
            if (document.image() == null) {
                continue;
            }
            final XiniHeader header = context.get(XiniModelQueries.HEADER,
                    new FileKey(key, document.image().resource()));
            entries.add(new ModuleTable.Entry(document.image().resource(),
                    header.moduleName(), header.moduleNameSpan()));
        }
        final ModuleTable result = ModuleTable.of(entries, includes(context, graph));
        for (int index = 0; index < result.conflicts().size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            context.diagnostics().emit(ModuleReports.conflict(result.conflicts().get(index), graph));
        }
        return result;
    }

    /**
     * Collects the files that each file includes directly, in written order.
     *
     * <p>An include that closes a cycle counts as well: its line stands in the file, and the cycle has a report of its
     * own. Every other failed include leads to no file.
     *
     * @param context active query context
     * @param graph completed source graph
     * @return included resources by including resource
     * @since 0.2.0
     */
    @NotNull
    private static Map<ResourceId, List<ResourceId>> includes(@NotNull final QueryContext context,
                                                              @NotNull final XiniSourceGraph graph) {
        final Map<ResourceId, List<ResourceId>> result = new HashMap<>();
        int visited = 0;
        for (final IncludeEdgeInfo edge : graph.edges()) {
            if ((visited++ & 1_023) == 0) {
                context.checkCancelled();
            }
            if (edge.target() != null
                    && (edge.failure() == null || edge.failure() == IncludeEdgeInfo.Failure.CYCLE)) {
                result.computeIfAbsent(edge.includer(), _ -> new ArrayList<>()).add(edge.target());
            }
        }
        return result;
    }

    /**
     * Selects one file's resource ceiling and conditionally lowers it through the grant of its module.
     *
     * <p>The load-wide table is not demanded when the file has no valid module name or the host has no grant for that
     * exact name. The grant reaches every file of the module. A granted duplicate claim is denied to all claimants.
     *
     * @param context active query context
     * @param key file key
     * @param header interpreted header facts
     * @param ceiling host script ceiling
     * @return resource answer, a stricter answer for the module of the file, or safe denial
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ScriptMode grant(@NotNull final QueryContext context, @NotNull final FileKey key,
                            @NotNull final XiniHeader header, @NotNull final ScriptCeiling ceiling) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(header, "header");
        Objects.requireNonNull(ceiling, "ceiling");
        final ModuleName name = header.moduleName();
        if (name == null || !ceiling.hasModuleGrant(name)) {
            return ceiling.grantFor(key.resource());
        }
        final ModuleTable modules = context.get(XiniModelQueries.MODULE_TABLE, key.load());
        return modules.isMember(name, key.resource()) ? ceiling.grantFor(key.resource(), name) : ScriptMode.DENY;
    }
}
