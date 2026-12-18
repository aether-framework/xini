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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Defines the queries from which the audit of a load is assembled.
 *
 * <p>The audit is split by file so that one execution never depends on every definition of a large load at once, and
 * so that a change in one file leaves the rows of the others equal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditQueries {

    /**
     * The row of one file.
     */
    @NotNull
    static final QueryDef<FileKey, AuditedFile> AUDIT_FILE =
            QueryDef.of("xini.script.auditFile", AuditBuilder::file);
    /**
     * The script rows of one file, with the uses and effects of each analysed script.
     */
    @NotNull
    static final QueryDef<FileKey, @Unmodifiable List<AuditedScript>> AUDIT_SCRIPTS =
            QueryDef.of("xini.script.auditScripts", AuditBuilder::scripts);
    /**
     * The facts of one slice of the analysed scripts of a file.
     */
    @NotNull
    static final QueryDef<AuditFacts.Key, AuditFacts> AUDIT_FACTS =
            QueryDef.of("xini.script.auditFacts", AuditFacts::slice);
    /**
     * The overrides of one slice of the paths that two or more files of a load define.
     */
    @NotNull
    static final QueryDef<AuditOverrides.Slice, @Unmodifiable List<AuditedOverride>> AUDIT_OVERRIDES =
            QueryDef.of("xini.script.auditOverrides", AuditOverrides::slice);
    /**
     * Names of the symbols whose values belong to a secret: those that a secret key references and those that a secret
     * script reads, sorted; their values appear in no row.
     */
    @NotNull
    static final QueryDef<LoadKey, @Unmodifiable List<String>> MASKED_SYMBOLS =
            QueryDef.of("xini.script.maskedSymbols", AuditBuilder::maskedSymbols);

    /**
     * Prevents construction of the query container.
     */
    private AuditQueries() {
        throw new AssertionError("no instances");
    }
}
