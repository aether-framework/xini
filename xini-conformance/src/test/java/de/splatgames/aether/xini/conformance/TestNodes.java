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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Executes runner-agnostic test nodes for self-tests of harness builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestNodes {

    /**
     * Prevents instantiation of the runner utility.
     */
    private TestNodes() {
    }

    /**
     * Runs every case iteratively and records pass or failure in encounter order.
     *
     * <p>The wrapping root group is omitted from slash-separated case paths. A {@code null} map value means the case
     * passed; the returned unmodifiable view therefore deliberately does not use {@link Map#copyOf(Map)}.
     *
     * @param node root node to execute
     * @return ordered unmodifiable map from case path to failure, with {@code null} for success
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    static @UnmodifiableView Map<String, Throwable> run(@NotNull final TestNode node) {
        Objects.requireNonNull(node, "node");
        final LinkedHashMap<String, Throwable> failures = new LinkedHashMap<>();
        final ArrayDeque<Pending> pending = new ArrayDeque<>();
        if (node instanceof final TestGroup group) {
            for (final TestNode child : group.children().reversed()) {
                pending.push(new Pending(child, child.name()));
            }
        } else {
            pending.push(new Pending(node, node.name()));
        }
        while (!pending.isEmpty()) {
            final Pending next = pending.pop();
            if (next.node() instanceof final TestCase testCase) {
                try {
                    testCase.body().run();
                    failures.put(next.path(), null);
                } catch (final Throwable failure) {
                    failures.put(next.path(), failure);
                }
            } else {
                final TestGroup group = (TestGroup) next.node();
                for (final TestNode child : group.children().reversed()) {
                    pending.push(new Pending(child, next.path() + '/' + child.name()));
                }
            }
        }
        return Collections.unmodifiableMap(failures);
    }

    /**
     * Carries one node and its root-relative display path through the iterative walk.
     *
     * @param node node awaiting execution or expansion
     * @param path slash-separated path excluding the wrapping root group
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull TestNode node, @NotNull String path) {
    }
}
