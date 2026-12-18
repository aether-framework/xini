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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import org.jetbrains.annotations.NotNull;

/**
 * Assembles the XINI codes the command line resolves, explains and lets the user configure as lints.
 *
 * <p>The registry holds every code of the facade's catalog, script and runtime codes included, the formatter's codes
 * and the command line's own codes. A loader diagnostic whose code is not registered all the same is re-reported as
 * {@code XINI7103} or {@code XINI7104}, so no diagnostic is lost.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CliCodes {

    /**
     * Prevents construction of the static registry holder.
     *
     * @throws AssertionError always
     */
    private CliCodes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared immutable registry of every code the command line knows.
     *
     * @return the same immutable registry on every call
     */
    @NotNull
    public static CodeRegistry registry() {
        return Holder.REGISTRY;
    }

    /**
     * Creates the registry once, on first use.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * Immutable registry shared by every driver of the process.
         */
        @NotNull
        private static final CodeRegistry REGISTRY = CodeRegistry.builder()
                .addAll(XiniCodeCatalog.codes())
                .addEnum(XiniFormatCodes.class)
                .addEnum(XiniCliCodes.class)
                .build();

        /**
         * Prevents construction of the lazy holder.
         *
         * @throws AssertionError always
         */
        private Holder() {
            throw new AssertionError("no instances");
        }
    }
}
