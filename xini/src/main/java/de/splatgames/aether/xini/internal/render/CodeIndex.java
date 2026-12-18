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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationSource;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes diagnostic declarations available on the facade's module class path.
 *
 * <p>The index is initialized on first explanation lookup and is immutable thereafter. It contains exactly the codes of
 * {@link XiniCodeCatalog#codes()}, uses exact identifier matching and performs no reflective discovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CodeIndex {

    /**
     * Prevents construction of the static index.
     *
     * @throws AssertionError always
     */
    private CodeIndex() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds a packaged explanation for an exact indexed identifier.
     *
     * @param identifier exact XINI code identifier
     * @return Markdown explanation text, or {@code null}
     * @throws NullPointerException if {@code identifier} is {@code null}
     * @throws IllegalStateException if a packaged explanation is malformed or oversized
     */
    @Nullable
    public static String explain(@NotNull final String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        final DiagnosticCode code = Holder.CODES.get(identifier);
        return code == null ? null : ExplanationSource.classpath().find(code);
    }

    /**
     * Initializes the immutable declaration table on first use.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * Exact identifier-to-declaration table.
         */
        @NotNull
        private static final Map<String, DiagnosticCode> CODES = create();

        /**
         * Prevents construction of the lazy holder.
         *
         * @throws AssertionError always
         */
        private Holder() {
            throw new AssertionError("no instances");
        }

        /**
         * Builds the identifier table from the facade's code catalog.
         *
         * @return immutable code table
         * @throws IllegalStateException if two declarations use one identifier
         */
        @NotNull
        private static Map<String, DiagnosticCode> create() {
            final Map<String, DiagnosticCode> codes = new HashMap<>();
            for (final DiagnosticCode declaration : XiniCodeCatalog.codes()) {
                final DiagnosticCode previous = codes.putIfAbsent(declaration.id(), declaration);
                if (previous != null) {
                    throw new IllegalStateException("duplicate diagnostic code: " + declaration.id());
                }
            }
            return Map.copyOf(codes);
        }
    }
}
