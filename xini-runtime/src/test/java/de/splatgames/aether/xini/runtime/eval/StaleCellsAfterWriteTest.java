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
package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a call never reads a settled cell that depends on a written key through another computed key, also
 * when the cell was settled after the writes were walked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class StaleCellsAfterWriteTest {

    @Test
    @DisplayName("a cell settled after a write that reads the written key through another cell is evaluated again")
    void evaluatesATransitiveReaderAgain() {
        final MapView view = new MapView().data("pool.current", XiniValue.of(8)).computed("pool.mid")
                .computed("pool.top");
        final ComputedCells cells = ComputedCells.create(view);
        final TestProgram program = new TestProgram().cells(cells)
                .key("pool.mid", (context, environment) -> XiniValue.of(
                        Long.parseLong(Objects.requireNonNull(environment.read(context, path("pool.current"), null))
                                .text())))
                .key("pool.top", (context, environment) -> XiniValue.of(
                        Long.parseLong(Objects.requireNonNull(environment.read(context, path("pool.mid"), null))
                                .text()) + 1))
                .function("pool.m", MutatingFunction.of(0, true, (context, environment, _) -> {
                    environment.write(context, path("pool.current"), XiniValue.of(20));
                    final ComputedCells.CellKey mid = new ComputedCells.CellKey(path("pool.mid"), MapView.FILE);
                    final ComputedCells.CellKey top = new ComputedCells.CellKey(path("pool.top"), MapView.FILE);
                    // another evaluation settles both cells from the old value after the write was walked
                    cells.commit(Map.of(
                            mid, new ComputedCell.Value(XiniValue.of(8), Set.of(path("pool.current")), false),
                            top, new ComputedCell.Value(XiniValue.of(9), Set.of(path("pool.mid")), false)));
                    return CallOutcome.value(Objects.requireNonNull(environment.read(context, path("pool.top"), null)));
                }), false)
                .writes("pool.m", "pool.current");
        final ScriptOutcome outcome;
        try (InProcessExecutor executor = InProcessExecutor.create(program,
                ScriptPolicy.allow().allowWrites().build())) {
            outcome = executor.execute(ExecutionRequest.call(path("pool.m"), List.of())).single();
        }

        assertThat(TestProgram.show(outcome)).isEqualTo("21");
    }
}
