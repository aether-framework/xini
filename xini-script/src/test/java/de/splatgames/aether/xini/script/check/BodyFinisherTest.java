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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the finishing pass on states the checker cannot reach through source text today.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BodyFinisherTest {
    private static final Span SPAN = Span.of(0, 0, 1);

    @Test
    @DisplayName("a local whose type stays an unsolved variable is XINI2304")
    void reportsLocalsThatCannotBeInferred() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);
        final Inference inference = new Inference(reports, new Conversions(TypeTable.empty(), 0), _ -> false);
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        scopes.declare("open", inference.literals().fresh(), false, SPAN, false).read();
        scopes.declare("done", CheckType.INT, false, SPAN, false).read();
        final BodyFinisher finisher = new BodyFinisher(inference, reports, scopes, new ArrayList<>(),
                new ArrayList<>(), TypeTable.empty(),
                MatchChecker.create(TypeTable.empty(), reports, Budget.builder().build()), Budget.builder().build(),
                at -> false, _ -> false);

        finisher.finish();

        assertThat(sink.snapshot().all()).singleElement().satisfies(item -> {
            assertThat(item.code().id()).isEqualTo("XINI2304");
            assertThat(item.message().toPlainString())
                    .isEqualTo("the type of `open` is not clear; write it after the name");
        });
    }

    @Test
    @DisplayName("a node that is not a block is wrapped in an error block, and a statement kind is not an expression")
    void wrapsPoisonInBlocks() {
        final Diagnostics sink = Diagnostics.create();
        final CheckReports reports = new CheckReports(sink);
        final BodyFinisher finisher = new BodyFinisher(new Inference(reports,
                new Conversions(TypeTable.empty(), 0), _ -> false), reports, new LocalScopes(),
                new ArrayList<>(), new ArrayList<>(), TypeTable.empty(),
                MatchChecker.create(TypeTable.empty(), reports, Budget.builder().build()), Budget.builder().build(),
                at -> false, _ -> false);

        final HirExpr.Block block = finisher.asBlock(Draft.error(SPAN));

        assertThat(block.statements()).isEmpty();
        assertThat(block.tail()).isEqualTo(new HirExpr.Error(SPAN));
        assertThat(block.type()).isEqualTo(CheckType.ERROR);
    }
}
