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

package de.splatgames.aether.xini.internal.audit;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Merges the audit of a load under the loader's script policy with the audit of the same load analysed as if every
 * file were granted {@code allow}.
 *
 * <p>A file that requests {@code allow} but is not granted it is not analysed by the policy load, so its report would
 * name no host function at all. The analysis load grants {@code allow} to every file and runs nothing, so the merged
 * report takes the externs, capabilities, symbols and script rows of such a file from the analysis, with the mode of
 * the policy kept on every script row. Everything else - identity, modes, hash, references, secrets, truncation,
 * includes, overrides and completeness - stays the policy's. A symbol is masked everywhere when either report masks it
 * or a secret script of the merged report reads it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditMerge {

    /**
     * Prevents construction.
     *
     * @throws AssertionError always
     */
    private AuditMerge() {
        throw new AssertionError("no instances");
    }

    /**
     * Tells whether a report of the policy load has a file that requests {@code allow} without being granted it.
     *
     * @param policy the report under the loader's script policy
     * @return {@code true} when the analysis load adds something
     */
    static boolean needsAnalysis(@NotNull final XiniAuditReport policy) {
        for (final AuditedFile file : policy.files()) {
            if (forced(file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Merges the policy report with the analysis report.
     *
     * @param policy the report under the loader's script policy
     * @param analysis the report of the same load with {@code allow} granted to every file
     * @return the merged report
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniAuditReport merge(@NotNull final XiniAuditReport policy, @NotNull final XiniAuditReport analysis) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(analysis, "analysis");
        final Map<ResourceId, AuditedFile> analysed = new HashMap<>();
        for (final AuditedFile file : analysis.files()) {
            analysed.put(file.resource(), file);
        }
        final List<AuditedFile> combined = new ArrayList<>(policy.files().size());
        final Set<String> masked = new HashSet<>();
        for (final AuditedFile file : policy.files()) {
            final AuditedFile other = analysed.get(file.resource());
            combined.add(forced(file) && other != null ? combine(file, other) : file);
        }
        collectMasked(policy, masked);
        collectMasked(analysis, masked);
        for (final AuditedFile file : combined) {
            for (final AuditedScript script : file.scripts()) {
                if (script.secret()) {
                    masked.addAll(script.symbols());
                }
            }
        }
        final List<AuditedFile> files = new ArrayList<>(combined.size());
        for (final AuditedFile file : combined) {
            files.add(mask(file, masked));
        }
        return XiniAuditReport.of(files, policy.includes(), policy.overrides(), policy.isComplete());
    }

    /**
     * Tells whether a file requests {@code allow} without the policy granting it.
     *
     * @param file the policy row
     * @return {@code true} when its scripts are analysed only by the analysis load
     */
    private static boolean forced(@NotNull final AuditedFile file) {
        return file.requested() == ScriptMode.ALLOW && file.effective() != ScriptMode.ALLOW;
    }

    /**
     * Adds the names of the masked symbols of a report.
     *
     * @param report the report
     * @param masked the names collected so far
     */
    private static void collectMasked(@NotNull final XiniAuditReport report, @NotNull final Set<String> masked) {
        for (final AuditedFile file : report.files()) {
            for (final AuditedFile.Symbol symbol : file.symbols()) {
                if (symbol.masked()) {
                    masked.add(symbol.name());
                }
            }
        }
    }

    /**
     * Takes the analysed facts of a file from the analysis row and everything else from the policy row.
     *
     * @param policy the policy row
     * @param analysis the analysis row of the same resource
     * @return the merged row
     */
    @NotNull
    private static AuditedFile combine(@NotNull final AuditedFile policy, @NotNull final AuditedFile analysis) {
        final List<AuditedScript> scripts = new ArrayList<>(analysis.scripts().size());
        for (final AuditedScript script : analysis.scripts()) {
            scripts.add(new AuditedScript(script.file(), script.kind(), script.path(), script.owner(), script.name(),
                    script.offset(), script.line(), script.column(), policy.effective(), script.analysed(),
                    script.secret(), script.hostFunctions(), script.capabilities(), script.writes(),
                    script.symbols(), script.effects()));
        }
        return new AuditedFile(policy.resource(), policy.rank(), policy.level(), policy.module(), policy.requested(),
                policy.requestWritten(), policy.grant(), policy.effective(), policy.contentHash(), policy.rawBytes(),
                analysis.externs(), analysis.capabilities(), analysis.symbols(), policy.symbolReferences(),
                policy.secrets(), scripts, policy.truncated());
    }

    /**
     * Masks the symbols of a file whose names are masked anywhere in the merged report.
     *
     * @param file the file row
     * @param masked the masked names
     * @return the row, or a copy with masked symbol rows
     */
    @NotNull
    private static AuditedFile mask(@NotNull final AuditedFile file, @NotNull final Set<String> masked) {
        boolean changed = false;
        final List<AuditedFile.Symbol> symbols = new ArrayList<>(file.symbols().size());
        for (final AuditedFile.Symbol symbol : file.symbols()) {
            if (!symbol.masked() && masked.contains(symbol.name())) {
                symbols.add(new AuditedFile.Symbol(symbol.name(), symbol.origin(), symbol.defined(), null, true,
                        symbol.condition(), symbol.reference(), symbol.script()));
                changed = true;
            } else {
                symbols.add(symbol);
            }
        }
        if (!changed) {
            return file;
        }
        return new AuditedFile(file.resource(), file.rank(), file.level(), file.module(), file.requested(),
                file.requestWritten(), file.grant(), file.effective(), file.contentHash(), file.rawBytes(),
                file.externs(), file.capabilities(), symbols, file.symbolReferences(), file.secrets(), file.scripts(),
                file.truncated());
    }
}
