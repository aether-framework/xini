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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.isolation.diagnostic.XiniIsolationCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the discovery of code enums from the class path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeEnumsTest {

    @Test
    @DisplayName("discovery finds every code enum of the published modules in class-name order")
    void discoversEveryEnum() {
        final List<Class<? extends Enum<?>>> enums = CodeEnums.discover();
        assertThat(enums).hasSizeGreaterThanOrEqualTo(31)
                .contains(XiniSyntaxCodes.class, XiniIsolationCodes.class)
                .isSortedAccordingTo((left, right) -> left.getName().compareTo(right.getName()))
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("the facade's code catalogue is a subset of the discovered codes")
    void catalogueIsCovered() {
        final List<String> discovered = new ArrayList<>();
        for (final Class<? extends Enum<?>> codes : CodeEnums.discover()) {
            CodeEnums.codes(codes).forEach(code -> discovered.add(code.id()));
        }
        assertThat(discovered).doesNotHaveDuplicates()
                .containsAll(XiniCodeCatalog.codes().stream().map(DiagnosticCode::id).toList());
    }

    @Test
    @DisplayName("an enum's directory is its simple name in hyphenated lower case")
    void directoryNames() {
        assertThat(CodeEnums.directory(XiniSyntaxCodes.class)).isEqualTo("xini-syntax-codes");
        assertThat(CodeEnums.directory(XiniIsolationCodes.class)).isEqualTo("xini-isolation-codes");
        assertThat(CodeEnums.codes(XiniSyntaxCodes.class).getFirst().id()).isEqualTo("XINI0001");
    }
}
