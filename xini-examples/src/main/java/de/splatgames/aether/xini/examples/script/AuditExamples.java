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

package de.splatgames.aether.xini.examples.script;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Supplies compiled regions used by the documentation of the audit.
 *
 * <p>The class holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AuditExamples {
    /**
     * Prevents instantiation of the example namespace.
     */
    private AuditExamples() {
    }

    /**
     * Audits an in-memory two-file load and lists each file with its mode and hash, and the secret paths.
     *
     * @return one line per file, then the secret paths
     */
    @NotNull
    public static List<String> auditReportFiles() {
        final Map<String, byte[]> sources = new LinkedHashMap<>();
        sources.put("app.xini", "#xini 1\n#include 'base.xini'\nsecret [db]\npassword = \"dev\"\n"
                .getBytes(StandardCharsets.UTF_8));
        sources.put("base.xini", "#xini 1\nport = 8080\n".getBytes(StandardCharsets.UTF_8));
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(sources, decoder);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found root = (ResourceLookup.Found) snapshot.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(root.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(snapshot))
                .build();

        // @formatter:off
        // @start region="auditReportFiles"
        final XiniAuditReport report = evaluator.get(XiniScriptQueries.AUDIT, load);
        final List<String> lines = new ArrayList<>();
        for (final AuditedFile file : report.files()) {
            lines.add(file.resource() + " " + file.effective().keyword() + " " + file.contentHash());
        }
        lines.add("secrets " + report.secrets());
        return lines;
        // @end
        // @formatter:on
    }
}
