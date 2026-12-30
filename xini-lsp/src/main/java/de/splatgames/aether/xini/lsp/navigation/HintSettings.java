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
package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.IdeSettings;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Which hints a client wants to see between the characters of a file.
 *
 * <p>The settings are {@code xini.inlayHints.parameterNames} with {@code literals}, {@code all} or {@code off}, and
 * {@code xini.inlayHints.types} and {@code xini.inlayHints.units} with {@code true} or {@code false}. A missing setting
 * and one with any other value have their default: names before literals and types are shown, units are not.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param parameters the arguments that show the name of their parameter
 * @param types whether a {@code let} shows its type
 * @param units whether a literal with a unit shows its amount in base units
 * @author Erik Pförtner
 * @since 0.2.0
 */
record HintSettings(@NotNull Parameters parameters, boolean types, boolean units) {

    /**
     * The start of the names of all settings.
     */
    private static final String PREFIX = "xini.inlayHints.";

    /**
     * Checks the components.
     *
     * @throws NullPointerException if {@code parameters} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    HintSettings {
        Objects.requireNonNull(parameters, "parameters");
    }

    /**
     * Reads the settings of a client.
     *
     * @param settings the settings of the workspace
     * @return the hints to show
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    @NotNull
    static HintSettings from(@NotNull final IdeSettings settings) {
        final String names = Objects.requireNonNull(settings, "settings").find(PREFIX + "parameterNames");
        final Parameters parameters = "all".equals(names) ? Parameters.ALL
                : "off".equals(names) ? Parameters.OFF : Parameters.LITERALS;
        return new HintSettings(parameters, !"false".equals(settings.find(PREFIX + "types")),
                "true".equals(settings.find(PREFIX + "units")));
    }

    /**
     * Reports whether no hint is wanted at all.
     *
     * @return whether every kind is off
     */
    boolean isOff() {
        return this.parameters == Parameters.OFF && !this.types && !this.units;
    }

    /**
     * The arguments of a call that show the name of their parameter.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Parameters {

        /**
         * Only literals, which say nothing about their meaning.
         */
        LITERALS,

        /**
         * Every argument that does not carry the name itself.
         */
        ALL,

        /**
         * None.
         */
        OFF
    }
}
