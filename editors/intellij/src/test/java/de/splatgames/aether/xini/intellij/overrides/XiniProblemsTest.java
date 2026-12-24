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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInspection.ProblemHighlightType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Verifies which problems get the look of an unknown symbol.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The look of a problem")
class XiniProblemsTest {

    @ParameterizedTest
    @ValueSource(strings = {"XINI0240", "XINI1100", "XINI1112", "XINI1129", "XINI1132", "XINI1300", "XINI1403",
            "XINI1721", "XINI2116", "XINI2201", "XINI2202", "XINI2204", "XINI2209", "XINI2210", "XINI2211", "XINI2212",
            "XINI2501", "XINI2513", "XINI2611", "XINI2614", "XINI2616", "XINI2619"})
    @DisplayName("is that of an unknown symbol for a name that leads nowhere")
    void unknownNames(@NotNull final String code) {
        assertEquals(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL, XiniProblems.look(code, "cannot find it"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"XINI0100", "XINI1200", "XINI1605", "XINI1727", "XINI2208", "XINI2301", "XINI2801",
            "XINI7202", "XINI7204"})
    @DisplayName("is the usual one of the severity for every other problem")
    void otherProblems(@NotNull final String code) {
        assertNull(XiniProblems.look(code, "struct `P` has no field `z`"));
    }

    @Test
    @DisplayName("is the usual one for a problem without a code")
    void withoutCode() {
        assertNull(XiniProblems.look(null, "cannot find it"));
    }

    @Test
    @DisplayName("tells a field that does not exist from one that is missing or written twice")
    void fields() {
        assertEquals(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
                XiniProblems.look("XINI2310", "struct `P` has no field `z`"));
        assertNull(XiniProblems.look("XINI2310", "struct `P` needs field `x`"));
        assertNull(XiniProblems.look("XINI2310", "struct `P` repeats field `x`"));
    }

    @Test
    @DisplayName("needs nothing of a problem that newer versions of the IDE changed")
    void readsWhatEveryVersionHas() throws IOException {
        final Set<String> used = new TreeSet<>();
        final String name = "XiniOverridesServer$Problems.class";
        try (InputStream file = Objects.requireNonNull(XiniOverridesServer.class.getResourceAsStream(name), name)) {
            ClassFile.of().parse(file.readAllBytes()).constantPool().forEach(entry -> {
                if (entry instanceof MemberRefEntry member
                        && member.owner().asInternalName().equals("org/eclipse/lsp4j/Diagnostic")) {
                    used.add(member.name().stringValue() + member.type().stringValue());
                }
            });
        }
        // since LSP4J 1.0 getMessage() returns a text or marked-up content, and a call of the old method fails
        assertEquals(Set.of("getCode()Lorg/eclipse/lsp4j/jsonrpc/messages/Either;"), used);
    }
}
