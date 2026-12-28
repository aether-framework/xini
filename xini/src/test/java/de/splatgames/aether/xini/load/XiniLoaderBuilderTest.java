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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniWritePolicy;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests loader builder validation, option plumbing and copy isolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLoaderBuilderTest {

    /**
     * Isolated path fixture.
     */
    @TempDir
    private Path tempDir;

    @Test
    void fluentMethodsReturnTheSameBuilder() {
        final XiniLoader.Builder builder = Xini.loader();
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        assertAll(
                () -> assertThat(builder.level(XiniLevel.XINI)).isSameAs(builder),
                () -> assertThat(builder.requireVersionMarker(true)).isSameAs(builder),
                () -> assertThat(builder.profile(XiniProfile.WINDOWS)).isSameAs(builder),
                () -> assertThat(builder.root(this.tempDir)).isSameAs(builder),
                () -> assertThat(builder.allowRoot(this.tempDir)).isSameAs(builder),
                () -> assertThat(builder.resources(XiniLoaderBuilderTest.class)).isSameAs(builder),
                () -> assertThat(builder.resources(getClass().getClassLoader(), "conf")).isSameAs(builder),
                () -> assertThat(builder.files(files)).isSameAs(builder),
                () -> assertThat(builder.limits(XiniLimits.strict())).isSameAs(builder),
                () -> assertThat(builder.define("A")).isSameAs(builder),
                () -> assertThat(builder.define("B", "text")).isSameAs(builder),
                () -> assertThat(builder.define("C", 1L)).isSameAs(builder),
                () -> assertThat(builder.define("D", true)).isSameAs(builder),
                () -> assertThat(builder.defines(Map.of("E", 1))).isSameAs(builder),
                () -> assertThat(builder.defineFromEnvironment("REGION")).isSameAs(builder),
                () -> assertThat(builder.overridableSymbols("A")).isSameAs(builder),
                () -> assertThat(builder.scripts(ScriptMode.DENY)).isSameAs(builder),
                () -> assertThat(builder.scriptsBelow(this.tempDir, ScriptMode.TEXT)).isSameAs(builder),
                () -> assertThat(builder.scriptsForModule("app.main", ScriptMode.TEXT)).isSameAs(builder),
                () -> assertThat(builder.writePolicy(XiniWritePolicy.rootOnly())).isSameAs(builder),
                () -> assertThat(builder.listenerExecutor(Runnable::run)).isSameAs(builder),
                () -> assertThat(builder.lenientOverrides(true)).isSameAs(builder),
                () -> assertThat(builder.schema(XiniSchema.of())).isSameAs(builder),
                () -> assertThat(builder.unknownKeys(UnknownKeys.ERROR)).isSameAs(builder));
    }

    @Test
    void forcedLevelOverridesTheUnnamedTextSource() {
        final XiniConfig forced = Xini.loader().level(XiniLevel.INI).load(XiniSource.text("a: int = 1\n"));
        final XiniConfig detected = Xini.load(XiniSource.text("app.ini", "a: int = 1\n"));
        assertThat(forced.getString("\"a: int\"")).isEqualTo(detected.getString("\"a: int\""));
    }

    @Test
    void markerRequirementAppliesOnlyToExtensionDetection() {
        final XiniLoadResult required = Xini.loader().requireVersionMarker(true)
                .tryLoad(XiniSource.text("app.xini", "a = 1\n"));
        final XiniLoadResult ordinary = Xini.loader().requireVersionMarker(false)
                .tryLoad(XiniSource.text("app.xini", "a = 1\n"));
        final XiniLoadResult forced = Xini.loader().requireVersionMarker(true)
                .tryLoad(XiniSource.text("a = 1\n"));
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "key = yes\n"));
        final XiniLoadResult included = Xini.loader().requireVersionMarker(true).files(files)
                .tryLoad(XiniSource.text("root.xini", "#xini 1\n#include 'b.xini'\n"));
        final XiniDiagnostic missingMarker = included.diagnostics().stream()
                .filter(diagnostic -> diagnostic.code().equals("XINI0006"))
                .findFirst()
                .orElseThrow();
        assertAll(
                () -> assertThat(required.codes()).contains("XINI0006"),
                () -> assertThat(ordinary.codes()).contains("XINI0005").doesNotContain("XINI0006"),
                () -> assertThat(forced.codes()).doesNotContain("XINI0006"),
                () -> assertThat(forced.hasErrors()).isFalse(),
                () -> assertThat(included.hasErrors()).isTrue(),
                () -> assertThat(missingMarker.file()).isEqualTo("mem:/b.xini"));
    }

    @Test
    void windowsProfileTreatsHashAsAKeyStarter() {
        final XiniConfig windows = Xini.loader().profile(XiniProfile.WINDOWS)
                .load(XiniSource.text("app.ini", "[s]\n#debug = yes\n"));
        assertThat(windows.getString("s.\"#debug\"")).isEqualTo("yes");
    }

    @Test
    void bulkDefinitionAcceptsOnlyDocumentedTypesAndIsAtomic() {
        final XiniLoader.Builder builder = Xini.loader().defines(Map.of(
                "A", 1, "B", 2L, "C", true, "D", "text"));
        final String before = builder.build().toString();
        assertThatThrownBy(() -> builder.defines(Map.of("X", 1.5)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.lang.Double");
        final Map<String, Object> nullValue = new HashMap<>();
        nullValue.put("VALID", 1);
        nullValue.put("NULL", null);
        assertThatThrownBy(() -> builder.defines(nullValue)).isInstanceOf(NullPointerException.class);
        assertThat(builder.build().toString()).isEqualTo(before);
        final XiniConfig config = builder.load(XiniSource.text("""
                #xini 1
                #if A == 1 && B == 2 && C && D == "text"
                ok = true
                #endif
                """));
        assertThat(config.getBoolean("ok")).isTrue();
    }

    @Test
    void invalidCallsLeaveTheBuilderUnchanged() throws Exception {
        final XiniLoader.Builder builder = Xini.loader().define("BASE");
        final String before = builder.build().toString();
        assertAll(
                () -> assertThatThrownBy(() -> builder.define("a..b")).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> builder.defineFromEnvironment("A-B"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> builder.scriptsForModule("App Main", ScriptMode.TEXT))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> builder.resources(int.class))
                        .isInstanceOf(IllegalArgumentException.class));
        final Path archive = this.tempDir.resolve("other.zip");
        final URI uri = URI.create("jar:" + archive.toUri());
        try (FileSystem fileSystem = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertThatThrownBy(() -> builder.allowRoot(fileSystem.getPath("/other")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the directory does not belong to the default file system");
        }
        assertThat(builder.build().toString()).isEqualTo(before);
    }

    @Test
    void builtLoadersAndDerivedBuildersHaveIndependentSymbolCopies() {
        final XiniLoader.Builder builder = Xini.loader().define("A");
        final XiniLoader first = builder.build();
        final XiniLoader second = builder.define("B").build();
        final XiniLoader derived = first.toBuilder().define("C").build();
        final XiniSource source = XiniSource.text("""
                #xini 1
                #ifdef B
                b = true
                #endif
                #ifdef C
                c = true
                #endif
                """);
        assertAll(
                () -> assertThat(first.load(source).has("b")).isFalse(),
                () -> assertThat(first.load(source).has("c")).isFalse(),
                () -> assertThat(second.load(source).getBoolean("b")).isTrue(),
                () -> assertThat(derived.load(source).getBoolean("c")).isTrue());
    }

    @Test
    @DisplayName("write policy rejects null and survives build and toBuilder")
    void writePolicyRejectsNullAndSurvivesBuildAndToBuilder() {
        final XiniWritePolicy policy = XiniWritePolicy.rootOnly();
        final XiniLoader loader = Xini.loader().writePolicy(policy).build();
        final String configured = loader.toString();
        final String copied = loader.toBuilder().build().toString();

        assertAll(
                () -> assertThatThrownBy(() -> Xini.loader().writePolicy(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("policy"),
                () -> assertThat(configured).contains("writePolicy=rootOnly"),
                () -> assertThat(copied).isEqualTo(configured),
                () -> assertThat(Xini.loader().build().toString())
                        .contains("writePolicy=definingFile"));
    }

    @Test
    @DisplayName("listener executor survives build and toBuilder and delivers the changes")
    void listenerExecutorSurvivesBuildAndToBuilder() {
        final List<Runnable> tasks = new ArrayList<>();
        final XiniLoader loader = Xini.loader().listenerExecutor(tasks::add).build();
        final XiniConfig config = loader.toBuilder().lenientOverrides(true).build()
                .load(XiniSource.text("#xini 1\na = 1\n"));
        config.onChange(change -> { });

        config.set("a", 2);

        assertAll(
                () -> assertThat(tasks).hasSize(1),
                () -> assertThat(loader.toString()).contains("listenerExecutor=custom"),
                () -> assertThat(Xini.loader().build().toString())
                        .contains("listenerExecutor=delivering thread"));
    }

    @Test
    @DisplayName("save options survive build and toBuilder and apply to a save without options")
    void saveOptionsSurviveBuildAndToBuilder() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\na = 1\n");
        final XiniLoader loader = Xini.loader()
                .saveOptions(XiniSaveOptions.defaults().withConflict(XiniSaveOptions.Conflict.OVERWRITE)).build();
        final XiniConfig config = loader.toBuilder().lenientOverrides(true).build()
                .load(XiniSource.memory(files, "app.xini"));
        config.set("a", 2);
        files.put("app.xini", "#xini 1\na = 9\n");

        config.save();

        assertThat(files.text("app.xini")).isEqualTo("#xini 1\na = 2\n");
    }

    @Test
    @DisplayName("Schema state replaces atomically, has no effect when absent and survives loader derivation.")
    void schemaOptionsReplaceAndSurviveToBuilder() {
        final XiniSource source = XiniSource.text("#xini 1\na = \"wrong\"\nb = 1\nextra = 2\n");
        final XiniSchema first = XiniSchema.of(XiniKey.ofInt("a"));
        final XiniSchema second = XiniSchema.of(XiniKey.ofInt("b"));
        final XiniLoader replaced = Xini.loader().schema(first).schema(second).build();
        final XiniLoader strictCopy = replaced.toBuilder().unknownKeys(UnknownKeys.ERROR).build();
        final XiniLoadResult withoutSchema = Xini.loader().unknownKeys(UnknownKeys.ERROR).tryLoad(source);

        assertAll(
                () -> assertThat(replaced.tryLoad(source).hasErrors()).isFalse(),
                () -> assertThat(strictCopy.tryLoad(source).codes())
                        .containsExactly("XINI5063", "XINI5063"),
                () -> assertThat(withoutSchema.hasErrors()).isFalse());
    }

    @Test
    void summariesExcludeSymbolAndEnvironmentValues() {
        final String summary = Xini.loader().define("TOKEN", "never-print-this")
                .defineFromEnvironment("REGION").build().toString();
        assertThat(summary).contains("symbols=").contains("environment=[REGION]")
                .doesNotContain("never-print-this");
    }

    @Test
    @DisplayName("define and defines agree on char, short and byte symbols")
    void defineAndDefinesAgreeOnCharShortAndByte() {
        final String text = "#xini 1\n#if MODE == \"p\" && SHORT == 1 && BYTE == 2\nok = true\n"
                + "#else\nok = false\n#endif\n";

        final XiniConfig defined = Xini.loader().define("MODE", 'p').define("SHORT", (short) 1)
                .define("BYTE", (byte) 2).load(XiniSource.text("app.xini", text));
        final XiniConfig mapped = Xini.loader()
                .defines(Map.of("MODE", 'p', "SHORT", (short) 1, "BYTE", (byte) 2))
                .load(XiniSource.text("app.xini", text));

        assertAll(
                () -> assertThat(defined.getBoolean("ok")).isTrue(),
                () -> assertThat(mapped.getBoolean("ok")).isTrue());
    }

    @Test
    @DisplayName("define and defines refuse a lone surrogate and keep nothing of it")
    void defineAndDefinesRefuseALoneSurrogate() {
        final XiniLoader.Builder builder = Xini.loader();

        assertThatThrownBy(() -> builder.define("MODE", '\uD800')).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> builder.defines(Map.of("OTHER", 1, "MODE", '\uDC00')))
                .isInstanceOf(IllegalArgumentException.class);
        final XiniConfig config = builder.load(XiniSource.text("app.xini",
                "#xini 1\n#ifdef MODE\nmode = 1\n#endif\n#ifdef OTHER\nother = 1\n#endif\n"));

        assertAll(
                () -> assertThat(config.has("mode")).isFalse(),
                () -> assertThat(config.has("other")).isFalse());
    }
}
