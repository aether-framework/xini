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

package de.splatgames.aether.xini;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Fuzzes both level-detected facade load paths with bounded arbitrary bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniFacadeFuzzTest {

    @FuzzTest
    @DisplayName("throwing loads either publish a snapshot or report a facade exception")
    void loadNeverThrowsAnythingButXiniException(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= 65_536 ? data : Arrays.copyOf(data, 65_536);
        loadOrExpectedFailure("fuzz.xini", bounded);
        loadOrExpectedFailure("fuzz.ini", bounded);
    }

    @FuzzTest
    @DisplayName("non-throwing loads retain bounded diagnostics and exception messages")
    void tryLoadNeverThrowsAndRendersBounded(@NotNull final byte[] data) {
        final byte[] bounded = data.length <= 65_536 ? data : Arrays.copyOf(data, 65_536);
        final XiniLoadResult result = Xini.tryLoad(XiniSource.bytes("fuzz.xini", bounded));

        assertThat(result.diagnostics()).hasSizeLessThanOrEqualTo(303);
        assertThat(result.render(XiniRender.plain().withMaxDiagnostics(16))).doesNotEndWith("\n");
        if (result.hasErrors()) {
            assertThatExceptionOfType(XiniLoadException.class)
                    .isThrownBy(result::configOrThrow)
                    .satisfies(exception -> assertThat(exception.getMessage()).hasSizeLessThanOrEqualTo(8_192));
        } else {
            assertThat(result.configOrThrow()).isSameAs(result.config());
        }
    }

    @FuzzTest
    @DisplayName("bounded builder settings return only a result with coherent severity")
    void builderSettingsNeverEscapeTheResultBoundary(@NotNull final byte[] data) {
        final int first = data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]);
        final int second = data.length < 2 ? 0 : Byte.toUnsignedInt(data[1]);
        final int third = data.length < 3 ? 0 : Byte.toUnsignedInt(data[2]);
        final XiniLimits limits = XiniLimits.defaults()
                .withMaxFileBytes(1 + first)
                .withMaxKeys(1 + second % 8)
                .withMaxPathDepth(1 + third % 8)
                .withMaxErrors(1 + first % 8);
        final XiniProfile[] profiles = XiniProfile.values();
        final XiniLevel[] levels = XiniLevel.values();
        final XiniLoadResult result = Xini.loader()
                .limits(limits)
                .profile(profiles[second % profiles.length])
                .level(levels[third % levels.length])
                .requireVersionMarker((first & 1) != 0)
                .tryLoad(XiniSource.text("fuzz.xini", "#xini 1\na.b = 1\nc = 2\n"));
        if (!result.hasErrors()) {
            assertThat(result.diagnostics()).noneMatch(diagnostic -> diagnostic.severity()
                    == XiniDiagnostic.Severity.ERROR);
        }
    }

    /**
     * Loads one arbitrary source and checks the public snapshot invariants.
     *
     * @param name level-detecting name
     * @param data bounded input bytes
     */
    private static void loadOrExpectedFailure(@NotNull final String name, @NotNull final byte[] data) {
        try {
            final XiniConfig config = Xini.load(XiniSource.bytes(name, data));
            final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults(),
                    LoadRoot.memory(name, candidate -> candidate.equals(name) ? data : null, null));
            assertThat(outcome.isLoaded()).isTrue();
            final XiniResolvedSnapshot model = outcome.state().snapshot();
            for (final XiniPath path : model.paths()) {
                final String text = path.toString();
                final ResolvedEntry entry = model.find(path);
                final XiniValue value = entry == null ? null : entry.value();
                assertThat(config.has(text)).isTrue();
                if (value == null) {
                    assertThat(config.findString(text)).isNull();
                } else {
                    final XiniValue unmasked = SecretPayloads.unmask(value);
                    if (unmasked instanceof XiniValue.Script) {
                        org.junit.jupiter.api.Assertions.assertThrows(
                                XiniScriptDeniedException.class, () -> config.findString(text));
                    } else {
                        assertThat(config.findString(text)).isEqualTo(unmasked.text());
                    }
                }
            }
        } catch (final XiniLoadException expected) {
            assertThat(expected.code()).startsWith("XINI");
            assertThat(expected.getMessage()).hasSizeLessThanOrEqualTo(8_192);
        }
    }
}
