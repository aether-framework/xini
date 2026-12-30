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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.internal.header.FileGrants;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.entry.ScriptTypeNames;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

/**
 * Defines the queries whose results only the model itself reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModelQueries {

    /**
     * Quantity types one file can name: its own, those of the other files of its module, and the public ones of the
     * modules it includes.
     *
     * <p>The provider demands {@link XiniModelQueries#QUANTITY_TYPES} for the file, for the files of its module and
     * for the files of every module of its visible set, and the source graph and the module table. It never demands the
     * script mode. It reports a type name that an earlier file of the file's module already declares.
     */
    @NotNull
    public static final QueryDef<FileKey, NameableQuantities> NAMEABLE_QUANTITIES =
            QueryDef.of("xini.model.nameableQuantities", ModelProviders::nameableQuantities);

    /**
     * Load-wide protective modifiers used while reading every file.
     */
    @NotNull
    public static final QueryDef<LoadKey, LoadProtection> PROTECTION =
            QueryDef.of("xini.model.protection", ModelProviders::protection);

    /**
     * Load-wide distinct paths and their defining document ranks.
     */
    @NotNull
    public static final QueryDef<LoadKey, LoadPaths> LOAD_PATHS =
            QueryDef.of("xini.model.loadPaths", ModelProviders::loadPaths);

    /**
     * Successfully resolved quoted override grants written by one file.
     *
     * <p>The provider resolves only active facts. {@link XiniModelQueries#MODEL_CHECK} demands this query only when
     * a file actually writes a quoted {@code open} target, preserving single-file work otherwise.
     */
    @NotNull
    public static final QueryDef<FileKey, FileGrants> GRANTS =
            QueryDef.of("xini.model.grants", ModelProviders::grants);

    /**
     * Names of the types that the script blocks of one file declare, export and import.
     *
     * <p>The provider demands the document, the header and the active items, and never the script mode, because the
     * names mean the same in every mode. It reports nothing. Only an annotation with a name that is no primitive type
     * demands the query, so a file of plain data never does.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileKey, ScriptTypeNames> SCRIPT_TYPE_NAMES =
            QueryDef.of("xini.model.scriptTypeNames", ModelProviders::scriptTypeNames);

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private ModelQueries() {
        throw new AssertionError("no instances");
    }
}
