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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs secret-redaction conformance cases and verifies the disclosure oracle's controls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretRedactionTest {

    /**
     * Root of directory-form secret cases.
     */
    @NotNull
    private static final Path SECRETS = ConformanceLayout.resolved().resolve("security").resolve("secrets");

    @TestFactory
    @DisplayName("secret values occur in no masked view")
    @NotNull
    Stream<DynamicNode> secrets() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(SECRETS, SecretCaseSubject.create()));
    }

    @Test
    @DisplayName("the secret corpus has manifests and no loose cases")
    void corpusIsComplete() throws IOException {
        final List<Path> cases = children(SECRETS);

        assertThat(cases).hasSizeGreaterThanOrEqualTo(27).allMatch(Files::isDirectory);
        assertThat(cases).allSatisfy(directory ->
                assertThat(directory.resolve(ConformanceLayout.MANIFEST)).isRegularFile());
    }

    @Test
    @DisplayName("every populated security child has a runner")
    void securityChildrenHaveRunners() throws IOException {
        final List<String> children = children(SECRETS.getParent()).stream()
                .map(path -> path.getFileName().toString())
                .toList();

        assertThat(children).isNotEmpty().isSubsetOf("secrets", "escape", "modes");
    }

    @Test
    @DisplayName("a secret computed key that runs stays masked in every export view")
    void evaluatedSecretComputedKeyStaysMasked() {
        final XiniSource source = XiniSource.text("input.xini",
                "#xini 1\n#scripts allow\nsecret k = ${ \"" + SecretViews.MARKER + "\" }\nplain = 1\n");
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(source);

        assertThat(result.hasErrors()).as(result.codes().toString()).isFalse();
        assertThat(result.config().entry("k").isComputed()).isTrue();
        assertThat(SecretViews.leaks(SecretViews.MARKER, result)).isEmpty();
        assertThat(result.config().snapshot().export(XiniExport.flatXini()
                .withComputed(XiniExport.Computed.EVALUATE).withSecrets(XiniExport.Secrets.REDACT)))
                .contains("plain").doesNotContain(SecretViews.MARKER);
    }

    @Test
    @DisplayName("a failing check and a dynamic read of a secret report their code and show no marker")
    void runtimeFailuresOfASecretStayMasked() throws IOException {
        final Map<String, String> expected = Map.of(
                "check-reads-secret-fails", "XINI3022",
                "dynamic-read-fails", "XINI3020");

        for (final Map.Entry<String, String> entry : expected.entrySet()) {
            final String text = Files.readString(SECRETS.resolve(entry.getKey()).resolve("input.xini"),
                    StandardCharsets.UTF_8);
            final XiniSource source = XiniSource.text("input.xini", text);
            final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build().tryLoad(source);

            final List<String> codes = new java.util.ArrayList<>(result.codes());
            if (codes.isEmpty()) {
                try {
                    result.config().getInt("r");
                } catch (final de.splatgames.aether.xini.exception.XiniException exception) {
                    codes.add(exception.code());
                    assertThat(SecretViews.leaksOfException(SecretViews.MARKER, "read", exception))
                            .as(entry.getKey() + " exception").isEmpty();
                }
            }
            assertThat(codes).as(entry.getKey()).contains(entry.getValue());
            assertThat(SecretViews.leaks(SecretViews.MARKER, result)).as(entry.getKey()).isEmpty();
            assertThat(SecretViews.containsWindow(result.render(), SecretViews.MARKER))
                    .as(entry.getKey() + " render").isFalse();
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a script beside a secret offers no name, a script without one does")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let %s = 1; %sx                        | a local
            let v = P { %sx: 1 }; 1                | a field
            %s * 4                                 | a key with its section
            self.%sx                               | a key
            """)
    void namesAreNotOfferedInASecretScript(@NotNull final String script, @NotNull final String what) {
        final String name = SecretViews.MARKER.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "_");
        final String text = "#xini 1\n#scripts allow\nscript { struct P { " + name + ": int } }\n" + name
                + ": int = 1\n%sv = ${ " + script.replace("%s", name) + " }\n";
        final XiniLoadResult open = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.replace("%sv", "v")));
        final XiniLoadResult secret = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("input.xini", text.replace("%sv", "secret v")));

        assertThat(open.render()).as(what).containsPattern("did you mean `" + name + "`|`self\\." + name + "`");
        assertThat(secret.hasErrors()).as(what).isTrue();
        assertThat(secret.render()).as(what).doesNotContain(name).doesNotContain("did you mean")
                .doesNotContain("with its section");
    }

    @Test
    @DisplayName("the oracle finds a partial marker")
    void oracleFindsAPieceOfTheMarker() {
        assertThat(SecretViews.containsWindow(
                "ab" + SecretViews.MARKER.substring(3, 9) + "cd", SecretViews.MARKER)).isTrue();
    }

    @Test
    @DisplayName("the oracle joins marker fragments split by colour escapes")
    void oracleStripsColour() {
        assertThat(SecretViews.containsWindow("\u001B[31mQZJV\u001B[0m", SecretViews.MARKER)).isTrue();
        assertThat(SecretViews.containsWindow("QZ\u001B[1mJV", SecretViews.MARKER)).isTrue();
    }

    @Test
    @DisplayName("the oracle ignores fixed masks")
    void oracleIgnoresTheMask() {
        assertThat(SecretViews.containsWindow("***", SecretViews.MARKER)).isFalse();
        assertThat(SecretViews.containsWindow("🮶", SecretViews.MARKER)).isFalse();
    }

    @Test
    @DisplayName("the inventory reports an unmasked source rendering")
    void oracleReportsAnUnmaskedView() {
        final String input = "#xini 1\nk = \"" + SecretViews.MARKER + "\" junk\n";

        assertThat(SecretViews.leaks(SecretViews.MARKER, Xini.tryLoad(XiniSource.text("input.xini", input))))
                .anyMatch(leak -> leak.startsWith("result.render"));
    }

    @Test
    @DisplayName("the audit oracle reports a typed row component that carries the marker")
    void auditOracleReportsARowComponent() {
        final XiniSource source = XiniSource.text("input.xini", "#xini 1\nregion = ${REGION}\n");

        assertThat(SecretViews.leaksOfAudit(SecretViews.MARKER,
                Xini.loader().define("REGION", SecretViews.MARKER).audit(source)))
                .containsExactly("audit.symbols[0].value: " + SecretViews.MARKER);
    }

    @Test
    @DisplayName("a fixture without a marker-bearing secret route is rejected")
    void controlRejectsAFixtureThatMissesTheSecret() {
        final byte[] input = ("#xini 1\nsecret k = 1\n; " + SecretViews.MARKER + "\n")
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> SecretCaseSubject.checkLoaded(
                "missing-control", Map.of("input.xini", input), "input.xini"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("no positive control");
    }

    @Test
    @DisplayName("a failed load without a marker-bearing diagnostic is rejected")
    void controlRejectsAFailedLoadWhoseDiagnosticMissesTheMarker() {
        final byte[] input = ("#xini 1\nsecret k = \"x\\q\"\nsecret j = \"" + SecretViews.MARKER + "\"\n")
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> SecretCaseSubject.checkLoaded(
                "failed-missing-control", Map.of("input.xini", input), "input.xini"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("no positive control");
    }

    @Test
    @DisplayName("a header coordinate does not accept a longer column")
    void headerCoordinatesRejectLongerColumns() {
        assertThat(SecretCaseSubject.hasRenderedCoordinate(
                "mem:/input.xini:3:13: error[XINI1001]: invalid escape", "mem:/input.xini:3:1")).isFalse();
    }

    @Test
    @DisplayName("an inactive unknown modifier never exposes its value")
    void inactiveUnknownModifierNeverExposesItsValue() {
        final String input = "#xini 1\n#if false\nSECRET k = \"" + SecretViews.MARKER
                + "\" junk\n#endif\nx = 1\n";
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("input.xini", input));

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.render()).doesNotContain(SecretViews.MARKER);
    }

    /**
     * Lists direct children in lexical order while closing the directory stream.
     *
     * @param directory directory to list
     * @return immutable direct children
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    @Unmodifiable
    private static List<Path> children(@NotNull final Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.sorted().toList();
        }
    }
}
