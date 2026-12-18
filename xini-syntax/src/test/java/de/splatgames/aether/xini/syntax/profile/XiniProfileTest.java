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

package de.splatgames.aether.xini.syntax.profile;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the stable INI profile identities and lexical knobs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniProfileTest {

    /**
     * Combining marks that can change NFC composition after simple case folding.
     */
    private static final int[] COMBINING_MARKS = {
            0x0300, 0x0301, 0x0302, 0x0303, 0x0304, 0x0306, 0x0307, 0x0308, 0x030A,
            0x030B, 0x030C, 0x030F, 0x0311, 0x0313, 0x0314, 0x031B, 0x0323, 0x0331
    };

    @Test
    @DisplayName("profiles have their specified order and ids")
    void idsAndOrderAreSpecified() {
        assertAll(
                () -> assertThat(XiniProfile.values()).containsExactly(
                        XiniProfile.INI_1, XiniProfile.WINDOWS, XiniProfile.CONFIGPARSER),
                () -> assertThat(XiniProfile.values()).extracting(XiniProfile::id)
                        .containsExactly("ini-1", "windows", "configparser"));
    }

    @Test
    @DisplayName("the reference profile has its frozen lexical rules")
    void iniOneRulesAreFrozen() {
        final LexicalRules rules = XiniProfile.INI_1.lexicalRules();
        assertAll(
                () -> assertThat(rules.blankCharacters()).isEqualTo("\t "),
                () -> assertThat(rules.commentStarters()).isEqualTo("#;"),
                () -> assertThat(rules.sectionEndsAtFirstBracket()).isFalse(),
                () -> assertThat(rules.inlineComments()).isFalse(),
                () -> assertThat(rules.delimiters()).isEqualTo("="),
                () -> assertThat(rules.stripQuotes()).isTrue(),
                () -> assertThat(rules.continuation()).isFalse(),
                () -> assertThat(rules.isBlank(0x1A)).isFalse(),
                () -> assertThat(rules.isDelimiter(':')).isFalse());
    }

    @Test
    @DisplayName("the Windows profile has its specified control blanks and comment starter")
    void windowsRulesAreSpecified() {
        final LexicalRules rules = XiniProfile.WINDOWS.lexicalRules();
        assertAll(
                () -> assertThat(rules.blankCharacters()).isEqualTo(
                        "\u0001\u0002\u0003\u0004\u0005\u0006\u0007\b\t\u000B\f\u000E"
                                + "\u000F\u0010\u0011\u0012\u0013\u0014\u0015\u0016\u0017\u0018"
                                + "\u0019\u001A\u001B\u001C\u001D\u001E\u001F "),
                () -> assertThat(rules.commentStarters()).isEqualTo(";"),
                () -> assertThat(rules.inlineComments()).isFalse(),
                () -> assertThat(rules.delimiters()).isEqualTo("="),
                () -> assertThat(rules.stripQuotes()).isTrue(),
                () -> assertThat(rules.continuation()).isFalse(),
                () -> assertThat(rules.sectionEndsAtFirstBracket()).isTrue(),
                () -> assertThat(rules.isBlank(0)).isFalse(),
                () -> assertThat(rules.isBlank('\n')).isFalse(),
                () -> assertThat(rules.isBlank('\r')).isFalse(),
                () -> assertThat(rules.isBlank(0x7F)).isFalse(),
                () -> assertThat(rules.isBlank(0x01)).isTrue(),
                () -> assertThat(rules.isBlank(0x1F)).isTrue(),
                () -> assertThat(rules.isBlank(0x1A)).isTrue(),
                () -> assertThat(rules.isBlank(0x0B)).isTrue(),
                () -> assertThat(rules.isBlank(0x0C)).isTrue(),
                () -> assertThat(rules.isCommentStart('#')).isFalse());
    }

    @Test
    @DisplayName("the configparser profile has two delimiters continuation and no quote stripping")
    void configparserRulesAreSpecified() {
        final LexicalRules rules = XiniProfile.CONFIGPARSER.lexicalRules();
        assertAll(
                () -> assertThat(rules.blankCharacters()).isEqualTo(
                        "\t\u000B\f\u001C\u001D\u001E\u001F \u0085       "
                                + "          　"),
                () -> assertThat(rules.commentStarters()).isEqualTo("#;"),
                () -> assertThat(rules.inlineComments()).isFalse(),
                () -> assertThat(rules.delimiters()).isEqualTo(":="),
                () -> assertThat(rules.stripQuotes()).isFalse(),
                () -> assertThat(rules.continuation()).isTrue(),
                () -> assertThat(rules.isDelimiter(':')).isTrue(),
                () -> assertThat(rules.isBlank(0xA0)).isTrue(),
                () -> assertThat(rules.isBlank(0x0C)).isTrue(),
                () -> assertThat(rules.isBlank(0x3000)).isTrue(),
                () -> assertThat(rules.sectionEndsAtFirstBracket()).isFalse(),
                () -> assertThat(rules.isBlank(0x1A)).isFalse(),
                () -> assertThat(rules.isBlank('\n')).isFalse(),
                () -> assertThat(rules.isBlank(0x200B)).isFalse());
    }

    @Test
    @DisplayName("the reference profile normalizes names without changing their case")
    void identityOfTheReferenceProfileIsNfcOnly() {
        assertAll(
                () -> assertThat(XiniProfile.INI_1.keyIdentity("Port")).isEqualTo("Port"),
                () -> assertThat(XiniProfile.INI_1.keyIdentity("é")).isEqualTo("é"),
                () -> assertThat(XiniProfile.INI_1.sectionIdentity("é")).isEqualTo("é"));
    }

    @Test
    @DisplayName("the configparser profile lower-cases keys and preserves section case")
    void configparserLowerCasesKeysAndKeepsSectionCase() {
        assertAll(
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("Port")).isEqualTo("port"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("İ")).isEqualTo("i̇"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("ΑΣ")).isEqualTo("ας"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("AΣ-B")).isEqualTo("aς-b"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("AΣ\"B")).isEqualTo("aς\"b"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("AΣ.B")).isEqualTo("aς.b"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("AΣB")).isEqualTo("aσb"),
                () -> assertThat(XiniProfile.CONFIGPARSER.keyIdentity("É")).isEqualTo("é"),
                () -> assertThat(XiniProfile.CONFIGPARSER.sectionIdentity("Port")).isEqualTo("Port"));
    }

    @Test
    @DisplayName("the Windows profile joins only letters that map to each other")
    void windowsFoldsSimpleCase() {
        assertAll(
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("Port")).isEqualTo("port"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("Straße")).isEqualTo("straße"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("ẞ")).isEqualTo("ẞ"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("İ")).isEqualTo("İ"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("I")).isEqualTo("i"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("ı")).isEqualTo("ı"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("ΩП")).isEqualTo("ωп"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("Σ")).isEqualTo("σ"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("ς")).isEqualTo("ς"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("\u01C4")).isEqualTo("\u01C6"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("\u01C5")).isEqualTo("\u01C5"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("\u017F")).isEqualTo("\u017F"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("\uD801\uDC00")).isEqualTo("\uD801\uDC00"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("\u212B")).isEqualTo("\u00E5"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("K")).isEqualTo("k"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("Ärger")).isEqualTo("ärger"),
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("é"))
                        .isEqualTo(XiniProfile.WINDOWS.keyIdentity("é")),
                () -> assertThat(XiniProfile.WINDOWS.sectionIdentity("SERVER")).isEqualTo("server"));
    }

    @Test
    @DisplayName("the Windows identity is NFC-stable after simple case folding")
    void windowsIdentityIsNfcStableAfterSimpleCaseFolding() {
        assertAll(
                () -> assertThat(XiniProfile.WINDOWS.keyIdentity("H̱")).isEqualTo("ẖ"),
                () -> assertThat(XiniProfile.WINDOWS.sectionIdentity("H̱")).isEqualTo("ẖ"));
        for (int codePoint = Character.MIN_CODE_POINT; codePoint <= Character.MAX_CODE_POINT; codePoint++) {
            if (!Character.isDefined(codePoint)) {
                continue;
            }
            for (final int mark : COMBINING_MARKS) {
                final String name = new StringBuilder().appendCodePoint(codePoint).appendCodePoint(mark).toString();
                final String key = XiniProfile.WINDOWS.keyIdentity(name);
                final String section = XiniProfile.WINDOWS.sectionIdentity(name);
                assertAll(
                        () -> assertThat(XiniProfile.WINDOWS.keyIdentity(key)).isEqualTo(key),
                        () -> assertThat(XiniProfile.WINDOWS.sectionIdentity(section)).isEqualTo(section));
            }
        }
    }

    @Test
    @DisplayName("identity methods reject null with the parameter name")
    void identityRejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> XiniProfile.INI_1.keyIdentity(null)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> XiniProfile.INI_1.sectionIdentity(null)).withMessage("name"));
    }

    @Test
    @DisplayName("identity methods preserve lone surrogates and are idempotent")
    void identityKeepsLoneSurrogatesAndIsIdempotent() {
        final List<String> names = List.of("Port", "é", "İ", "ΑΣ", "Straße", "a\uD800");
        for (final XiniProfile profile : XiniProfile.values()) {
            assertThat(profile.keyIdentity("a\uD800")).endsWith("\uD800");
            assertThat(profile.sectionIdentity("a\uD800")).endsWith("\uD800");
            for (final String name : names) {
                final String key = profile.keyIdentity(name);
                final String section = profile.sectionIdentity(name);
                assertThat(profile.keyIdentity(key)).isEqualTo(key);
                assertThat(profile.sectionIdentity(section)).isEqualTo(section);
            }
        }
    }
}
