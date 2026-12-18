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

package de.splatgames.aether.xini.script.internal.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the inactive-branch forwarding predicate.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxForwardingTest {
    @Test
    @DisplayName("only ordinary XINI errors are eligible for inactive-branch demotion")
    void demotesOnlyOrdinaryXiniErrors() {
        final Diagnostic warning = Diagnostic.builder(XiniScriptSyntaxCodes.SCRIPT_OPENER_IN_TEXT,
                XiniScriptSyntaxCodes.SCRIPT_OPENER_IN_TEXT.message()).build();
        final Diagnostic nonDemotable = Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED,
                XiniSyntaxCodes.LIMIT_EXCEEDED.message(Arg.code("file", "app.xini"), Arg.number("max", 1),
                        Arg.text("unit", "token"))).build();
        final Diagnostic ordinaryError = Diagnostic.builder(XiniScriptSyntaxCodes.HASH_IN_SCRIPT,
                XiniScriptSyntaxCodes.HASH_IN_SCRIPT.message()).build();

        assertAll(
                () -> assertThat(SyntaxForwarding.isDemotable(warning)).isFalse(),
                () -> assertThat(SyntaxForwarding.isDemotable(nonDemotable)).isFalse(),
                () -> assertThat(SyntaxForwarding.isDemotable(ordinaryError)).isTrue());
    }
}
