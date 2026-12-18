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
import de.splatgames.aether.xini.cli.internal.XiniDriver;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Makes the {@code xini check} driver available to Aether Nodes tooling that finds drivers by language.
 *
 * <p>The provider is listed in {@code META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider}, so
 * a {@link java.util.ServiceLoader} over the class path, as the Aether Nodes Maven plugin uses, finds it under the
 * language name {@code xini}. Each {@link #create()} returns a new driver that behaves as {@code xini check}: it checks
 * {@code .xini} and {@code .ini} files with scripts denied, writes no output files and keeps no build cache.
 *
 * <p>The provider holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniDriverProvider implements CompilerDriverProvider {

    /**
     * Creates the provider; the service loader calls it.
     */
    public XiniDriverProvider() {
        // Stateless: every driver is created on demand.
    }

    /**
     * Returns the language name of the driver.
     *
     * @return {@code "xini"}
     */
    @NotNull
    @Override
    public String language() {
        return "xini";
    }

    /**
     * Creates a new check driver.
     *
     * @return a new driver whose identity names the language {@code xini}
     */
    @Blocking
    @NotNull
    @Override
    public CompilerDriver create() {
        return XiniDriver.create();
    }
}
