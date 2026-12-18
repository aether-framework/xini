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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered coalescing, file projections, immutability, and the hard size bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChangeLogTest {

    @Test
    @DisplayName("replacement retains first-change order and removal is persistent")
    void replacesAndRemovesPathsInOrder() {
        final PendingChange first = change("a", 1, "mem:/a.xini");
        final PendingChange second = change("b", 2, "mem:/b.xini");
        final PendingChange replacement = change("a", 3, "mem:/b.xini");
        final ChangeLog log = ChangeLog.empty().with(first).with(second).with(replacement);

        assertAll(
                () -> assertThat(log.paths()).containsExactly(XiniPath.of("a"), XiniPath.of("b")),
                () -> assertThat(log.changes()).containsExactly(replacement, second),
                () -> assertThat(log.find(XiniPath.of("a"))).isSameAs(replacement),
                () -> assertThat(log.contains(XiniPath.of("missing"))).isFalse(),
                () -> assertThat(log.without(XiniPath.of("missing"))).isSameAs(log),
                () -> assertThat(log.without(XiniPath.of("a")).paths()).containsExactly(XiniPath.of("b")));
    }

    @Test
    @DisplayName("file projections retain first target and log order")
    void projectsDirtyFilesAndChanges() {
        final PendingChange first = change("a", 1, "mem:/b.xini");
        final PendingChange second = change("b", 2, "mem:/a.xini");
        final PendingChange third = change("c", 3, "mem:/b.xini");
        final ChangeLog log = ChangeLog.empty().with(first).with(second).with(third);

        assertAll(
                () -> assertThat(log.files()).containsExactly(
                        ResourceId.parse("mem:/b.xini"), ResourceId.parse("mem:/a.xini")),
                () -> assertThat(log.changesFor(ResourceId.parse("mem:/b.xini")))
                        .containsExactly(first, third),
                () -> assertThat(log).hasToString("ChangeLog[3 changes, 2 files]"),
                () -> assertThatThrownBy(() -> log.changes().add(first))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("builder and immutable operations have identical ordered semantics")
    void builderMatchesImmutableOperations() {
        final PendingChange first = change("a", 1, "mem:/a.xini");
        final PendingChange second = change("b", 2, "mem:/b.xini");
        final PendingChange replacement = change("a", 3, "mem:/b.xini");
        final ChangeLog expected = ChangeLog.empty().with(first).with(second).with(replacement)
                .without(XiniPath.of("b"));
        final ChangeLog.Builder builder = ChangeLog.empty().toBuilder();
        builder.record(first).record(second).record(replacement).remove(XiniPath.of("b"));

        assertAll(
                () -> assertThat(builder.find(XiniPath.of("a"))).isSameAs(replacement),
                () -> assertThat(builder.size()).isEqualTo(1),
                () -> assertThat(builder.build()).isEqualTo(expected).hasSameHashCodeAs(expected));
    }

    @Test
    @DisplayName("the maximum permits replacement but rejects one new path")
    void enforcesMaximumSize() {
        final ChangeLog.Builder builder = ChangeLog.empty().toBuilder();
        for (int index = 0; index < ChangeLog.MAX_SIZE; index++) {
            builder.record(change(Integer.toString(index), index, "mem:/app.xini"));
        }
        final ChangeLog full = builder.build();
        final PendingChange replacement = change("0", -1, "mem:/app.xini");

        assertAll(
                () -> assertThat(full.size()).isEqualTo(ChangeLog.MAX_SIZE),
                () -> assertThat(full.with(replacement).find(XiniPath.of("0"))).isEqualTo(replacement),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> full.with(change("overflow", 1, "mem:/app.xini"))),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> builder.record(change("overflow", 1, "mem:/app.xini"))));
    }

    @Test
    @DisplayName("written files leave the log and a change keeps its targets in other files")
    void dropsTargetsInWrittenFiles() {
        final ResourceId first = ResourceId.parse("mem:/a.xini");
        final ResourceId second = ResourceId.parse("mem:/b.xini");
        final PendingChange done = change("a", 1, "mem:/a.xini");
        final PendingChange open = change("b", 2, "mem:/b.xini");
        final WriteTarget written = open.targets().getFirst();
        final PendingChange both = new PendingChange(XiniWriteRequest.Kind.REMOVE, XiniPath.of("c"), null,
                List.of(done.targets().getFirst(), written), null, CommentPolicy.ATTACHED, List.of(), true);
        final ChangeLog log = ChangeLog.empty().with(both).with(done).with(open);

        final ChangeLog rest = log.withoutTargetsIn(List.of(first));

        assertAll(
                () -> assertThat(rest.paths()).containsExactly(XiniPath.of("c"), XiniPath.of("b")),
                () -> assertThat(rest.find(XiniPath.of("c")).targets()).containsExactly(written),
                () -> assertThat(rest.find(XiniPath.of("c")).isSecret()).isTrue(),
                () -> assertThat(rest.find(XiniPath.of("b"))).isSameAs(open),
                () -> assertThat(log.withoutTargetsIn(List.of())).isSameAs(log),
                () -> assertThat(log.withoutTargetsIn(List.of(ResourceId.parse("mem:/z.xini")))).isSameAs(log),
                () -> assertThat(log.withoutTargetsIn(List.of(first, second))).isSameAs(ChangeLog.empty()));
    }

    @Test
    @DisplayName("a comment policy replaces the rule of removals only")
    void replacesTheCommentPolicyOfRemovals() {
        final PendingChange insertion = change("a", 1, "mem:/a.xini");
        final PendingChange removal = new PendingChange(XiniWriteRequest.Kind.REMOVE, XiniPath.of("c"), null,
                insertion.targets(), null, CommentPolicy.ATTACHED, List.of(), false);
        final ChangeLog log = ChangeLog.empty().with(removal).with(insertion);

        final ChangeLog changed = log.withCommentPolicy(CommentPolicy.NONE);

        assertAll(
                () -> assertThat(changed.paths()).containsExactly(XiniPath.of("c"), XiniPath.of("a")),
                () -> assertThat(changed.find(XiniPath.of("c")).comments()).isEqualTo(CommentPolicy.NONE),
                () -> assertThat(changed.find(XiniPath.of("a"))).isSameAs(insertion),
                () -> assertThat(log.withCommentPolicy(CommentPolicy.ATTACHED)).isSameAs(log));
    }

    /**
     * Creates one insertion change for a scalar value.
     *
     * @param name one-segment path
     * @param value integer value
     * @param resource target identity spelling
     * @return pending insertion
     */
    @NotNull
    private static PendingChange change(@NotNull final String name, final int value,
                                        @NotNull final String resource) {
        final XiniPath path = XiniPath.of(name);
        final InsertionPoint point = InsertionPoint.of(ResourceId.parse(resource), XiniPath.root(),
                InsertionPoint.Kind.START_OF_BODY, null, 0, false, null, 0, "\n");
        return new PendingChange(XiniWriteRequest.Kind.INSERT, path, XiniValue.of(value),
                List.of(WriteTarget.insertion(point)), name + " = " + value, null, List.of(), false);
    }
}
