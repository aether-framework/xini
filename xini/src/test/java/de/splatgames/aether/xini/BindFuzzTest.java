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
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded record binding over arbitrary successfully parsed configuration text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindFuzzTest {

    /**
     * Maximum bytes admitted by one regression invocation.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * Marker planted by a secret seed.
     */
    @NotNull
    private static final String SECRET_MARKER = "qZ7vK9mR2pL4";

    /**
     * Complete set of facade codes record binding may currently report.
     */
    @NotNull
    private static final Set<String> ALLOWED_CODES = Set.of(
            "XINI5000", "XINI5001", "XINI5002", "XINI5003", "XINI5004", "XINI5007", "XINI5010",
            "XINI5050", "XINI5051", "XINI5052", "XINI5053", "XINI5054", "XINI5055", "XINI5057");

    @FuzzTest
    void bindNeverThrowsAnythingButXiniBindException(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String text = new String(bounded, StandardCharsets.UTF_8);
        final XiniLoadResult loaded = Xini.tryParse(text);
        if (loaded.hasErrors()) {
            return;
        }
        final XiniConfig config = loaded.config();
        verify(config.tryBind(Server.class));
        verify(config.section("server").tryBind(Server.class));
    }

    private static void verify(@NotNull final XiniResult<Server> result) {
        assertThat(result.codes()).allMatch(ALLOWED_CODES::contains);
        assertNoMarker(result.render());
        assertNoMarker(result.render(XiniRender.terminal()));
        assertNoMarker(result.toString());
        if (result.hasErrors()) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(result::valueOrThrow))
                    .isInstanceOf(XiniBindException.class);
        }
    }

    /**
     * Checks every four-character marker window in one bounded public representation.
     *
     * @param view public representation to inspect
     */
    private static void assertNoMarker(@NotNull final String view) {
        assertThat(view).hasSizeLessThanOrEqualTo(8_192);
        for (int index = 0; index <= SECRET_MARKER.length() - 4; index++) {
            assertThat(view).doesNotContain(SECRET_MARKER.substring(index, index + 4));
        }
    }

    /**
     * Fixed fuzz binding tree.
     *
     * @param host host text
     * @param port port number
     * @param motd optional text
     * @param values scalar list
     * @param tlsByName nested record map
     * @param raw masked untyped value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host, int port, @NotNull Optional<String> motd,
                         @NotNull List<Integer> values, @NotNull Map<String, Tls> tlsByName,
                         @NotNull XiniValue raw) {

        /**
         * Makes the secret seed exercise constructor-rejection masking with its real text.
         *
         * @param host host text
         * @param port port number
         * @param motd optional text
         * @param values scalar list
         * @param tlsByName nested record map
         * @param raw masked value
         * @throws IllegalArgumentException when the marker reaches the typed constructor
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Server {
            if (host.contains(SECRET_MARKER)) {
                throw new IllegalArgumentException(host);
            }
        }
    }

    /**
     * Fixed nested fuzz record.
     *
     * @param enabled enabled flag
     * @param cert certificate text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }
}
