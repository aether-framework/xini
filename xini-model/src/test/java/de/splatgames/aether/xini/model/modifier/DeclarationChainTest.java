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
package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declaration-chain poison values and winner selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeclarationChainTest {
    @Test
    @DisplayName("chains preserve rank order and an explicit winner")
    void winnerAndEmptyChain() {
        final ResourceId resource = ResourceId.parse("mem:/app.ini");
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("app.ini", "a=1\na=2"), resource);
        final XiniPath path = XiniPath.of("a");
        final Declaration first = Declaration.of(path, resource, 0, unit.span(0, 3), unit.span(0, 1),
                unit.span(2, 3), 1, 1, null);
        final Declaration second = Declaration.of(path, resource, 1, unit.span(4, 7), unit.span(4, 5),
                unit.span(6, 7), 2, 1, null);
        final DeclarationChain chain = DeclarationChain.of(path, List.of(first, second), 1);
        final DeclarationChain empty = DeclarationChain.empty(path);
        final DeclarationChain typed = DeclarationChain.of(path, List.of(first, second), 1, XiniType.INT);
        final DeclarationChain refused = DeclarationChain.of(
                path, List.of(first, second), 1, null, List.of(first));
        final DeclarationChain whollyRefused = DeclarationChain.of(
                path, List.of(first, second), -1, null, List.of(first, second));
        final Declaration absent = Declaration.of(path, resource, 2, unit.span(4, 7), unit.span(4, 5),
                unit.span(6, 7), 2, 1, null);
        assertAll(
                () -> assertThat(chain.winner()).isSameAs(second),
                () -> assertThat(chain.isDuplicated()).isTrue(),
                () -> assertThat(chain.declaredType()).isNull(),
                () -> assertThat(typed.declaredType()).isEqualTo(XiniType.INT),
                () -> assertThat(typed).isNotEqualTo(chain),
                () -> assertThat(typed.hashCode()).isNotEqualTo(chain.hashCode()),
                () -> assertThat(refused.refused()).containsExactly(first),
                () -> assertThat(refused.isRefused(first)).isTrue(),
                () -> assertThat(refused).isNotEqualTo(chain),
                () -> assertThat(refused.toString()).endsWith(", 1 refused]"),
                () -> assertThat(chain.toString()).doesNotContain("refused"),
                () -> assertThat(whollyRefused.winner()).isNull(),
                () -> assertThat(whollyRefused.winnerIndex()).isEqualTo(-1),
                () -> assertThat(empty.isEmpty()).isTrue(),
                () -> assertThat(empty.winner()).isNull(),
                () -> assertThat(empty.declaredType()).isNull(),
                () -> assertThatThrownBy(() -> DeclarationChain.of(path, List.of(), 0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> DeclarationChain.of(
                        path, List.of(first, second), 1, null, List.of(second)))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("winner"),
                () -> assertThatThrownBy(() -> DeclarationChain.of(
                        path, List.of(first, second), 1, null, List.of(first, first)))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("repeated"),
                () -> assertThatThrownBy(() -> DeclarationChain.of(
                        path, List.of(first, second), 1, null, List.of(absent)))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("occurrence order"),
                () -> assertThatThrownBy(() -> DeclarationChain.of(
                        path, List.of(first, second), -1, null, List.of()))
                        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("refused"));
    }
}
