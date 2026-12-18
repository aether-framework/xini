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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structure rules specific to the configparser loader profile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfigparserStructureTest {

    @Test
    @DisplayName("duplicate sections use normalized exact-case identities and point to the first header")
    void duplicateSectionsUseNormalizedCaseSensitiveNames() {
        final XiniParse repeated = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\n[s]\n[s]\n");
        final XiniParse caseDifference = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[S]\n[s]\n");
        final XiniParse normalized = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[café]\n[café]\n");

        assertThat(ParserSupport.codes(repeated)).containsExactly("XINI1215@5..6", "XINI1215@9..10");
        final Diagnostic duplicate = repeated.diagnostics().get(0);
        assertThat(duplicate.labels()).hasSize(2);
        assertThat(duplicate.labels().get(1).span().start()).isEqualTo(1);
        assertThat(duplicate.labels().get(1).span().end()).isEqualTo(2);
        assertThat(duplicate.labels().get(1).message().toPlainString()).isEqualTo("first defined here");
        assertThat(ParserSupport.codes(caseDifference)).isEmpty();
        assertThat(ParserSupport.codes(normalized)).containsExactly("XINI1215@8..13");
    }

    @Test
    @DisplayName("duplicate keys are checked per named section after configparser key folding")
    void duplicateKeysUseFoldedNamesPerSection() {
        final XiniParse repeated = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nPort=1\nport=2\n");
        final XiniParse sections = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\na=1\n[t]\na=2\n");
        final XiniParse dottedI = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nİ=1\ni̇=2\n");
        final XiniParse sigma = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nΑΣ=1\nας=2\n");
        final XiniParse otherSigma = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nΑΣ=1\nασ=2\n");
        final XiniParse continued = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nA = 1\n  b\na = 2\n");

        assertThat(ParserSupport.messages(repeated)).containsExactly(
                "XINI1216@11..15 key `port` is defined twice in section `s` (profile `configparser`)");
        final Diagnostic duplicate = repeated.diagnostics().get(0);
        assertThat(duplicate.labels().get(1).span().start()).isEqualTo(4);
        assertThat(duplicate.labels().get(1).span().end()).isEqualTo(8);
        assertThat(ParserSupport.codes(sections)).isEmpty();
        assertThat(ParserSupport.codes(dottedI)).containsExactly("XINI1216@8..10");
        assertThat(ParserSupport.codes(sigma)).containsExactly("XINI1216@9..11");
        assertThat(ParserSupport.codes(otherSigma)).isEmpty();
        assertThat(ParserSupport.codes(continued)).containsExactly("XINI1216@14..15");
    }

    @Test
    @DisplayName("continuations and keyless entries are not duplicate keys")
    void onlyDelimitedEntryLinesEnterTheDuplicateMap() {
        final XiniParse continuation = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\na = 1\n  a = 2\n");
        final XiniParse keyless = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[s]\nflag\nflag\n");
        final XiniParse unnamed = ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "a=1\na=2\n[]\nb=1\nb=2\n");

        assertThat(ParserSupport.codes(continuation)).isEmpty();
        assertThat(ParserSupport.codes(keyless)).containsExactly("XINI0023@4..8", "XINI0023@9..13");
        assertThat(ParserSupport.codes(unnamed)).containsExactly("XINI1217@0..1", "XINI1218@8..10");
    }

    @Test
    @DisplayName("a root entry is reported once at the first significant token")
    void rootEntryIsReportedOnce() {
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "a = 1\nb = 2\n[s]\n"))).containsExactly("XINI1217@0..1");
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "# c\n\n[s]\na=1\n"))).isEmpty();
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER, "= x\n")))
                .containsExactly("XINI1217@0..1", "XINI0024@0..1");
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER, "flag\n")))
                .containsExactly("XINI1217@0..4", "XINI0023@0..4");
    }

    @Test
    @DisplayName("a duplicate key after a keyless line stays within repeated-error threshold two")
    void duplicateKeyAfterAKeylessLineSurvivesThresholdTwo() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults()
                .withProfile(XiniProfile.CONFIGPARSER).withLimits(limits))
                .parse(ParserSupport.unit("[s]\na=1\nflag\na=2\n"));

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI0023@8..12", "XINI1216@13..14");
    }

    @Test
    @DisplayName("DEFAULT is warned once and a repeated DEFAULT is a duplicate")
    void defaultSectionIsWarnedOnce() {
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[DEFAULT]\na=1\n"))).containsExactly("XINI1219@1..8");
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[default]\n"))).isEmpty();
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[DEFAULT]\n[DEFAULT]\n"))).containsExactly("XINI1219@1..8", "XINI1215@11..18");
        assertThat(ParserSupport.codes(ParserSupport.parse(XiniProfile.CONFIGPARSER,
                "[ DEFAULT ]\n"))).containsExactly("XINI1219@2..9");
    }

    @Test
    @DisplayName("malformed and empty headers keep their specified structure diagnostics")
    void malformedAndEmptyHeadersKeepStructureDiagnostics() {
        final XiniParse unclosedDuplicate = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\n[s");
        final XiniParse repeatedEmpty = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[]\n[]\n");
        final XiniParse normalizedDuplicate = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[ a ]\n[a]\n");

        assertThat(ParserSupport.codes(unclosedDuplicate)).containsExactly("XINI0020@4..5", "XINI1215@5..6");
        assertThat(ParserSupport.codes(repeatedEmpty)).containsExactly("XINI1218@0..2", "XINI1218@3..5");
        assertThat(ParserSupport.codes(normalizedDuplicate)).containsExactly("XINI1215@7..8");
    }

    @Test
    @DisplayName("unpaired surrogate keys are compared without throwing")
    void unpairedSurrogateKeysAreComparedWithoutThrowing() {
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, "[s]\n\uD800=1\n\uD800=2\n");

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1216@8..9");
    }

    @Test
    @DisplayName("long names are cut without splitting a surrogate pair")
    void longNamesAreCutInMessages() {
        final String sixtyWithPairBoundary = "a".repeat(59) + "😀" + "z".repeat(99_939);
        final String input = "[s]\n" + sixtyWithPairBoundary + "=1\n" + sixtyWithPairBoundary + "=2\n";
        final XiniParse parse = ParserSupport.parse(XiniProfile.CONFIGPARSER, input);
        final String expectedKey = "a".repeat(59) + "...";

        assertThat(parse.diagnostics()).singleElement().satisfies(diagnostic ->
                assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "key `" + expectedKey + "` is defined twice in section `s` (profile `configparser`)"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a large section followed by many small sections does not retain duplicate keys")
    void manySectionsDoNotShareALargeMap() {
        final StringBuilder input = new StringBuilder("[large]\n");
        for (int index = 0; index < 200_000; index++) {
            input.append('k').append(index).append("=1\n");
        }
        for (int index = 0; index < 1_000; index++) {
            input.append("[s").append(index).append("]\nk=1\n");
        }

        assertThat(ParserSupport.parse(XiniProfile.CONFIGPARSER, input.toString()).diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("reference and Windows profiles report no configparser structure code")
    void referenceAndWindowsProfilesReportNoStructureCode() {
        final List<String> inputs = List.of(
                "a=1\n[s]\n", "[s]\n[s]\n", "[s]\na=1\na=2\n", "[DEFAULT]\na=1\n");
        for (final XiniProfile profile : List.of(XiniProfile.INI_1, XiniProfile.WINDOWS)) {
            for (final String input : inputs) {
                assertThat(ParserSupport.codes(ParserSupport.parse(profile, input)))
                        .noneMatch(ConfigparserStructureTest::isStructureCode);
            }
        }
    }

    /**
     * Recognizes one of the configparser-only structure codes in compact form.
     *
     * @param compact code and span
     * @return whether the code belongs to the configparser structure set
     */
    private static boolean isStructureCode(@NotNull final String compact) {
        return compact.startsWith("XINI1215") || compact.startsWith("XINI1216")
                || compact.startsWith("XINI1217") || compact.startsWith("XINI1219");
    }
}
