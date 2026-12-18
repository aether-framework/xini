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

import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the forced INI-level syntax subject and its profile selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniSyntaxTest {

    @Test
    @DisplayName("one entry has the literal expected tree")
    void treeOfAnEntry() {
        assertThat(IniSyntax.tree(XiniProfile.INI_1, "a=1")).isEqualTo("""
                FILE@0..3
                  ROOT_SECTION@0..3
                    ENTRY@0..3
                      KEY_TEXT@0..1 "a"
                      EQUALS@1..2 "="
                      PLAIN_VALUE@2..3
                        BARE_VALUE@2..3 "1"
                  EOF@3..3 ""
                """);
    }

    @Test
    @DisplayName("tree dumps end with diagnostic lines")
    void treeEndsWithDiagnosticLines() {
        assertThat(IniSyntax.tree(XiniProfile.INI_1, "[a\n"))
                .endsWith("error[XINI0020]@0..1: section header is not closed; missing `]`\n");
    }

    @Test
    @DisplayName("the loader profile changes how a key without a delimiter is classified")
    void profileChangesTheReading() {
        assertThat(IniSyntax.hasErrors(XiniProfile.CONFIGPARSER, "key")).isTrue();
        assertThat(IniSyntax.hasErrors(XiniProfile.INI_1, "key")).isFalse();
        assertThat(IniSyntax.hasErrors(XiniProfile.WINDOWS, "key")).isFalse();
    }

    @Test
    @DisplayName("syntax entry points reject null arguments")
    void rejectsNull() {
        assertThatThrownBy(() -> IniSyntax.parse((XiniProfile) null, ""))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("profile");
        assertThatThrownBy(() -> IniSyntax.parse(XiniProfile.INI_1, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("text");
    }
}
