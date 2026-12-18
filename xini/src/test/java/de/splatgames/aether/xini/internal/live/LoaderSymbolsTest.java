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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests host definitions, environment allow-lists and override grants through the facade load path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoaderSymbolsTest {

    @Test
    void scalarDefinitionsDriveConditionalSelection() {
        final XiniConfig config = Xini.loader()
                .define("ENV", "production")
                .define("WORKERS", Runtime.getRuntime().availableProcessors())
                .define("DEBUG", false)
                .load(XiniSource.text("""
                        #xini 1
                        #if ENV == "production"
                        app.environment = production
                        #endif
                        #if WORKERS >= 1
                        pool.size = 64
                        #else
                        pool.size = 1
                        #endif
                        #if DEBUG
                        log.level = debug
                        #else
                        log.level = info
                        #endif
                        """));
        assertAll(
                () -> assertThat(config.getString("app.environment")).isEqualTo("production"),
                () -> assertThat(config.getInt("pool.size")).isEqualTo(64),
                () -> assertThat(config.getString("log.level")).isEqualTo("info"));
    }

    @Test
    void dottedAndReservedHostNamesAreAcceptedWhileMalformedNamesAreRefused() {
        final XiniConfig config = Xini.loader().define("a.b").define("os.family", "plan9")
                .load(XiniSource.text("#xini 1\n#if a.b && os.family == \"plan9\"\nok = true\n#endif\n"));
        assertThat(config.getBoolean("ok")).isTrue();
        for (final String name : List.of("a..b", ".a", "defined", "true")) {
            assertThatThrownBy(() -> Xini.loader().define(name)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void environmentValuesReplaceDefaultsAndAreReadForEveryLoad() {
        final AtomicReference<String> value = new AtomicReference<>("eu");
        final LoadSettings settings = LoadSettings.defaults()
                .withHostSymbols(XiniSymbols.builder().define("REGION", "us").build())
                .withEnvironmentNames(List.of("REGION"));
        final LoadRoot root = root("#xini 1\n#if REGION == \"eu\"\nregion = eu\n#else\nregion = other\n#endif\n");
        final XiniConfig first = config(LoadSession.load(settings, root, Cancellation.NONE, ignored -> value.get()));
        value.set("apac");
        final XiniConfig second = config(LoadSession.load(settings, root, Cancellation.NONE, ignored -> value.get()));
        assertThat(first.getString("region")).isEqualTo("eu");
        assertThat(second.getString("region")).isEqualTo("other");
    }

    @Test
    @DisplayName("reads an explicitly allowed PATH variable through the facade")
    void facadeReadsExplicitlyAllowedPathEnvironmentVariable() {
        assertThat(System.getenv("PATH")).isNotNull();
        final XiniConfig config = Xini.loader().defineFromEnvironment("PATH")
                .load(XiniSource.text("#xini 1\n#ifdef PATH\npath = present\n#endif\n"));
        assertThat(config.getString("path")).isEqualTo("present");
    }

    @Test
    void unsetOrMalformedEnvironmentValueLeavesTheBuilderDefault() {
        final LoadSettings settings = LoadSettings.defaults()
                .withHostSymbols(XiniSymbols.builder().define("REGION", "us").build())
                .withEnvironmentNames(List.of("REGION"));
        final LoadRoot root = root("#xini 1\n#if REGION == \"us\"\nok = true\n#endif\n");
        final XiniConfig unset = config(LoadSession.load(settings, root, Cancellation.NONE, ignored -> null));
        final XiniConfig malformed = config(LoadSession.load(settings, root, Cancellation.NONE,
                ignored -> "x\uD800"));
        assertThat(unset.getBoolean("ok")).isTrue();
        assertThat(malformed.getBoolean("ok")).isTrue();
    }

    @Test
    void fileCanRemoveOnlyAnExplicitlyOverridableHostSymbol() {
        final XiniSource source = XiniSource.text("#xini 1\n#undef DEBUG\nvalue = kept\n");
        final XiniConfig allowed = Xini.loader().define("DEBUG").overridableSymbols("DEBUG").load(source);
        final XiniLoadResult refused = Xini.loader().define("DEBUG").tryLoad(source);
        assertThat(allowed.getString("value")).isEqualTo("kept");
        assertThat(refused.codes()).contains("XINI1703");
    }

    /**
     * Creates a facade configuration from a successful internal outcome.
     *
     * @param outcome successful load outcome
     * @return facade configuration over the outcome state
     */
    @NotNull
    private static XiniConfig config(@NotNull final LoadOutcome outcome) {
        assertThat(outcome.isLoaded()).isTrue();
        return new LiveConfig(outcome.state());
    }

    /**
     * Creates one UTF-8 in-memory root.
     *
     * @param text root text
     * @return immutable root descriptor
     */
    @NotNull
    private static LoadRoot root(@NotNull final String text) {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return LoadRoot.memoryUtf8("root.xini", candidate -> candidate.equals("root.xini") ? bytes : null, null);
    }
}
