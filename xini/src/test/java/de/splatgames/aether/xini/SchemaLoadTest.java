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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies schema integration in immutable reusable loaders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaLoadTest {

    @Test
    @DisplayName("Loader validation merges constraint, unknown and type errors in source order.")
    void loaderCollectsSchemaDiagnosticsAfterLanguageChecks() {
        final XiniKey<Integer> port = XiniKey.ofInt("server.port")
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
        final XiniSchema schema = XiniSchema.of(port, XiniKey.ofEnum("log.level", Level.class));
        final XiniLoadResult result = load(schema, UnknownKeys.ERROR, """
                #xini 1
                [server]
                port = 70000
                prot = 8080
                [log]
                level = "verbose"
                """);

        assertThat(result.codes()).containsExactly("XINI5062", "XINI5063", "XINI5061");
        assertThat(result.diagnostics()).extracting(XiniDiagnostic::line).containsExactly(3, 4, 6);
        assertThat(result.diagnostics()).extracting(XiniDiagnostic::column).containsExactly(8, 1, 9);
    }

    @Test
    @DisplayName("Unknown warning policy retains a successful usable configuration.")
    void warningPolicySucceedsWithDiagnostic() {
        final XiniLoadResult result = load(XiniSchema.of(XiniKey.ofInt("a")), UnknownKeys.WARN,
                "#xini 1\na = 1\nb = 2\n");

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.codes()).containsExactly("XINI5063");
        assertThat(result.config().getInt("a")).isEqualTo(1);
        assertThat(result.diagnostics().getFirst().severity()).isEqualTo(XiniDiagnostic.Severity.WARNING);
    }

    @Test
    @DisplayName("Allow policy suppresses unknown diagnostics while retaining declared checks.")
    void allowPolicySuppressesOnlyUnknownKeys() {
        final XiniLoadResult result = load(XiniSchema.of(XiniKey.ofInt("a")), UnknownKeys.ALLOW,
                "#xini 1\na = \"wrong\"\nb = 2\n");

        assertThat(result.codes()).containsExactly("XINI5061");
    }

    @Test
    @DisplayName("Computed keys are skipped by schema checks but remain denied by typed-key getters.")
    void computedKeysAreDeferred() {
        final XiniKey<Integer> port = XiniKey.ofInt("port").check(value -> value > 0, "be positive");
        final XiniLoadResult result = load(XiniSchema.of(port), UnknownKeys.ERROR,
                "#xini 1\nport = ${ 1 + 1 }\n");

        assertThat(result.hasErrors()).isFalse();
        assertThatThrownBy(() -> result.config().get(port)).isInstanceOf(XiniScriptDeniedException.class)
                .satisfies(exception -> assertThat(((XiniScriptDeniedException) exception).code())
                        .isEqualTo("XINI5004"));
    }

    @Test
    @DisplayName("A language error suppresses schema validation until the language input is repaired.")
    void languageErrorsSuppressSchemaValidation() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("required"));
        final XiniLoadResult malformed = load(schema, UnknownKeys.ERROR, "#xini 1\na = [\n");
        final XiniLoadResult repaired = load(schema, UnknownKeys.ERROR, "#xini 1\na = []\n");

        assertThat(malformed.hasErrors()).isTrue();
        assertThat(malformed.codes()).noneMatch(code -> code.startsWith("XINI506"));
        assertThat(repaired.codes()).contains("XINI5060", "XINI5063");
    }

    @Test
    @DisplayName("Schema diagnostics share the configured error limit and one omission note.")
    void schemaErrorsUseLoaderReportLimit() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("a"), XiniKey.ofInt("b"));
        final XiniLoadResult result = Xini.loader()
                .limits(XiniLimits.defaults().withMaxErrors(1))
                .schema(schema).tryLoad(XiniSource.text("app.xini", "#xini 1\n"));

        assertThat(result.codes()).containsExactly("XINI5060", "XINI5010");
    }

    @Test
    @DisplayName("Builder replacement, no-schema policy and copied loaders follow last-call semantics.")
    void builderCopiesAndReplacesValidationOptions() {
        final XiniSchema first = XiniSchema.of(XiniKey.ofInt("a"));
        final XiniSchema second = XiniSchema.of(XiniKey.ofInt("b"));
        final XiniLoader withoutSchema = Xini.loader().unknownKeys(UnknownKeys.ERROR).build();
        final XiniLoader loader = Xini.loader().schema(first).schema(second)
                .unknownKeys(UnknownKeys.ERROR).build();

        assertThat(withoutSchema.tryLoad(XiniSource.text("app.xini", "#xini 1\nx = 1\n")).hasErrors())
                .isFalse();
        assertThat(loader.tryLoad(XiniSource.text("app.xini", "#xini 1\nb = 1\n")).codes()).isEmpty();
        assertThat(loader.toBuilder().build().tryLoad(
                XiniSource.text("app.xini", "#xini 1\na = 1\n")).codes())
                .containsExactlyInAnyOrder("XINI5060", "XINI5063");
        assertThat(loader.toString()).contains("schema=1 keys, unknownKeys=ERROR");
        assertThat(withoutSchema.toString()).doesNotContain("unknownKeys");
    }

    /**
     * Loads text with one schema and policy.
     *
     * @param schema schema to install
     * @param handling unknown-key policy
     * @param text source text
     * @return non-throwing load result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final XiniSchema schema,
                                       @NotNull final UnknownKeys handling, @NotNull final String text) {
        return Xini.loader().schema(schema).unknownKeys(handling)
                .tryLoad(XiniSource.text("app.xini", text));
    }

    /**
     * Enum fixture for loader type diagnostics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Level {
        /**
         * Debug level.
         */
        DEBUG,
        /**
         * Information level.
         */
        INFO,
        /**
         * Warning level.
         */
        WARN
    }
}
