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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.internal.audit.AuditBuilder;
import de.splatgames.aether.xini.script.internal.graph.DependencyGraph;
import de.splatgames.aether.xini.script.internal.item.CaretChecks;
import de.splatgames.aether.xini.script.internal.item.ItemChecks;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyChoices;
import de.splatgames.aether.xini.script.internal.key.KeyFactsBuilder;
import de.splatgames.aether.xini.script.internal.key.ScriptFormsBuilder;
import de.splatgames.aether.xini.script.internal.ScriptProviders;
import de.splatgames.aether.xini.script.internal.effect.SecretChecker;
import de.splatgames.aether.xini.script.internal.item.UseSites;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.type.ExternBindings;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

import java.util.List;

/**
 * Defines the incremental queries that discover script declarations, names, and types, and that check the
 * scripts in sections.
 *
 * <p>The definitions are immutable identities and may be shared by evaluators. A file is analysed only when it is XINI,
 * uses a supported version, explicitly requests {@code allow}, and the host grants {@code allow}. Malformed script
 * input
 * returns bounded results with accumulated diagnostics.
 *
 * <h2>Looking up a type name</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptScopesLookup :
 * final ScriptScopes scopes = evaluator.get(XiniScriptQueries.SCOPES, load);
 * final ScriptScopes.Lookup lookup = scopes.resolve(file, "Env", XiniNamespace.TYPE);
 * return lookup.resolution();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Definitions are immutable and thread-safe. Evaluator lifecycle and concurrency follow the selected query engine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniScriptQueries {
    /**
     * Structured script tree for one eligible file.
     *
     * <p>The query depends on the model document, header, effective script mode, and active-item index. When the loaded
     * tree has an opaque script body it reparses the same source unit structurally and forwards only newly introduced
     * diagnostics.
     */
    @NotNull
    public static final QueryDef<FileKey, ScriptSyntax> SCRIPT_SYNTAX =
            QueryDef.of("xini.script.scriptSyntax", ScriptProviders::scriptSyntax);

    /**
     * Active top-level script items for one file.
     *
     * <p>The query depends on {@link #SCRIPT_SYNTAX} and model header, condition, symbol and quantity-type facts: a
     * type item that takes the name of a unit declaration of the file is rejected. Rejected declarations remain
     * represented with {@code isAccepted=false}; diagnostics use XINI's code space.
     */
    @NotNull
    public static final QueryDef<FileKey, ScriptItems> SCRIPT_ITEMS =
            QueryDef.of("xini.script.scriptItems", ScriptProviders::scriptItems);

    /**
     * Lowered declaration types and signatures for one load.
     *
     * <p>The query depends on the model source graph and quantity types, {@link #SCRIPT_ITEMS}, and {@link #SCOPES}.
     * Unknown and malformed types lower to poison values while diagnostics accumulate.
     */
    @NotNull
    public static final QueryDef<LoadKey, TypeTable> TYPE_TABLE =
            QueryDef.of("xini.script.typeTable", ScriptProviders::typeTable);

    /**
     * The one place where a file takes another {@code use} line, empty for a file that runs no script or has a mistake
     * in its header.
     *
     * <p>Only a report about a name that an import would bring asks for it, so a file without one never computes it.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final QueryDef<FileKey, List<UseSite>> USE_SITE =
            QueryDef.of("xini.script.useSite", UseSites::find);

    /**
     * Immutable file, import, and module name-resolution data for one load.
     *
     * <p>The query depends on the model source graph, module table, and active symbols plus {@link #SCRIPT_ITEMS} for
     * every document. The retained framework scopes are frozen before publication.
     */
    @NotNull
    public static final QueryDef<LoadKey, ScriptScopes> SCOPES =
            QueryDef.of("xini.script.scopes", ScriptProviders::scopes);

    /**
     * Keys and sections that one script in a section refers to.
     *
     * <p>The query reports a path that no visible file defines. It depends on the paths of a load, on the text of the
     * script, and on {@link #SCOPES}, never on a value. The result is empty for a definition
     * without a script that runs.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, ReadSet> KEY_READS =
            QueryDef.of("xini.script.keyReads", KeyChecks::reads);

    /**
     * What is known about the definition of one key in one file: its form, its type, and whether it is secret.
     *
     * <p>The query reads the value of the key, but the result contains none. A script that reads the key depends on the
     * facts only, so a changed value that keeps its type checks no script again. A computed value without a declared
     * type has the type of its script, which is the same whichever key is asked for first. An unknown definition, a
     * value that needs itself, and a value at the end of more than 256 values without a type have the error type.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, KeyFacts> KEY_FACTS =
            QueryDef.of("xini.script.keyFacts", KeyFactsBuilder::facts);

    /**
     * Facts of the definition that supplies the value of one key in the whole load.
     *
     * <p>The query selects the winning file and returns its {@link #KEY_FACTS}.
     */
    @NotNull
    public static final QueryDef<KeyRef, KeyFacts> KEY_TYPE =
            QueryDef.of("xini.script.keyType", KeyFactsBuilder::winner);

    /**
     * Typed script of one computed value, one function or one check in a section.
     *
     * <p>The query reports the type errors of the script. It depends on {@link #KEY_READS} and on the facts of
     * every key that the script reads. The locals of a function start with its parameters. A definition without a
     * script that runs has a body of one error node.
     */
    @NotNull
    public static final QueryDef<KeyDefinition, CheckedScript> CHECKED_KEY =
            QueryDef.<KeyDefinition, CheckedScript>builder("xini.script.checkedKey", KeyChecks::check)
                    .noBackdate()
                    .build();

    /**
     * Checked body of one accepted {@code fn} item.
     *
     * <p>The query depends on {@link #SCRIPT_ITEMS}, {@link #SCRIPT_SYNTAX}, {@link #SCOPES}, and {@link #TYPE_TABLE}
     * of the declaring file and load. Type errors accumulate as diagnostics and leave error nodes in the tree; a tree
     * without errors can be executed. Where two functions share one name, the accepted declaration is checked.
     *
     * <p>Reading a key that names no accepted {@code fn} is a defect of the caller: the query fails with an
     * {@link IllegalArgumentException}, which an evaluator reports as the cause of its
     * {@link de.splatgames.aether.nodes.pipeline.query.QueryFailedException}. That includes every item of a file whose
     * script is not analysed.
     */
    @NotNull
    public static final QueryDef<ItemRef, HirFunction> FUNCTION_BODY =
            QueryDef.of("xini.script.functionBody", ItemChecks::function);

    /**
     * Checked body of one accepted method or associated function of a struct or an enum.
     *
     * <p>The key names the type as its {@link ItemRef#owner()}. The receiver of a method is its first parameter. Apart
     * from that the query behaves like {@link #FUNCTION_BODY}, and it fails in the same way for a key without a method.
     */
    @NotNull
    public static final QueryDef<ItemRef, HirMethod> METHOD_BODY =
            QueryDef.of("xini.script.methodBody", ItemChecks::method);

    /**
     * Checked value of one accepted {@code const} item.
     *
     * <p>The query behaves like {@link #FUNCTION_BODY}, and it fails in the same way for a key without a constant.
     */
    @NotNull
    public static final QueryDef<ItemRef, CheckedBody> CONSTANT_BODY =
            QueryDef.of("xini.script.constantBody", ItemChecks::constant);

    /**
     * Keys and sections that one function, method or constant of a {@code script} block refers to.
     *
     * <p>The query behaves like {@link #KEY_READS} for a body that belongs to no section. A constant has no paths; each
     * one is reported. The query fails like {@link #FUNCTION_BODY} for a key without an item.
     */
    @NotNull
    public static final QueryDef<ItemRef, ReadSet> ITEM_READS =
            QueryDef.of("xini.script.itemReads", ItemChecks::reads);

    /**
     * What the type checker knows at a caret: the type before the dot, the expected type, the locals and the call.
     *
     * <p>The one body around the caret is completed where the expression is unfinished and checked again. The query
     * runs no script and reports nothing. It answers {@link CaretTypes#NONE} outside a body, for a file whose script is
     * not analysed and for a declaration that is not the accepted one of its name. Like every query, it keeps the
     * answer for each asked offset as long as its evaluator lives.
     *
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    public static final QueryDef<CaretKey, CaretTypes> CARET_TYPES =
            QueryDef.<CaretKey, CaretTypes>builder("xini.script.caretTypes", CaretChecks::types).noBackdate().build();

    /**
     * What a script can write behind a section: the keys and sections that a path resolves to there, without those
     * whose use would be an error. The query reports nothing.
     *
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Internal
    public static final QueryDef<KeyPlace, @Unmodifiable List<KeyChoice>> KEY_CHOICES =
            QueryDef.of("xini.script.keyChoices", KeyChoices::list);

    /**
     * What each computed value of a load needs, directly and through functions.
     *
     * <p>The query checks every script of the load. It reports each group of values and constants that need each other
     * once, at its first member in file order.
     */
    @NotNull
    public static final QueryDef<LoadKey, KeyDependencies> KEY_DEPENDENCIES =
            QueryDef.of("xini.script.keyDependencies", DependencyGraph::build);

    /**
     * The computed values, functions and checks of every file of a load, with their source and static readers.
     *
     * <p>The query reads the key table and the script mode of each file. Only files that run scripts are analysed for
     * readers, so a load whose files deny or only keep scripts checks no script body.
     */
    @NotNull
    public static final QueryDef<LoadKey, ScriptForms> SCRIPT_FORMS =
            QueryDef.of("xini.script.scriptForms", ScriptFormsBuilder::build);

    /**
     * What the host application grants to the scripts of one load.
     *
     * <p>The input is optional. A load without it has {@link HostGrants#NONE}: every host function and every capability
     * that a file declares is refused.
     */
    @NotNull
    public static final InputDef<LoadKey, HostGrants> HOST_GRANTS = InputDef.of("xini.script.hostGrants");

    /**
     * Host functions and capabilities that one file declares.
     *
     * <p>The query depends on {@link #SCRIPT_SYNTAX}, {@link #SCRIPT_ITEMS} and the active-item index, never on the
     * grants of the host. A file whose script is not analysed has {@link ExternDeclarations#EMPTY}.
     */
    @NotNull
    public static final QueryDef<FileKey, ExternDeclarations> EXTERN_DECLARATIONS =
            QueryDef.of("xini.script.externDeclarations", ScriptProviders::externDeclarations);

    /**
     * Host functions and capabilities that the files of one load declare and the host grants.
     *
     * <p>The query depends on {@link #EXTERN_DECLARATIONS}, {@link #TYPE_TABLE}, {@link #SCOPES} and the quantity types
     * of every analysed file, and it is one of the two readers of {@link #HOST_GRANTS}; the other one is the check of
     * the write grants that {@link #SCRIPT_CHECK} demands. A declaration without an equal grant
     * is an error at its own place, unless the declaration is in error already.
     */
    @NotNull
    public static final QueryDef<LoadKey, ExternBindings> EXTERN_BINDINGS =
            QueryDef.of("xini.script.externBindings", ScriptProviders::externBindings);

    /**
     * What the files of one load can do, without running any of it.
     *
     * <p>The report lists the files with their script modes and content hashes, the include requests, the symbols that
     * the files read and the paths of their secret keys. Producing it evaluates nothing, whatever the files request and
     * the host grants, and it raises no diagnostic of its own: the diagnostics of the load accumulate on this query
     * because it demands {@link de.splatgames.aether.xini.model.query.XiniModelQueries#MODEL_CHECK}. A load whose root
     * cannot be read gives a report without files that is not complete.
     *
     * @see XiniAuditReport
     */
    @NotNull
    public static final QueryDef<LoadKey, XiniAuditReport> AUDIT =
            QueryDef.of("xini.script.audit", AuditBuilder::audit);

    /**
     * What every script of a load may do, through all of its calls, and which scripts say {@code secret} themselves.
     *
     * <p>The query reports {@code XINI2506} for a computed value or section function that reads a {@code secret} key,
     * itself or through functions and methods of {@code script} blocks, and that its own file does not mark
     * {@code secret}; and {@code XINI2607} for a function at a {@code secret} path that writes a key that is not
     * {@code secret}, itself or through a {@code mut fn} that is not {@code secret}. It reads the direct facts of each
     * body, which do not change when a value elsewhere does, so it does not run again then.
     */
    @NotNull
    public static final QueryDef<LoadKey, ScriptEffects> SCRIPT_EFFECTS =
            QueryDef.of("xini.script.scriptEffects", SecretChecker::effects);

    /**
     * Checks every script of a load; the result is always {@code true}.
     *
     * <p>The query demands {@link #EXTERN_BINDINGS}, {@link #KEY_DEPENDENCIES}, {@link #SCRIPT_EFFECTS}, which checks
     * every body of the files that run scripts (section scripts, also a definition that a later file overrides, and
     * the items of {@code script} blocks) in slices, and the check of the write grants, which warns with
     * {@code XINI2610}. A loader reads all
     * script diagnostics from it with {@code QueryEvaluator.accumulated}. A file that runs no script contributes none.
     */
    @NotNull
    public static final QueryDef<LoadKey, Boolean> SCRIPT_CHECK =
            QueryDef.of("xini.script.scriptCheck", ScriptProviders::scriptCheck);

    /**
     * Prevents construction of the query-definition container.
     */
    private XiniScriptQueries() {
        throw new AssertionError("no instances");
    }
}
