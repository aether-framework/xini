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

import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies every manifest member, default and validation boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CaseManifestTest {

    @Test
    @DisplayName("the minimal INI manifest receives stable defaults")
    void parsesTheMinimalManifest() {
        final CaseManifest manifest = CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"]}", "case");
        assertThat(manifest.level()).isEqualTo(XiniLevel.INI);
        assertThat(manifest.profile()).isEqualTo(XiniProfile.INI_1);
        assertThat(manifest.expectErrors()).isFalse();
        assertThat(manifest.root()).isEqualTo("input.ini");
        assertThat(manifest.snapshots()).containsExactly("tree");
        assertThat(manifest.host()).isSameAs(CaseHost.NONE);

        final CaseManifest xini = CaseManifest.parse(
                "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"]}", "case");
        assertThat(xini.root()).isEqualTo("input.xini");
    }

    @Test
    @DisplayName("the trigger members are listed in the order a diagnostics case tries them")
    void listsTheTriggers() {
        final String head = "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"rendered\"]";
        assertThat(CaseManifest.parse(head + "}", "case").triggers()).isEmpty();
        assertThat(CaseManifest.parse(head + ",\"access\":[{\"get\":\"int\",\"path\":\"k\"}],"
                + "\"edits\":[{\"remove\":\"k\"}],\"cli\":[\"check\",\"input.xini\"]}", "case").triggers())
                .containsExactly("cli", "edits", "access");
    }

    @Test
    @DisplayName("every manifest member is parsed and snapshot order is retained")
    void parsesEveryMember() {
        final CaseManifest manifest = CaseManifest.parse("""
                {"level":"ini","profile":"configparser","expect":"error","root":"main.ini",
                 "snapshots":["tree","model"],"host":{"symbols":{"feature":true},
                 "overridable":["feature"],"platform":{"os.name":"Windows 11","os.arch":"amd64",
                 "java.version":25},"ceiling":"allow"}}
                """, "case");

        assertThat(manifest.level()).isEqualTo(XiniLevel.INI);
        assertThat(manifest.profile()).isEqualTo(XiniProfile.CONFIGPARSER);
        assertThat(manifest.expectErrors()).isTrue();
        assertThat(manifest.root()).isEqualTo("main.ini");
        assertThat(manifest.snapshots()).containsExactly("tree", "model");
        assertThat(manifest.host().symbols()).containsKey("feature");
        assertThat(manifest.host().overridable()).containsExactly("feature");
        assertThat(manifest.host().platform())
                .isEqualTo(new CaseHost.Platform("Windows 11", "amd64", 25));
        assertThat(manifest.host().ceiling()).isEqualTo(ScriptCeiling.of(ScriptMode.ALLOW));
    }

    @Test
    @DisplayName("every host member is parsed through its own accessor")
    void parsesEveryHostMember() {
        final CaseManifest manifest = CaseManifest.parse("""
                {"level":"xini","expect":"ok","snapshots":["tree"],"host":{
                  "ceiling":"text","markerRequired":true,"forcedLevel":"ini","iniSectionSeparator":"😀"
                }}
                """, "case");

        assertThat(manifest.host().ceiling().fallback()).isEqualTo(ScriptMode.TEXT);
        assertThat(manifest.host().markerRequired()).isTrue();
        assertThat(manifest.host().forcedLevel()).isEqualTo(XiniLevel.INI);
        assertThat(manifest.host().iniSectionSeparator()).isEqualTo(0x1F600);
    }

    @Test
    @DisplayName("the five-argument constructor uses the shared empty host")
    void fiveArgumentConstructorUsesNoHost() {
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.XINI, XiniProfile.INI_1, false, "input.xini", List.of("tree"));

        assertThat(manifest.host()).isSameAs(CaseHost.NONE);
        assertThat(manifest.host().ceiling().fallback()).isEqualTo(ScriptMode.DENY);
        assertThat(manifest.host().markerRequired()).isFalse();
        assertThat(manifest.host().forcedLevel()).isNull();
        assertThat(manifest.host().iniSectionSeparator())
                .isEqualTo(XiniLoadOptions.NO_INI_SECTION_SEPARATOR);
    }

    @Test
    @DisplayName("a manifest without edits has an empty edit list")
    void editsDefaultToEmpty() {
        assertThat(CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"saved\"]}", "case").edits()).isEmpty();
    }

    @Test
    @DisplayName("every edit form is parsed in manifest order")
    void parsesEveryEditForm() {
        final CaseManifest manifest = CaseManifest.parse("""
                {"level":"xini","expect":"ok","snapshots":["saved"],"edits":[
                  {"set":"app.name","string":"x y"},
                  {"set":"app.port","int":-8080},
                  {"set":"app.on","bool":true},
                  {"set":"game.tick","quantity":{"type":"Ticks","count":80}},
                  {"segments":["s.t","k k"],"string":""},
                  {"remove":"app.old"}
                ]}
                """, "case");

        assertThat(manifest.edits()).containsExactly(
                new CaseManifest.Edit(false, "app.name", List.of(), "x y"),
                new CaseManifest.Edit(false, "app.port", List.of(), -8080L),
                new CaseManifest.Edit(false, "app.on", List.of(), true),
                new CaseManifest.Edit(false, "game.tick", List.of(), new CaseManifest.Quantity("Ticks", 80L)),
                new CaseManifest.Edit(false, null, List.of("s.t", "k k"), ""),
                new CaseManifest.Edit(true, "app.old", List.of(), null));
    }

    @Test
    @DisplayName("an int32 edit is a Java Integer, an int edit a Long, and a 33-bit int32 is rejected")
    void int32EditIsAnInteger() {
        assertThat(CaseManifest.parse(manifestWithEditsJson("[{\"set\":\"a\",\"int32\":2},{\"set\":\"b\",\"int\":2}]"),
                "case").edits()).containsExactly(
                new CaseManifest.Edit(false, "a", List.of(), 2),
                new CaseManifest.Edit(false, "b", List.of(), 2L));
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"int32\":2147483648}]"),
                "member 'int32' must be an integer of 32 bits");
    }

    @Test
    @DisplayName("a decimal edit is a BigDecimal with its scale, and a text that is no number is rejected")
    void decimalEditIsABigDecimal() {
        assertThat(CaseManifest.parse(manifestWithEditsJson("[{\"set\":\"a\",\"decimal\":\"1.50\"}]"),
                "case").edits()).containsExactly(new CaseManifest.Edit(false, "a", List.of(), new BigDecimal("1.50")));
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"decimal\":\"x\"}]"),
                "member 'decimal' must be the text of a decimal number");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"decimal\":1.5}]"), "member 'decimal'");
    }

    @Test
    @DisplayName("sixty-four edits are accepted")
    void acceptsSixtyFourEdits() {
        assertThat(CaseManifest.parse(manifestWithEdits(64), "case").edits()).hasSize(64);
    }

    @Test
    @DisplayName("sixty-five edits are rejected with the case name")
    void rejectsSixtyFiveEdits() {
        assertInvalid(manifestWithEdits(65), "manifest member 'edits' has 65 edits, more than 64");
    }

    @Test
    @DisplayName("edits that are not an array are rejected with the case name")
    void rejectsNonArrayEdits() {
        assertInvalid(manifestWithEditsJson("{\"set\":\"a\",\"string\":\"x\"}"),
                "manifest member 'edits' must be an array of objects");
    }

    @Test
    @DisplayName("an edit that is not an object is rejected with the case name")
    void rejectsNonObjectEdit() {
        assertInvalid(manifestWithEditsJson("[\"a\"]"), "manifest member 'edits' must be an array of objects");
    }

    @Test
    @DisplayName("an unknown edit member is rejected with the case name and the edit index")
    void rejectsUnknownEditMember() {
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"string\":\"x\",\"other\":1}]"),
                "edit 0 has unknown member 'other' (known: bool, decimal, int, int32, quantity, remove, segments, set, "
                        + "string)");
    }

    @Test
    @DisplayName("set together with segments is rejected with the case name")
    void rejectsSetWithSegments() {
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"segments\":[\"a\"],\"string\":\"x\"}]"),
                "edit 0 must name its key by exactly one of 'set', 'segments' and 'remove'");
    }

    @Test
    @DisplayName("remove together with set is rejected with the case name")
    void rejectsRemoveWithSet() {
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"remove\":\"a\"}]"),
                "edit 0 must name its key by exactly one of 'set', 'segments' and 'remove'");
    }

    @Test
    @DisplayName("an edit without a key is rejected with the case name")
    void rejectsEditWithoutKey() {
        assertInvalid(manifestWithEditsJson("[{\"string\":\"x\"}]"),
                "edit 0 must name its key by exactly one of 'set', 'segments' and 'remove'");
    }

    @Test
    @DisplayName("a set without a value or with two values is rejected with the case name")
    void rejectsSetWithoutExactlyOneValue() {
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\"}]"),
                "edit 0 must give exactly one value of 'string', 'int', 'int32', 'decimal', 'bool' and 'quantity'");
        assertInvalid(manifestWithEditsJson("[{\"segments\":[\"a\"],\"string\":\"x\",\"int\":1}]"),
                "edit 0 must give exactly one value of 'string', 'int', 'int32', 'decimal', 'bool' and 'quantity'");
    }

    @Test
    @DisplayName("a remove with a value is rejected with the case name")
    void rejectsRemoveWithValue() {
        assertInvalid(manifestWithEditsJson("[{\"remove\":\"a\"},{\"remove\":\"b\",\"int\":1}]"),
                "edit 1 'remove' takes no value");
        assertInvalid(manifestWithEditsJson("[{\"remove\":\"a\",\"bool\":false}]"),
                "edit 0 'remove' takes no value");
    }

    @Test
    @DisplayName("a value of the wrong JSON type is rejected with the case name")
    void rejectsMistypedEditValues() {
        assertInvalid(manifestWithEditsJson("[{\"set\":1,\"string\":\"x\"}]"),
                "edit 0 member 'set' must be a string");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"string\":1}]"),
                "edit 0 member 'string' must be a string");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"int\":1.5}]"),
                "edit 0 member 'int' must be an integer of 64 bits");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"int\":9223372036854775808}]"),
                "edit 0 member 'int' must be an integer of 64 bits");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"bool\":\"true\"}]"),
                "edit 0 member 'bool' must be a boolean");
        assertInvalid(manifestWithEditsJson("[{\"segments\":[],\"string\":\"x\"}]"),
                "edit 0 member 'segments' must be a non-empty array of strings");
        assertInvalid(manifestWithEditsJson("[{\"segments\":[1],\"string\":\"x\"}]"),
                "edit 0 member 'segments' must be a non-empty array of strings");
    }

    @Test
    @DisplayName("a quantity edit needs exactly a string type and an integer count")
    void rejectsMalformedQuantity() {
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"quantity\":80}]"),
                "edit 0 member 'quantity' must be an object with 'type' and 'count'");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"quantity\":{\"type\":\"Ticks\"}}]"),
                "edit 0 member 'quantity' must be an object with 'type' and 'count'");
        assertInvalid(manifestWithEditsJson(
                        "[{\"set\":\"a\",\"quantity\":{\"type\":\"Ticks\",\"count\":1,\"unit\":\"t\"}}]"),
                "edit 0 member 'quantity' must be an object with 'type' and 'count'");
        assertInvalid(manifestWithEditsJson("[{\"set\":\"a\",\"quantity\":{\"type\":1,\"count\":1}}]"),
                "edit 0 member 'quantity' must be an object with 'type' and 'count'");
        assertInvalid(manifestWithEditsJson(
                        "[{\"set\":\"a\",\"quantity\":{\"type\":\"Ticks\",\"count\":0.5}}]"),
                "edit 0 member 'quantity' must be an object with 'type' and 'count'");
    }

    @Test
    @DisplayName("a manifest without export options has an empty option map")
    void exportDefaultsToEmpty() {
        assertThat(CaseManifest.parse(
                "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"json\"]}", "case").export()).isEmpty();
    }

    @Test
    @DisplayName("every export option is read in its canonical spelling")
    void parsesExportOptions() {
        final CaseManifest manifest = CaseManifest.parse(manifestWithExport(
                "{\"secrets\":\"omit\",\"computed\":\"source\",\"order\":\"sorted\",\"indent\":0,"
                        + "\"origins\":true,\"volatile\":\"current\"}"), "case");

        assertThat(manifest.export()).containsExactly(
                Map.entry("computed", "source"), Map.entry("indent", "0"), Map.entry("order", "sorted"),
                Map.entry("origins", "true"), Map.entry("secrets", "omit"), Map.entry("volatile", "current"));
    }

    @Test
    @DisplayName("export options that are not an object are rejected with the case name")
    void rejectsExportThatIsNoObject() {
        assertInvalid(manifestWithExport("[]"), "manifest member 'export' must be an object");
    }

    @Test
    @DisplayName("an unknown export option names itself and the known options")
    void rejectsUnknownExportOption() {
        assertInvalid(manifestWithExport("{\"format\":\"json\"}"),
                "export has unknown option 'format' (known: computed, indent, order, origins, secrets, volatile)");
    }

    @Test
    @DisplayName("an export option with a value outside its set is rejected with the case name")
    void rejectsExportValues() {
        assertInvalid(manifestWithExport("{\"secrets\":\"show\"}"),
                "export option 'secrets' must be one of omit, redact, reveal");
        assertInvalid(manifestWithExport("{\"secrets\":1}"),
                "export option 'secrets' must be one of omit, redact, reveal");
        assertInvalid(manifestWithExport("{\"indent\":4}"), "export option 'indent' must be one of 0, 2");
        assertInvalid(manifestWithExport("{\"indent\":\"2\"}"), "export option 'indent' must be one of 0, 2");
        assertInvalid(manifestWithExport("{\"origins\":\"yes\"}"),
                "export option 'origins' must be one of false, true");
    }

    @Test
    @DisplayName("editor symbol sets keep their manifest order and an empty set means nothing configured")
    void parsesEditorSymbolSets() {
        final CaseManifest manifest = CaseManifest.parse(manifestWith("editor",
                "{\"symbols\":{\"release\":{\"DEBUG\":\"false\",\"A\":\"1\"},\"none\":{}}}"), "fixture");

        assertThat(manifest.editor().keySet()).containsExactly("release", "none");
        assertThat(manifest.editor().get("release")).containsExactly(Map.entry("A", "1"), Map.entry("DEBUG", "false"));
        assertThat(manifest.editor().get("none")).isEmpty();
        assertThat(manifest.format()).isEmpty();
    }

    @Test
    @DisplayName("a malformed editor member is rejected with the case-name prefix")
    void rejectsMalformedEditor() {
        assertInvalid(manifestWith("editor", "[]"), "manifest member 'editor' must be an object with the one member");
        assertInvalid(manifestWith("editor", "{\"symbols\":{}}"), "must name between 1 and 16 sets");
        assertInvalid(manifestWith("editor", "{\"symbols\":{\"a\":{}},\"other\":1}"),
                "manifest member 'editor' must be an object with the one member");
        assertInvalid(manifestWith("editor", "{\"symbols\":{\"a-b\":{}}}"), "set 'a-b' must be a named object");
        assertInvalid(manifestWith("editor", "{\"symbols\":{\"a\":{\"DEBUG\":true}}}"),
                "symbol 'DEBUG' of set 'a' must be a symbol name with a string value");
        final StringBuilder sets = new StringBuilder("{\"symbols\":{");
        for (int index = 0; index < 17; index++) {
            sets.append(index == 0 ? "" : ",").append("\"s").append(index).append("\":{}");
        }
        assertInvalid(manifestWith("editor", sets.append("}}").toString()), "must name between 1 and 16 sets");
    }

    @Test
    @DisplayName("format options are kept in their canonical spelling")
    void parsesFormatOptions() {
        final CaseManifest manifest = CaseManifest.parse(manifestWith("format",
                "{\"indentBranches\":true,\"addMarker\":false,\"lineEnding\":\"crlf\",\"iniLevel\":\"format\","
                        + "\"quoteIncludePaths\":false}"), "fixture");

        assertThat(manifest.format()).containsExactly(Map.entry("addMarker", "false"),
                Map.entry("indentBranches", "true"), Map.entry("iniLevel", "format"),
                Map.entry("lineEnding", "crlf"), Map.entry("quoteIncludePaths", "false"));
        assertThat(manifest.editor()).isEmpty();
    }

    @Test
    @DisplayName("an unknown format option or a value of the wrong type is rejected")
    void rejectsMalformedFormat() {
        assertInvalid(manifestWith("format", "[]"), "manifest member 'format' must be an object");
        assertInvalid(manifestWith("format", "{\"indent\":true}"), "format has unknown option 'indent'");
        assertInvalid(manifestWith("format", "{\"indentBranches\":\"true\"}"),
                "format option 'indentBranches' must be one of false, true");
        assertInvalid(manifestWith("format", "{\"lineEnding\":\"lfcr\"}"),
                "format option 'lineEnding' must be one of cr, crlf, lf, preserve");
        assertInvalid(manifestWith("format", "{\"iniLevel\":true}"),
                "format option 'iniLevel' must be one of format, keep");
    }

    @Test
    @DisplayName("an unknown member names itself and the known members")
    void rejectsUnknownMember() {
        assertThatThrownBy(() -> CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"],\"other\":{}}", "fixture"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: unknown manifest member 'other' "
                        + "(known: access, cli, edits, editor, export, expect, format, host, level, profile, root, "
                        + "snapshots)");
    }

    @Test
    @DisplayName("typed reads and command-line arguments parse in order")
    void parsesAccessAndCli() {
        final CaseManifest manifest = CaseManifest.parse("{\"level\":\"xini\",\"expect\":\"error\","
                + "\"snapshots\":[\"rendered\"],\"access\":[{\"get\":\"int\",\"path\":\"a.b\"},"
                + "{\"get\":\"list\",\"path\":\"c\"}],\"cli\":[\"check\",\"input.xini\"]}", "fixture");
        assertThat(manifest.access()).containsExactly(new CaseManifest.Access("int", "a.b"),
                new CaseManifest.Access("list", "c"));
        assertThat(manifest.cli()).containsExactly("check", "input.xini");
    }

    @Test
    @DisplayName("empty or malformed typed reads and command-line arguments are manifest errors")
    void rejectsMalformedAccessAndCli() {
        final String base = "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"rendered\"],";
        assertInvalid(base + "\"access\":[]}", "'access' must be an array of 1 to 64 objects");
        assertInvalid(base + "\"access\":[{\"get\":\"int\"}]}", "access 0 must be an object with exactly");
        assertInvalid(base + "\"access\":[{\"get\":\"char\",\"path\":\"a\"}]}", "member 'get' must be one");
        assertInvalid(base + "\"access\":[{\"get\":\"int\",\"path\":\"\"}]}", "'path' must not be empty");
        assertInvalid(base + "\"cli\":[]}", "'cli' must be an array of 1 to 64 strings");
        assertInvalid(base + "\"cli\":[1]}", "'cli' must be an array of 1 to 64 strings");
    }

    @Test
    @DisplayName("an unknown plural host member names itself and the known members")
    void rejectsUnknownPluralHostMember() {
        assertThatThrownBy(() -> CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"],\"hosts\":{}}", "fixture"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: unknown manifest member 'hosts' "
                        + "(known: access, cli, edits, editor, export, expect, format, host, level, profile, root, "
                        + "snapshots)");
    }

    @Test
    @DisplayName("a malformed host retains the case-name prefix")
    void rejectsMalformedHostWithPrefix() {
        assertThatThrownBy(() -> CaseManifest.parse(
                "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"],\"host\":[]}",
                "fixture"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("fixture: manifest member 'host' must be an object");
    }

    @Test
    @DisplayName("host settings reject malformed shapes and values")
    void rejectsMalformedHostSettings() {
        assertInvalid(manifestWithHost("[]"), "host' must be an object");
        assertInvalid(manifestWithHost("{\"other\":true}"), "unknown host member 'other'");
        assertInvalid(manifestWithHost("{\"ceiling\":\"all\"}"), "host member 'ceiling'");
        assertInvalid(manifestWithHost("{\"markerRequired\":\"yes\"}"), "host member 'markerRequired'");
        assertInvalid(manifestWithHost("{\"forcedLevel\":\"XINI\"}"), "host member 'forcedLevel'");
        assertInvalid(manifestWithHost("{\"iniSectionSeparator\":\"\"}"), "one visible Unicode scalar value");
        assertInvalid(manifestWithHost("{\"iniSectionSeparator\":\"..\"}"), "one visible Unicode scalar value");
    }

    @Test
    @DisplayName("a missing level is rejected")
    void rejectsMissingLevel() {
        assertInvalid("{\"expect\":\"ok\",\"snapshots\":[\"tree\"]}", "level");
    }

    @Test
    @DisplayName("a missing expectation is rejected")
    void rejectsMissingExpectation() {
        assertInvalid("{\"level\":\"ini\",\"snapshots\":[\"tree\"]}", "expect");
    }

    @Test
    @DisplayName("a missing snapshot list is rejected")
    void rejectsMissingSnapshots() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\"}", "snapshots");
    }

    @Test
    @DisplayName("language levels are case-sensitive")
    void rejectsUpperCaseLevel() {
        assertInvalid("{\"level\":\"INI\",\"expect\":\"ok\",\"snapshots\":[\"tree\"]}", "level");
    }

    @Test
    @DisplayName("an unknown profile is rejected")
    void rejectsUnknownProfile() {
        assertInvalid("{\"level\":\"ini\",\"profile\":\"other\",\"expect\":\"ok\","
                + "\"snapshots\":[\"tree\"]}", "profile");
    }

    @Test
    @DisplayName("an unknown error expectation is rejected")
    void rejectsUnknownExpectation() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"fail\",\"snapshots\":[\"tree\"]}", "expect");
    }

    @Test
    @DisplayName("the snapshot list must not be empty")
    void rejectsEmptySnapshots() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[]}", "snapshots");
    }

    @Test
    @DisplayName("the snapshot member must be an array")
    void rejectsNonArraySnapshots() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":\"tree\"}", "array of strings");
    }

    @Test
    @DisplayName("each snapshot kind must be a string")
    void rejectsNonStringSnapshotKind() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\",1]}",
                "contain only strings");
    }

    @Test
    @DisplayName("snapshot kinds must be distinct")
    void rejectsDuplicateKind() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"tree\",\"tree\"]}",
                "snapshots");
    }

    @Test
    @DisplayName("snapshot kinds use portable lower-case spelling")
    void rejectsUpperCaseKind() {
        assertInvalid("{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"Tree\"]}", "snapshots");
    }

    @Test
    @DisplayName("an empty root is rejected")
    void rejectsEmptyRoot() {
        assertInvalid(manifestWithRoot(""), "root");
    }

    @Test
    @DisplayName("a root containing a NUL is rejected")
    void rejectsRootWithNul() {
        assertInvalid(manifestWithRoot("\\u0000"), "root");
    }

    @Test
    @DisplayName("a current-directory root is rejected")
    void rejectsCurrentDirectoryRoot() {
        assertInvalid(manifestWithRoot("."), "root");
    }

    @Test
    @DisplayName("a root with a slash is rejected")
    void rejectsRootWithSlash() {
        assertInvalid(manifestWithRoot("sub/main.ini"), "root");
    }

    @Test
    @DisplayName("a root with a backslash is rejected")
    void rejectsRootWithBackslash() {
        assertInvalid(manifestWithRoot("a\\\\b.ini"), "root");
    }

    @Test
    @DisplayName("a parent root is rejected")
    void rejectsParentRoot() {
        assertInvalid(manifestWithRoot(".."), "root");
    }

    @Test
    @DisplayName("an expectation name cannot be the root")
    void rejectsExpectationRoot() {
        assertInvalid(manifestWithRoot("expected.tree"), "root");
    }

    @Test
    @DisplayName("the manifest cannot name itself as the root")
    void rejectsManifestRoot() {
        assertInvalid(manifestWithRoot("case.json"), "root");
    }

    @Test
    @DisplayName("a drive-relative root is rejected on every platform")
    void rejectsDriveRelativeRoot() {
        assertInvalid(manifestWithRoot("D:x"), "root");
    }

    @Test
    @DisplayName("a case-folded manifest name cannot be the root")
    void rejectsCaseFoldedManifestRoot() {
        assertInvalid(manifestWithRoot("Case.json"), "root");
    }

    @Test
    @DisplayName("a case-folded expectation name cannot be the root")
    void rejectsCaseFoldedExpectationRoot() {
        assertInvalid(manifestWithRoot("Expected.tree"), "root");
    }

    @Test
    @DisplayName("a non-string member is rejected")
    void rejectsNonStringValue() {
        assertInvalid("{\"level\":1,\"expect\":\"ok\",\"snapshots\":[\"tree\"]}", "level");
    }

    @Test
    @DisplayName("the top-level JSON value must be an object")
    void rejectsTopLevelArray() {
        assertInvalid("[]", "object");
    }

    @Test
    @DisplayName("a duplicate JSON member is wrapped with the case name")
    void rejectsDuplicateMember() {
        assertInvalid("{\"level\":\"ini\",\"level\":\"ini\",\"expect\":\"ok\","
                + "\"snapshots\":[\"tree\"]}", "duplicate");
    }

    @Test
    @DisplayName("malformed JSON is wrapped with the case name")
    void rejectsMalformedJson() {
        assertInvalid("{", "JSON");
    }

    /**
     * Builds a minimal manifest with one caller-supplied host JSON value.
     *
     * @param host complete JSON value
     * @return complete manifest JSON
     */
    @NotNull
    private static String manifestWithHost(@NotNull final String host) {
        return "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"tree\"],\"host\":"
                + host + '}';
    }

    /**
     * Builds a minimal manifest with one caller-supplied JSON root string.
     *
     * @param root JSON string content including any required escapes
     * @return complete manifest JSON
     */
    @NotNull
    private static String manifestWithRoot(@NotNull final String root) {
        return "{\"level\":\"ini\",\"expect\":\"ok\",\"root\":\"" + root
                + "\",\"snapshots\":[\"tree\"]}";
    }

    /**
     * Builds a manifest whose {@code export} member is the given JSON text.
     *
     * @param export JSON text of the member value
     * @return complete manifest text
     */
    @NotNull
    private static String manifestWithExport(@NotNull final String export) {
        return "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"json\"],\"export\":" + export + "}";
    }

    /**
     * Builds a manifest with one further member given as JSON text.
     *
     * @param member member name
     * @param value JSON text of the member value
     * @return complete manifest text
     */
    @NotNull
    private static String manifestWith(@NotNull final String member, @NotNull final String value) {
        return "{\"level\":\"xini\",\"expect\":\"ok\",\"snapshots\":[\"format\"],\"" + member + "\":" + value + "}";
    }

    /**
     * Builds a manifest with a number of distinct string edits.
     *
     * @param count number of edits
     * @return complete manifest text
     */
    @NotNull
    private static String manifestWithEdits(final int count) {
        final StringBuilder edits = new StringBuilder("[");
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                edits.append(',');
            }
            edits.append("{\"set\":\"k").append(index).append("\",\"string\":\"v\"}");
        }
        return manifestWithEditsJson(edits.append(']').toString());
    }

    /**
     * Builds a manifest whose {@code edits} member is the given JSON text.
     *
     * @param edits JSON text of the member value
     * @return complete manifest text
     */
    @NotNull
    private static String manifestWithEditsJson(@NotNull final String edits) {
        return "{\"level\":\"ini\",\"expect\":\"ok\",\"snapshots\":[\"saved\"],\"edits\":" + edits + "}";
    }

    /**
     * Asserts that one malformed manifest reports both its case name and relevant member text.
     *
     * @param json manifest text
     * @param detail expected message fragment
     */
    private static void assertInvalid(@NotNull final String json, @NotNull final String detail) {
        assertThatThrownBy(() -> CaseManifest.parse(json, "fixture"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("fixture: ")
                .hasMessageContaining(detail);
    }
}
