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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests immutable loader setting copies, script-ceiling assembly and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadSettingsTest {

    /**
     * Isolated directory settings.
     */
    @TempDir
    private Path tempDir;

    @Test
    void copiesAreEqualOnlyForTheSameCharsetAndSeparator() {
        final LoadSettings defaults = LoadSettings.defaults();
        final LoadSettings copy = defaults.withCharset(StandardCharsets.UTF_8);
        final LoadSettings charset = defaults.withCharset(StandardCharsets.ISO_8859_1);
        final LoadSettings separator = defaults.withIniSectionSeparator('.');
        assertThat(defaults).isEqualTo(copy).hasSameHashCodeAs(copy)
                .isNotEqualTo(charset).isNotEqualTo(separator);
        assertThat(charset.hashCode()).isNotEqualTo(defaults.hashCode());
        assertThat(separator.hashCode()).isNotEqualTo(defaults.hashCode());
    }

    @Test
    void structuralEqualityIncludesEveryAddedComponent() {
        final Object owner = new Object();
        final Function<String, byte @Nullable []> memory = ignored -> null;
        final XiniSymbols symbols = XiniSymbols.builder().define("A").build();
        final LoadSettings first = complete(owner, memory, symbols);
        final LoadSettings second = complete(owner, memory, symbols);
        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertAll(
                () -> assertThat(first).isNotEqualTo(first.withForcedLevel(XiniLevel.INI)),
                () -> assertThat(first).isNotEqualTo(first.withProfile(XiniProfile.CONFIGPARSER)),
                () -> assertThat(first).isNotEqualTo(first.withMarkerRequired(false)),
                () -> assertThat(first).isNotEqualTo(first.withLenientOverrides(false)),
                () -> assertThat(first).isNotEqualTo(first.withScriptFallback(ScriptMode.ALLOW)),
                () -> assertThat(first).isNotEqualTo(first.withEnvironmentNames(List.of("B"))));
        assertThat(first.toString()).contains("resources=1", "memorySets=1", "environment=[ENV]")
                .doesNotContain("secret-value");
    }

    @Test
    @DisplayName("the listener executor is compared by identity and hashed by presence")
    void listenerExecutorIsComparedByIdentity() {
        final Executor first = Runnable::run;
        final Executor second = command -> command.run();
        final LoadSettings defaults = LoadSettings.defaults();
        final LoadSettings settings = defaults.withListenerExecutor(first);
        assertAll(
                () -> assertThat(defaults.listenerExecutor()).isNull(),
                () -> assertThat(settings.listenerExecutor()).isSameAs(first),
                () -> assertThat(settings).isEqualTo(LoadSettings.defaults().withListenerExecutor(first))
                        .hasSameHashCodeAs(LoadSettings.defaults().withListenerExecutor(second))
                        .isNotEqualTo(defaults.withListenerExecutor(second)).isNotEqualTo(defaults),
                () -> assertThat(settings.hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.toString()).contains(", listenerExecutor=delivering thread, "),
                () -> assertThat(settings.toString()).contains(", listenerExecutor=custom, "),
                () -> assertThatThrownBy(() -> defaults.withListenerExecutor(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("executor"));
    }

    @Test
    @DisplayName("save options are part of the settings value and kept by other copies")
    void saveOptionsAreCompared() {
        final XiniSaveOptions options = XiniSaveOptions.defaults().withInPlaceFallback(true);
        final LoadSettings settings = LoadSettings.defaults().withSaveOptions(options);
        assertAll(
                () -> assertThat(LoadSettings.defaults().saveOptions()).isEqualTo(XiniSaveOptions.defaults()),
                () -> assertThat(settings.saveOptions()).isEqualTo(options),
                () -> assertThat(settings).isEqualTo(LoadSettings.defaults().withSaveOptions(options))
                        .hasSameHashCodeAs(LoadSettings.defaults().withSaveOptions(options))
                        .isNotEqualTo(LoadSettings.defaults()),
                () -> assertThat(settings.withLenientOverrides(true).saveOptions()).isEqualTo(options),
                () -> assertThat(settings.withListenerExecutor(Runnable::run).saveOptions()).isEqualTo(options),
                () -> assertThat(settings.withLimits(SyntaxLimits.strict(), LoadLimits.strict(),
                        ScriptLimits.strict(), 7, false).saveOptions()).isEqualTo(options),
                () -> assertThat(settings.toString()).contains(", saveOptions="));
    }

    @Test
    @DisplayName("every other setting copy keeps the listener executor")
    void everyOtherCopyKeepsTheListenerExecutor() {
        final Executor executor = Runnable::run;
        final LoadSettings settings = LoadSettings.defaults().withListenerExecutor(executor);
        final XiniSymbols symbols = XiniSymbols.builder().define("A").build();
        final List<LoadSettings> copies = List.of(
                settings.withCharset(StandardCharsets.ISO_8859_1),
                settings.withIniSectionSeparator('.'),
                settings.withForcedLevel(XiniLevel.INI),
                settings.withProfile(XiniProfile.WINDOWS),
                settings.withMarkerRequired(true),
                settings.withLimits(SyntaxLimits.strict(), LoadLimits.strict(), ScriptLimits.strict(), 7, false),
                settings.withJail(this.tempDir),
                settings.withAllowedRoot(this.tempDir),
                settings.withMemorySet(this, ignored -> null),
                settings.withClasspathMember(ClasspathMember.anchor(LoadSettingsTest.class)),
                settings.withHostSymbols(symbols),
                settings.withEnvironmentNames(List.of("ENV")),
                settings.withScriptFallback(ScriptMode.TEXT),
                settings.withDirectoryGrant(this.tempDir, ScriptMode.TEXT),
                settings.withModuleGrant("app.main", ScriptMode.TEXT),
                settings.withWritePolicy(XiniWritePolicy.rootOnly()),
                settings.withLenientOverrides(true));
        assertThat(copies).allSatisfy(copy -> assertThat(copy.listenerExecutor()).isSameAs(executor));
    }

    @Test
    void ceilingFoldsFallbackModuleAndCurrentRealDirectory() {
        final Path spelling = this.tempDir.resolve("spelling").toAbsolutePath();
        final Path real = this.tempDir.resolve("real").toAbsolutePath();
        final LoadSettings settings = LoadSettings.defaults()
                .withScriptFallback(ScriptMode.ALLOW)
                .withDirectoryGrant(spelling, ScriptMode.TEXT)
                .withModuleGrant("app.main", ScriptMode.DENY);
        final ScriptCeiling ceiling = settings.ceiling(path -> path.equals(spelling) ? real : path);
        final ResourceId inside = ResourceId.file(real.resolve("app.xini"));
        assertAll(
                () -> assertThat(ceiling.fallback()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(ceiling.grantFor(inside)).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(ceiling.grantFor(inside, ModuleName.of("app.main")))
                        .isEqualTo(ScriptMode.DENY));
    }

    @Test
    void distinctDirectoryAndModuleGrantsAreCappedAt1024() {
        final LoadSettings[] directories = {LoadSettings.defaults()};
        final LoadSettings[] modules = {LoadSettings.defaults()};
        for (int index = 0; index < ScriptCeiling.MAX_GRANTS; index++) {
            directories[0] = directories[0].withDirectoryGrant(this.tempDir.resolve("d" + index), ScriptMode.TEXT);
            modules[0] = modules[0].withModuleGrant("m" + index, ScriptMode.TEXT);
        }
        final LoadSettings fullDirectories = directories[0];
        final LoadSettings fullModules = modules[0];
        assertAll(
                () -> assertThatThrownBy(() -> fullDirectories.withDirectoryGrant(
                        this.tempDir.resolve("overflow"), ScriptMode.TEXT))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("more than 1024 script grants"),
                () -> assertThatThrownBy(() -> fullModules.withModuleGrant("overflow", ScriptMode.TEXT))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("more than 1024 script grants"),
                () -> assertThat(fullDirectories.withDirectoryGrant(this.tempDir.resolve("d0"), ScriptMode.DENY)
                        .directoryGrants()).hasSize(1_024),
                () -> assertThat(fullModules.withModuleGrant("m0", ScriptMode.DENY).moduleGrants())
                        .hasSize(1_024));
    }

    /**
     * Creates one setting value using every new component.
     *
     * @param owner memory member identity
     * @param memory memory member function
     * @param symbols host symbols
     * @return complete immutable settings
     */
    @NotNull
    private LoadSettings complete(@NotNull final Object owner,
                                  @NotNull final Function<? super String, byte @Nullable []> memory,
                                  @NotNull final XiniSymbols symbols) {
        return LoadSettings.defaults()
                .withForcedLevel(XiniLevel.XINI)
                .withProfile(XiniProfile.WINDOWS)
                .withMarkerRequired(true)
                .withLimits(SyntaxLimits.strict(), LoadLimits.strict(), ScriptLimits.strict(), 7, false)
                .withJail(this.tempDir)
                .withAllowedRoot(this.tempDir.resolve("allowed"))
                .withMemorySet(owner, memory)
                .withClasspathMember(ClasspathMember.anchor(LoadSettingsTest.class))
                .withHostSymbols(symbols)
                .withEnvironmentNames(List.of("ENV"))
                .withScriptFallback(ScriptMode.TEXT)
                .withDirectoryGrant(this.tempDir.resolve("scripts"), ScriptMode.DENY)
                .withModuleGrant("app.main", ScriptMode.DENY)
                .withLenientOverrides(true);
    }
}
