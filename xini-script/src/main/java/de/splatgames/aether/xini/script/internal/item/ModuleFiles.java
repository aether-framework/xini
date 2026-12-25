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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the files that make up each module of one load.
 *
 * <p>A module is a single file, or a file named {@value #MODULE_FILE} together with the files that it includes itself
 * from its folder or below and that declare the same name. When any other file declares the name as well, the name
 * belongs to no file. This is the one place in the script layer that knows the rule; everything else asks
 * {@link #find(ModuleName)} and {@link #filesOf(ModuleName)}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ModuleFiles {
    /**
     * Exact file name of the file that unites the files of its folder into one module.
     */
    @NotNull
    private static final String MODULE_FILE = "module.xini";

    /**
     * Module table of the load, which answers for modules of one file.
     */
    @NotNull
    private final ModuleTable table;

    /**
     * Files of each module of several files, the {@value #MODULE_FILE} first and the others in include order.
     */
    @NotNull
    private final Map<ModuleName, List<ResourceId>> united;

    /**
     * Keeps the answers.
     *
     * @param table module table of the load
     * @param united files of each module of several files
     */
    private ModuleFiles(@NotNull final ModuleTable table, @NotNull final Map<ModuleName, List<ResourceId>> united) {
        this.table = table;
        this.united = united;
    }

    /**
     * Finds the modules of several files in one load.
     *
     * @param table module table of the load
     * @param graph source graph of the load
     * @param headers headers of the files of the load in graph order
     * @param cancellation token polled per file and per include
     * @return the files of the modules
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static ModuleFiles of(@NotNull final ModuleTable table, @NotNull final XiniSourceGraph graph,
                          @NotNull final Map<ResourceId, XiniHeader> headers,
                          @NotNull final Cancellation cancellation) {
        final Map<ModuleName, List<ResourceId>> claimants = new LinkedHashMap<>();
        for (final Map.Entry<ResourceId, XiniHeader> entry : headers.entrySet()) {
            cancellation.checkCancelled();
            final ModuleName name = entry.getValue().moduleName();
            if (name != null) {
                claimants.computeIfAbsent(name, ignored -> new ArrayList<>(1)).add(entry.getKey());
            }
        }
        final Map<ResourceId, List<ResourceId>> includes = new HashMap<>();
        for (final IncludeEdgeInfo edge : graph.edges()) {
            cancellation.checkCancelled();
            if (edge.target() != null
                    && (edge.failure() == null || edge.failure() == IncludeEdgeInfo.Failure.CYCLE)) {
                includes.computeIfAbsent(edge.includer(), ignored -> new ArrayList<>()).add(edge.target());
            }
        }
        final Map<ModuleName, List<ResourceId>> united = new HashMap<>();
        for (final Map.Entry<ModuleName, List<ResourceId>> claim : claimants.entrySet()) {
            final List<ResourceId> files = claim.getValue();
            if (files.size() < 2) {
                continue;
            }
            ResourceId door = null;
            int doors = 0;
            for (final ResourceId file : files) {
                if (isModuleFile(file)) {
                    door = file;
                    doors++;
                }
            }
            if (doors != 1) {
                continue;
            }
            final Set<ResourceId> claiming = new HashSet<>(files);
            final Set<ResourceId> members = new LinkedHashSet<>();
            members.add(door);
            for (final ResourceId included : includes.getOrDefault(door, List.of())) {
                cancellation.checkCancelled();
                if (claiming.contains(included) && !isModuleFile(included) && isBelow(door, included)) {
                    members.add(included);
                }
            }
            if (members.size() == files.size()) {
                united.put(claim.getKey(), List.copyOf(members));
            }
        }
        return new ModuleFiles(table, united);
    }

    /**
     * Finds the file that stands for a module: its only file, or its {@value #MODULE_FILE} when it has several.
     *
     * @param name exact module name
     * @return the file, or {@code null} when the name is absent or belongs to no file
     */
    @Nullable
    ResourceId find(@NotNull final ModuleName name) {
        final List<ResourceId> files = this.united.get(name);
        return files == null ? this.table.find(name) : files.getFirst();
    }

    /**
     * Returns the files of a module of several files.
     *
     * @param name exact module name
     * @return the files, the one that {@link #find(ModuleName)} returns first; empty for a module of one file
     */
    @NotNull
    List<ResourceId> filesOf(@NotNull final ModuleName name) {
        return this.united.getOrDefault(name, List.of());
    }

    /**
     * Returns every module of several files.
     *
     * @return files by the file that stands for each module
     */
    @NotNull
    Map<ResourceId, List<ResourceId>> byDoor() {
        final Map<ResourceId, List<ResourceId>> result = new LinkedHashMap<>();
        for (final List<ResourceId> files : this.united.values()) {
            result.put(files.getFirst(), files);
        }
        return result;
    }

    /**
     * Reports whether a file may include the other files of its module, which only its file name decides.
     *
     * @param file canonical file identity
     * @return whether the last path segment is exactly {@value #MODULE_FILE}
     */
    private static boolean isModuleFile(@NotNull final ResourceId file) {
        return file.isHierarchical() && file.canonical().endsWith('/' + MODULE_FILE);
    }

    /**
     * Reports whether a file lies in the folder of a {@value #MODULE_FILE} or below it.
     *
     * @param door the file whose folder is the folder of the module
     * @param file canonical identity of the other file
     * @return whether the path from the folder to the file is plain, without {@code .} and {@code ..} segments
     */
    private static boolean isBelow(@NotNull final ResourceId door, @NotNull final ResourceId file) {
        if (!file.isHierarchical()) {
            return false;
        }
        final String folder = door.canonical();
        final String base = folder.substring(0, folder.length() - MODULE_FILE.length());
        final String canonical = file.canonical();
        if (canonical.length() == base.length() || !canonical.startsWith(base)) {
            return false;
        }
        for (final String segment : canonical.substring(base.length()).split("/", -1)) {
            if (segment.equals(".") || segment.equals("..")) {
                return false;
            }
        }
        return true;
    }
}
