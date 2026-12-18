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
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies write decision factories, equality, bounds, and value-free descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniWriteDecisionTest {

    @Test
    @DisplayName("factories populate only fields belonging to their kind")
    void createsAllDecisionKinds() {
        final XiniFileImage file = image("mem:/app.xini");
        final XiniWriteDecision proceed = XiniWriteDecision.proceed();
        final XiniWriteDecision write = XiniWriteDecision.writeTo(file);
        final XiniWriteDecision refusal = XiniWriteDecision.refuse("  host rule  ");

        assertAll(
                () -> assertThat(XiniWriteDecision.proceed()).isSameAs(proceed),
                () -> assertThat(proceed.kind()).isEqualTo(XiniWriteDecision.Kind.PROCEED),
                () -> assertThat(proceed.target()).isNull(),
                () -> assertThat(write.target()).isSameAs(file),
                () -> assertThat(refusal.reason()).isEqualTo("host rule"),
                () -> assertThat(refusal).hasToString("XiniWriteDecision[REFUSE]")
                        .asString().doesNotContain("host rule"));
    }

    @Test
    @DisplayName("refusal reasons are stripped and bounded")
    void validatesRefusalReasons() {
        assertAll(
                () -> assertThat(XiniWriteDecision.refuse("x".repeat(1_024)).reason()).hasSize(1_024),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniWriteDecision.refuse(" \t ")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> XiniWriteDecision.refuse("x".repeat(1_025))),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniWriteDecision.refuse(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniWriteDecision.writeTo(null)));
    }

    @Test
    @DisplayName("equality uses target resource and refusal reason")
    void comparesStructuralFields() {
        final XiniWriteDecision first = XiniWriteDecision.writeTo(image("mem:/app.xini"));
        final XiniWriteDecision equal = XiniWriteDecision.writeTo(image("mem:/app.xini"));
        final XiniWriteDecision apart = XiniWriteDecision.writeTo(image("mem:/other.xini"));

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(apart),
                () -> assertThat(first.hashCode()).isNotEqualTo(apart.hashCode()));
    }

    /**
     * Creates a source-free memory image for decision tests.
     *
     * @param resource canonical identity spelling
     * @return immutable empty image
     */
    @NotNull
    private static XiniFileImage image(@NotNull final String resource) {
        final SourceText text = SourceText.of(resource, "");
        return XiniFileImage.ofText(ResourceId.parse(resource), OriginKind.MEMORY,
                new LoadResult.Loaded(text, StandardCharsets.UTF_8, false));
    }
}
