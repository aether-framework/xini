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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that secrecy contributed by another file protects every per-file model view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CrossFileSecretTest {

    @Test
    @DisplayName("an included file makes a malformed value in its includer secret")
    void includedFileProtectsIncluder() {
        final String marker = "Q7mK9\\qZ2x";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword = \"" + marker + "\"\n",
                "base.xini", "#xini 1\nsecret [db]\nseed = 0\n"), "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/input.xini");
    }

    @Test
    @DisplayName("an including file makes a malformed value in its include secret")
    void includerProtectsIncludedFile() {
        final String marker = "P8vL4\\qN6w";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nsecret [db]\nowner = root\n",
                "base.xini", "#xini 1\n[db]\npassword = \"" + marker + "\"\n"),
                "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/base.xini");
    }

    @Test
    @DisplayName("an XINI secret and declared type protect a mismatching included INI value")
    void xiniProtectionMasksIncludedIniValue() {
        final String marker = "R6tM3kV9pX";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret [db]\nport: int = 1\n",
                "local.ini", "[db]\nport = \"" + marker + "\"\n"), "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/local.ini");
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(de.splatgames.aether.xini.model.path.XiniPath.of("db", "port"));
        assertThat(entry).isNotNull();
        assertThat(entry.provenance()).allSatisfy(provenance ->
                assertThat(provenance.declaration().isSecret()).isTrue());
    }

    @Test
    @DisplayName("a secret XINI type declaration wraps a conforming included INI value")
    void xiniProtectionWrapsConformingIncludedIniValue() {
        final String local = "[db]\nport = 5432\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret [db]\nport: int = 1\n",
                "local.ini", local), "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/local.ini")));
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(de.splatgames.aether.xini.model.path.XiniPath.of("db", "port"));
        final int valueStart = local.indexOf("5432");

        assertThat(entry).isNotNull();
        assertThat(entry.value()).isInstanceOf(XiniValue.Secret.class);
        assertThat(SecretPayloads.reveal((XiniValue.Secret) entry.value())).isInstanceOf(XiniValue.Int.class);
        assertThat(entries.maskedRanges()).anySatisfy(range -> {
            assertThat(range.start()).isLessThanOrEqualTo(valueStart);
            assertThat(range.end()).isGreaterThanOrEqualTo(valueStart + "5432".length());
        });
    }

    @Test
    @DisplayName("a windows file is masked whatever case it gives the secret names of another file")
    void windowsSpellingIsMasked() {
        final String marker = "W3nZ8pL5vT";
        final String other = "X4oA9qM6wU";
        final String local = "[db]\nPASSWORD = " + marker + "\nPassWord = " + marker + "\n"
                + "[Vault]\nToken = " + other + "\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\n[DB]\nsecret password = seed\nopen = 1\n"
                        + "secret [VAULT]\nseed = 0\n",
                "local.ini", local), "input.xini", options -> options.withProfile(XiniProfile.WINDOWS));

        assertSecretLoad(load, marker, "mem:/local.ini");
        assertSecretLoad(load, other, "mem:/local.ini");
        assertSecretEntry(load, XiniPath.of("db", "PASSWORD"), marker);
        assertSecretEntry(load, XiniPath.of("Vault", "Token"), other);
        final ResolvedEntry open = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("DB", "open"));
        assertThat(open).isNotNull();
        assertThat(open.value()).isNotInstanceOf(XiniValue.Secret.class);
    }

    @Test
    @DisplayName("an ignored windows entry defines nothing and stays masked")
    void windowsIgnoredEntriesAreMasked() {
        final String leading = "L5kD2rN8vB";
        final String repeated = "R7pG4tJ9xC";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret Top = seed\n[DB]\nsecret password = seed\n"
                        + "secret [Vault]\nseed = 0\n",
                "local.ini", "TOP = " + leading + "\n[db]\nopen = 1\n[vault]\nopen = 1\n[Db]\nPASSWORD = " + repeated
                        + "\n[VAULT]\nToken = " + repeated + "\n"),
                "input.xini", options -> options.withProfile(XiniProfile.WINDOWS));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertSecretLoad(load, leading, "mem:/local.ini");
        assertSecretLoad(load, repeated, "mem:/local.ini");
        final String local = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()).documents().stream()
                .filter(document -> document.unit().name().equals("mem:/local.ini")).findFirst().orElseThrow().text();
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/local.ini")));
        assertThat(entries.maskedRanges()).extracting(range -> local.substring(range.start(), range.end()))
                .containsExactly(" " + leading, " 1", " " + repeated, " " + repeated);
        assertThat(snapshot.paths()).containsExactlyInAnyOrder(XiniPath.of("Top"), XiniPath.of("DB", "password"),
                XiniPath.of("Vault", "seed"), XiniPath.of("db", "open"), XiniPath.of("vault", "open"));
    }

    @Test
    @DisplayName("a configparser file is masked whatever case it gives the secret key of another file")
    void configparserSpellingIsMasked() {
        final String marker = "Y5rB2sN7xV";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret Password = seed\n[db]\nsecret Token = seed\n",
                "local.ini", "PASSWORD = " + marker + "\npassword = " + marker + "\n[db]\nTOKEN = " + marker + "\n"),
                "input.xini", options -> options.withProfile(XiniProfile.CONFIGPARSER));

        assertSecretLoad(load, marker, "mem:/local.ini");
        assertSecretEntry(load, XiniPath.of("password"), marker);
        assertSecretEntry(load, XiniPath.of("db", "token"), marker);
    }

    @Test
    @DisplayName("a secret section covers differently spelled sections below it and unreadable keys")
    void secretSectionCoversSpelledChildren() {
        final String marker = "Z6sC3tP8yW";
        final String local = "[db.Main]\n= " + marker + "\nkey = " + marker + "\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret [DB]\nseed = 0\n",
                "local.ini", local), "input.xini",
                options -> options.withProfile(XiniProfile.WINDOWS).withIniSectionSeparator('.'));
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/local.ini")));

        assertThat(entries.maskedRanges()).hasSize(2);
        assertSecretEntry(load, XiniPath.of("db", "Main", "key"), marker);
    }

    @Test
    @DisplayName("the reference profile and case-sensitive sections share no secrecy by case")
    void differentNamesStayVisible() {
        final Map<String, String> files = Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret [DB]\npassword = seed\n",
                "local.ini", "[db]\npassword = visible\n");
        for (final XiniProfile profile : List.of(XiniProfile.INI_1, XiniProfile.CONFIGPARSER)) {
            final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options.withProfile(profile));
            final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), ResourceId.parse("mem:/local.ini")));

            assertThat(entries.maskedRanges()).as(profile.id()).isEmpty();
        }
    }

    /**
     * Checks that one resolved entry is secret in itself, at every declaration and in its string form.
     *
     * @param load load fixture
     * @param path model path of the entry
     * @param marker value text that must not appear
     */
    private static void assertSecretEntry(@NotNull final ModelLoads.Load load, @NotNull final XiniPath path,
                                          @NotNull final String marker) {
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).find(path);
        assertThat(entry).isNotNull();
        assertThat(entry.value()).isInstanceOf(XiniValue.Secret.class);
        assertThat(entry.toString()).doesNotContain(marker);
        assertThat(entry.provenance()).allSatisfy(provenance -> {
            assertThat(provenance.declaration().isSecret()).isTrue();
            assertThat(provenance.declaration().toString()).doesNotContain(marker);
        });
    }

    @Test
    @DisplayName("a secret sibling include masks a malformed value in another sibling")
    void siblingIncludeProtectsSiblingValue() {
        final String marker = "S4qH8\\qT2z";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\nsecret [db]\nseed = 0\n",
                "b.xini", "#xini 1\n[db]\npassword = \"" + marker + "\"\n"), "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/b.xini");
    }

    @Test
    @DisplayName("override diagnostics do not disclose secret values across two files")
    void overrideDiagnosticsRedactSecretValuesAtBothSites() {
        assertOverrideSecretDiagnostic("XINI1602", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nhook = ${ 2 }\n",
                "base.xini", "#xini 1\nsecret open hook = ${ \"K2aM7qV4nP\" }\n"),
                "input.xini", options -> options), "K2aM7qV4nP");
        assertOverrideSecretDiagnostic("XINI1603", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\noverride hook = ${ 2 }\n",
                "base.xini", "#xini 1\nsecret open('other.xini') hook = \"L8rT3wX6zB\"\n"),
                "input.xini", options -> options), "L8rT3wX6zB");
        assertOverrideSecretDiagnostic("XINI1604", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[s]\nport = 2\n",
                "base.xini", "#xini 1\nfinal [s]\nsecret port = \"N5cH9jQ2vR\"\n"),
                "input.xini", options -> options), "N5cH9jQ2vR");
        assertOverrideSecretDiagnostic("XINI1606", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nrequired port: int\n",
                "base.xini", "#xini 1\nsecret port = \"P4dK8sW1yF\"\n"),
                "input.xini", options -> options), "P4dK8sW1yF");
        assertOverrideSecretDiagnostic("XINI1611", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\nsecret open hook = ${ \"R7mV2xC5qL\" }\n",
                "b.xini", "#xini 1\noverride hook = ${ 2 }\n"), "input.xini", options -> options), "R7mV2xC5qL");
        assertOverrideSecretDiagnostic("XINI1613", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nlocal token = 2\n",
                "base.xini", "#xini 1\nsecret token = \"S3nB6pD8hJ\"\n"),
                "input.xini", options -> options), "S3nB6pD8hJ");
        assertOverrideSecretDiagnostic("XINI1312", ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\noverride token = 2\n",
                "base.xini", "#xini 1\nsecret deprecated(\"removed\") token = \"T9fG4kM7rQ\"\n"),
                "input.xini", options -> options), "T9fG4kM7rQ");
    }

    @Test
    @DisplayName("an inactive root secret header contributes no protection to an included file")
    void inactiveRootProtectionDoesNotMaskIncludedValue() {
        final String included = "#xini 1\n[s]\npassword = visible\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n#if false\nsecret [s]\n#endif\n",
                "base.xini", included), "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/base.xini")));
        final int valueStart = included.indexOf("visible");

        assertAll(
                () -> assertThat(entries.declarations()).singleElement()
                        .satisfies(declaration -> assertThat(declaration.isSecret()).isFalse()),
                () -> assertThat(entries.maskedRanges()).noneMatch(range -> range.start() <= valueStart
                        && range.end() >= valueStart + "visible".length()));
    }

    @Test
    @DisplayName("a root secret header masks an inactive entry in an included file")
    void rootProtectionMasksInactiveIncludedEntry() {
        final String marker = "inactive-secret";
        final String included = """
                #xini 1
                #if false
                [s]
                password = %s
                #endif
                """.formatted(marker);
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nsecret [s]\nseed = 0\n",
                "base.xini", included), "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/base.xini")));
        final int valueStart = included.indexOf(marker);

        assertAll(
                () -> assertThat(entries.declarations()).isEmpty(),
                () -> assertThat(entries.inactive()).extracting(Declaration::path)
                        .containsExactly(de.splatgames.aether.xini.model.path.XiniPath.of("s", "password")),
                () -> assertThat(entries.maskedRanges()).anySatisfy(range -> {
                    assertThat(range.start()).isLessThanOrEqualTo(valueStart);
                    assertThat(range.end()).isGreaterThanOrEqualTo(valueStart + marker.length());
                }));
    }

    @Test
    @DisplayName("a secret header keeps a non-running script warning outside its value mask")
    void secretHeaderProtectsTheScriptsWillNotRunDiagnostic() {
        final String marker = "${1 + 2}";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword = " + marker + "\n",
                "base.xini", "#xini 1\nsecret [db]\nseed = 0\n"), "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/input.xini");
    }

    @Test
    @DisplayName("a secret definition in an included file protects its includer")
    void includedDefinitionProtectsIncluder() {
        final String marker = "D7pK4\\qW9m";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword = \"" + marker + "\"\n",
                "base.xini", "#xini 1\n[db]\nsecret password = \"seed\"\n"), "input.xini", options -> options);

        assertSecretLoad(load, marker, "mem:/input.xini");
    }

    @Test
    @DisplayName("a foreign secret header does not mask a local included definition")
    void localIncludedDefinitionIsNotMaskedByForeignSecretHeader() {
        final String base = "#xini 1\n[s]\nlocal x = 1\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nsecret [s]\ny = 2\n",
                "base.xini", base), "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/base.xini")));
        final Declaration declaration = entries.find(de.splatgames.aether.xini.model.path.XiniPath.of("s", "x"))
                .getFirst();
        final int valueStart = base.lastIndexOf("1");

        assertThat(declaration.isSecret()).isFalse();
        assertThat(declaration.value()).isNotInstanceOf(XiniValue.Secret.class);
        assertThat(entries.maskedRanges()).noneMatch(range -> range.start() <= valueStart
                && range.end() >= valueStart + 1);
    }

    @Test
    @DisplayName("a foreign secret header masks every duplicated INI value")
    void foreignSecretHeaderMasksDuplicateIniValues() {
        final String local = "[db]\npassword = ini-secret\npassword = ini-secret\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'local.ini'\nsecret [db]\nseed = 0\n",
                "local.ini", local), "input.xini", options -> options);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/local.ini")));
        final int firstValue = local.indexOf("ini-secret");
        final int secondValue = local.indexOf("ini-secret", firstValue + 1);
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(entries.declarations()).allSatisfy(declaration -> {
            assertThat(declaration.isSecret()).isTrue();
            assertThat(declaration.value()).isInstanceOf(XiniValue.Secret.class);
        });
        assertThat(entries.maskedRanges().stream().anyMatch(range -> range.start() <= firstValue
                && range.end() >= firstValue + "ini-secret".length())).isTrue();
        assertThat(entries.maskedRanges().stream().anyMatch(range -> range.start() <= secondValue
                && range.end() >= secondValue + "ini-secret".length())).isTrue();
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI1202");
    }

    /**
     * Requires one named override diagnostic while checking its complete load for marker disclosure.
     *
     * @param code diagnostic code expected from the override rule
     * @param load load fixture
     * @param marker value-only marker
     */
    private static void assertOverrideSecretDiagnostic(@NotNull final String code, @NotNull final ModelLoads.Load load,
                                                       @NotNull final String marker) {
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains(code);
        assertSecretLoad(load, marker, markerFile(load, marker));
    }

    /**
     * Locates the canonical source name containing the marker.
     *
     * @param load load fixture
     * @param marker value-only marker
     * @return canonical source name
     */
    @NotNull
    private static String markerFile(@NotNull final ModelLoads.Load load, @NotNull final String marker) {
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        return graph.documents().stream().filter(document -> document.text().contains(marker)).findFirst()
                .orElseThrow(() -> new AssertionError("missing marker in fixture")).unit().name();
    }

    /**
     * Demands one load and checks marker masking in the named file and in every diagnostic component.
     *
     * @param load load fixture
     * @param marker value-only marker
     * @param markerFile canonical name of the file containing the marker
     */
    private static void assertSecretLoad(@NotNull final ModelLoads.Load load, @NotNull final String marker,
                                         @NotNull final String markerFile) {
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final List<Span> masks = new ArrayList<>();
        final boolean[] markerCovered = {false};
        for (final XiniDocument document : graph.documents()) {
            final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                    new FileKey(load.key(), document.image().resource()));
            assertThat(entries.maskedRangesComplete()).isTrue();
            masks.addAll(entries.maskedRanges());
            if (document.unit().name().equals(markerFile)) {
                final int markerStart = document.text().indexOf(marker);
                assertThat(markerStart).isNotNegative();
                final int markerEnd = markerStart + marker.length();
                markerCovered[0] = entries.maskedRanges().stream().anyMatch(range -> range.start() <= markerStart
                        && range.end() >= markerEnd);
            }
        }
        assertThat(markerCovered[0]).isTrue();

        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).isNotEmpty();
        for (final Diagnostic diagnostic : diagnostics) {
            assertWindowsAbsent(diagnostic.message().toPlainString(), marker);
            diagnostic.notes().forEach(note -> assertWindowsAbsent(note.message().toPlainString(), marker));
            diagnostic.suggestions().forEach(suggestion -> {
                assertWindowsAbsent(suggestion.message().toPlainString(), marker);
                suggestion.edits().forEach(edit -> {
                    assertWindowsAbsent(edit.replacement(), marker);
                    for (final Span mask : masks) {
                        if (mask.unit().equals(edit.span().unit())) {
                            assertThat(edit.span().end() <= mask.start() || edit.span().start() >= mask.end()).isTrue();
                        }
                    }
                });
            });
            diagnostic.labels().forEach(label -> {
                if (label.message() != null) {
                    assertWindowsAbsent(label.message().toPlainString(), marker);
                }
                for (final Span mask : masks) {
                    if (mask.unit().equals(label.span().unit())) {
                        assertThat(label.span().end() <= mask.start() || label.span().start() >= mask.end()).isTrue();
                    }
                }
            });
        }
    }

    /**
     * Rejects every four-character window of a marker from one diagnostic text.
     *
     * @param text diagnostic text
     * @param marker value-only marker
     */
    private static void assertWindowsAbsent(@NotNull final String text, @NotNull final String marker) {
        for (int index = 0; index <= marker.length() - 4; index++) {
            assertThat(text).doesNotContain(marker.substring(index, index + 4));
        }
    }
}
