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

package de.splatgames.aether.xini.model.source;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies file-read result variants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileReadTest {

    @Test
    @DisplayName("loaded reads expose the image identity")
    void loadedExposesImageIdentity() {
        final ResourceId resource = ResourceId.parse("mem:/a.xini");
        final LoadResult.Loaded decoded = new LoadResult.Loaded(
                SourceText.of(resource.canonical(), "a"), StandardCharsets.UTF_8, false);
        final XiniFileImage image = XiniFileImage.ofBytes(resource, OriginKind.MEMORY, new byte[]{'a'}, decoded);

        assertThat(new FileRead.Loaded(image).resource()).isSameAs(resource);
        assertThatThrownBy(() -> new FileRead.Loaded(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("failed reads validate required components and allow an unknown charset")
    void failedRejectsNull() {
        final ResourceId resource = ResourceId.parse("mem:/a.xini");
        final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1, "no such file");

        assertAll(
                () -> assertThat(new FileRead.Failed(resource, problem, null).charset()).isNull(),
                () -> assertThatThrownBy(() -> new FileRead.Failed(null, problem, null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> new FileRead.Failed(resource, null, null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("failed-read hashes follow stable fields and structural equality")
    @SuppressWarnings("EnumOrdinal")
    void failedHashAndEquality() {
        final ResourceId resource = ResourceId.parse("mem:/a.xini");
        final LoadProblem firstProblem = new LoadProblem("a", LoadProblem.Kind.MALFORMED_INPUT, 4, "FF");
        final FileRead.Failed first = new FileRead.Failed(resource, firstProblem, StandardCharsets.UTF_8);
        final FileRead.Failed same = new FileRead.Failed(resource,
                new LoadProblem("a", LoadProblem.Kind.MALFORMED_INPUT, 4, "FF"), StandardCharsets.UTF_8);
        final FileRead.Failed otherKind = new FileRead.Failed(resource,
                new LoadProblem("a", LoadProblem.Kind.UNMAPPABLE_CHARACTER, 4, "FF"), StandardCharsets.UTF_8);
        final int expected = 31 * (31 * (31 * resource.hashCode() + firstProblem.kind().ordinal())
                + Long.hashCode(4)) + "FF".hashCode();

        assertAll(
                () -> assertThat(first.hashCode()).isEqualTo(expected),
                () -> assertThat(first.hashCode()).isNotEqualTo(otherKind.hashCode()),
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first).isNotEqualTo(otherKind));
    }
}
