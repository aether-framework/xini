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

package de.splatgames.aether.xini.schema;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins {@link XiniSchema#scope(String...)}: keys outside the scope are neither unknown nor checked.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SchemaScopeTest {

    /**
     * File shared by the application, which owns {@code app}, and a plugin.
     */
    private static final String SOURCE = """
            #xini 1
            top = 1
            [app]
            port = 8080
            extra = 1
            [app.db]
            url = "x"
            [plugin]
            x = 1
            [application]
            y = 2
            """;

    @Test
    @DisplayName("Only keys strictly below a scope prefix can be unknown.")
    void reportsOnlyKeysInScope() {
        final XiniConfig config = Xini.parse(SOURCE);
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
        assertThat(schema.validate(config, UnknownKeys.ERROR).codes())
                .containsExactly("XINI5063", "XINI5063");
        assertThat(XiniSchema.of(XiniKey.ofInt("app.port")).validate(config, UnknownKeys.ERROR).codes())
                .hasSize(5);
    }

    @Test
    @DisplayName("A scoped schema installed on the loader reports only the unknown keys inside its scope.")
    void appliesTheScopeOnTheLoader() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
        assertThat(Xini.loader().schema(schema).unknownKeys(UnknownKeys.WARN)
                .tryLoad(XiniSource.text("app.xini", SOURCE)).codes())
                .containsExactly("XINI5063", "XINI5063");
    }

    @Test
    @DisplayName("Several prefixes and open prefixes combine.")
    void combinesPrefixes() {
        final XiniConfig config = Xini.parse(SOURCE);
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("app.port"), XiniKey.ofInt("plugin.x"))
                .allowAnyBelow("app.db").scope("app", "plugin");
        assertThat(schema.validate(config, UnknownKeys.WARN).codes()).containsExactly("XINI5063");
        assertThat(schema.scopePrefixes()).hasSize(2);
        assertThat(schema.toString()).isEqualTo("XiniSchema[2 keys, 1 open prefixes, scope [app, plugin]]");
    }

    @Test
    @DisplayName("Declared keys outside the scope and empty scopes are refused.")
    void refusesKeysOutsideTheScope() {
        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("top")).scope("app"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the declared key `top` lies outside every scope prefix");
        assertThatThrownBy(() -> XiniSchema.of().scope("app").and(XiniKey.ofInt("plugin.x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniSchema.of().scope())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniSchema.of().scope(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniSchema.of().nest("a", XiniSchema.of().scope("b")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> XiniSchema.of().scope("app").nest("plugin", XiniSchema.of(XiniKey.ofInt("x"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the declared key `plugin.x` lies outside every scope prefix");
        assertThat(XiniSchema.of().scopePrefixes()).isEqualTo(List.of());
        assertThat(XiniSchema.of().toString()).isEqualTo("XiniSchema[0 keys, 0 open prefixes]");
    }

    @Test
    @DisplayName("A second scope() replaces the first and refuses declared keys outside the new one.")
    void secondScopeReplaces() {
        final XiniSchema first = XiniSchema.of(XiniKey.ofInt("app.port")).scope("app");
        assertThat(first.scope("app", "plugin").scope("app").scopePrefixes()).hasSize(1);
        assertThatThrownBy(() -> first.scope("plugin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the declared key `app.port` lies outside every scope prefix");
    }
}
