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

package de.splatgames.aether.xini.store.export;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the export of generated configurations with invariant oracles.
 *
 * <p>The input bytes choose sections, keys, modifiers and values. Whatever is chosen, an export must not throw, a JSON
 * export must be written or refused with an export code and read back with raised limits, no secret marker may appear
 * under the default policy, and a revealed flattened export must load to the same values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportFuzzTest {

    private static final String MARKER = "ΩΞΨΣΦΛΜΠ";

    private static final int MAX_ENTRIES = 12;

    /**
     * Exports a generated configuration in both formats and checks the invariants.
     *
     * @param data fuzzed bytes that choose the configuration and the options
     */
    @FuzzTest(maxDuration = "30s")
    void exportKeepsItsInvariants(@NotNull final FuzzedDataProvider data) {
        final String source = source(data);
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(source);
        final XiniExport.Order order = data.consumeBoolean() ? XiniExport.Order.SORTED : XiniExport.Order.SOURCE;
        final int limit = data.consumeBoolean() ? data.consumeInt(1, 200) : XiniExport.DEFAULT_MAX_LENGTH;

        final ExportResult json = ExportFixtures.export(snapshot, XiniExport.json().withOrder(order)
                .withMaxLength(limit));
        if (json.isWritten()) {
            assertThat(json.text().length()).isLessThanOrEqualTo(limit);
            assertThat(Json.read(json.text(), JsonLimits.defaults().withMaxDepth(4_000)).isSuccess()).isTrue();
            assertThat(json.text()).doesNotContain(MARKER.substring(0, 4));
        } else {
            assertThat(json.diagnostics()).allSatisfy(diagnostic -> assertThat(diagnostic.code().id())
                    .startsWith("XINI41"));
        }

        final XiniExport reveal = XiniExport.flatXini().withOrder(order).withSecrets(XiniExport.Secrets.REVEAL);
        final ExportResult flat = ExportFixtures.export(snapshot, reveal);
        if (flat.isWritten()) {
            assertSameValues(snapshot, ExportFixtures.load(flat.text()));
        } else {
            assertThat(flat.diagnostics()).allSatisfy(diagnostic -> assertThat(diagnostic.code().id())
                    .startsWith("XINI41"));
        }
        final ExportResult masked = ExportFixtures.export(snapshot, XiniExport.flatXini().withOrder(order));
        if (masked.isWritten()) {
            assertThat(masked.text()).doesNotContain(MARKER.substring(0, 4));
        }
    }

    @NotNull
    private static String source(@NotNull final FuzzedDataProvider data) {
        final StringBuilder source = new StringBuilder("#xini 1\n");
        final int count = data.consumeInt(0, MAX_ENTRIES);
        for (int index = 0; index < count; index++) {
            if (data.consumeBoolean()) {
                source.append(data.consumeBoolean() ? "secret " : "").append("[s").append(data.consumeInt(0, 2))
                        .append("]\n");
            }
            final boolean secret = data.consumeBoolean();
            source.append(secret ? "secret " : "").append(data.consumeBoolean() ? "read-only " : "")
                    .append('k').append(data.consumeInt(0, 5));
            switch (data.consumeInt(0, 7)) {
                case 0 -> source.append(": int = ").append(data.consumeInt(-1_000, 1_000));
                case 1 -> source.append(": string = \"").append(secret ? MARKER : text(data)).append('"');
                case 2 -> source.append(": boolean = ").append(data.consumeBoolean());
                case 3 -> source.append(": List<int> = [").append(data.consumeInt(0, 9)).append(", 2]");
                case 4 -> source.append(": double = 1.5");
                case 5 -> source.append(": decimal = ").append(data.consumeInt(0, 99)).append(".50");
                case 6 -> source.append(" = 40t");
                default -> source.append(": Map<string, int> = {a = ").append(data.consumeInt(0, 9)).append('}');
            }
            source.append('\n');
        }
        return source.toString();
    }

    @NotNull
    private static String text(@NotNull final FuzzedDataProvider data) {
        final StringBuilder text = new StringBuilder();
        for (final char unit : data.consumeAsciiString(8).toCharArray()) {
            if (Character.isLetterOrDigit(unit)) {
                text.append(unit);
            }
        }
        return text.toString();
    }

    private static void assertSameValues(@NotNull final XiniResolvedSnapshot original,
                                         @NotNull final XiniResolvedSnapshot reloaded) {
        final Map<String, ResolvedEntry> actual = new HashMap<>();
        for (final ResolvedEntry entry : reloaded.entries()) {
            actual.put(entry.path().toString(), entry);
        }
        assertThat(actual).hasSameSizeAs(original.entries());
        for (final ResolvedEntry entry : original.entries()) {
            final ResolvedEntry after = actual.get(entry.path().toString());
            assertThat(after).as(entry.path().toString()).isNotNull();
            final XiniValue before = reveal(entry.value());
            final XiniValue now = reveal(after.value());
            assertThat(now.toJava()).isEqualTo(before.toJava());
            assertThat(now.type()).isEqualTo(before.type());
        }
    }

    @NotNull
    private static XiniValue reveal(@Nullable final XiniValue value) {
        java.util.Objects.requireNonNull(value, "value");
        return SecretPayloads.unmask(value);
    }
}
