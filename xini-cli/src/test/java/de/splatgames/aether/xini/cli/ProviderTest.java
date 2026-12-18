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
package de.splatgames.aether.xini.cli;

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the Aether Nodes tooling finds the {@code xini} driver through the service file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProviderTest {

    @Test
    @DisplayName("the service loader finds exactly one xini provider whose driver is the xini driver")
    void serviceLoaderFindsTheXiniProvider() {
        final List<CompilerDriverProvider> providers = ServiceLoader.load(CompilerDriverProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(provider -> provider.language().equals("xini"))
                .toList();
        assertThat(providers).hasSize(1);
        final CompilerDriverProvider provider = providers.getFirst();
        final CompilerDriver first = provider.create();
        final CompilerDriver second = provider.create();
        assertAll(
                () -> assertThat(provider.getClass().getName())
                        .isEqualTo("de.splatgames.aether.xini.cli.XiniDriverProvider"),
                () -> assertThat(first.identity().language()).isEqualTo("xini"),
                () -> assertThat(second).isNotSameAs(first));
    }
}
