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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the exact refused-override code and severity selection of facade leniency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OverrideLeniencyTest {

    @Test
    void strictModeReturnsTheInputListInstance() {
        final List<Diagnostic> diagnostics = List.of(diagnostic(TestCodes.NOT_OPEN));
        assertThat(OverrideLeniency.apply(diagnostics, false)).isSameAs(diagnostics);
    }

    @Test
    void lenientModeLowersOnlyTheThreeErrorFormsAndKeepsOrder() {
        final Diagnostic notOpen = diagnostic(TestCodes.NOT_OPEN);
        final Diagnostic unrelated = diagnostic(TestCodes.UNRELATED);
        final Diagnostic overrideRequired = diagnostic(TestCodes.OVERRIDE_REQUIRED);
        final Diagnostic alreadyWarning = diagnostic(TestCodes.NOT_PERMITTED).withSeverity(Severity.WARNING);
        final Diagnostic notPermitted = diagnostic(TestCodes.NOT_PERMITTED);
        final List<Diagnostic> result = OverrideLeniency.apply(List.of(
                notOpen, unrelated, overrideRequired, alreadyWarning, notPermitted), true);
        assertThat(result).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1600", "XINI1601", "XINI1602", "XINI1603", "XINI1603");
        assertThat(result).extracting(Diagnostic::severity).containsExactly(
                Severity.WARNING, Severity.ERROR, Severity.WARNING, Severity.WARNING, Severity.WARNING);
        assertThat(result.get(1)).isSameAs(unrelated);
        assertThat(result.get(3)).isSameAs(alreadyWarning);
    }

    /**
     * Creates one locationless error diagnostic.
     *
     * @param code test code
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final TestCodes code) {
        return Diagnostic.builder(code, Message.text(code.spec().id())).build();
    }

    /**
     * Supplies isolated identifiers for the leniency utility without changing the product code registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TestCodes implements CodeDeclaration {
        /**
         * First lowered refusal.
         */
        NOT_OPEN("XINI1600"),
        /**
         * Nearby non-refusal.
         */
        UNRELATED("XINI1601"),
        /**
         * Second lowered refusal.
         */
        OVERRIDE_REQUIRED("XINI1602"),
        /**
         * Third lowered refusal.
         */
        NOT_PERMITTED("XINI1603");

        /**
         * Immutable declaration metadata.
         */
        @NotNull
        private final CodeSpec spec;

        /**
         * Creates one test declaration.
         *
         * @param id wire identifier
         */
        TestCodes(@NotNull final String id) {
            this.spec = CodeSpec.of(id, Severity.ERROR, "test refusal", "test refusal");
        }

        /**
         * Returns declaration metadata.
         *
         * @return immutable test specification
         */
        @NotNull
        @Override
        public CodeSpec spec() {
            return this.spec;
        }

        /**
         * Returns the XINI code space.
         *
         * @return XINI code space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return XiniCodeSpace.SPACE;
        }
    }
}
