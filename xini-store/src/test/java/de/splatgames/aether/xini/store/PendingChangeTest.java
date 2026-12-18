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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.InsertionPoint;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies operation-specific pending change fields and value-free descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PendingChangeTest {

    @Test
    @DisplayName("an insertion exposes source data only through explicit accessors")
    void exposesInsertionFieldsSafely() {
        final XiniPath path = XiniPath.of("password");
        final XiniValue value = XiniValue.secret(XiniValue.of("new-secret"));
        final PendingChange change = new PendingChange(XiniWriteRequest.Kind.INSERT, path, value,
                List.of(target("mem:/app.xini", path)), "password = \"new-secret\"", null, List.of(), true);

        assertAll(
                () -> assertThat(change.kind()).isEqualTo(XiniWriteRequest.Kind.INSERT),
                () -> assertThat(change.path()).isEqualTo(path),
                () -> assertThat(change.value()).isSameAs(value),
                () -> assertThat(change.spelling()).isEqualTo("password = \"new-secret\""),
                () -> assertThat(change.comments()).isNull(),
                () -> assertThat(change.notes()).isEmpty(),
                () -> assertThat(change.isSecret()).isTrue(),
                () -> assertThat(change.toString()).isEqualTo(
                        "PendingChange[INSERT password -> mem:/app.xini]").doesNotContain("new-secret"));
    }

    @Test
    @DisplayName("remove fields are mutually consistent")
    void validatesRemoveFields() {
        final XiniPath path = XiniPath.of("key");
        final List<WriteTarget> targets = List.of(target("mem:/app.xini", path));
        final PendingChange removal = new PendingChange(XiniWriteRequest.Kind.REMOVE, path, null,
                targets, null, CommentPolicy.ATTACHED, List.of(), false);
        final Diagnostic error = Diagnostic.builder(XiniWriteCodes.READ_ONLY,
                XiniWriteCodes.READ_ONLY.message(Arg.code("path", "key"))).build();

        assertAll(
                () -> assertThat(removal.value()).isNull(),
                () -> assertThat(removal.spelling()).isNull(),
                () -> assertThat(removal.comments()).isEqualTo(CommentPolicy.ATTACHED),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PendingChange(
                        XiniWriteRequest.Kind.REMOVE, path, XiniValue.of(1), targets, null,
                        CommentPolicy.ATTACHED, List.of(), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PendingChange(
                        XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(1), targets, "1",
                        CommentPolicy.ATTACHED, List.of(), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PendingChange(
                        XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(1), List.of(), "1",
                        null, List.of(), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PendingChange(
                        XiniWriteRequest.Kind.INSERT, XiniPath.root(), XiniValue.of(1), targets, "1",
                        null, List.of(), false)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new PendingChange(
                        XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(1), targets, "1",
                        null, List.of(error), false)));
    }

    @Test
    @DisplayName("secret hashes never derive from secret values or spellings")
    void masksSecretHashes() {
        final XiniPath path = XiniPath.of("password");
        final List<WriteTarget> targets = List.of(target("mem:/app.xini", path));
        final PendingChange first = new PendingChange(XiniWriteRequest.Kind.UPDATE, path,
                XiniValue.secret(XiniValue.of("first-secret")), targets, "\"first-secret\"", null, List.of(), true);
        final PendingChange second = new PendingChange(XiniWriteRequest.Kind.UPDATE, path,
                XiniValue.secret(XiniValue.of("second-secret")), targets, "\"second-secret\"", null, List.of(), true);

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("equality excludes notes and separates changed spellings")
    void comparesPersistedFields() {
        final XiniPath path = XiniPath.of("key");
        final List<WriteTarget> targets = List.of(target("mem:/app.xini", path));
        final PendingChange first = new PendingChange(XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(2),
                targets, "2", null, List.of(), false);
        final PendingChange equal = new PendingChange(XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(2),
                targets, "2", null, List.of(), true);
        final PendingChange apart = new PendingChange(XiniWriteRequest.Kind.UPDATE, path, XiniValue.of(2),
                targets, "02", null, List.of(), false);

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(apart),
                () -> assertThat(first.hashCode()).isNotEqualTo(apart.hashCode()));
    }

    /**
     * Creates one start-of-body insertion target.
     *
     * @param resource file identity spelling
     * @param path changed path
     * @return insertion target
     */
    @NotNull
    private static WriteTarget target(@NotNull final String resource, @NotNull final XiniPath path) {
        final InsertionPoint point = InsertionPoint.of(ResourceId.parse(resource),
                path.parent(), InsertionPoint.Kind.START_OF_BODY, null, 0, false, null, 0, "\n");
        return WriteTarget.insertion(point);
    }
}
