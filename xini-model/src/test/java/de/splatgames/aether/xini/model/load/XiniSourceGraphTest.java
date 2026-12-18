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
package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.xini.model.source.FileRead;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies successful and failed source-graph state invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSourceGraphTest {
    @Test
    @DisplayName("failed graphs omit mutable source-map identity from equality")
    void failedGraphEquality() {
        final ResourceId resource = ResourceId.parse("mem:/missing.ini");
        final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1, "not found");
        final FileRead.Failed failure = new FileRead.Failed(resource, problem, null);
        final XiniSourceGraph first = XiniSourceGraph.failed(failure, SourceMap.create());
        final XiniSourceGraph second = XiniSourceGraph.failed(failure, SourceMap.create());
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.root()).isNull(),
                () -> assertThat(first.rootFailure()).isEqualTo(failure),
                () -> assertThat(first.documents()).isEmpty(),
                () -> assertThat(first.find(resource)).isNull(),
                () -> assertThat(first.rank(resource)).isEqualTo(-1),
                () -> assertThat(first.visibleFrom(resource)).isEmpty(),
                () -> assertThat(first.sees(resource, resource)).isFalse(),
                () -> assertThatThrownBy(() -> first.rank(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> first.visibleFrom(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> first.sees(null, resource)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> first.sees(resource, null)).isInstanceOf(NullPointerException.class));
    }
}
