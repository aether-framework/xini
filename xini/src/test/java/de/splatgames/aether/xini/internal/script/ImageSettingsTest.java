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
package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests how the settings of a host's load are applied to the settings of a worker's loader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImageSettingsTest {

    /**
     * Limits, the profile and host symbols replace the loader's; built-in symbols are skipped.
     */
    @Test
    void appliesSettings() {
        final LoadSettings applied = ImageSettings.apply(LoadSettings.defaults(), Map.of(
                "syntax.maxNesting", "300",
                "load.maxKeys", "77",
                "script.maxSteps", "9",
                "script.deadline", "PT3S",
                "profile", "WINDOWS",
                "define.REGION", "string:eu",
                "define.DEBUG", "bool:true",
                "overridable.REGION", "true",
                "builtin.os", "string:plan9"));

        assertThat(applied.syntaxLimits().maxNesting()).isEqualTo(300);
        assertThat(applied.loadLimits().maxKeys()).isEqualTo(77);
        assertThat(applied.scriptLimits().maxSteps()).isEqualTo(9L);
        assertThat(applied.scriptLimits().deadline()).isEqualTo(Duration.ofSeconds(3L));
        assertThat(applied.profile()).isEqualTo(XiniProfile.WINDOWS);
        assertThat(applied.hostSymbols().find("REGION")).isEqualTo(SymbolValue.ofString("eu"));
        assertThat(applied.hostSymbols().find("DEBUG")).isEqualTo(SymbolValue.ofBool(true));
        assertThat(applied.hostSymbols().isOverridable("REGION")).isTrue();
        assertThat(applied.hostSymbols().names()).contains("REGION", "DEBUG").doesNotContain("os");
        assertThat(applied.lenientOverrides()).isTrue();
    }

    /**
     * An unknown or malformed setting is refused with its name and never with its value.
     */
    @Test
    void refusesUnknownAndMalformedSettings() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ImageSettings.apply(LoadSettings.defaults(), Map.of("colour", "hunter2")))
                .withMessage("the load setting 'colour' cannot be applied");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ImageSettings.apply(LoadSettings.defaults(), Map.of("script.maxSteps", "hunter2")))
                .withMessage("the load setting 'script.maxSteps' cannot be applied");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ImageSettings.apply(LoadSettings.defaults(), Map.of("define.X", "hunter2")))
                .withMessage("the load setting 'define.X' cannot be applied");
        assertThatNullPointerException().isThrownBy(() -> ImageSettings.apply(LoadSettings.defaults(), null));
    }
}
