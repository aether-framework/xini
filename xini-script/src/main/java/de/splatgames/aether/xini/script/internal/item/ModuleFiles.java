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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the files that make up each module of one load.
 *
 * <p>A module is a single file, or a {@link ModuleTable#MODULE_FILE} together with the files that it unites. The
 * module table decides which files belong to a module; this class keeps the modules of several files, which the
 * script layer treats as one namespace, and is the one place in it that asks for them.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ModuleFiles {
    /**
     * Module table of the load, which decides the files of every module.
     */
    @NotNull
    private final ModuleTable table;

    /**
     * Files of each module of several files, the {@link ModuleTable#MODULE_FILE} first and the others in include
     * order.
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
     * @param headers headers of the files of the load in graph order
     * @param cancellation token polled per file
     * @return the files of the modules
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static ModuleFiles of(@NotNull final ModuleTable table, @NotNull final Map<ResourceId, XiniHeader> headers,
                          @NotNull final Cancellation cancellation) {
        final Map<ModuleName, List<ResourceId>> united = new LinkedHashMap<>();
        for (final XiniHeader header : headers.values()) {
            cancellation.checkCancelled();
            final ModuleName name = header.moduleName();
            if (name != null && !united.containsKey(name)) {
                final List<ResourceId> files = table.filesOf(name);
                if (files.size() > 1) {
                    united.put(name, files);
                }
            }
        }
        return new ModuleFiles(table, united);
    }

    /**
     * Finds the file that stands for a module: its only file, or its {@link ModuleTable#MODULE_FILE} when it has
     * several.
     *
     * @param name exact module name
     * @return the file, or {@code null} when the name is absent or belongs to no file
     */
    @Nullable
    ResourceId find(@NotNull final ModuleName name) {
        return this.table.find(name);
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
}
