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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.format.cst.TextDiff;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies public formatter layout, policy, marker safety, edits and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFormatterTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("layoutCases")
    @DisplayName("XINI forms receive canonical stable layout")
    void formatsXiniForms(@NotNull @SuppressWarnings("unused") final String name,
                          @NotNull final String input, @NotNull final String expected) {
        final XiniFormatter formatter = XiniFormatter.create();
        final XiniFormatResult result = format(formatter, "app.xini", input);

        assertThat(result.status()).isNotEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).isEqualTo(expected);
        assertThat(format(formatter, "app.xini", result.text()).text()).isEqualTo(expected);
        assertThat(result.edits()).isEqualTo(TextDiff.minimalEdits(unit("app.xini", input).id(), input, expected));
    }

    @Test
    @DisplayName("default policy keeps INI bytes and reports why")
    void keepsIniByDefault() {
        final String input = "[s]\r\nk=v\r\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "app.ini", input);

        assertThat(result.text()).isEqualTo(input);
        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.INI_LEVEL_KEPT);
        assertThat(result.edits()).isEmpty();
        assertThat(codes(result)).containsExactly("XINI7006");
        assertThat(result.diagnostics().getFirst().notes().getFirst().message().toPlainString())
                .isEqualTo("the caller did not ask for INI-level formatting");
    }

    @Test
    @DisplayName("INI opt-in formats reference and Windows profiles but keeps configparser")
    void formatsOnlySafeIniProfiles() {
        final XiniFormatOptions reference = XiniFormatOptions.builder()
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .build();
        final XiniFormatOptions windows = reference.toBuilder()
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS))
                .build();
        final XiniFormatOptions configparser = reference.toBuilder()
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
                .build();

        assertThat(format(XiniFormatter.create(reference), "a.ini", "[s]\nk=v\n").text())
                .isEqualTo("[s]\nk = v\n");
        assertThat(format(XiniFormatter.create(reference), "a.ini", "k=v ; c\n").text())
                .isEqualTo("k = v ; c\n");
        assertThat(format(XiniFormatter.create(reference), "a.ini", "k=").text()).isEqualTo("k =\n");
        assertThat(format(XiniFormatter.create(windows), "a.ini", "[s]\r\nk=v\r\n").text())
                .isEqualTo("[s]\r\nk = v\r\n");
        final XiniFormatResult eof = format(
                XiniFormatter.create(reference), "a.ini", "name = demo\u001A");
        assertThat(eof.status()).as(codes(eof).toString()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(eof.text()).isEqualTo("name = demo\n\u001A");
        final XiniFormatResult kept = format(XiniFormatter.create(configparser), "a.ini", "  k = v\n  , ]\n");
        assertThat(kept.status()).isEqualTo(XiniFormatResult.Status.INI_LEVEL_KEPT);
        assertThat(kept.diagnostics().getFirst().notes().getFirst().message().toPlainString())
                .isEqualTo("indentation is significant under the profile configparser");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("markerInsertionCases")
    @DisplayName("requested markers are inserted only at the permitted position")
    void insertsRequestedMarker(@NotNull @SuppressWarnings("unused") final String name,
                                @NotNull final String input, @NotNull final String expected) {
        final XiniFormatter formatter = XiniFormatter.create(XiniFormatOptions.builder().addMarker(true).build());
        final XiniFormatResult result = format(formatter, "app.xini", input);

        assertThat(result.text()).isEqualTo(expected);
        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(codes(result)).doesNotContain("XINI7005");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("markerGuardCases")
    @DisplayName("layout that would create a marker is refused")
    void refusesAccidentalMarker(@NotNull @SuppressWarnings("unused") final String name,
                                 @NotNull final String fileName, @NotNull final String input,
                                 @NotNull final XiniFormatOptions options) {
        final XiniFormatResult result = format(XiniFormatter.create(options), fileName, input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).isEqualTo(input);
        assertThat(result.edits()).isEmpty();
        assertThat(codes(result)).contains("XINI7005");
    }

    @Test
    @DisplayName("public parse formatting returns the original source when marker safety refuses layout")
    void refusesUnsafeMarkerThroughParseOverload() {
        final String input = "\n#xini 1\n";
        final XiniParse parse = XiniLanguage.xini().parse(unit("unsafe-marker.xini", input));

        final XiniFormatResult result = XiniFormatter.create().format(parse);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).isEqualTo(input);
        assertThat(result.edits()).isEmpty();
        assertThat(codes(result)).containsExactly("XINI7005");
    }

    @Test
    @DisplayName("a marker at the wrong place is the reason also when a bracket is missing below it")
    void namesTheMarkerBeforeAMissingBracket() {
        final XiniFormatResult result = format(XiniFormatter.create(), "app.xini", "\n#xini 1\nk = [1,\nx=2\n");

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(codes(result)).contains("XINI7005").doesNotContain("XINI7001", "XINI7002", "XINI7003", "XINI7004");
    }

    @Test
    @DisplayName("unsupported and malformed markers are never rewritten or removed")
    void keepsUnrecognizedMarkers() {
        for (final String input : List.of("#xini 2\nk=v\n", "#xini one\nk=v\n")) {
            final XiniFormatResult result = format(XiniFormatter.create(), "app.xini", input);
            assertThat(result.text()).startsWith(input.substring(0, input.indexOf('\n') + 1));
            assertThat(codes(result)).doesNotContain("XINI7005");
        }
    }

    @Test
    @DisplayName("lines behind a list without its closing bracket are formatted")
    void formatsBehindAnUnclosedList() {
        final XiniFormatResult result = format(XiniFormatter.create(), "error.xini", "[a]\nk = [1\nother=2\n");

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).isEqualTo("[a]\nk = [1\nother = 2\n");
    }

    @Test
    @DisplayName("a body that ends with a comma instead of its bracket gets no second comma")
    void addsNoCommaToAnUnclosedBody() {
        final XiniFormatResult units = format(
                XiniFormatter.create(), "error.xini", "#xini 1\nunit T {\n    t = 1,\nx=5\n");
        final XiniFormatResult list = format(XiniFormatter.create(), "error.xini", "a = [\n    1,\nx=5\n");

        assertThat(units.text()).isEqualTo("#xini 1\nunit T {\n    t = 1,\nx = 5\n");
        assertThat(list.text()).isEqualTo("a = [\n    1,\nx = 5\n");
    }

    @Test
    @DisplayName("a broken file whose lines would change their meaning stays as it is")
    void keepsABrokenFileThatALayoutWouldChange() {
        final String input = "#xini 1\nmap = {a = [1,2]\n#warning warning\ntrue\n #xini 1\n"
                + "\n#undef X\nunit Time: long {\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "error.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(result.text()).isEqualTo(input);
        assertThat(codes(result)).containsExactly("XINI7008");
    }

    @Test
    @DisplayName("a file whose parts have no safe layout because of a missing bracket stays whole without an error")
    void keepsAWholeFileWithAMissingBracket() {
        for (final String input : new String[] {
                "list = [1,\n #xini 1\n[a]\n   \n#error failed\n   \ncheck ok {\n[a.b]\n",
                "unit Time: long {\ntrue\n #xini 1\n[a.b]\nk=v\nunit Time: long {\n"}) {
            final XiniFormatResult result = format(XiniFormatter.create(), "error.xini", input);

            assertThat(result.status()).as(input).isEqualTo(XiniFormatResult.Status.UNCHANGED);
            assertThat(result.text()).isEqualTo(input);
            assertThat(codes(result)).as(input).containsExactly("XINI7000");
        }
    }

    @Test
    @DisplayName("syntax-error sections stay verbatim and report translated retained regions")
    void keepsErrorRegionsVerbatim() {
        final String input = "[a]\nk = [1\n  other=2\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "error.xini", input);

        assertThat(result.text()).isEqualTo(input);
        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.UNCHANGED);
        assertThat(codes(result)).containsExactly("XINI7000");
        assertThat(result.diagnostics().getFirst().message().toPlainString())
                .isEqualTo("formatting kept 1 region with syntax errors unchanged");
        assertThat(result.diagnostics().getFirst().notes())
                .extracting(note -> note.message().toPlainString())
                .containsExactly("reported by the framework as AN0903");
    }

    @Test
    @DisplayName("bug verification failures refuse the input with no edits")
    void refusesBugDiagnosticsWithoutEdits() {
        final String input = "secret k = \"QZXJWVQ\"\n";
        final Diagnostic failure = Diagnostic.builder(XiniFormatCodes.TOKENS_CHANGED,
                        XiniFormatCodes.TOKENS_CHANGED.message())
                .label(Label.primary(Span.of(unit("refused.xini", input).id(), 0, 0)))
                .build();

        final XiniFormatResult result = XiniFormatter.refused(input, XiniLevel.XINI, List.of(failure));

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.REFUSED);
        assertThat(result.text()).isEqualTo(input);
        assertThat(result.edits()).isEmpty();
        assertThat(codes(result)).containsExactly("XINI7003");
    }

    @Test
    @DisplayName("a list with a directive inside is kept as written, not indented as if it held a comment")
    void keepsDirectivesInsideValues() {
        final String input = "#xini 1\np = [1,\n#if X\n 2,\n#endif\n  3]\n";

        assertThat(format(XiniFormatter.create(), "app.xini", input).text()).isEqualTo(input);
    }

    @Test
    @DisplayName("a directive inside a list stays where it is when another list of the file never closes")
    void keepsDirectivesInsideValuesBesideUnclosedForms() {
        final String input = "#xini 1\ny   =   [\n  1,\n    #if X\n  2,\n#endif\n  3]\nz = [1,\n";

        assertThat(format(XiniFormatter.create(), "app.xini", input).text()).isEqualTo(input);
    }

    @Test
    @DisplayName("reserved pragmas keep their enclosing error region verbatim")
    void keepsReservedPragmaContainerVerbatim() {
        final String input = "#pragma once\nk=v\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "pragma.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).isEqualTo("#pragma once\nk = v\n");
        assertThat(codes(result)).containsExactly("XINI7000");
    }

    @Test
    @DisplayName("reserved lifecycle directives are neither crashed on nor rewritten")
    void keepsReservedLifecycleDirectivesVerbatim() {
        for (final String line : List.of("#feature  experimental  x", "#preview", "#unsafe\treflection")) {
            final String input = line + "\nk=v\n";
            final XiniFormatResult result = format(XiniFormatter.create(), "lifecycle.xini", input);

            assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
            assertThat(result.text()).isEqualTo(line + "\nk = v\n");
        }
    }

    @Test
    @DisplayName("layout options control branches optional rewrites indentation and separators")
    void honorsLayoutOptions() {
        final XiniFormatOptions options = XiniFormatOptions.builder()
                .indentBranches(true)
                .indentWidth(2)
                .lineEnding(XiniFormatOptions.LineEnding.CRLF)
                .sortModifiers(false)
                .quoteIncludePaths(false)
                .build();
        final String input = "#include \"a.xini\"\n#if A\nread-only required k=v\n#endif\n";

        assertThat(format(XiniFormatter.create(options), "options.xini", input).text()).isEqualTo(
                "#include \"a.xini\"\r\n#if A\r\n  read-only required k = v\r\n#endif\r\n");
    }

    @Test
    @DisplayName("blank-line caps retain exactly the configured number of empty lines")
    void honorsBlankLineCaps() {
        final String input = "[a]\n\n\n\nk=1\n";

        assertThat(format(XiniFormatter.create(XiniFormatOptions.builder().maxBlankLines(0).build()),
                "blank-lines.xini", input).text()).isEqualTo("[a]\nk = 1\n");
        assertThat(format(XiniFormatter.create(XiniFormatOptions.builder().maxBlankLines(2).build()),
                "blank-lines.xini", input).text()).isEqualTo("[a]\n\n\nk = 1\n");
    }

    @Test
    @DisplayName("tab indentation applies to multi-line lists")
    void usesTabsForMultilineLists() {
        final XiniFormatOptions options = XiniFormatOptions.builder().useTabs(true).build();

        assertThat(format(XiniFormatter.create(options), "tabs.xini", "k=[1,\n2]\n").text())
                .isEqualTo("k = [\n\t1,\n\t2\n]\n");
    }

    @Test
    @DisplayName("pre-cancelled requests stop both unit and parse overloads")
    void observesCancellation() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final SourceUnit unit = unit("app.xini", "k=v\n");
        final XiniParse parse = XiniLanguage.xini().parse(unit);

        assertThatThrownBy(() -> XiniFormatter.create().format(unit, source.token()))
                .isInstanceOf(CancelledException.class);
        assertThatThrownBy(() -> XiniFormatter.create().format(parse, source.token()))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("public factories and overloads reject null")
    void rejectsNullArguments() {
        final XiniFormatter formatter = XiniFormatter.create();
        final SourceUnit unit = unit("app.xini", "");
        final XiniParse parse = XiniLanguage.xini().parse(unit);

        assertThatNullPointerException().isThrownBy(() -> XiniFormatter.create(null)).withMessage("options");
        assertThatNullPointerException().isThrownBy(() -> formatter.format((SourceUnit) null)).withMessage("unit");
        assertThatNullPointerException().isThrownBy(() -> formatter.format(unit, null)).withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> formatter.format((XiniParse) null)).withMessage("parse");
        assertThatNullPointerException().isThrownBy(() -> formatter.format(parse, null)).withMessage("cancellation");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("maximum nested lists reach the node formatter iteratively")
    void formatsMaximumNestedListsIteratively() {
        final String input = "k=" + "[".repeat(128) + "1" + "]".repeat(128) + "\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "deep.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).startsWith("k = ");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("maximum nested conditional groups reach the node formatter iteratively")
    void formatsMaximumNestedConditionalGroupsIteratively() {
        final String input = "#if A\n".repeat(64) + "k=1\n" + "#endif\n".repeat(64);
        final XiniFormatResult result = format(XiniFormatter.create(), "deep.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).contains("k = 1\n");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("large sections with a final directive comment avoid repeated child materialization")
    void formatsLargeSectionWithFinalDirectiveCommentWithinBound() {
        final String input = sectionWithFinalDirectiveComment(40_000);
        final XiniFormatResult result = format(XiniFormatter.create(), "large.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).endsWith("#if A\n#endif  # c\n");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("large directives retain argument gaps without repeated source materialization")
    void formatsLargeDirectiveFileWithinBound() {
        final String input = "#define  Xi 1\n".repeat(20_000);
        final XiniFormatResult result = format(XiniFormatter.create(), "large.xini", input);

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).startsWith("#define Xi 1\n").endsWith("#define Xi 1\n");
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("large multi-line unit lists align each entry without repeated list scans")
    void formatsLargeUnitListWithinBound() {
        final String input = unitList(8_000);
        final XiniFormatResult result = format(XiniFormatter.create(), "units.xini", input);

        assertThat(result.status()).as(codes(result).toString()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).startsWith("unit T: long {\n    t      = 1,\n")
                .endsWith("    minute = 1,\n}\n");
    }

    @NotNull
    private static Stream<Arguments> layoutCases() {
        return Stream.of(
                Arguments.of("empty", "", ""),
                Arguments.of("BOM only", "﻿", "﻿"),
                Arguments.of("blank lines", "\n\n", ""),
                Arguments.of("entry and final terminator", "k=v", "k = v\n"),
                Arguments.of("unterminated text-block opener", "tb = \"\"\"", "tb = \"\"\""),
                Arguments.of("mixed text-block terminators", "tb = \"\"\"\n; c\r#endif\r",
                        "tb = \"\"\"\n; c\n#endif\n"),
                Arguments.of("BOM and CRLF", "﻿#xini 1\r\n[s]\r\nk=v\r\n",
                        "﻿#xini 1\r\n[s]\r\nk = v\r\n"),
                Arguments.of("semicolon in bare value", "t = hello world;x\n", "t = hello world;x\n"),
                Arguments.of("trailing value comment", "u = hello world ;x\n", "u = hello world ;x\n"),
                Arguments.of("condition spacing and comment", "#if X>1&&defined(Y) # c\nk=v\n#endif\n",
                        "#if X > 1 && defined(Y)  # c\nk = v\n#endif\n"),
                Arguments.of("directive tail comments attached to containers",
                        "#xini 1 # m\n#include \"a\" # i\n[s]\n#if A # x\nk=1\n#endif     # d\n",
                        "#xini 1  # m\n#include 'a'  # i\n[s]\n#if A  # x\nk = 1\n#endif  # d\n"),
                Arguments.of("conditional directive tail comments attached to branches",
                        "#xini 1\n#if A\n#if B\nk=1\n#else # c\nj=2\n#endif # d\n#endif\n",
                        "#xini 1\n#if A\n#if B\nk = 1\n#else  # c\nj = 2\n#endif  # d\n#endif\n"),
                Arguments.of("single directive branch tail comment attached to a branch",
                        "#xini 1\n#if A # x\n#endif\n", "#xini 1\n#if A  # x\n#endif\n"),
                Arguments.of("section directive tail comment attached to a section",
                        "[s]\n#define X # z\n", "[s]\n#define X  # z\n"),
                Arguments.of("define argument interior", "#define   X   1\n", "#define X   1\n"),
                Arguments.of("region argument interior", "#region a  b\n#endregion\n", "#region a  b\n#endregion\n"),
                Arguments.of("include quote", "#include \"a.xini\"\n", "#include 'a.xini'\n"),
                Arguments.of("include escape", "#include \"c\\\\d.xini\"\n", "#include \"c\\\\d.xini\"\n"),
                Arguments.of("include apostrophe", "#include \"it's\"\n", "#include \"it's\"\n"),
                Arguments.of("documentation comments", "#xini 1.1\n  //! f\n   ///  d\nk=v\n",
                        "#xini 1.1\n//! f\n///  d\nk = v\n"),
                Arguments.of("file documentation without a final terminator", "#xini 1.1\n  //! f",
                        "#xini 1.1\n//! f\n"),
                Arguments.of("canonical marker version", "#xini 1.0\nk=v\n", "#xini 1\nk = v\n"),
                Arguments.of("modifier ordering",
                        "deprecated(\"x\") read-only required open k2 = 2\n",
                        "deprecated(\"x\") required open read-only k2 = 2\n"),
                Arguments.of("stable modifier group", "open('p') final z = 3\n", "open('p') final z = 3\n"),
                Arguments.of("one-line list", "l2 = [1, 2,3]\n", "l2 = [1, 2, 3]\n"),
                Arguments.of("list trailing comma", "l = [1,]\n", "l = [1,]\n"),
                Arguments.of("keyless entry", "= nokey\n", "= nokey\n"),
                Arguments.of("unit one line", "unit U: long { a = 1, }\n", "unit U: long { a = 1, }\n"),
                Arguments.of("unit multi-line",
                        "unit T: long {\n  t = 1,\n  minute =   60t\n}\n",
                        "unit T: long {\n    t      = 1,\n    minute = 60t,\n}\n"),
                Arguments.of("unit entry trailing comment",
                        "unit T: long {\n  sec = 20t # after\n}\n",
                        "unit T: long {\n    sec = 20t, # after\n}\n"),
                Arguments.of("multi-line list comments", "k = [1, # one\n  2,\n  # own\n  3 ]\n",
                        "k = [\n    1, # one\n    2,\n    # own\n    3\n]\n"),
                Arguments.of("script forms",
                        "a = ${ 1+  2 }\nfn f() {\n  return  1+2\n}\n",
                        "a = ${ 1+  2 }\nfn f() {\n  return  1+2\n}\n"),
                Arguments.of("unclosed text block", "tb = \"\"\"\nx\n", "tb = \"\"\"\nx\n"));
    }

    @NotNull
    private static Stream<Arguments> markerInsertionCases() {
        return Stream.of(
                Arguments.of("plain", "k=v\n", "#xini 1\nk = v\n"),
                Arguments.of("BOM", "﻿k=v\r\n", "﻿#xini 1\r\nk = v\r\n"),
                Arguments.of("shebang", "#!/usr/bin/env xini\nk=v\n",
                        "#!/usr/bin/env xini\n#xini 1\nk = v\n"),
                Arguments.of("existing", "#xini 1\nk=v\n", "#xini 1\nk = v\n"));
    }

    @NotNull
    private static Stream<Arguments> markerGuardCases() {
        final XiniFormatOptions xini = XiniFormatOptions.defaults();
        final XiniFormatOptions ini = XiniFormatOptions.builder()
                .forcedLevel(XiniLevel.INI)
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .build();
        final XiniFormatOptions insertion = XiniFormatOptions.builder().addMarker(true).build();
        return Stream.of(
                Arguments.of("leading blank", "app.xini", "\n#xini 1\n", xini),
                Arguments.of("leading blank with insertion", "app.xini", "\n#xini 1\n", insertion),
                Arguments.of("leading blank INI", "app.ini", "\n#xini 1\n", ini),
                Arguments.of("indented", "app.xini", " #xini 1.0\n", xini),
                Arguments.of("after shebang", "app.xini", "#!/x\n  #xini 1\n", xini));
    }

    @NotNull
    private static String sectionWithFinalDirectiveComment(final int entries) {
        final StringBuilder result = new StringBuilder(entries * 8 + 24);
        result.append("[s]\n");
        for (int index = 0; index < entries; index++) {
            result.append('k').append(index).append("=v\n");
        }
        return result.append("#if A\n#endif # c\n").toString();
    }

    @NotNull
    private static String unitList(final int entries) {
        final StringBuilder result = new StringBuilder(entries * 12 + 20);
        result.append("unit T: long {\n");
        for (int index = 0; index < entries; index++) {
            result.append("  ").append(index == 0 ? "t" : "minute").append(" = 1");
            if (index + 1 < entries) {
                result.append(',');
            }
            result.append('\n');
        }
        return result.append("}\n").toString();
    }

    @Test
    @DisplayName("a file with a misplaced doc comment is formatted around it and never refused as a formatter bug")
    void misplacedDocsAreNotFormatterBugs() {
        for (final String text : List.of(
                "#xini 1.1\nunit T: long {\n  /// One.\n  t = 1, many = 20t\n}\n",
                "#xini 1.1\nunit T: long {\n  t = 1\n  /// One.\n  , many = 20t\n}\n")) {
            final XiniFormatResult result = format(XiniFormatter.create(), "app.xini", text);

            assertThat(codes(result)).as(text).doesNotContain("XINI7001", "XINI7002", "XINI7003", "XINI7004",
                    "XINI7007");
            assertThat(result.status()).as(text).isNotEqualTo(XiniFormatResult.Status.REFUSED);
            assertThat(result.text()).as(text).isEqualTo(text);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scriptErrorCases")
    @DisplayName("script files with syntax errors never end in a formatter bug code")
    void scriptErrorsAreNotFormatterBugs(@NotNull @SuppressWarnings("unused") final String name,
                                         @NotNull final String input) {
        final List<XiniParseOptions> variants = List.of(
                XiniParseOptions.defaults(),
                XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED),
                XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED)
                        .withProfile(XiniProfile.INI_1));
        for (final XiniParseOptions parseOptions : variants) {
            for (final String text : List.of(input, input.stripTrailing())) {
                final XiniFormatter formatter = XiniFormatter.create(
                        XiniFormatOptions.builder().parseOptions(parseOptions).build());
                final XiniFormatResult result = format(formatter, "app.xini", text);

                assertThat(codes(result)).as(text + " -> " + result.text())
                        .doesNotContain("XINI7001", "XINI7002", "XINI7003", "XINI7004", "XINI7007");
                assertThat(result.diagnostics()).allSatisfy(diagnostic -> assertThat(diagnostic.severity())
                        .isNotEqualTo(de.splatgames.aether.nodes.diagnostic.Severity.BUG));
                assertThat(format(formatter, "app.xini", result.text()).text()).isEqualTo(result.text());
            }
        }
    }

    @Test
    @DisplayName("a declaration without a safe layout stays as it is while the rest is formatted")
    void keepsDeclarationWithoutSafeLayout() {
        final String unit = "unit T: long {\n  t = # one tick\n    1\n}\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "app.xini",
                "#xini 1\nx   =   1\n" + unit + "y   =   2\n" + unit.replace("T", "U"));

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.FORMATTED);
        assertThat(result.text()).isEqualTo("#xini 1\nx = 1\n" + unit + "y = 2\n" + unit.replace("T", "U"));
        assertThat(codes(result)).containsExactly("XINI7008", "XINI7008");
        assertThat(result.diagnostics().getFirst().labels()).extracting(label -> label.span().start())
                .containsExactly(39, 18);
        assertThat(format(XiniFormatter.create(), "app.xini", result.text()).text()).isEqualTo(result.text());
    }

    @Test
    @DisplayName("any number of declarations without a safe layout stay as they are")
    void keepsManyDeclarations() {
        final StringBuilder input = new StringBuilder("#xini 1\n");
        final StringBuilder expected = new StringBuilder("#xini 1\n");
        for (int index = 0; index < 40; index++) {
            final String list = "l" + index + " = [1 ; c\n, # one\n 2]\n";
            input.append(list).append("x").append(index).append("   =   1\n");
            expected.append(list).append("x").append(index).append(" = 1\n");
        }
        final XiniFormatResult result = format(XiniFormatter.create(), "app.xini", input.toString());

        assertThat(result.text()).isEqualTo(expected.toString());
        assertThat(codes(result)).hasSize(40).containsOnly("XINI7008");
    }

    @Test
    @DisplayName("two comments never become one, and only their declaration keeps its layout")
    void keepsEveryComment() {
        final String list = "l = [1 ; c\n, # one\n 2]\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "app.xini",
                "#xini 1\nx   =   1\n" + list + "y   =   2\n");

        assertThat(result.text()).isEqualTo("#xini 1\nx = 1\n" + list + "y = 2\n");
        assertThat(codes(result)).containsExactly("XINI7008");
        assertThat(result.diagnostics().getFirst().labels().getFirst().span().start()).isEqualTo(25);
    }

    @Test
    @DisplayName("a struct value with a comment behind its brace keeps only its declaration")
    void keepsStructWithCommentBehindBrace() {
        final String function = "    fn f() -> Env {\n        Env { // c\n  a:1,\n        }\n    }\n}\n";
        final XiniFormatResult result = format(XiniFormatter.create(), "app.xini", "#xini 1\n#scripts allow\n"
                + "x   =   1\nscript {\n  struct Env { a: int }\n" + function + "y   =   2\n");

        assertThat(result.text()).isEqualTo("#xini 1\n#scripts allow\nx = 1\nscript {\n"
                + "    struct Env { a: int }\n" + function + "y = 2\n");
        assertThat(codes(result)).containsExactly("XINI7008");
    }

    @ParameterizedTest
    @ValueSource(strings = {"#xini 1\nunit T: long {\n  t = 1,\n", "#xini 1\nunit T: long {\n  t = 1,",
            "#xini 1\nunit T: long {\n  t = 1\n", "#xini 1\nunit T: long {\n"})
    @DisplayName("a unit without its closing brace gets no comma")
    void addsNoCommaToOpenUnit(@NotNull final String text) {
        assertThat(format(XiniFormatter.create(), "app.xini", text).text().stripTrailing())
                .isEqualTo(text.stripTrailing());
    }

    @NotNull
    private static Stream<Arguments> scriptErrorCases() {
        return Stream.of(
                Arguments.of("check comparison is a key", "#xini 1\n#scripts allow\ncheck x == 1\n"),
                Arguments.of("unterminated interpolation", "#xini 1\n#scripts allow\nx = ${ \"a\\{ 1 }\n"));
    }

    @NotNull
    private static XiniFormatResult format(@NotNull final XiniFormatter formatter,
                                           @NotNull final String name, @NotNull final String text) {
        return formatter.format(unit(name, text));
    }

    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }

    @NotNull
    private static List<String> codes(@NotNull final XiniFormatResult result) {
        return result.diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();
    }
}
