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

import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the in-memory model load path used by the reference-profile corpus.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniModelTest {

    @Test
    @DisplayName("bytes load at INI level with the reference profile and stable memory name")
    void loadsBytesAtIniLevelWithTheReferenceProfile() {
        final IniLoad load = IniModel.load("a = 1\n".getBytes(StandardCharsets.UTF_8));

        assertThat(load.snapshot().isLoaded()).isTrue();
        assertThat(load.graph().root()).isNotNull();
        assertThat(load.graph().root().level()).isEqualTo(XiniLevel.INI);
        assertThat(load.graph().root().options().profile()).isEqualTo(XiniProfile.INI_1);
        assertThat(load.graph().root().unit().name()).isEqualTo("mem:/input.ini");
    }

    @Test
    @DisplayName("text loading preserves the UTF-8 bytes and leading mark")
    void loadTextPreservesUtf8BytesAndTheLeadingMark() {
        final String text = "﻿a = 1\n";
        final IniLoad textLoad = IniModel.loadText(text);
        final XiniDocument root = Objects.requireNonNull(textLoad.graph().root(), "root");

        assertThat(Objects.requireNonNull(root.image(), "image").mark())
                .containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        assertThat(textLoad.snapshot()).isEqualTo(IniModel.load(text.getBytes(StandardCharsets.UTF_8)).snapshot());
    }

    @Test
    @DisplayName("text loading rejects an unpaired surrogate rather than replacing it")
    void loadTextRejectsAnUnpairedSurrogate() {
        assertThatThrownBy(() -> IniModel.loadText("a = \uD800\n"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
        assertThatThrownBy(() -> IniModel.loadText("a = \uDC00\n"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
    }

    @Test
    @DisplayName("malformed encoded input is a failed value with diagnostics")
    void aMalformedFileIsAValueNotAnException() {
        final IniLoad load = IniModel.load(new byte[] {0x61, 0x3D, (byte) 0xC3});

        assertThat(load.snapshot().isLoaded()).isFalse();
        assertThat(load.hasErrors()).isTrue();
        assertThat(load.declarations()).isEmpty();
    }

    @Test
    @DisplayName("the model byte limit reports an error without a source position")
    void anOversizedFileIsAnErrorWithoutAPosition() {
        final IniLoad load = IniModel.load("a=123456\n".getBytes(StandardCharsets.UTF_8),
                options -> options.withLimits(options.limits().withMaxFileBytes(4)));

        assertThat(ModelSnapshots.diagnostics(load)).isEqualTo("error XINI1409 -\n");
        assertThat(ModelSnapshots.mapping(load)).isEmpty();
    }

    @Test
    @DisplayName("loading copies the caller array before applying the options transformation")
    void copiesTheCallersArrayBeforeApplyingOptions() {
        final byte[] bytes = "a = 1\n".getBytes(StandardCharsets.UTF_8);
        final IniLoad load = IniModel.load(bytes, options -> {
            bytes[0] = 'z';
            return options;
        });

        assertThat(ModelSnapshots.mapping(load)).isEqualTo("\ta\t0\t=1\n");
    }

    @Test
    @DisplayName("UTF-16LE with a mark loads to the same mapping as UTF-8")
    void utf16WithAMarkLoadsLikeUtf8() {
        final byte[] body = "a = 1\n".getBytes(StandardCharsets.UTF_16LE);
        final byte[] marked = new byte[body.length + 2];
        marked[0] = (byte) 0xFF;
        marked[1] = (byte) 0xFE;
        System.arraycopy(body, 0, marked, 2, body.length);

        assertThat(ModelSnapshots.mapping(IniModel.load(marked))).isEqualTo("\ta\t0\t=1\n");
    }

    @Test
    @DisplayName("model loading entry points reject null arguments and transformations")
    void rejectsNull() {
        assertThatThrownBy(() -> IniModel.load((byte[]) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("bytes");
        assertThatThrownBy(() -> IniModel.load(new byte[0], null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("configure");
        assertThatThrownBy(() -> IniModel.load(new byte[0], options -> null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("configure result");
        assertThatThrownBy(() -> IniModel.loadText(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("text");
    }
}
