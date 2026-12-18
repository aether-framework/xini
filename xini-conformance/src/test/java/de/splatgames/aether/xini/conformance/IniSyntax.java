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
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses decoded text at the forced INI language level for harness callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniSyntax {

    /**
     * Stable source name used by every syntax-only conformance case.
     */
    static final String UNIT_NAME = "input.ini";

    /**
     * Prevents instantiation of the INI syntax subject.
     */
    private IniSyntax() {
    }

    /**
     * Parses exact decoded text with the selected loader profile and default resource limits.
     *
     * @param profile loader profile to apply
     * @param text exact decoded source text
     * @return lossless parse result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniParse parse(@NotNull final XiniProfile profile, @NotNull final String text) {
        Objects.requireNonNull(profile, "profile");
        return parse(XiniParseOptions.defaults().withProfile(profile), text);
    }

    /**
     * Parses exact decoded text with caller-selected parse options.
     *
     * @param options complete INI parser configuration
     * @param text exact decoded source text
     * @return lossless parse result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniParse parse(@NotNull final XiniParseOptions options, @NotNull final String text) {
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(text, "text");
        final SourceText source = SourceText.of(UNIT_NAME, text);
        return XiniLanguage.ini(options).parse(SourceUnit.standalone(source));
    }

    /**
     * Dumps the lossless tree followed by its diagnostics in stable list order.
     *
     * @param profile loader profile to apply
     * @param text exact decoded source text
     * @return deterministic parse dump ending in a line feed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String tree(@NotNull final XiniProfile profile, @NotNull final String text) {
        return tree(XiniParseOptions.defaults().withProfile(profile), text);
    }

    /**
     * Dumps a tree parsed with caller-selected options followed by its diagnostics.
     *
     * @param options complete INI parser configuration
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
     * @param profile loader profile to apply
     * @param text exact decoded source text
     * @return {@code true} when at least one diagnostic is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean hasErrors(@NotNull final XiniProfile profile, @NotNull final String text) {
        return hasErrors(XiniParseOptions.defaults().withProfile(profile), text);
    }

    /**
     * Reports whether parsing with caller-selected options produces an effective error.
     *
     * @param options complete INI parser configuration
     * @param text exact decoded source text
     * @return {@code true} when at least one diagnostic is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean hasErrors(@NotNull final XiniParseOptions options, @NotNull final String text) {
        return parse(options, text).hasErrors();
    }
}
