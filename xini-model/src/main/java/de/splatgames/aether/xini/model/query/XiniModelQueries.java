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

package de.splatgames.aether.xini.model.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.internal.header.ModuleTables;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.load.KnownDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the coarse model query graph shared by batch and incremental evaluators.
 *
 * <p>{@link #LOAD_OPTIONS} is required for every load key. Its absence is API misuse and the evaluator reports a query
 * failure whose cause is a missing input. {@link #FILE_TEXT} is an optional overlay: the source-graph provider reads
 * the
 * load's resource snapshot and marks an untracked read when no value is seeded. Cancellation propagates unchanged.
 * Malformed files otherwise return poison results with accumulated diagnostics.
 *
 * <h2>Loading a snapshot</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=loadSnapshot :
 *         final SourceLoader decoder = XiniResolvers.decoder(
 *                 StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 *         final ResourceResolver files = XiniResolvers.memory(
 *                 Map.of("app.ini", "[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
 *         final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 *         if (!(resources.resolve("app.ini", null) instanceof final ResourceLookup.Found found)) {
 *             return "not found";
 *         }
 *         final LoadKey key = LoadKey.of(found.resource());
 *         final QueryEvaluator evaluator = QueryEvaluator.builder()
 *                 .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
 *                 .build();
 *         final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
 *         final ResolvedEntry port = snapshot.find(XiniPath.of("server", "port"));
 *         return port == null || port.value() == null ? "absent" : port.value().text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reading a declared type</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=declaredType :
 * return evaluator.get(XiniModelQueries.DECLARED_TYPE,
 *         new KeyRef(key, XiniPath.of("port"))).type().name();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Collecting diagnostics</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=modelDiagnostics :
 *         final SourceMap sources = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).sources();
 *         final List<String> messages = evaluator.accumulated(
 *                         XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS).stream()
 *                 .map(diagnostic -> {
 *                     final Span anchor = diagnostic.anchorSpan();
 *                     if (anchor == null) {
 *                         return diagnostic.code().id();
 *                     }
 *                     final SourceUnit unit = sources.unit(anchor.unit());
 *                     final int start = anchor.range().start();
 *                     return diagnostic.code().id() + " " + (unit.text().lines().lineOf(start) + 1) + ":"
 *                             + (unit.text().lines().column(start, ColumnUnit.CODE_POINT) + 1);
 *                 })
 *                 .toList();
 *         return messages;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reading a file's script mode</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fileScriptMode :
 * final XiniLoadOptions options = XiniLoadOptions.of(resources)
 *         .withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT));
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, key, options)
 *         .build();
 * final EffectiveScriptMode scripts = evaluator.get(
 *         XiniModelQueries.SCRIPT_MODE, new FileKey(key, key.root()));
 * return scripts.effective().keyword();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Definitions are immutable identity values and are safe to share. Evaluator lifecycle and concurrency follow the
 * selected query engine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniModelQueries {

    /**
     * Required options and resource snapshot for one load.
     */
    @NotNull
    public static final InputDef<LoadKey, XiniLoadOptions> LOAD_OPTIONS =
            InputDef.of("xini.model.loadOptions");

    /**
     * Optional decoded file-image overlay keyed by canonical identity.
     *
     * <p>An input overrides the content of a root or included file after the resolver has selected that identity. The
     * resolver still decides whether a request exists and which canonical identity it names.
     */
    @NotNull
    public static final InputDef<ResourceId, XiniFileImage> FILE_TEXT =
            InputDef.of("xini.model.fileText");

    /**
     * Optional documents of the previous source graph of a load.
     *
     * <p>With a value, the graph parses only the files whose content, position in the graph or parsing choices differ
     * from the previous graph. Without one it parses every file. The results are equal.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final InputDef<LoadKey, KnownDocuments> KNOWN_DOCUMENTS =
            InputDef.of("xini.model.knownDocuments");

    /**
     * Optional named-type resolver produced for one file by script analysis.
     */
    @NotNull
    public static final InputDef<FileKey, TypeResolver> TYPE_RESOLVER =
            InputDef.of("xini.model.typeResolver");

    /**
     * Source graph of the root and every unconditional included file.
     *
     * <p>The graph enforces depth, file, per-file byte, total-byte and include-request limits. Broken edges report
     * {@code XINI1401}-{@code XINI1417} as applicable; an absent optional target is skipped. The root identity in the
     * key must equal the identity returned when the load's resolver resolves the root request.
     */
    @NotNull
    public static final QueryDef<LoadKey, XiniSourceGraph> SOURCE_GRAPH =
            QueryDef.of("xini.model.sourceGraph", ModelProviders::sourceGraph);

    /**
     * One graph document, or an empty standalone poison document for an unknown file.
     */
    @NotNull
    public static final QueryDef<FileKey, XiniDocument> DOCUMENT =
            QueryDef.of("xini.model.document", ModelProviders::document);

    /**
     * Header facts of one file; reports marker and version diagnostics.
     */
    @NotNull
    public static final QueryDef<FileKey, XiniHeader> HEADER =
            QueryDef.of("xini.model.header", ModelProviders::header);

    /**
     * Set to {@code true} by a load that answers an editor's questions while a file is written. Every file of such a
     * load is read as if it asked to run its scripts and the host granted it, so that what its scripts declare is
     * known. The load is not used to report what is wrong, and no value of it is computed.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final InputDef<LoadKey, Boolean> SCRIPTS_ASSUMED = InputDef.of("xini.model.scriptsAssumed");

    /**
     * Effective script mode of one file; reports a request above the host grant.
     */
    @NotNull
    public static final QueryDef<FileKey, EffectiveScriptMode> SCRIPT_MODE =
            QueryDef.of("xini.model.scriptMode", ModelProviders::scriptMode);

    /**
     * Active branch bodies and resulting host-plus-file symbols for one file.
     *
     * <p>At XINI level, evaluation reports symbol, condition, and message-directive diagnostics and forwards parse
     * diagnostics from conditional bodies, demoting eligible inactive errors to {@code XINI1716}. INI-level files,
     * unsupported language versions, and trees cut by a frontend limit return an unevaluated result in which every
     * offset is active; conditional parse errors are forwarded unchanged for such a poison result.
     */
    @NotNull
    public static final QueryDef<FileKey, ActiveItems> ACTIVE_ITEMS =
            QueryDef.of("xini.model.activeItems", ModelProviders::activeItems);

    /**
     * Active quantity declarations and resolved units of one XINI file.
     *
     * <p>Declarations come from active items in every script mode. The provider reports {@code XINI1121}-{@code
     * XINI1128}. Unknown, INI-level and unsupported-version files return an empty table. Poisoned declarations remain
     * listed and discoverable for tooling but carry no complete type.
     */
    @NotNull
    public static final QueryDef<FileKey, QuantityTypes> QUANTITY_TYPES =
            QueryDef.of("xini.model.quantityTypes", ModelProviders::quantityTypes);

    /**
     * Meanings that one file gives to names in the type annotations of its keys by a declaration or an import.
     *
     * <p>The names are the quantity types, the structs, enums and aliases of the file and its imports of types. They
     * are the same in every script mode and whatever the host grants. A name that the
     * version of the file reserves for the language, as {@code List} below {@code #xini 1.1}, has no entry. The query
     * reports nothing.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileKey, AnnotationNames> ANNOTATION_NAMES =
            QueryDef.of("xini.model.annotationNames", ModelProviders::annotationNames);

    /**
     * Module names of every loaded file in source-graph post-order, and the files that form each module.
     *
     * <p>The provider demands {@link #SOURCE_GRAPH} and one {@link #HEADER} per loaded document. It reports
     * {@code XINI1502} for a file whose name another module has and {@code XINI1503} for a case-only collision, in the
     * order of the reported files.
     * {@link #MODEL_CHECK} demands the table even when no other query needs module-name lookup.
     */
    @NotNull
    public static final QueryDef<LoadKey, ModuleTable> MODULE_TABLE =
            QueryDef.of("xini.model.moduleTable", ModuleTables::table);

    /**
     * Declarations of one file; reports entry-walk and key limits and script forms that will not run.
     */
    @NotNull
    public static final QueryDef<FileKey, FileEntries> FILE_ENTRIES =
            QueryDef.of("xini.model.fileEntries", ModelProviders::fileEntries);

    /**
     * Whether the targets of an {@code open} modifier permit one overriding file.
     *
     * <p>Plain {@code open} permits every file. A module target is resolved by the module table of the load, a file
     * target by the grants of the file that writes the modifier.
     */
    @NotNull
    public static final QueryDef<OpenPermit, Boolean> OPEN_PERMITS =
            QueryDef.of("xini.model.openPermits", ModelProviders::openPermits);

    /**
     * Type annotation shared by all public definitions of one path.
     *
     * <p>A {@code local} entry is unrelated to the public key of its path, so its annotation never counts here; see
     * {@link #LOCAL_DECLARED_TYPE}.
     */
    @NotNull
    public static final QueryDef<KeyRef, DeclaredType> DECLARED_TYPE =
            QueryDef.of("xini.model.declaredType", ModelProviders::declaredType);

    /**
     * Type annotation of the {@code local} entry that one file defines at one path.
     *
     * <p>The annotation of a public key of the same path never counts here, whichever file writes it.
     */
    @NotNull
    public static final QueryDef<LocalKeyRef, DeclaredType> LOCAL_DECLARED_TYPE =
            QueryDef.of("xini.model.localDeclaredType", ModelProviders::localDeclaredType);

    /**
     * Ranked occurrences of one key; reports duplicate definitions and type conformance.
     */
    @NotNull
    public static final QueryDef<KeyRef, DeclarationChain> DECLARATION_CHAIN =
            QueryDef.of("xini.model.declarationChain", ModelProviders::declarationChain);

    /**
     * What the language says about one more definition of a key, above the definitions of the included files, before it
     * is written.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<OverrideProbe, OverrideOutlook> OVERRIDE_OUTLOOK =
            QueryDef.of("xini.model.overrideOutlook", ModelProviders::overrideOutlook);

    /**
     * Resolved immutable snapshot; reports merge-budget exhaustion.
     */
    @NotNull
    public static final QueryDef<LoadKey, XiniResolvedSnapshot> SNAPSHOT =
            QueryDef.of("xini.model.snapshot", ModelProviders::snapshot);

    /**
     * Unit marker whose accumulated diagnostics cover the complete model snapshot.
     */
    @NotNull
    public static final QueryDef<LoadKey, Boolean> MODEL_CHECK =
            QueryDef.of("xini.model.modelCheck", ModelProviders::modelCheck);

    /**
     * Prevents instantiation of the definition holder.
     */
    private XiniModelQueries() {
        throw new AssertionError("no instances");
    }
}
