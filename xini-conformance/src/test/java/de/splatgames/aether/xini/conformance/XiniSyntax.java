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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses decoded text at the forced XINI language level for harness callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniSyntax {

    /**
     * Stable source name used by every XINI syntax-only conformance case.
     */
    static final String UNIT_NAME = "input.xini";

    /**
     * Prevents instantiation of the XINI syntax subject.
     */
    private XiniSyntax() {
    }

    /**
     * Parses exact decoded text with caller-selected parse options.
     *
     * @param options complete XINI parser configuration
     * @param text exact decoded source text
     * @return lossless parse result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniParse parse(@NotNull final XiniParseOptions options, @NotNull final String text) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(text, "text");
        final SourceText source = SourceText.of(UNIT_NAME, text);
        return XiniLanguage.xini(versioned(options, text)).parse(SourceUnit.standalone(source));
    }

    /**
     * Returns the options that fit the language version a text names in its marker.
     *
     * @param options parser configuration to adapt
     * @param text exact decoded source text
     * @return the options with the forms of that version
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static XiniParseOptions versioned(@NotNull final XiniParseOptions options, @NotNull final String text) {
        return options.forVersion(XiniLanguage.detectLevel(SourceText.of(UNIT_NAME, text), null, UNIT_NAME));
    }

    /**
     * Dumps a lossless tree followed by its diagnostics in stable list order.
     *
     * @param options complete XINI parser configuration
     * @param text exact decoded source text
     * @return deterministic parse dump ending in a line feed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String tree(@NotNull final XiniParseOptions options, @NotNull final String text) {
        final XiniParse parse = parse(options, text);
        return Dumps.parse(parse.tree(), parse.diagnostics());
    }

    /**
     * Reports whether parsing exact decoded text produces an effective error.
     *
     * @param options complete XINI parser configuration
     * @param text exact decoded source text
     * @return {@code true} when at least one diagnostic is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean hasErrors(@NotNull final XiniParseOptions options, @NotNull final String text) {
        return parse(options, text).hasErrors();
    }
}
