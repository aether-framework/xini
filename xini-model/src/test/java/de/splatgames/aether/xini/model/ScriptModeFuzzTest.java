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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes marker and script-mode interpretation under finite inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptModeFuzzTest {

    @Test
    @DisplayName("committed fuzz seeds place their fallback selector after the XINI document")
    void committedSeedsReachTheirFallbackModes() throws IOException {
        final byte[] deny = Files.readAllBytes(seed("valid-deny"));
        final byte[] text = Files.readAllBytes(seed("valid-text"));
        final byte[] allow = Files.readAllBytes(seed("valid-allow"));
        final byte[] trailing = Files.readAllBytes(seed("trailing-word"));
        final byte[] repeated = Files.readAllBytes(seed("repeated-directive"));
        final byte[] body = Files.readAllBytes(seed("body-directive"));
        final byte[] spelling = Files.readAllBytes(seed("case-and-quoted"));
        final byte[] conditional = Files.readAllBytes(seed("conditional-directive"));

        assertThat(new String(deny, 0, deny.length - 1, StandardCharsets.UTF_8))
                .startsWith("#xini 1\n#scripts deny");
        assertThat(new String(text, 0, text.length - 1, StandardCharsets.UTF_8))
                .startsWith("#xini 1\n#scripts text");
        assertThat(new String(allow, 0, allow.length - 1, StandardCharsets.UTF_8))
                .startsWith("#xini 1\n#scripts allow");
        assertThat(new String(trailing, 0, trailing.length - 1, StandardCharsets.UTF_8))
                .contains("#scripts allow now");
        assertThat(new String(repeated, 0, repeated.length - 1, StandardCharsets.UTF_8))
                .contains("#scripts text\n#scripts allow");
        assertThat(new String(body, 0, body.length - 1, StandardCharsets.UTF_8))
                .contains("x = 1\n#scripts allow");
        assertThat(new String(spelling, 0, spelling.length - 1, StandardCharsets.UTF_8))
                .contains("#scripts ALLOW\n#scripts \"allow\"");
        assertThat(new String(conditional, 0, conditional.length - 1, StandardCharsets.UTF_8))
                .contains("#if DEBUG\n#scripts allow\n#endif");
        assertThat(Byte.toUnsignedInt(deny[deny.length - 1]) % 3).isZero();
        assertThat(Byte.toUnsignedInt(text[text.length - 1]) % 3).isEqualTo(1);
        assertThat(Byte.toUnsignedInt(allow[allow.length - 1]) % 3).isEqualTo(2);
    }

    @FuzzTest
    void arbitraryBytesRespectScriptMode(@NotNull final FuzzedDataProvider data) {
        final ScriptMode fallback = mode(data.consumeInt(0, 2));
        final byte[] input = data.consumeRemainingAsBytes();
        final byte[] bounded = input.length <= 4_096 ? input : Arrays.copyOf(input, 4_096);
        final ModelLoads.Load load = load(bounded, fallback);
        final FileKey file = new FileKey(load.key(), load.key().root());
        final XiniHeader header = load.evaluator().get(XiniModelQueries.HEADER, file);
        final EffectiveScriptMode effective = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file);
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(rank(effective.effective())).isLessThanOrEqualTo(rank(header.scriptRequest()));
        assertThat(rank(effective.effective())).isLessThanOrEqualTo(rank(fallback));
        if (fallback == ScriptMode.DENY) {
            assertThat(entries.declarations()).allSatisfy(declaration -> {
                if (declaration.value() instanceof final XiniValue.Script script) {
                    assertThat(script.script().source()).isEmpty();
                }
            });
        }
        if (effective.effective() == ScriptMode.ALLOW) {
            assertThat(load.evaluator().get(XiniModelQueries.DOCUMENT, file).text()).contains("#scripts allow");
        }
        assertThat(diagnostics).allSatisfy(diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI2015")).hasSizeLessThan(2);
        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0241")).hasSizeLessThan(2);
        if (effective.effective() == ScriptMode.ALLOW) {
            assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI2015"));
        }

        final ModelLoads.Load repeated = load(bounded, fallback);
        final FileKey repeatedFile = new FileKey(repeated.key(), repeated.key().root());
        assertThat(repeated.evaluator().get(XiniModelQueries.HEADER, repeatedFile)).isEqualTo(header);
        assertThat(repeated.evaluator().get(XiniModelQueries.SCRIPT_MODE, repeatedFile)).isEqualTo(effective);
        assertThat(repeated.evaluator().get(XiniModelQueries.FILE_ENTRIES, repeatedFile)).isEqualTo(entries);
        assertThat(repeated.evaluator().get(XiniModelQueries.SNAPSHOT, repeated.key())).isEqualTo(snapshot);
        assertThat(repeated.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, repeated.key(), Accumulator.DIAGNOSTICS)).isEqualTo(diagnostics);
    }

    /**
     * Resolves one committed replay seed.
     *
     * @param name seed file name
     * @return project-relative seed path
     */
    @NotNull
    private static Path seed(@NotNull final String name) {
        return Path.of("src/test/resources/de/splatgames/aether/xini/model/ScriptModeFuzzTestInputs",
                "arbitraryBytesRespectScriptMode", name);
    }

    /**
     * Builds one bounded arbitrary-byte load with a host fallback.
     *
     * @param bytes root bytes
     * @param fallback host fallback mode
     * @return model load fixture
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final byte[] bytes, @NotNull final ScriptMode fallback) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 4_096);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("app.xini", bytes), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withScriptCeiling(ScriptCeiling.of(fallback));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new ModelLoads.Load(key, evaluator, options);
    }

    /**
     * Returns one mode by stable explicit index.
     *
     * @param index index from zero through two
     * @return corresponding mode
     */
    @NotNull
    private static ScriptMode mode(final int index) {
        return switch (index) {
            case 0 -> ScriptMode.DENY;
            case 1 -> ScriptMode.TEXT;
            default -> ScriptMode.ALLOW;
        };
    }

    /**
     * Returns the strictness rank of one mode.
     *
     * @param mode script mode
     * @return zero for deny, one for text or two for allow
     */
    private static int rank(@NotNull final ScriptMode mode) {
        return switch (mode) {
            case DENY -> 0;
            case TEXT -> 1;
            case ALLOW -> 2;
        };
    }
}
