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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the text form of the audit report: a fixed layout, escaped strings and no value, script text or source line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditRenderTest {

    /**
     * A file identity of the memory resolver.
     */
    private static final ResourceId FILE = ResourceId.parse("mem:/a.xini");

    /**
     * The root of the three-file fixture.
     */
    private static final String ROOT = """
            #xini 1
            #scripts allow
            #include "mid.xini"
            #include? "gone.xini"
            #define TIER "gold"
            script { extern fn now() -> int; fn helper() -> int = 1; }
            #if TIER == "gold" && java.version >= 21
            #ifdef REGION
            region = ${REGION}
            #endif
            #endif
            port = 2
            total = ${ self.port + helper() + host::now() }
            """;

    /**
     * The file that the root includes.
     */
    private static final String MID = """
            #xini 1
            #include "base.xini"
            port = 1
            mut fn bump() { self.port = 3; }
            """;

    /**
     * The file that the middle file includes.
     */
    private static final String BASE = """
            #xini 1
            #module app.base
            secret [db]
            password = "pw"
            token = ${TOKEN}
            """;

    /**
     * The expected text of the three-file fixture.
     */
    private static final String GOLDEN = """
            xini-audit 1
            summary complete true contains-scripts true files 3 includes 3 scripts 3 overrides 1 secrets 2
            file "mem:/base.xini" rank 0 level xini module "app.base"
              modes requested deny written false grant allow effective deny
              content hash be355f12f01bb6f3f712c1fe08c71f1bf9ca1e885282595c426d128fdcbfbeb6 raw-bytes true \
            truncated false
              symbol "TOKEN" origin host condition false reference true script false value masked
              symbol-reference "db.token" symbol "TOKEN" at 5:1
              secret "db.password"
              secret "db.token"
            file "mem:/mid.xini" rank 1 level xini module none
              modes requested deny written false grant allow effective deny
              content hash 6e6ce360862bfe7794c4680a2083244566ebd0c172865b1bde658f8a0da12186 raw-bytes true \
            truncated false
              capability "write"
              script mut-function at 4:1 path "bump" owner none name none mode deny analysed false secret false \
            host-functions [] capabilities [] writes [] symbols [] effects []
            file "mem:/root.xini" rank 2 level xini module none
              modes requested allow written true grant allow effective allow
              content hash 0057ed039fa953ebc501484dcbea1fa0caaa5300234753ab5e86f1b9c60e714a raw-bytes true \
            truncated false
              extern "now" at 6:10 signature "fn now() -> int" volatile false bound false used true
              symbol "REGION" origin host condition true reference true script false value host value
              symbol "TIER" origin file condition true reference false script false value "gold"
              symbol "java.version" origin built-in condition true reference false script false value 25
              symbol-reference "region" symbol "REGION" at 9:1
              script item-function at 6:34 path none owner none name "helper" mode allow analysed true secret false \
            host-functions [] capabilities [] writes [] symbols [] effects []
              script computed at 13:1 path "total" owner none name none mode allow analysed true secret false \
            host-functions ["now"] capabilities [] writes [] symbols [] effects [uses-host]
            include from "mem:/mid.xini" at 2:1 written "base.xini" request "base.xini" optional false \
            outcome entered target "mem:/base.xini" failure none
            include from "mem:/root.xini" at 3:1 written "mid.xini" request "mid.xini" optional false \
            outcome entered target "mem:/mid.xini" failure none
            include from "mem:/root.xini" at 4:1 written "gone.xini" request "gone.xini" optional true \
            outcome missing-optional target none failure none
            override "port" from "mem:/mid.xini" line 3 by "mem:/root.xini" at 12:1 mode allow script false \
            refused false
            secret "db.password"
            secret "db.token"
            """;

    /**
     * Loads files from memory under an {@code allow} ceiling and audits the first one.
     *
     * @param symbols the host symbols
     * @param namesAndTexts names and texts of the files, the root first
     * @return the report
     */
    @NotNull
    private static XiniAuditReport audit(@NotNull final XiniSymbols symbols, @NotNull final String... namesAndTexts) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            files.put(namesAndTexts[index], namesAndTexts[index + 1].getBytes(StandardCharsets.UTF_8));
        }
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(files,
                XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING)));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(namesAndTexts[0], null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources).withScriptCeiling(ScriptCeiling.of(
                ScriptMode.ALLOW)).withSymbols(symbols);
        return QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .cancellation(Cancellation.NONE).build().get(XiniScriptQueries.AUDIT, key);
    }

    /**
     * Returns the symbols of the three-file fixture: a pinned platform and two host symbols.
     *
     * @return the symbols
     */
    @NotNull
    private static XiniSymbols symbols() {
        return XiniSymbols.builder().platform("Linux", "amd64", 25).define("REGION", "eu-west")
                .define("TOKEN", "t0k3n").build();
    }

    /**
     * Creates a file row with the given symbols and nothing else.
     *
     * @param symbols the symbol rows
     * @return the file row
     */
    @NotNull
    private static AuditedFile file(@NotNull final List<AuditedFile.Symbol> symbols) {
        return new AuditedFile(FILE, 0, XiniLevel.XINI, null, ScriptMode.DENY, false, ScriptMode.DENY,
                ScriptMode.DENY, null, false, List.of(), List.of(), symbols, List.of(), List.of(), List.of(), false);
    }

    @Test
    @DisplayName("a three-file load renders to a fixed text")
    void rendersGolden() {
        final XiniAuditReport report = audit(symbols(), "root.xini", ROOT, "mid.xini", MID, "base.xini", BASE);

        assertThat(report.render()).isEqualTo(GOLDEN);
    }

    @Test
    @DisplayName("an empty report renders its header and summary")
    void rendersEmpty() {
        assertThat(XiniAuditReport.of(List.of(), List.of(), List.of(), false).render()).isEqualTo("""
                xini-audit 1
                summary complete false contains-scripts false files 0 includes 0 scripts 0 overrides 0 secrets 0
                """);
    }

    @Test
    @DisplayName("strings are quoted, and controls, line and bidi controls and lone surrogates are escaped")
    void escapesStrings() {
        final String bidi = new String(new char[] {0x202A, 0x202E, 0x2066, 0x2069, 0x200E, 0x200F, 0x061C});
        final String written = "a\\b\"c\t\n\u0001\u007F\u0085\u009F\u00A0\u2028\u2029" + bidi
                + "\uD800z\uDC00\uD83D\uDE00\u00E9";
        final XiniAuditReport report = XiniAuditReport.of(List.of(), List.of(
                new AuditedInclude(FILE, 8, 2, 1, written, "b.xini", true, AuditedInclude.Outcome.FAILED, null,
                        IncludeEdgeInfo.Failure.UNREADABLE),
                new AuditedInclude(FILE, 30, 3, 1, "c.xini", "c.xini", false, AuditedInclude.Outcome.MISSING_OPTIONAL,
                        ResourceId.parse("mem:/c.xini"), null)), List.of(), true);

        assertThat(report.render()).isEqualTo("""
                xini-audit 1
                summary complete true contains-scripts false files 0 includes 2 scripts 0 overrides 0 secrets 0
                include from "mem:/a.xini" at 2:1 written "a\\\\b\\"c\\u{0009}\\u{000A}\\u{0001}\\u{007F}\
                \\u{0085}\\u{009F}\u00A0\\u{2028}\\u{2029}\\u{202A}\\u{202E}\\u{2066}\\u{2069}\\u{200E}\\u{200F}\
                \\u{061C}\\u{D800}z\\u{DC00}\uD83D\uDE00\u00E9" request "b.xini" optional true outcome failed \
                target none failure unreadable
                include from "mem:/a.xini" at 3:1 written "c.xini" request "c.xini" optional false \
                outcome missing-optional target "mem:/c.xini" failure none
                """);
    }

    @Test
    @DisplayName("masked symbols render as masked, host values as host value, other values typed")
    void rendersSymbolValues() {
        final XiniAuditReport report = XiniAuditReport.of(List.of(file(List.of(
                new AuditedFile.Symbol("A", XiniSymbols.Origin.HOST, true, null, true, true, false, false),
                new AuditedFile.Symbol("B", XiniSymbols.Origin.HOST, true, SymbolValue.ofString("QZJV"), false,
                        false, true, false),
                new AuditedFile.Symbol("C", XiniSymbols.Origin.FILE, true, SymbolValue.ofString("x\"y\u0001"),
                        false, true, false, true),
                new AuditedFile.Symbol("D", XiniSymbols.Origin.BUILT_IN, true, SymbolValue.ofLong(-25), false,
                        true, false, false),
                new AuditedFile.Symbol("E", XiniSymbols.Origin.FILE, true, SymbolValue.ofBool(true), false, true,
                        false, false),
                new AuditedFile.Symbol("F", null, false, null, false, true, false, false)))), List.of(), List.of(),
                true);

        assertThat(report.render()).isEqualTo("""
                xini-audit 1
                summary complete true contains-scripts false files 1 includes 0 scripts 0 overrides 0 secrets 0
                file "mem:/a.xini" rank 0 level xini module none
                  modes requested deny written false grant deny effective deny
                  content hash none raw-bytes false truncated false
                  symbol "A" origin host condition true reference false script false value masked
                  symbol "B" origin host condition false reference true script false value host value
                  symbol "C" origin file condition true reference false script true value "x\\"y\\u{0001}"
                  symbol "D" origin built-in condition true reference false script false value -25
                  symbol "E" origin file condition true reference false script false value true
                  symbol "F" origin none condition true reference false script false value undefined
                """);
    }

    @Test
    @DisplayName("the text does not depend on the default locale and uses line feeds only")
    void ignoresLocale() {
        final XiniAuditReport report = audit(symbols(), "root.xini", ROOT, "mid.xini", MID, "base.xini", BASE);
        final String root = report.render();
        final Locale saved = Locale.getDefault();
        final String turkish;
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            turkish = report.render();
        } finally {
            Locale.setDefault(saved);
        }

        assertAll(
                () -> assertThat(turkish).isEqualTo(root),
                () -> assertThat(root).doesNotContain("\r").startsWith("xini-audit 1\n").endsWith("\n")
                        .contains("item-function", "missing-optional"));
    }

    @Test
    @DisplayName("the text holds no secret, no host symbol value, no script text and no source line")
    void holdsNoValue() {
        final String marker = "QZJVWKZQ";
        final String root = """
                #xini 1
                #scripts allow
                #define DEF "QZJVWKZQ"
                script { extern fn f(s: string) -> string; fn plain() -> int = 1; }
                secret lit = "QZJVWKZQ"
                secret body = ${ "QZJVWKZQ" + "" }
                secret fn sf() -> string = "QZJVWKZQ"
                secret call = ${ host::f("QZJVWKZQ") }
                secret hs = ${HOSTSYM}
                secret ds = ${DEF}
                open = ${OPENSYM}
                plain = "QZJVWKZQ-plain"
                """;
        final XiniSymbols symbols = XiniSymbols.builder().define("HOSTSYM", marker).define("OPENSYM", marker)
                .build();
        final XiniAuditReport report = audit(symbols, "root.xini", root);
        final String text = report.render();
        final AuditedFile file = report.files().getFirst();

        assertAll(
                () -> assertThat(root).contains(marker),
                () -> assertThat(file.symbols()).filteredOn(symbol -> symbol.name().equals("OPENSYM"))
                        .extracting(AuditedFile.Symbol::value).containsExactly(SymbolValue.ofString(marker)),
                () -> assertThat(text).contains("\"lit\"", "\"sf\"", "\"call\"", "\"HOSTSYM\"", "\"OPENSYM\"",
                        "value host value", "value masked", "\"f\""),
                () -> {
                    for (int start = 0; start + 4 <= marker.length(); start++) {
                        assertThat(text).doesNotContain(marker.substring(start, start + 4));
                    }
                },
                () -> {
                    for (final String line : root.split("\n")) {
                        if (line.length() > 10) {
                            assertThat(text).doesNotContain(line);
                        }
                    }
                },
                () -> assertThat(text).doesNotContain("***"));
    }
}
