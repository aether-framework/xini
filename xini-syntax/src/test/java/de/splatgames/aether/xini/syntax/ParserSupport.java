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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides named parser fixtures shared by syntax tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParserSupport {

    /**
     * Prevents construction of the stateless test namespace.
     */
    private ParserSupport() {
    }

    /**
     * Parses complete text under one INI profile.
     *
     * @param profile loader profile
     * @param text complete decoded text
     * @return the completed parse
     */
    @NotNull
    static XiniParse parse(@NotNull final XiniProfile profile, @NotNull final String text) {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(profile);
        return XiniLanguage.ini(options).parse(unit(text));
    }

    /**
     * Parses complete text at XINI level with default options.
     *
     * @param text complete decoded text
     * @return the completed parse
     */
    @NotNull
    static XiniParse parseXini(@NotNull final String text) {
        return XiniLanguage.xini().parse(unit(text));
    }

    /**
     * Parses complete text at XINI level with explicit limits.
     *
     * @param text complete decoded text
     * @param limits frontend limits
     * @return the completed parse
     */
    @NotNull
    static XiniParse parseXini(@NotNull final String text, @NotNull final SyntaxLimits limits) {
        return XiniLanguage.xini(XiniParseOptions.defaults().withLimits(limits)).parse(unit(text));
    }

    /**
     * Returns a language whose frontend contract violations throw.
     *
     * @param profile loader profile
     * @param limits frontend limits
     * @return the strict framework language
     */
    @NotNull
    static Language strict(@NotNull final XiniProfile profile, @NotNull final SyntaxLimits limits) {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(profile).withLimits(limits);
        final Language base = XiniLanguage.ini(options).language();
        return base.toBuilder()
                .lexOptions(base.lexOptions().withContractPolicy(GrammarBugPolicy.THROW))
                .parseOptions(base.parseOptions().withGrammarBugPolicy(GrammarBugPolicy.THROW))
                .build();
    }

    /**
     * Returns a strict XINI-level language for invariant tests.
     *
     * @param limits frontend limits
     * @return the strict framework language
     */
    @NotNull
    static Language strictXini(@NotNull final SyntaxLimits limits) {
        final Language base = XiniLanguage.xini(
                XiniParseOptions.defaults().withLimits(limits)).language();
        return base.toBuilder()
                .lexOptions(base.lexOptions().withContractPolicy(GrammarBugPolicy.THROW))
                .parseOptions(base.parseOptions().withGrammarBugPolicy(GrammarBugPolicy.THROW))
                .build();
    }

    /**
     * Dumps a parse tree in the framework's indented form.
     *
     * @param parse completed parse
     * @return deterministic indented tree dump
     */
    @NotNull
    static String dump(@NotNull final XiniParse parse) {
        return SyntaxDump.indented(parse.tree().root());
    }

    /**
     * Returns diagnostic ids and primary ranges in list order.
     *
     * @param parse completed parse
     * @return immutable compact diagnostic descriptions
     */
    @NotNull
    static List<String> codes(@NotNull final XiniParse parse) {
        return parse.diagnostics().stream()
                .map(diagnostic -> diagnostic.code().id() + '@' + diagnostic.anchorSpan().start()
                        + ".." + diagnostic.anchorSpan().end())
                .toList();
    }

    /**
     * Returns diagnostic ids, primary ranges and rendered messages in list order.
     *
     * @param parse completed parse
     * @return immutable compact diagnostic descriptions
     */
    @NotNull
    static List<String> messages(@NotNull final XiniParse parse) {
        return parse.diagnostics().stream()
                .map(diagnostic -> diagnostic.code().id() + '@' + diagnostic.anchorSpan().start()
                        + ".." + diagnostic.anchorSpan().end() + ' ' + diagnostic.message().toPlainString())
                .toList();
    }

    /**
     * Creates one named standalone source unit.
     *
     * @param text complete decoded text
     * @return a fresh unit
     */
    @NotNull
    static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.ini", text));
    }
}
