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
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies all built-in write policies against value-free requests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniWritePolicyTest {

    @Test
    @DisplayName("built-in policies are named singletons")
    void exposesNamedSingletons() {
        assertAll(
                () -> assertThat(XiniWritePolicy.definingFile()).isSameAs(XiniWritePolicy.definingFile())
                        .hasToString("definingFile"),
                () -> assertThat(XiniWritePolicy.rootOverride()).isSameAs(XiniWritePolicy.rootOverride())
                        .hasToString("rootOverride"),
                () -> assertThat(XiniWritePolicy.rootOnly()).isSameAs(XiniWritePolicy.rootOnly())
                        .hasToString("rootOnly"));
    }

    @Test
    @DisplayName("root override redirects updates and inserts but not included removals")
    void appliesRootOverrideRules() {
        final XiniFileImage root = image("mem:/root.xini");
        final XiniFileImage include = image("mem:/base.xini");

        assertAll(
                () -> assertThat(XiniWritePolicy.rootOverride().decide(
                        request(XiniWriteRequest.Kind.UPDATE, root, include, List.of(include))).target())
                        .isSameAs(root),
                () -> assertThat(XiniWritePolicy.rootOverride().decide(
                        request(XiniWriteRequest.Kind.INSERT, root, null, List.of())).target()).isSameAs(root),
                () -> assertThat(XiniWritePolicy.rootOverride().decide(
                        request(XiniWriteRequest.Kind.REMOVE, root, root, List.of(root, include))).kind())
                        .isEqualTo(XiniWriteDecision.Kind.REFUSE),
                () -> assertThat(XiniWritePolicy.rootOverride().decide(
                        request(XiniWriteRequest.Kind.REMOVE, root, root, List.of(root))).kind())
                        .isEqualTo(XiniWriteDecision.Kind.PROCEED));
    }

    @Test
    @DisplayName("root only refuses every operation owned by an include")
    void appliesRootOnlyRules() {
        final XiniFileImage root = image("mem:/root.xini");
        final XiniFileImage include = image("mem:/base.xini");

        assertAll(
                () -> assertThat(XiniWritePolicy.rootOnly().decide(
                        request(XiniWriteRequest.Kind.UPDATE, root, include, List.of(include))).kind())
                        .isEqualTo(XiniWriteDecision.Kind.REFUSE),
                () -> assertThat(XiniWritePolicy.rootOnly().decide(
                        request(XiniWriteRequest.Kind.REPLACE_SCRIPT, root, include, List.of(include))).kind())
                        .isEqualTo(XiniWriteDecision.Kind.REFUSE),
                () -> assertThat(XiniWritePolicy.rootOnly().decide(
                        request(XiniWriteRequest.Kind.REMOVE, root, root, List.of(root, include))).kind())
                        .isEqualTo(XiniWriteDecision.Kind.REFUSE),
                () -> assertThat(XiniWritePolicy.rootOnly().decide(
                        request(XiniWriteRequest.Kind.INSERT, root, null, List.of())).target()).isSameAs(root));
    }

    /**
     * Creates one request over a root and one optional defining file.
     *
     * @param kind operation kind
     * @param root root image
     * @param defining defining image or {@code null}
     * @param definingFiles all active defining files
     * @return immutable policy request
     */
    @NotNull
    private static PlannedRequest request(@NotNull final XiniWriteRequest.Kind kind,
                                          @NotNull final XiniFileImage root,
                                          @Nullable final XiniFileImage defining,
                                          @NotNull final List<XiniFileImage> definingFiles) {
        final List<XiniFileImage> files = defining == null || defining.resource().equals(root.resource())
                ? List.of(root) : List.of(root, defining);
        final List<XiniWritability> verdicts = files.stream().map(ignored -> XiniWritability.WRITABLE).toList();
        return new PlannedRequest(kind, XiniPath.of("key"), defining, definingFiles, root,
                files, verdicts, Set.of());
    }

    /**
     * Creates an empty memory image.
     *
     * @param resource canonical identity spelling
     * @return immutable image
     */
    @NotNull
    private static XiniFileImage image(@NotNull final String resource) {
        final SourceText text = SourceText.of(resource, "");
        return XiniFileImage.ofText(ResourceId.parse(resource), OriginKind.MEMORY,
                new LoadResult.Loaded(text, StandardCharsets.UTF_8, false));
    }
}
