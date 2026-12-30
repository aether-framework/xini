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
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies construction and metadata of INI language instances.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniLanguageTest {

    @Test
    @DisplayName("default language maps profile, kinds, codes and limits")
    void defaultLanguageIsComplete() {
        final XiniLanguage xini = XiniLanguage.ini();
        final Language language = xini.language();

        assertThat(xini.level()).isEqualTo(XiniLevel.INI);
        assertThat(xini.options()).isEqualTo(XiniParseOptions.defaults());
        assertThat(language.name()).isEqualTo("xini");
        assertThat(language.rootKind()).isEqualTo(XiniKind.FILE.kind());
        assertThat(language.vocabulary()).isSameAs(XiniKind.VOCABULARY);
        assertThat(language.lexOptions().maxTokens()).isEqualTo(1_000_000);
        assertThat(language.lexOptions().maxModeDepth()).isEqualTo(256);
        assertThat(language.parseOptions().fuel()).isEqualTo(1_000_000);
        assertThat(language.parseOptions().maxNesting()).isEqualTo(128);
        assertThat(language.parseOptions().repeatedErrorThreshold()).isEqualTo(50);
        assertThat(language.codes().find("XINI0022")).isNotNull();
        assertThat(language.codes().find("XINI1218")).isNotNull();
        assertThat(xini).hasToString("XiniLanguage[ini, profile=ini-1]");
    }

    @Test
    @DisplayName("XINI factory shares defaults and registers entry syntax codes")
    void xiniLanguageIsComplete() {
        final XiniLanguage xini = XiniLanguage.xini();
        final XiniParseOptions windows = XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS);

        assertThat(xini).isSameAs(XiniLanguage.xini(XiniParseOptions.defaults()));
        assertThat(xini.level()).isEqualTo(XiniLevel.XINI);
        assertThat(xini).hasToString("XiniLanguage[xini]");
        assertThat(xini.language().codes().find("XINI1010")).isNotNull();
        assertThat(xini.language().codes().find("XINI1101")).isNotNull();
        assertThat(xini.language().codes().find("XINI1200")).isNotNull();
        assertThat(xini.language().codes().find("XINI1300")).isNotNull();
        assertThat(xini.language().codes().find("XINI0210")).isNotNull();
        assertThat(xini.language().codes().find("XINI0230")).isNotNull();
        assertThat(XiniLanguage.ini().language().codes().find("XINI0210")).isNull();
        assertThat(XiniLanguage.ini().language().codes().find("XINI0230")).isNull();
        assertThat(XiniLanguage.of(XiniLevel.INI, windows).level()).isEqualTo(XiniLevel.INI);
        assertThat(XiniLanguage.of(XiniLevel.XINI, windows).options()).isEqualTo(windows);
    }

    @Test
    @DisplayName("version 1.1 with documentation comments has its own shared languages and none at INI level")
    void sharesDocumentationLanguages() {
        for (final ScriptStructure structure : ScriptStructure.values()) {
            final XiniParseOptions plain = XiniParseOptions.defaults().withScriptStructure(structure);
            final XiniParseOptions docs = plain.withDocComments(true).withVersionMinor(1);
            assertThat(XiniLanguage.xini(docs)).as(structure.name()).isSameAs(XiniLanguage.xini(docs))
                    .isNotSameAs(XiniLanguage.xini(plain));
            assertThat(XiniLanguage.xini(docs).options()).isEqualTo(docs);
        }
        for (final ScriptStructure structure : ScriptStructure.values()) {
            final XiniParseOptions plain = XiniParseOptions.defaults().withScriptStructure(structure);
            for (final XiniParseOptions mixed : List.of(plain.withDocComments(true), plain.withVersionMinor(1))) {
                assertThat(XiniLanguage.xini(mixed)).as(mixed.toString()).isSameAs(XiniLanguage.xini(mixed))
                        .isNotSameAs(XiniLanguage.xini(plain));
                assertThat(XiniLanguage.xini(mixed).options()).isEqualTo(mixed);
                final XiniParseOptions windows = mixed.withProfile(XiniProfile.WINDOWS);
                assertThat(XiniLanguage.xini(windows).language()).isSameAs(XiniLanguage.xini(mixed).language());
                assertThat(XiniLanguage.xini(windows).options()).isEqualTo(windows);
            }
        }
        final XiniParseOptions docs = XiniParseOptions.defaults().withDocComments(true);
        assertThat(XiniLanguage.ini(docs)).isSameAs(XiniLanguage.ini());
        assertThat(XiniLanguage.xini().language().codes().find("XINI0100")).isNotNull();
        assertThat(XiniLanguage.ini().language().codes().find("XINI0100")).isNull();
    }

    /**
     * Verifies default-limit language caching for each script-structure choice.
     */
    @Test
    @DisplayName("script structure choices reuse their configured framework language")
    void cachesScriptStructureLanguages() {
        for (final ScriptStructure structure : ScriptStructure.values()) {
            final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(structure);
            assertThat(XiniLanguage.xini(options).language()).as(structure.name())
                    .isSameAs(XiniLanguage.xini(options).language());
        }

        final XiniParseOptions structured = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        assertThat(XiniLanguage.ini(structured).language()).isSameAs(XiniLanguage.ini().language());
    }

    @Test
    @DisplayName("custom limits reach the derived framework language")
    void customLimitsReachLanguage() {
        final SyntaxLimits limits = SyntaxLimits.defaults()
                .withMaxTokens(3)
                .withMaxModeDepth(1)
                .withMaxParserFuel(16)
                .withMaxNesting(1)
                .withMaxRepeatedErrors(2);
        final XiniLanguage ini = XiniLanguage.ini(XiniParseOptions.defaults()
                .withProfile(XiniProfile.WINDOWS).withLimits(limits));
        final XiniLanguage xini = XiniLanguage.xini(XiniParseOptions.defaults().withLimits(limits));

        assertThat(ini.language().lexOptions().maxTokens()).isEqualTo(3);
        assertThat(ini.language().lexOptions().maxModeDepth()).isEqualTo(1);
        assertThat(ini.language().parseOptions().fuel()).isEqualTo(16);
        assertThat(ini.language().parseOptions().maxNesting()).isEqualTo(1);
        assertThat(ini.language().parseOptions().repeatedErrorThreshold()).isEqualTo(2);
        assertThat(xini.language().lexOptions().maxTokens()).isEqualTo(3);
        assertThat(xini.language().lexOptions().maxModeDepth()).isEqualTo(1);
        assertThat(xini.language().parseOptions().fuel()).isEqualTo(16);
        assertThat(xini.language().parseOptions().maxNesting()).isEqualTo(1);
        assertThat(xini.language().parseOptions().repeatedErrorThreshold()).isEqualTo(2);
    }

    @Test
    @DisplayName("default instances are shared and derived languages retain their frontend configuration")
    void sharesDefaultsAndRetainsLanguageConfiguration() {
        final XiniLanguage defaultIni = XiniLanguage.ini();
        final XiniLanguage defaultWindows = XiniLanguage.ini(XiniParseOptions.defaults()
                .withProfile(XiniProfile.WINDOWS));
        final XiniLanguage derived = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(3)));

        assertThat(defaultIni).isSameAs(XiniLanguage.ini());
        assertThat(defaultWindows).isSameAs(XiniLanguage.ini(XiniParseOptions.defaults()
                .withProfile(XiniProfile.WINDOWS)));
        assertThat(derived.language().rootKind()).isEqualTo(XiniKind.FILE.kind());
        assertThat(derived.language().triviaPolicy()).isEqualTo(TriviaPolicy.sameLine());
        assertThat(derived.language().lexOptions().initialModes()).isEqualTo(XiniLexer.ini(XiniProfile.WINDOWS)
                .initialModes());
        assertThat(derived.language().codes().find("XINI0022")).isNotNull();
        assertThat(derived.language().codes().find("XINI1218")).isNotNull();
    }

    @Test
    @DisplayName("one language instance at either level parses concurrently with deterministic results")
    void parsesConcurrently() throws InterruptedException {
        for (final XiniLanguage language : List.of(XiniLanguage.ini(), XiniLanguage.xini())) {
            final AtomicReference<XiniParse> first = new AtomicReference<>();
            final AtomicReference<XiniParse> second = new AtomicReference<>();
            final Thread firstThread = new Thread(
                    () -> first.set(language.parse(ParserSupport.unit("a=1\n[s]\nb=2\n"))));
            final Thread secondThread = new Thread(
                    () -> second.set(language.parse(ParserSupport.unit("a=1\n[s]\nb=2\n"))));

            firstThread.start();
            secondThread.start();
            firstThread.join(60_000);
            secondThread.join(60_000);

            assertThat(firstThread.isAlive()).as("first parser thread at " + language.level()).isFalse();
            assertThat(secondThread.isAlive()).as("second parser thread at " + language.level()).isFalse();
            assertThat(ParserSupport.dump(first.get())).isEqualTo(ParserSupport.dump(second.get()));
            assertThat(first.get().diagnostics()).isEqualTo(second.get().diagnostics());
        }
    }

    @Test
    @DisplayName("public factories reject null arguments")
    void rejectsNullArguments() {
        assertThatNullPointerException().isThrownBy(() -> XiniLanguage.ini(null)).withMessage("options");
        assertThatNullPointerException().isThrownBy(() -> XiniLanguage.xini(null)).withMessage("options");
        assertThatNullPointerException().isThrownBy(
                () -> XiniLanguage.of(null, XiniParseOptions.defaults())).withMessage("level");
        assertThatNullPointerException().isThrownBy(
                () -> XiniLanguage.of(XiniLevel.XINI, null)).withMessage("options");
        assertThatNullPointerException().isThrownBy(() -> XiniLanguage.ini().parse(null)).withMessage("unit");
        assertThatNullPointerException().isThrownBy(() -> XiniLanguage.ini().parse(ParserSupport.unit(""), null))
                .withMessage("cancellation");
    }
}
