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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;

import java.time.Duration;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Bounds every dynamic test of a stream, because a timeout on a test factory bounds only the factory call.
 *
 * <p>Each leaf runs under {@code assertTimeoutPreemptively}, so a case that loops ends as a red test that names
 * itself. Containers keep their names and their order; the children are wrapped as they are consumed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BoundedNodes {

    /**
     * Prevents instantiation of the static helper.
     */
    private BoundedNodes() {
    }

    /**
     * Wraps every test of the stream in a timeout.
     *
     * @param nodes dynamic nodes
     * @param limit longest run of one test
     * @return nodes with the same names and structure whose tests are bounded
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Stream<DynamicNode> bound(@NotNull final Stream<DynamicNode> nodes, @NotNull final Duration limit) {
        Objects.requireNonNull(limit, "limit");
        return Objects.requireNonNull(nodes, "nodes").map(node -> wrap(node, limit));
    }

    /**
     * Wraps one node.
     *
     * @param node dynamic test or container
     * @param limit longest run of one test
     * @return bounded node
     */
    @NotNull
    private static DynamicNode wrap(@NotNull final DynamicNode node, @NotNull final Duration limit) {
        if (node instanceof final DynamicContainer container) {
            return DynamicContainer.dynamicContainer(container.getDisplayName(),
                    container.getTestSourceUri().orElse(null),
                    container.getChildren().map(child -> wrap(child, limit)));
        }
        final DynamicTest test = (DynamicTest) node;
        return DynamicTest.dynamicTest(test.getDisplayName(), test.getTestSourceUri().orElse(null),
                () -> assertTimeoutPreemptively(limit, test.getExecutable(),
                        () -> test.getDisplayName() + " did not finish within " + limit));
    }
}
