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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded schema loading and explicit validation over arbitrary UTF-8 text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaFuzzTest {

    /**
     * Maximum bytes admitted by one regression invocation.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * Maximum input bytes incorporated into the valid secret fixture.
     */
    private static final int MAX_SECRET_BYTES = 1_024;

    /**
     * Marker planted by every valid secret fixture.
     */
    @NotNull
    private static final String SECRET_MARKER = "qZ7vK9mR2pL4";

    /**
     * Binding and schema codes that validation may add to a successful language load.
     */
    @NotNull
    private static final Set<String> VALIDATION_CODES = Set.of(
            "XINI5000", "XINI5001", "XINI5002", "XINI5003", "XINI5004", "XINI5007", "XINI5010",
            "XINI5050", "XINI5051", "XINI5052", "XINI5053", "XINI5054", "XINI5055", "XINI5057",
            "XINI5060", "XINI5061", "XINI5062", "XINI5063");

    /**
     * Fixed schema that exercises scalar, rule, default and unknown-key paths.
     */
    @NotNull
    private static final XiniSchema FIXED = XiniSchema.of(
            XiniKey.ofInt("server.port").withDefault(8080).check(value -> value > 0, "be positive"),
            XiniKey.ofString("server.host"),
            XiniKey.ofBoolean("server.tls.enabled").optional());

    @Test
    @DisplayName("The secret fuzz seed reaches a redacted schema type failure.")
    void secretSeedReachesARedactedSchemaFailure() throws IOException {
        final XiniLoadResult result = Xini.loader().schema(FIXED).unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("secret.xini", secretSeed()));

        assertThat(result.codes()).containsExactly("XINI5061");
        assertNoMarker(result.render());
    }

    @FuzzTest
    @DisplayName("Arbitrary file content returns diagnostics rather than escaping an implementation exception.")
    void validateNeverThrowsForFileContent(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);
        final XiniLoadResult loaded = Xini.loader().schema(FIXED).unknownKeys(UnknownKeys.ERROR)
                .tryLoad(XiniSource.text("f.xini", text));
        assertCodes(loaded.codes());
        assertNoMarker(loaded.render());
        if (!loaded.hasErrors()) {
            final XiniResult<XiniSection> validated = FIXED.validate(loaded.config(), UnknownKeys.ERROR);
            assertThat(validated.codes()).allMatch(VALIDATION_CODES::contains);
            assertNoMarker(validated.render());
        }
        assertSecretRedaction(bounded);
    }

    /**
     * Reads the committed secret seed through the same UTF-8 path as fuzzing.
     *
     * @return seed text
     * @throws IOException if the test resource cannot be read
     */
    @NotNull
    private static String secretSeed() throws IOException {
        try (InputStream stream = java.util.Objects.requireNonNull(
                SchemaFuzzTest.class.getResourceAsStream(
                        "SchemaFuzzTestInputs/validateNeverThrowsForFileContent/secret.xini"), "secret seed")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Accepts language codes while requiring all facade-range codes to belong to validation.
     *
     * @param codes identifiers returned by a load
     */
    private static void assertCodes(@NotNull final java.util.List<String> codes) {
        assertThat(codes).allMatch(code -> code.matches("XINI\\d{4}")
                && (!code.startsWith("XINI5") || VALIDATION_CODES.contains(code)));
    }

    /**
     * Builds one valid secret value from fuzz data and checks its schema failure rendering.
     *
     * @param data bounded arbitrary bytes
     */
    private static void assertSecretRedaction(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_SECRET_BYTES ? data : Arrays.copyOf(data, MAX_SECRET_BYTES);
        final String payload = Base64.getEncoder().encodeToString(bounded) + SECRET_MARKER;
        final String source = """
                #xini 1
                secret password = "%s"
                """.formatted(payload);
        final XiniLoadResult result = Xini.loader().schema(XiniSchema.of(XiniKey.ofInt("password")))
                .tryLoad(XiniSource.text("secret.xini", source));

        assertThat(result.codes()).containsExactly("XINI5061");
        assertNoMarker(result.render());
    }

    /**
     * Checks every four-character marker window in one public representation.
     *
     * @param view rendered public view
     */
    private static void assertNoMarker(@NotNull final String view) {
        assertThat(view).hasSizeLessThanOrEqualTo(8_192);
        for (int index = 0; index <= SECRET_MARKER.length() - 4; index++) {
            assertThat(view).doesNotContain(SECRET_MARKER.substring(index, index + 4));
        }
    }
}
