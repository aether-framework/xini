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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.internal.audit.AuditOutcome;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedInclude;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Presents the outcome of one audit as the rows of {@link XiniAudit}.
 *
 * <p>Every row is mapped once, when the view is created: the report of the audit names files by their resource, and
 * the view replaces each by the file of the audited snapshot, so that a row compares equal to the files of a load. The
 * view is immutable and holds nothing of a secret value: masked symbols arrive without their value, and the
 * diagnostics are the shown, secret-aware forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AuditView implements XiniAudit {

    /**
     * Files in load order.
     */
    @NotNull
    private final List<XiniFile> files;

    /**
     * Include directives in report order.
     */
    @NotNull
    private final List<IncludeEdge> includes;

    /**
     * Script sites in report order.
     */
    @NotNull
    private final List<ScriptItem> scripts;

    /**
     * Extern declarations of all files.
     */
    @NotNull
    private final List<ExternDeclaration> hostFunctions;

    /**
     * Sorted union of the capabilities of all files.
     */
    @NotNull
    private final List<String> capabilities;

    /**
     * Symbols that the files read.
     */
    @NotNull
    private final List<SymbolRead> symbols;

    /**
     * Keys whose values reference a symbol.
     */
    @NotNull
    private final List<SymbolReference> symbolReferences;

    /**
     * Overridden keys in report order.
     */
    @NotNull
    private final List<OverrideEdge> overrides;

    /**
     * Keys declared secret.
     */
    @NotNull
    private final List<XiniPath> secrets;

    /**
     * Whether every file was read and every include request processed.
     */
    private final boolean complete;

    /**
     * Shown diagnostics of the audit.
     */
    @NotNull
    private final List<XiniDiagnostic> diagnostics;

    /**
     * Shown findings of the analysis load.
     */
    @NotNull
    private final List<XiniDiagnostic> analysisDiagnostics;

    /**
     * The merged report the rows were mapped from; it renders the text form, so text and rows agree line for line.
     * It holds no secret value: masked symbols are already without their value.
     */
    @NotNull
    private final XiniAuditReport report;

    /**
     * Maps every row of an audit outcome.
     *
     * @param outcome the outcome of the audit
     * @throws NullPointerException if {@code outcome} is {@code null}
     * @throws IllegalStateException if the report names a file that the snapshot does not hold
     */
    public AuditView(@NotNull final AuditOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        final XiniAuditReport report = outcome.report();
        final XiniResolvedSnapshot snapshot = outcome.snapshot();
        final List<XiniFile> fileRows = new ArrayList<>();
        final List<ExternDeclaration> externRows = new ArrayList<>();
        final TreeSet<String> capabilitySet = new TreeSet<>();
        final List<SymbolRead> symbolRows = new ArrayList<>();
        final List<SymbolReference> referenceRows = new ArrayList<>();
        for (final AuditedFile audited : report.files()) {
            final XiniFile file = file(snapshot, audited.resource());
            fileRows.add(file);
            for (final AuditedFile.Extern extern : audited.externs()) {
                externRows.add(new ExternDeclaration(file, extern.name(), extern.line(), extern.column(),
                        extern.declared().toHostSignature(), extern.isVolatile(), extern.bound(), extern.used()));
            }
            capabilitySet.addAll(audited.capabilities());
            for (final AuditedFile.Symbol symbol : audited.symbols()) {
                symbolRows.add(new SymbolRead(file, symbol.name(), symbol.origin(), symbol.defined(),
                        symbol.masked() ? null : value(symbol.value()), symbol.masked(), symbol.condition(),
                        symbol.reference(), symbol.script()));
            }
            for (final AuditedFile.SymbolReference reference : audited.symbolReferences()) {
                referenceRows.add(new SymbolReference(file, reference.path(), reference.symbol(), reference.line(),
                        reference.column()));
            }
        }
        final List<IncludeEdge> includeRows = new ArrayList<>();
        for (final AuditedInclude include : report.includes()) {
            includeRows.add(include(snapshot, include));
        }
        final List<ScriptItem> scriptRows = new ArrayList<>();
        for (final AuditedScript script : report.scripts()) {
            scriptRows.add(script(snapshot, script));
        }
        final List<OverrideEdge> overrideRows = new ArrayList<>();
        for (final AuditedOverride override : report.overrides()) {
            overrideRows.add(new OverrideEdge(override.path(), file(snapshot, override.overridden()),
                    override.overriddenLine(), file(snapshot, override.overriding()), override.line(),
                    override.column(), override.mode(), override.script(), !override.refused()));
        }
        this.files = List.copyOf(fileRows);
        this.includes = List.copyOf(includeRows);
        this.scripts = List.copyOf(scriptRows);
        this.hostFunctions = List.copyOf(externRows);
        this.capabilities = List.copyOf(capabilitySet);
        this.symbols = List.copyOf(symbolRows);
        this.symbolReferences = List.copyOf(referenceRows);
        this.overrides = List.copyOf(overrideRows);
        this.secrets = report.secrets();
        this.complete = report.isComplete();
        this.diagnostics = DiagnosticView.views(outcome.shown());
        this.analysisDiagnostics = DiagnosticView.views(outcome.analysisShown());
        this.report = report;
    }

    /**
     * Returns the file of the audited snapshot that a report row names.
     *
     * @param snapshot the audited snapshot, {@code null} for an unreadable root
     * @param resource the resource of the file
     * @return the file
     * @throws IllegalStateException if the snapshot does not hold the file
     */
    @NotNull
    private static XiniFile file(@Nullable final XiniResolvedSnapshot snapshot, @NotNull final ResourceId resource) {
        final XiniFile file = snapshot == null ? null : snapshot.file(resource);
        if (file == null) {
            throw new IllegalStateException("the audited snapshot does not hold a file of the report");
        }
        return file;
    }

    /**
     * Maps one include row.
     *
     * @param snapshot the audited snapshot
     * @param include the report row
     * @return the facade row
     */
    @NotNull
    private static IncludeEdge include(@Nullable final XiniResolvedSnapshot snapshot,
                                       @NotNull final AuditedInclude include) {
        final ResourceId target = include.target();
        final Outcome outcome = switch (include.outcome()) {
            case ENTERED -> Outcome.ENTERED;
            case SHARED -> Outcome.SHARED;
            case MISSING_OPTIONAL -> Outcome.MISSING_OPTIONAL;
            case MISSING -> Outcome.MISSING;
            case DENIED -> Outcome.DENIED;
            case CYCLE -> Outcome.CYCLE;
            case FAILED -> Outcome.FAILED;
        };
        final DiagnosticCode code = switch (include.outcome()) {
            case ENTERED, SHARED, MISSING_OPTIONAL -> null;
            case MISSING -> XiniIncludeCodes.INCLUDE_NOT_FOUND;
            case DENIED -> XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS;
            case CYCLE -> XiniIncludeCodes.INCLUDE_CYCLE;
            case FAILED -> failureCode(Objects.requireNonNull(include.failure(), "failure"));
        };
        final boolean included = outcome == Outcome.ENTERED || outcome == Outcome.SHARED;
        return new IncludeEdge(file(snapshot, include.includer()), include.line(), include.column(),
                include.written(), include.request(), include.optional(), outcome, code == null ? null : code.id(),
                included && target != null ? file(snapshot, target) : null,
                target == null ? null : target.canonical());
    }

    /**
     * Returns the code of the diagnostic that the load reports for a failed include.
     *
     * @param failure the reason of the failure
     * @return the diagnostic code
     */
    @NotNull
    private static DiagnosticCode failureCode(@NotNull final IncludeEdgeInfo.Failure failure) {
        return switch (failure) {
            case INVALID_REQUEST -> XiniIncludeCodes.INVALID_INCLUDE_PATH;
            case RESERVED_SCHEME -> XiniIncludeCodes.RESERVED_SCHEME;
            case NOT_FOUND -> XiniIncludeCodes.INCLUDE_NOT_FOUND;
            case DENIED -> XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS;
            case AMBIGUOUS -> XiniIncludeCodes.INCLUDE_AMBIGUOUS;
            case UNREADABLE -> XiniIncludeCodes.FILE_UNREADABLE;
            case MALFORMED -> XiniSyntaxCodes.MALFORMED_INPUT;
            case FILE_TOO_LARGE -> XiniIncludeCodes.FILE_TOO_LARGE;
            case CYCLE -> XiniIncludeCodes.INCLUDE_CYCLE;
            case TOO_DEEP -> XiniIncludeCodes.INCLUDE_TOO_DEEP;
            case TOO_MANY_FILES -> XiniIncludeCodes.TOO_MANY_FILES;
            case TOTAL_TOO_LARGE -> XiniIncludeCodes.LOAD_TOO_LARGE;
            case LIBRARY_DAMAGED -> XiniIncludeCodes.LIBRARY_INTEGRITY;
            case UNKNOWN_LIBRARY_MODULE -> XiniIncludeCodes.UNKNOWN_LIBRARY_MODULE;
            case MALFORMED_LIBRARY_REQUEST -> XiniIncludeCodes.MALFORMED_LIBRARY_REQUEST;
            case UNKNOWN_PREFIX -> XiniIncludeCodes.UNKNOWN_INCLUDE_PREFIX;
        };
    }

    /**
     * Maps one script row.
     *
     * @param snapshot the audited snapshot
     * @param script the report row
     * @return the facade row
     */
    @NotNull
    private static ScriptItem script(@Nullable final XiniResolvedSnapshot snapshot,
                                     @NotNull final AuditedScript script) {
        final Kind kind = switch (script.kind()) {
            case COMPUTED -> Kind.COMPUTED;
            case FUNCTION -> Kind.FUNCTION;
            case MUT_FUNCTION -> Kind.MUT_FUNCTION;
            case CHECK -> Kind.CHECK;
            case ITEM_FUNCTION -> Kind.ITEM_FUNCTION;
            case METHOD -> Kind.METHOD;
            case SCRIPT_BLOCK -> Kind.SCRIPT_BLOCK;
        };
        final AuditedScript.Effects effects = script.effects();
        return new ScriptItem(file(snapshot, script.file()), kind, script.path(), script.owner(), script.name(),
                script.line(), script.column(), script.mode(), script.analysed(), script.secret(),
                script.hostFunctions(), script.capabilities(), script.writes(), script.symbols(), effects.usesHost(),
                effects.readsSecret(), effects.readsDynamically(), effects.isVolatile(), effects.writesOpen());
    }

    /**
     * Returns the Java form of a symbol value.
     *
     * @param value the value, or {@code null}
     * @return a {@link Boolean}, {@link Long} or {@link String}, or {@code null}
     */
    @Nullable
    private static Object value(@Nullable final SymbolValue value) {
        if (!(value instanceof final SymbolValue.Constant constant)) {
            return null;
        }
        return switch (constant.type()) {
            case BOOL -> constant.booleanValue();
            case LONG -> constant.longValue();
            case STRING -> constant.stringValue();
        };
    }

    /**
     * {@inheritDoc}
     *
     * @return the files in load order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniFile> files() {
        return this.files;
    }

    /**
     * {@inheritDoc}
     *
     * @return the include directives
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<IncludeEdge> includes() {
        return this.includes;
    }

    /**
     * {@inheritDoc}
     *
     * @return the script sites
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ScriptItem> scripts() {
        return this.scripts;
    }

    /**
     * {@inheritDoc}
     *
     * @return the extern declarations
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ExternDeclaration> hostFunctions() {
        return this.hostFunctions;
    }

    /**
     * {@inheritDoc}
     *
     * @return the sorted capabilities
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<String> capabilities() {
        return this.capabilities;
    }

    /**
     * {@inheritDoc}
     *
     * @return the symbols read
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<SymbolRead> symbols() {
        return this.symbols;
    }

    /**
     * {@inheritDoc}
     *
     * @return the symbol references
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<SymbolReference> symbolReferences() {
        return this.symbolReferences;
    }

    /**
     * {@inheritDoc}
     *
     * @return the overridden keys
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<OverrideEdge> overrides() {
        return this.overrides;
    }

    /**
     * {@inheritDoc}
     *
     * @return the secret keys
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniPath> secrets() {
        return this.secrets;
    }

    /**
     * {@inheritDoc}
     *
     * @return whether a script site exists
     */
    @Override
    public boolean containsScripts() {
        return !this.scripts.isEmpty();
    }

    /**
     * {@inheritDoc}
     *
     * @return whether the audit is complete
     */
    @Override
    public boolean isComplete() {
        return this.complete;
    }

    /**
     * {@inheritDoc}
     *
     * @return the shown diagnostics
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniDiagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * {@inheritDoc}
     *
     * @return the shown findings of the analysis
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniDiagnostic> analysisDiagnostics() {
        return this.analysisDiagnostics;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Rendered on each call from the merged report; the text is deterministic, so every call returns equal text.
     *
     * @return the text, ending with a line feed
     */
    @NotNull
    @Override
    public String render() {
        return this.report.render();
    }

    /**
     * Returns the counts of the audit; no name, path or value.
     *
     * @return {@code XiniAudit[files=n, includes=n, scripts=n, complete=b]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniAudit[files=" + this.files.size() + ", includes=" + this.includes.size() + ", scripts="
                + this.scripts.size() + ", complete=" + this.complete + ']';
    }
}
