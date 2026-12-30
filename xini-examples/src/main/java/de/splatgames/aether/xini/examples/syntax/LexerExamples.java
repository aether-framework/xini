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

package de.splatgames.aether.xini.examples.syntax;

import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.DocLineNames;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Demonstrates direct tokenization of INI-level source text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LexerExamples {

    /**
     * Prevents construction of the examples namespace.
     */
    private LexerExamples() {
    }

    /**
     * Tokenizes one reference-profile entry and returns the framework token dump.
     *
     * @return the deterministic token dump
     */
    @NotNull
    public static String iniTokens() {
        // @formatter:off
        // @start region="iniTokens"
        final XiniLexer lexer = XiniLexer.ini(XiniProfile.INI_1);
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceUnit.standalone(SourceText.of("app.ini", "port = 8080\n")),
                XiniKind.VOCABULARY,
                lexer.lexer(),
                LexOptions.defaults().withInitialModes(lexer.initialModes()));
        return tokens.dump();
        // @end
        // @formatter:on
    }

    /**
     * Tokenizes one computed XINI value while retaining script-region flags.
     *
     * @return complete token buffer for the computed entry
     */
    @NotNull
    public static TokenBuffer scriptTokens() {
        // @formatter:off
        // @start region="scriptTokens"
        final XiniLexer lexer = XiniLexer.xini();
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceUnit.standalone(SourceText.of("app.xini", "x = ${ 1 + 2 }")),
                XiniKind.VOCABULARY,
                lexer.lexer(),
                LexOptions.defaults().withInitialModes(lexer.initialModes()));
        return tokens;
        // @end
        // @formatter:on
    }

    /**
     * Tests the region-end flag on the computed value's closing token.
     *
     * @return {@code true}
     */
    public static boolean regionEndFlag() {
        // @formatter:off
        // @start region="regionEndFlag"
        final TokenBuffer tokens = LexerExamples.scriptTokens();
        final int close = tokens.size() - 2;
        return (tokens.flags(close) & XiniLexer.REGION_END) != 0;
        // @end
        // @formatter:on
    }

    /**
     * Tokenizes one typed XINI entry with an inline comment.
     *
     * @return the deterministic token dump
     */
    @NotNull
    public static String xiniTokens() {
        // @formatter:off
        // @start region="xiniTokens"
        final XiniLexer lexer = XiniLexer.xini();
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceUnit.standalone(SourceText.of("app.xini", "port: int = 8080 ; default\n")),
                XiniKind.VOCABULARY,
                lexer.lexer(),
                LexOptions.defaults().withInitialModes(lexer.initialModes()));
        return tokens.dump();
        // @end
        // @formatter:on
    }

    /**
     * Finds the names that one documentation line refers to.
     *
     * @return the one name outside a code span
     * @since 0.2.0
     */
    @NotNull
    public static List<DocLineNames.Name> docLineNames() {
        // @formatter:off
        // @start region="docLineNames"
        final List<DocLineNames.Name> names = DocLineNames.of("/// Joins [a] and `[b]`.");
        // one name, "a", from offset 11 to 12
        return names;
        // @end
        // @formatter:on
    }
}
