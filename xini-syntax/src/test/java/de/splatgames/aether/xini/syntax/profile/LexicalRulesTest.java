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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexical profile-rule validation and membership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexicalRulesTest {

    @Test
    @DisplayName("null string components are rejected by component name")
    void rejectsNullStrings() {
        assertAll(
                () -> assertThatThrownBy(() -> new LexicalRules(null, "#", false, "=", false, false, false))
                        .isInstanceOf(NullPointerException.class).hasMessage("blankCharacters"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", null, false, "=", false, false, false))
                        .isInstanceOf(NullPointerException.class).hasMessage("commentStarters"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, null, false, false, false))
                        .isInstanceOf(NullPointerException.class).hasMessage("delimiters"));
    }

    @Test
    @DisplayName("empty required sets are rejected while an empty comment set is accepted")
    void validatesEmptySets() {
        assertAll(
                () -> assertThatThrownBy(() -> new LexicalRules("", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(new LexicalRules(" ", "", false, "=", false, false, false).commentStarters())
                        .isEmpty());
    }

    @Test
    @DisplayName("line terminators surrogates unordered characters and duplicates are rejected")
    void rejectsInvalidCharacterSets() {
        assertAll(
                () -> assertThatThrownBy(() -> new LexicalRules("\n", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules("\r", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "\n", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "\r", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "\n", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "\r", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules("\uD800", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules("\uDC00", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "\uD800", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "\uDC00", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "\uD800", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "\uDC00", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters contains a forbidden character at index 0"),
                () -> assertThatThrownBy(() -> new LexicalRules(" \t", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters must be in strictly ascending order"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", ";#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters must be in strictly ascending order"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "=:", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters must be in strictly ascending order"),
                () -> assertThatThrownBy(() -> new LexicalRules("  ", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters must be in strictly ascending order"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "##", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters must be in strictly ascending order"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, "==", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("delimiters must be in strictly ascending order"));
    }

    @Test
    @DisplayName("the three character sets must be pairwise disjoint")
    void rejectsSharedCharacters() {
        assertAll(
                () -> assertThatThrownBy(() -> new LexicalRules("#", "#", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters and commentStarters must be disjoint"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "#", false, " =", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("blankCharacters and delimiters must be disjoint"),
                () -> assertThatThrownBy(() -> new LexicalRules(" ", "=", false, "=", false, false, false))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("commentStarters and delimiters must be disjoint"));
    }

    @Test
    @DisplayName("membership accepts BMP members without truncating arbitrary integers")
    void membershipAcceptsOnlyBmpMembers() {
        final LexicalRules rules = new LexicalRules("\t ", "#;", false, "=", true, false, false);
        assertAll(
                () -> assertThat(rules.isBlank(' ')).isTrue(),
                () -> assertThat(rules.isBlank('\t')).isTrue(),
                () -> assertThat(rules.isBlank(0xA0)).isFalse(),
                () -> assertThat(rules.isBlank(0x0B)).isFalse(),
                () -> assertThat(rules.isCommentStart('#')).isTrue(),
                () -> assertThat(rules.isCommentStart(';')).isTrue(),
                () -> assertThat(rules.isCommentStart('!')).isFalse(),
                () -> assertThat(rules.isDelimiter('=')).isTrue(),
                () -> assertThat(rules.isDelimiter(':')).isFalse(),
                () -> assertThat(rules.isBlank(-1)).isFalse(),
                () -> assertThat(rules.isBlank(0x1F600)).isFalse(),
                () -> assertThat(rules.isBlank(0x10009)).isFalse());
    }

    @Test
    @DisplayName("records with equal components compare and hash equally")
    void recordEqualityUsesComponents() {
        final LexicalRules first = new LexicalRules("\t ", "#;", false, "=", true, false, false);
        final LexicalRules second = new LexicalRules("\t ", "#;", false, "=", true, false, false);
        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }
}
