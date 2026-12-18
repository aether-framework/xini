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

package de.splatgames.aether.xini.model.condition;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies a computed value whose entire body names one defined preprocessor symbol.
 *
 * <p>The reference records provenance and type without retaining the symbol value. Its span covers exactly the name
 * between the computed-value delimiters, excluding surrounding spaces and tabs.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=symbolReference :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
 *         #xini 1
 *         #define PORT 8080
 *         port: int = ${PORT}
 *         """.getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
 * final LoadKey load = LoadKey.of(found.resource());
 * final FileKey file = new FileKey(load, load.root());
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
 *         .build();
 * final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES, file);
 * final Declaration declaration = entries.find(XiniPath.of("port")).getFirst();
 * return Objects.requireNonNull(entries.symbolReference(declaration), "symbol reference").name()
 *         + " " + declaration.value();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable, thread-safe structural values.
 *
 * @param name valid symbol name
 * @param origin authority that defined the symbol
 * @param type symbol value type
 * @param nameSpan exact UTF-16 span of {@code name}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSymbols
 */
@ApiStatus.Experimental
public record SymbolReference(@NotNull String name, @NotNull XiniSymbols.Origin origin,
                              @NotNull SymbolType type, @NotNull Span nameSpan) {

    /**
     * Validates the symbol name and its exact source span.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid or the span length differs from its UTF-16 length
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SymbolReference {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(nameSpan, "nameSpan");
        if (!XiniSymbols.isValidName(name)) {
            throw new IllegalArgumentException("invalid symbol name");
        }
        if (nameSpan.end() - nameSpan.start() != name.length()) {
            throw new IllegalArgumentException("nameSpan length must equal the name UTF-16 length");
        }
    }
}
