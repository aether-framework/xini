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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Builds package-private structured-script parse fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptParseSupport {

    /**
     * Prevents construction of the stateless test utility.
     */
    private ScriptParseSupport() {
    }

    /**
     * Parses XINI source with the default syntax limits and structured computed values.
     *
     * @param text complete source text
     * @return completed structured fixture
     */
    @NotNull
    public static Parsed parse(@NotNull final String text) {
        return parse(text, SyntaxLimits.defaults());
    }

    /**
     * Parses XINI source with explicit syntax limits and structured computed values.
     *
     * @param text complete source text
     * @param limits syntax resource limits
     * @return completed structured fixture
     */
    @NotNull
    public static Parsed parse(@NotNull final String text, @NotNull final SyntaxLimits limits) {
        final XiniParseOptions options = XiniParseOptions.defaults().withLimits(limits)
                .withScriptStructure(ScriptStructure.STRUCTURED);
        return parse(text, XiniLanguage.xini(options).language());
    }

    /**
     * Parses XINI source with the default syntax limits, and reads its scripts or keeps them as plain tokens.
     *
     * @param text complete source text
     * @param structure how the script text is parsed
     * @return completed fixture
     */
    @NotNull
    public static Parsed parse(@NotNull final String text, @NotNull final ScriptStructure structure) {
        final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(structure);
        return parse(text, XiniLanguage.xini(options).language());
    }

    /**
     * Parses XINI source as a file of the standard library.
     *
     * @param text complete source text
     * @return completed structured fixture
     */
    @NotNull
    public static Parsed library(@NotNull final String text) {
        return parse(text, XiniLanguage.library().language());
    }

    /**
     * Parses XINI source with one configured language.
     *
     * @param text complete source text
     * @param language configured framework language
     * @return completed structured fixture
     */
    @NotNull
    private static Parsed parse(@NotNull final String text, @NotNull final Language language) {
        final Diagnostics diagnostics = language.newDiagnostics();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script-expression.xini", text));
        final SyntaxTree tree = language.parse(unit, diagnostics, Cancellation.NONE);
        final List<Diagnostic> reported = diagnostics.snapshot().all();
        final List<String> codes = reported.stream().map(ScriptParseSupport::describe).toList();
        return new Parsed(tree, codes, reported);
    }

    /**
     * Describes one diagnostic by code and anchor range.
     *
     * @param diagnostic diagnostic to describe
     * @return stable compact description
     */
    @NotNull
    private static String describe(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code().id() + '@' + diagnostic.anchorSpan().start() + ".."
                + diagnostic.anchorSpan().end();
    }

    /**
     * Carries a syntax tree and its diagnostics for assertions.
     *
     * @param tree completed lossless syntax tree
     * @param diagnostics diagnostic code and range descriptions
     * @param reported complete diagnostics in report order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Parsed(@NotNull SyntaxTree tree, @NotNull List<String> diagnostics,
                         @NotNull List<Diagnostic> reported) {

        /**
         * Returns the deterministic indented tree dump.
         *
         * @return indented dump
         */
        @NotNull
        public String dump() {
            return SyntaxDump.indented(this.tree.root());
        }
    }
}
