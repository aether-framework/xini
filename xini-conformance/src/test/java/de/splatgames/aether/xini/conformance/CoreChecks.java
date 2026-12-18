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

import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;

/**
 * Applies losslessness and determinism invariants to every XINI- and INI-level core corpus case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreChecks {

    /**
     * Prevents instantiation of the core-check factory.
     */
    private CoreChecks() {
    }

    /**
     * Creates the complete invariant callback for a core corpus case at either supported level.
     *
     * @return stateless thread-safe callback
     */
    @NotNull
    static CaseCheck all() {
        final XiniParseOptions options = XiniParseOptions.defaults();
        return (name, input) -> {
            final boolean xini = input.startsWith("#xini 1\n");
            final XiniParse parse = xini ? XiniSyntax.parse(options, input) : IniSyntax.parse(options, input);
            SyntaxChecks.lossless(name, parse, input);
            SyntaxChecks.primaryCodes(name, parse.diagnostics());
            SyntaxChecks.wellFormed(parse);
            final String first = xini ? XiniSyntax.tree(options, input) : IniSyntax.tree(options, input);
            final String second = xini ? XiniSyntax.tree(options, input) : IniSyntax.tree(options, input);
            if (!first.equals(second)) {
                throw new AssertionError(name + ": two parses of one input differ");
            }
            SyntaxChecks.everyPrefix(name, xini ? XiniLevel.XINI : XiniLevel.INI, options, input);
        };
    }
}
