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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.MapEntry.entry;

/**
 * Verifies host-manifest defaults, validation and deterministic model conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseHostTest {

    @Test
    @DisplayName("an empty host object is the neutral pinned host")
    void emptyObjectIsNone() {
        final CaseHost host = parse("{}");

        assertThat(host).isEqualTo(CaseHost.NONE);
        assertThat(host.platform()).isEqualTo(new CaseHost.Platform("Linux", "amd64", 25));
        assertThat(host.symbols()).isEmpty();
        assertThat(host.overridable()).isEmpty();
        assertThat(host.ceiling()).isEqualTo(ScriptCeiling.silent());
        assertThat(host.ceiling().fallback()).isEqualTo(ScriptMode.DENY);
        assertThat(host.grants()).isEqualTo(HostGrants.NONE);
    }

    @Test
    @DisplayName("host functions parse their name, parameters and result in the canonical script spelling")
    void parsesHostFunctions() {
        final CaseHost host = parse("""
                {"functions":[
                  {"name":"jitter","params":["int","List<string>"],"result":"long"},
                  {"name":"log_line","params":["string"],"result":"()"},
                  {"name":"lookup","params":["Map<string, int>"],"result":"Result<int, string>"},
                  {"name":"store","params":[],"result":"Result<(), string>"}]}
                """);

        assertThat(host.grants().functions().all()).containsExactly(
                HostSignature.of("jitter", FunctionResultType.of(XiniType.LONG),
                        XiniType.INT, XiniType.listOf(XiniType.STRING)),
                HostSignature.of("log_line", FunctionResultType.unit(), XiniType.STRING),
                HostSignature.of("lookup", FunctionResultType.resultOf(XiniType.INT, XiniType.STRING),
                        XiniType.mapOf(XiniType.INT)),
                HostSignature.of("store", FunctionResultType.unitResultOf(XiniType.STRING)));
        assertThat(host.grants().grantsClock()).isFalse();
    }

    @Test
    @DisplayName("host functions reject unknown members, unknown types, non-canonical spellings and duplicates")
    void rejectsMalformedHostFunctions() {
        assertHostInvalid("{\"functions\":{}}", "host member 'functions' must be an array");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[],\"result\":\"int\",\"x\":1}]}",
                "unknown host function member 'x'");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[]}]}", "is missing 'result'");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[\"integer\"],\"result\":\"int\"}]}",
                "unknown type 'integer'");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[\"list<int>\"],\"result\":\"int\"}]}",
                "unknown type 'list<int>'");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[\"i32\"],\"result\":\"int\"}]}",
                "not the canonical spelling");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[],\"result\":1}]}",
                "'result' must be a string");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[],\"result\":\"int\"},"
                + "{\"name\":\"f\",\"params\":[],\"result\":\"int\"}]}", "registered twice");
        assertHostInvalid("{\"functions\":[{\"name\":\"1f\",\"params\":[],\"result\":\"int\"}]}",
                "not a function name");
    }

    @Test
    @DisplayName("clock, random, variables and writes become the matching grants")
    void parsesCapabilities() {
        final CaseHost host = parse("""
                {"clock":true,"random":true,"variables":["HOME","PATH"],"writes":["a.b","c"]}
                """);

        assertThat(host.grants()).isEqualTo(HostGrants.NONE.withClock().withRandom()
                .withVariables(List.of("HOME", "PATH"))
                .withWritesBelow(List.of(XiniPath.parse("a.b"), XiniPath.parse("c"))));
        assertThat(host.grants().grantsWrite(XiniPath.parse("a.b.c"))).isTrue();
        assertThat(host.grants().grantsWrite(XiniPath.parse("a.x"))).isFalse();
        assertThat(parse("{\"writes\":true}").grants()).isEqualTo(HostGrants.NONE.withWrites());
        assertThat(parse("{\"writes\":false,\"clock\":false,\"random\":false,\"variables\":[]}").grants())
                .isEqualTo(HostGrants.NONE);
    }

    @Test
    @DisplayName("capability members reject values of the wrong type")
    void rejectsMalformedCapabilities() {
        assertHostInvalid("{\"clock\":\"yes\"}", "host member 'clock' must be a boolean");
        assertHostInvalid("{\"random\":1}", "host member 'random' must be a boolean");
        assertHostInvalid("{\"variables\":\"HOME\"}", "host member 'variables' must be an array of strings");
        assertHostInvalid("{\"variables\":[\"A\",\"A\"]}", "host member 'variables' repeats 'A'");
        assertHostInvalid("{\"variables\":[\"A=B\"]}", "host member 'variables'");
        assertHostInvalid("{\"writes\":\"a\"}", "host member 'writes' must be a boolean or an array");
        assertHostInvalid("{\"writes\":[1]}", "host member 'writes' must contain only path strings");
        assertHostInvalid("{\"writes\":[\"a..b\"]}", "host member 'writes' has an invalid path 'a..b'");
    }

    @Test
    @DisplayName("the neutral host pins every platform-dependent built-in")
    void defaultPlatformIsPinned() {
        final XiniSymbols symbols = CaseHost.NONE.toSymbols();

        assertThat(symbols.find("os.name")).isEqualTo(SymbolValue.ofString("Linux"));
        assertThat(symbols.find("os.arch")).isEqualTo(SymbolValue.ofString("amd64"));
        assertThat(symbols.find("os.family")).isEqualTo(SymbolValue.ofString("linux"));
        assertThat(symbols.find("java.version")).isEqualTo(SymbolValue.ofLong(25L));
    }

    @Test
    @DisplayName("the neutral host replaces inherited machine symbols with its pinned symbols")
    void neutralHostReplacesInheritedSymbols() {
        final XiniSymbols inherited = XiniSymbols.builder().platform("Windows 11", "arm64", 26).build();
        final XiniLoadOptions base = XiniLoadOptions.of(XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of("input.xini", new byte[0]),
                XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes()))))
                .withSymbols(inherited);

        final XiniLoadOptions options = CaseHost.NONE.apply(base);

        assertThat(options.symbols()).isEqualTo(CaseHost.NONE.toSymbols()).isNotEqualTo(inherited);
        assertThat(options.scriptCeiling()).isEqualTo(CaseHost.NONE.ceiling());
    }

    @Test
    @DisplayName("strings, booleans and the complete signed long range retain their types")
    void parsesEverySymbolValueType() {
        final CaseHost host = parse("""
                {"symbols":{"text":"true","yes":true,"no":false,
                 "low":-9223372036854775808,"high":9223372036854775807,"zero":0}}
                """);

        assertThat(host.symbols()).containsExactly(
                entry("high", SymbolValue.ofLong(Long.MAX_VALUE)),
                entry("low", SymbolValue.ofLong(Long.MIN_VALUE)),
                entry("no", SymbolValue.ofBool(false)),
                entry("text", SymbolValue.ofString("true")),
                entry("yes", SymbolValue.ofBool(true)),
                entry("zero", SymbolValue.ofLong(0L)));
    }

    @Test
    @DisplayName("unsupported symbol JSON values share one value-free diagnostic")
    void rejectsUnsupportedSymbolValues() {
        final List<String> unsupported = List.of(
                "9223372036854775808", "1.5", "null", "[]", "{}");

        for (final String value : unsupported) {
            assertThatThrownBy(() -> parse("{\"symbols\":{\"sample\":" + value + "}}"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("fixture: host symbol 'sample' must be a string, a boolean "
                            + "or an integer within long");
        }
    }

    @Test
    @DisplayName("host symbol names follow the language grammar while reserved namespaces remain available")
    void validatesSymbolNamesButAcceptsReservedNamespaces() {
        assertThat(parse("{\"symbols\":{\"os.name\":\"fixture\",\"xini.version\":9}}")
                .symbols()).containsKeys("os.name", "xini.version");

        for (final String invalid : List.of("1X", "true", "a-b", "a..b", ".a", "a.")) {
            assertThatThrownBy(() -> parse("{\"symbols\":{\"" + invalid + "\":true}}"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("fixture: ")
                    .hasMessageContaining("symbol name");
        }
    }

    @Test
    @DisplayName("an unknown host member reports the complete shared key set in lexical order")
    void rejectsUnknownHostMember() {
        assertThatThrownBy(() -> parse("{\"other\":true}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: unknown host member 'other' (known: calls, ceiling, clock, forcedLevel, "
                        + "functions, iniSectionSeparator, limits, markerRequired, overridable, platform, random, "
                        + "sequence, symbols, variables, writes)");
    }

    @Test
    @DisplayName("override grants are distinct valid symbol names")
    void validatesOverrideGrants() {
        final CaseHost host = parse("""
                {"symbols":{"MODE":true},"overridable":["z","os.name","a","MODE"]}
                """);
        assertThat(host.overridable()).containsExactly("MODE", "a", "os.name", "z");
        assertThat(host.toSymbols().isOverridable("MODE")).isTrue();

        assertThatThrownBy(() -> parse("{\"overridable\":[\"a\",\"a\"]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: host member 'overridable' repeats 'a'");
        assertThatThrownBy(() -> parse("{\"overridable\":[\"a-b\"]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid symbol name");
        assertThatThrownBy(() -> parse("{\"overridable\":[true]}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("contain only strings");
    }

    @Test
    @DisplayName("a platform object has exactly two strings and one positive int-sized feature")
    void validatesExactPlatformShape() {
        final CaseHost host = parse("""
                {"platform":{"os.name":"Windows 11","os.arch":"x86_64","java.version":26}}
                """);
        assertThat(host.platform()).isEqualTo(new CaseHost.Platform("Windows 11", "x86_64", 26));

        assertPlatformInvalid("{\"os.name\":\"Linux\",\"os.arch\":\"amd64\"}", "missing 'java.version'");
        assertPlatformInvalid("{\"os.name\":\"Linux\",\"os.arch\":\"amd64\","
                + "\"java.version\":25,\"extra\":true}", "unknown host platform member 'extra'");
        assertPlatformInvalid("{\"os.name\":1,\"os.arch\":\"amd64\",\"java.version\":25}",
                "'os.name' must be a string");
        assertPlatformInvalid("{\"os.name\":\"Linux\",\"os.arch\":\"amd64\",\"java.version\":0}",
                "integer from 1 through");
        assertPlatformInvalid("{\"os.name\":\"Linux\",\"os.arch\":\"amd64\",\"java.version\":\"25\"}",
                "integer from 1 through");
        assertPlatformInvalid("{\"os.name\":\"Linux\",\"os.arch\":\"amd64\","
                + "\"java.version\":2147483648}", "integer from 1 through");
    }

    @Test
    @DisplayName("script ceilings accept exactly the three lower-case mode keywords")
    void parsesCeilingKeywords() {
        assertThat(parse("{\"ceiling\":\"deny\"}").ceiling()).isEqualTo(ScriptCeiling.of(ScriptMode.DENY));
        assertThat(parse("{\"ceiling\":\"text\"}").ceiling()).isEqualTo(ScriptCeiling.of(ScriptMode.TEXT));
        assertThat(parse("{\"ceiling\":\"allow\"}").ceiling()).isEqualTo(ScriptCeiling.of(ScriptMode.ALLOW));

        assertThatThrownBy(() -> parse("{\"ceiling\":\"ALLOW\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: host member 'ceiling' must be 'deny', 'text' or 'allow', not 'ALLOW'");
        assertThatThrownBy(() -> parse("{\"ceiling\":1}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("fixture: host member 'ceiling'");
    }

    @Test
    @DisplayName("shared host load options retain their exact typed values")
    void parsesSharedLoadOptions() {
        final CaseHost host = parse("""
                {"markerRequired":true,"forcedLevel":"ini","iniSectionSeparator":".","ceiling":"text"}
                """);

        assertThat(host.markerRequired()).isTrue();
        assertThat(host.forcedLevel()).isEqualTo(XiniLevel.INI);
        assertThat(host.iniSectionSeparator()).isEqualTo('.');
        assertThat(host.ceiling()).isEqualTo(ScriptCeiling.of(ScriptMode.TEXT));
    }

    @Test
    @DisplayName("shared host load options reject malformed values")
    void rejectsMalformedSharedLoadOptions() {
        assertThatThrownBy(() -> parse("{\"markerRequired\":\"true\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: host member 'markerRequired' must be a boolean");
        assertThatThrownBy(() -> parse("{\"forcedLevel\":\"XINI\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: host member 'forcedLevel' must be 'ini' or 'xini', not 'XINI'");
        for (final String separator : List.of(" ", "ab", "\\t")) {
            assertThatThrownBy(() -> parse("{\"iniSectionSeparator\":\"" + separator + "\"}"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("fixture: host member 'iniSectionSeparator' must be one visible Unicode scalar value");
        }
    }

    @Test
    @DisplayName("symbol conversion pins built-ins, ordering, values and override grants")
    void convertsDeterministicallyToSymbols() {
        final CaseHost host = parse("""
                {"symbols":{"z":false,"a":"text","middle":7},
                 "overridable":["os.name","z"],
                 "platform":{"os.name":"Windows 11","os.arch":"arm64","java.version":26}}
                """);

        final XiniSymbols first = host.toSymbols();
        final XiniSymbols second = host.toSymbols();
        final XiniSymbols ordered = parse("{\"symbols\":{\"A\":1,\"B\":2}}").toSymbols();
        final XiniSymbols reversed = parse("{\"symbols\":{\"B\":2,\"A\":1}}").toSymbols();
        assertThat(first).isEqualTo(second);
        assertThat(ordered).isEqualTo(reversed);
        assertThat(first.names()).containsExactly(
                "a", "java.version", "middle", "os.arch", "os.family", "os.name",
                "xini.impl", "xini.minor", "xini.version", "z");
        assertThat(first.find("a")).isEqualTo(SymbolValue.ofString("text"));
        assertThat(first.find("middle")).isEqualTo(SymbolValue.ofLong(7L));
        assertThat(first.find("z")).isEqualTo(SymbolValue.ofBool(false));
        assertThat(first.find("os.family")).isEqualTo(SymbolValue.ofString("windows"));
        assertThat(first.find("java.version")).isEqualTo(SymbolValue.ofLong(26L));
        assertThat(first.isOverridable("z")).isTrue();
        assertThat(first.isOverridable("os.name")).isTrue();
    }

    @Test
    @DisplayName("limits, calls and sequence parse into the execution members")
    void parsesExecutionMembers() {
        final CaseHost host = parse("""
                {"limits":{"steps":100,"depth":8,"allocation":500,"length":64,"deadlineMillis":2000},
                 "calls":[{"function":"a.f","arguments":[3,"x",true,[1,2]]},{"function":"g","arguments":[]}],
                 "sequence":["read a.x",{"replace":{"input.xini":"input.2.xini"}},"read a.x"]}
                """);

        assertThat(host.limits()).isEqualTo(ScriptLimits.defaults().withMaxSteps(100L).withMaxCallDepth(8)
                .withMaxAllocationUnits(500L).withMaxLength(64).withDeadline(Duration.ofSeconds(2L)));
        assertThat(host.calls()).containsExactly(
                new HostCallSpec(XiniPath.parse("a.f"), List.of(XiniValue.of(3L), XiniValue.of("x"),
                        XiniValue.of(true), XiniValue.of(List.of(XiniValue.of(1L), XiniValue.of(2L))))),
                new HostCallSpec(XiniPath.parse("g"), List.of()));
        assertThat(host.calls()).extracting(HostCallSpec::text).containsExactly("a.f(3, \"x\", true, [1, 2])", "g()");
        assertThat(host.sequence()).containsExactly(new MemoStep.Read(XiniPath.parse("a.x")),
                new MemoStep.Next(Map.of("input.xini", "input.2.xini")), new MemoStep.Read(XiniPath.parse("a.x")));
        assertThat(parse("{\"limits\":{\"steps\":7}}").limits()).isEqualTo(ScriptLimits.defaults().withMaxSteps(7L));
    }

    @Test
    @DisplayName("syntax, load and report limits parse into the facade limits")
    void parsesFacadeLimits() {
        final CaseHost host = parse("""
                {"limits":{"conditionNesting":3,"conditionalNesting":4,"errors":5,"fileBytes":6,"files":7,
                 "headerSymbols":8,"includeDepth":9,"includeRequests":10,"keys":11,"loadSteps":12,"modeDepth":13,
                 "nesting":14,"parserFuel":150,"pathDepth":16,"repeatedErrors":17,"tokens":18,"totalBytes":19,
                 "steps":20}}
                """);

        assertThat(host.xiniLimits().syntax()).isEqualTo(SyntaxLimits.defaults().withMaxConditionNesting(3)
                .withMaxConditionalNesting(4).withMaxModeDepth(13).withMaxNesting(14).withMaxParserFuel(150)
                .withMaxPathDepth(16).withMaxRepeatedErrors(17).withMaxTokens(18));
        assertThat(host.xiniLimits().load()).isEqualTo(LoadLimits.defaults().withMaxFileBytes(6).withMaxFiles(7)
                .withMaxHeaderSymbols(8).withMaxIncludeDepth(9).withMaxIncludeRequests(10).withMaxKeys(11)
                .withMaxLoadSteps(12L).withMaxTotalBytes(19L));
        assertThat(host.xiniLimits().maxErrors()).isEqualTo(5);
        assertThat(host.xiniLimits().script()).isEqualTo(ScriptLimits.defaults().withMaxSteps(20L));
        assertThat(host.limits()).isEqualTo(ScriptLimits.defaults().withMaxSteps(20L));
        assertThat(CaseHost.NONE.xiniLimits()).isEqualTo(XiniLimits.defaults());
        assertThatThrownBy(() -> parse("{\"limits\":{\"time\":1}}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: unknown host limit member 'time' (known: allocation, conditionNesting, "
                        + "conditionalNesting, deadlineMillis, depth, errors, fileBytes, files, headerSymbols, "
                        + "includeDepth, includeRequests, keys, length, loadSteps, modeDepth, nesting, parserFuel, "
                        + "pathDepth, repeatedErrors, steps, tokens, totalBytes)");
        assertHostInvalid("{\"limits\":{\"parserFuel\":15}}", "host limit 'parserFuel' is out of range");
        assertHostInvalid("{\"limits\":{\"files\":4294967296}}", "host limit 'files' is out of range");
    }

    @Test
    @DisplayName("a host without execution members has the default limits, no calls, no sequence and no policy")
    void executionDefaults() {
        for (final CaseHost host : List.of(CaseHost.NONE, parse("{}"), parse("{\"ceiling\":\"allow\"}"))) {
            assertThat(host.xiniLimits()).isEqualTo(XiniLimits.defaults());
            assertThat(host.limits()).isEqualTo(ScriptLimits.defaults());
            assertThat(host.calls()).isEmpty();
            assertThat(host.sequence()).isEmpty();
            assertThat(host.policy()).isNull();
        }
    }

    @Test
    @DisplayName("execution members, impl and object variables reject values of the wrong type")
    void rejectsMalformedExecutionMembers() {
        assertHostInvalid("{\"limits\":1}", "host member 'limits' must be an object");
        assertHostInvalid("{\"limits\":{\"time\":1}}", "unknown host limit member 'time'");
        assertHostInvalid("{\"limits\":{\"steps\":\"many\"}}", "host limit 'steps' must be an integer");
        assertHostInvalid("{\"limits\":{\"steps\":0}}", "host limit 'steps'");
        assertHostInvalid("{\"limits\":{\"deadlineMillis\":-1}}", "host limit 'deadlineMillis'");
        assertHostInvalid("{\"calls\":{}}", "host member 'calls' must be an array of objects");
        assertHostInvalid("{\"calls\":[{\"function\":\"a.f\"}]}", "a host call is missing 'arguments'");
        assertHostInvalid("{\"calls\":[{\"function\":\"a.f\",\"arguments\":[],\"x\":1}]}",
                "unknown host call member 'x'");
        assertHostInvalid("{\"calls\":[{\"function\":\"a..f\",\"arguments\":[]}]}",
                "host call has an invalid function path 'a..f'");
        assertHostInvalid("{\"calls\":[{\"function\":\"f\",\"arguments\":[1.5]}]}",
                "host call argument must be an integer, a string, a boolean or an array");
        assertHostInvalid("{\"calls\":[{\"function\":\"f\",\"arguments\":[[1,\"x\"]]}]}", "host call argument");
        assertHostInvalid("{\"sequence\":\"read a\"}", "host member 'sequence' must be an array");
        assertHostInvalid("{\"sequence\":[\"write a\"]}", "host sequence step 'write a' must be 'read <path>'");
        assertHostInvalid("{\"sequence\":[\"read a..b\"]}", "host sequence step 'read a..b' must be 'read <path>'");
        assertHostInvalid("{\"sequence\":[{\"replace\":[]}]}", "host sequence 'replace' must be an object");
        assertHostInvalid("{\"sequence\":[{\"replace\":{}}]}", "host sequence 'replace' must not be empty");
        assertHostInvalid("{\"sequence\":[{\"swap\":{}}]}", "host sequence step must be a string or a replace");
        assertHostInvalid("{\"variables\":{\"A\":1}}", "host member 'variables' must be an array of strings or an "
                + "object of strings");
        assertHostInvalid("{\"variables\":{\"A=B\":\"x\"}}", "host member 'variables' has an invalid name 'A=B'");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[],\"result\":\"int\",\"impl\":\"jump\"}]}",
                "unknown host function impl 'jump' (known: block, count, echo, err, fail)");
        assertHostInvalid("{\"functions\":[{\"name\":\"f\",\"params\":[],\"result\":\"int\",\"impl\":1}]}",
                "host function member 'impl' must be a string");
    }

    @Test
    @DisplayName("object variables are granted by name and impl does not change the signature")
    void parsesVariablesObjectAndImpl() {
        final CaseHost host = parse("""
                {"variables":{"NAME":"value","HOME":"/h"},
                 "functions":[{"name":"f","params":["int"],"result":"int","impl":"echo"}]}
                """);

        assertThat(host.grants()).isEqualTo(HostGrants.NONE.withVariables(List.of("HOME", "NAME"))
                .withFunctions(parse("{\"functions\":[{\"name\":\"f\",\"params\":[\"int\"],\"result\":\"int\"}]}")
                        .grants().functions()));
    }

    @Test
    @DisplayName("the policy runs the impl catalog, the pinned clock and the given variable values")
    void policyRunsTheCatalog() {
        final CaseHost host = parse("""
                {"ceiling":"allow","clock":true,"variables":{"NAME":"value"},"functions":[
                  {"name":"echo","params":["int"],"result":"int","impl":"echo"},
                  {"name":"count","params":[],"result":"int","impl":"count"},
                  {"name":"fail","params":["string"],"result":"int","impl":"fail"},
                  {"name":"err","params":["string"],"result":"Result<int, string>","impl":"err"},
                  {"name":"plain","params":[],"result":"int"}]}
                """);
        final String file = """
                #xini 1
                #scripts allow
                script {
                  extern clock; extern env("NAME");
                  extern fn echo(x: int) -> int; extern fn count() -> int; extern fn fail(x: string) -> int;
                  extern fn err(x: string) -> Result<int, string>; extern fn plain() -> int;
                }
                [a]
                c: int = ${ host::count() * 10 + host::count() }
                e: int = ${ host::echo(4) }
                f: int = ${ host::fail("why") }
                m: long = ${ clock::unix_millis() }
                p: int = ${ host::plain() }
                r: string = ${ match host::err("no") { Ok(v) => "Ok \\{v}", Err(e) => "Err \\{e}" } }
                v: string = ${ match env::get("NAME") { Some(t) => t, None => "absent" } }
                """;

        assertThat(host.policy()).isNotNull();
        try (ScriptRun run = ScriptRun.of(Map.of(ScriptLoad.CORPUS_FILE, file.getBytes(StandardCharsets.UTF_8)),
                ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, host, ExecutionTier.CLOSURE)) {
            assertThat(ExecutionSnapshots.results(run)).isEqualTo("""
                    a.c = int 12
                    a.e = int 4
                    a.f ! XINI3018 [a.f]
                    a.m = long 1767225600000
                    a.p ! XINI3018 [a.p]
                    a.r = string Err no
                    a.v = string value
                    """);
        }
    }

    /**
     * Parses one host object under the stable fixture case name.
     *
     * @param json complete host-object JSON
     * @return parsed host settings
     */
    @NotNull
    private static CaseHost parse(@NotNull final String json) {
        return CaseHost.parse(Json.parse(json), "fixture");
    }

    /**
     * Asserts that one complete host object is rejected with a stable detail.
     *
     * @param json complete host-object JSON
     * @param detail expected diagnostic fragment
     */
    private static void assertHostInvalid(@NotNull final String json, @NotNull final String detail) {
        assertThatThrownBy(() -> parse(json))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("fixture: ")
                .hasMessageContaining(detail);
    }

    /**
     * Asserts that one complete platform-object fragment is rejected with a stable detail.
     *
     * @param platform complete platform-object JSON
     * @param detail expected diagnostic fragment
     */
    private static void assertPlatformInvalid(@NotNull final String platform, @NotNull final String detail) {
        assertThatThrownBy(() -> parse("{\"platform\":" + platform + "}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("fixture: ")
                .hasMessageContaining(detail);
    }
}
