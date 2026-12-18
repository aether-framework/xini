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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import org.jetbrains.annotations.NotNull;

/**
 * Holds the registry a host decodes a worker's diagnostics with.
 *
 * <p>A trapped outcome is rebuilt only when its diagnostic carries the same code declaration the host knows, so the
 * registry holds every code of XINI and of this protocol.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class HostCodes {

    /**
     * Every XINI code and every code of the isolation protocol.
     */
    @NotNull
    private static final CodeRegistry REGISTRY = CodeRegistry.builder()
            .addAll(XiniCodeCatalog.codes())
            .addEnum(XiniIsolationCodes.class)
            .build();

    /**
     * Not instantiable.
     */
    private HostCodes() {
    }

    /**
     * Returns the registry.
     *
     * @return the shared registry
     */
    @NotNull
    public static CodeRegistry registry() {
        return REGISTRY;
    }
}
