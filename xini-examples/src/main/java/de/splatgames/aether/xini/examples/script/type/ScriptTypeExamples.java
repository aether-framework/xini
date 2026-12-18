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

package de.splatgames.aether.xini.examples.script.type;

import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
import de.splatgames.aether.xini.script.type.TypeMembers;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeVerdict;
import de.splatgames.aether.xini.script.type.XiniTypeStructure;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies compiled regions used by script type API documentation.
 *
 * <p>The class holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptTypeExamples {

    /**
     * Prevents instantiation of the example namespace.
     */
    private ScriptTypeExamples() {
    }

    /**
     * Shows aliases and composed checker type names.
     * @return alias result and three canonical names
     */
    @NotNull
    public static List<Object> checkTypeBasics() {
        // @formatter:off
        // @start region="checkTypeBasics"
        final boolean alias = CheckType.builtIn("i32").equals(CheckType.INT);
        final String list = CheckType.listOf(CheckType.INT).name();
        final String optional = CheckType.optionalOf(CheckType.INT).name();
        final String function = CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING).name();
        return List.of(alias, list, optional, function);
        // @end
        // @formatter:on
    }

    /**
     * Shows unification of generic built-in shapes and poison.
     * @return resolved map name and poison-unification result
     */
    @NotNull
    public static List<Object> unifyBuiltInGenerics() {
        // @formatter:off
        // @start region="unifyBuiltInGenerics"
        final UnificationTable<CheckType> table = UnificationTable.create();
        final CheckType key = CheckType.variable(table.newVar(0));
        final CheckType value = CheckType.variable(table.newVar(0));
        final CheckType inferred = CheckType.mapOf(key, CheckType.listOf(value));
        final CheckType actual = CheckType.mapOf(CheckType.STRING, CheckType.listOf(CheckType.INT));
        final Unifier<CheckType> unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
        unifier.unify(inferred, actual);
        final String resolved = unifier.resolve(inferred).name();
        final boolean poisonUnifies = unifier.unify(CheckType.ERROR, CheckType.INT) instanceof UnifyResult.Unified;
        return List.of(resolved, poisonUnifies);
        // @end
        // @formatter:on
    }

    /**
     * Shows precise host-boundary rejection phrases.
     * @return phrases for tuple and inner-optional failures
     */
    @NotNull
    public static List<String> typeRulesBoundary() {
        // @formatter:off
        // @start region="typeRulesBoundary"
        final TypeVerdict tuple = TypeRules.hostResult(
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)), TypeMembers.OPAQUE);
        final TypeVerdict optionalElement = TypeRules.hostResult(
                CheckType.listOf(CheckType.optionalOf(CheckType.INT)), TypeMembers.OPAQUE);
        return List.of(tuple.phrase(), optionalElement.phrase());
        // @end
        // @formatter:on
    }

    /**
     * Shows how a built-in method is found and typed.
     * @return its id, its written form and its result type
     */
    @NotNull
    public static List<String> builtinSignatureLookup() {
        // @formatter:off
        // @start region="builtinSignatureLookup"
        final BuiltinSignatures builtins = BuiltinSignatures.standard();
        final CheckType names = CheckType.listOf(CheckType.STRING);
        final BuiltinSignature first = builtins.member(names, "first");
        final CheckType result = first.result().instantiate(first.receiver().bind(names));
        return List.of(first.id(), first.text(), result.name());
        // @end
        // @formatter:on
    }

    /**
     * Shows every boundary result factory.
     * @return four canonical result names
     */
    @NotNull
    public static List<String> functionResultTypes() {
        // @formatter:off
        // @start region="functionResultTypes"
        final FunctionResultType value = FunctionResultType.of(XiniType.LONG);
        final FunctionResultType unit = FunctionResultType.unit();
        final FunctionResultType result = FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING);
        final FunctionResultType unitResult = FunctionResultType.unitResultOf(XiniType.STRING);
        return List.of(value.name(), unit.name(), result.name(), unitResult.name());
        // @end
        // @formatter:on
    }

    /**
     * Shows registration and lookup of host signatures.
     * @return two renderings and one found name
     */
    @NotNull
    public static List<String> hostSignatureBasics() {
        // @formatter:off
        // @start region="hostSignatureBasics"
        final HostSignature jitter = HostSignature.of("jitter_ms",
                FunctionResultType.of(XiniType.LONG), XiniType.LONG);
        final HostSignature log = HostSignature.of("log_line", FunctionResultType.unit(), XiniType.STRING);
        final HostSignatures all = HostSignatures.of(List.of(jitter, log));
        return List.of(jitter.toString(), log.toString(), all.find("jitter_ms").name());
        // @end
        // @formatter:on
    }

    /**
     * Shows explanation lookup through the shared code space.
     * @return whether the resource starts with its identifier
     */
    public static boolean explainScriptCode() {
        // @formatter:off
        // @start region="explainScriptCode"
        final String explanation = XiniCodeSpace.SPACE.explanation(XiniScriptCodes.TYPE_NOT_HOST_PASSABLE);
        return explanation.startsWith("# XINI2615");
        // @end
        // @formatter:on
    }
}
