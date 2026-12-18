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

package de.splatgames.aether.xini.examples.lsp;

import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.lsp.XiniServer;
import org.jetbrains.annotations.NotNull;

import java.util.Set;

/**
 * Contains compiled examples for the experimental XINI language server API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspExamples {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private LspExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the extensions recognized by the default syntax registration.
     *
     * @return {@code ini} and {@code xini} in deterministic order
     */
    @NotNull
    public static Set<String> xiniLanguageFeatures() {
        // @formatter:off
        // @start region="xiniLanguageFeatures"
        return XiniLanguageFeatures.create().fileExtensions();
        // @end
        // @formatter:on
    }

    /**
     * Builds an embedded server and reads its registered language identifier.
     *
     * @return {@code "xini"}
     */
    @NotNull
    public static String xiniServerBuilder() {
        // @formatter:off
        // @start region="xiniServerBuilder"
        return XiniServer.builder().build().features().languageId();
        // @end
        // @formatter:on
    }
}
