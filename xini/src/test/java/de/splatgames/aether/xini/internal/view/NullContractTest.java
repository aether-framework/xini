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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.internal.live.LiveChange;
import de.splatgames.aether.xini.live.XiniLiveSection;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniLenient;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests explicit null contracts of the public facade surface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NullContractTest {

    @Test
    void sourceAndMemoryParametersNameTheirNulls() {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        assertAll(
                () -> assertThatThrownBy(() -> XiniSource.file(null)).hasMessage("file"),
                () -> assertThatThrownBy(() -> XiniSource.text((String) null)).hasMessage("text"),
                () -> assertThatThrownBy(() -> XiniSource.text(null, "x")).hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.text("a", null)).hasMessage("text"),
                () -> assertThatThrownBy(() -> XiniSource.bytes(null, new byte[0])).hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.bytes("a", null)).hasMessage("bytes"),
                () -> assertThatThrownBy(() -> XiniSource.memory(null, "a")).hasMessage("files"),
                () -> assertThatThrownBy(() -> XiniSource.memory(files, null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.resource((Class<?>) null, "a"))
                        .hasMessage("anchor"),
                () -> assertThatThrownBy(() -> XiniSource.resource(XiniSource.class, null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.resource((ClassLoader) null, "a"))
                        .hasMessage("loader"),
                () -> assertThatThrownBy(() -> XiniSource.resource(getClass().getClassLoader(), null))
                        .hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.stream(null, InputStream.nullInputStream()))
                        .hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniSource.stream("a", null)).hasMessage("stream"),
                () -> assertThatThrownBy(() -> XiniMemoryFiles.of(null)).hasMessage("files"),
                () -> assertThatThrownBy(() -> files.writable(null, true)).hasMessage("name"),
                () -> assertThatThrownBy(() -> files.writeCount(null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> XiniMemoryFiles.of(Map.of("a", "x")).put(null, "x"))
                        .hasMessage("name"),
                () -> assertThatThrownBy(() -> files.put("a", null)).hasMessage("text"),
                () -> assertThatThrownBy(() -> files.putBytes("a", null)).hasMessage("bytes"),
                () -> assertThatThrownBy(() -> files.text(null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> files.bytes(null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> files.delete(null)).hasMessage("name"));
    }

    @Test
    void loaderAndSectionParametersNameTheirNulls() {
        final XiniLoader.Builder builder = Xini.loader();
        final XiniLoader loader = builder.build();
        final XiniConfig config = Xini.parse("a = b\n");
        final XiniSection section = config.section("s");
        assertAll(
                () -> assertThatThrownBy(() -> builder.charset((Charset) null)).hasMessage("charset"),
                () -> assertThatThrownBy(() -> builder.level((XiniLevel) null)).hasMessage("level"),
                () -> assertThatThrownBy(() -> builder.profile((XiniProfile) null)).hasMessage("profile"),
                () -> assertThatThrownBy(() -> builder.root(null)).hasMessage("directory"),
                () -> assertThatThrownBy(() -> builder.allowRoot(null)).hasMessage("directory"),
                () -> assertThatThrownBy(() -> builder.resources((Class<?>) null)).hasMessage("anchor"),
                () -> assertThatThrownBy(() -> builder.resources((ClassLoader) null, ""))
                        .hasMessage("loader"),
                () -> assertThatThrownBy(() -> builder.resources(getClass().getClassLoader(), null))
                        .hasMessage("prefix"),
                () -> assertThatThrownBy(() -> builder.files(null)).hasMessage("files"),
                () -> assertThatThrownBy(() -> builder.limits(null)).hasMessage("limits"),
                () -> assertThatThrownBy(() -> builder.saveOptions(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> builder.schema(null)).hasMessage("schema"),
                () -> assertThatThrownBy(() -> builder.unknownKeys(null)).hasMessage("handling"),
                () -> assertThatThrownBy(() -> builder.define((String) null)).hasMessage("name"),
                () -> assertThatThrownBy(() -> builder.define(null, "x")).hasMessage("name"),
                () -> assertThatThrownBy(() -> builder.define("A", (String) null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> builder.defines(null)).hasMessage("symbols"),
                () -> assertThatThrownBy(() -> builder.defineFromEnvironment((String[]) null))
                        .hasMessage("names"),
                () -> assertThatThrownBy(() -> builder.defineFromEnvironment("A", null))
                        .hasMessage("names[1]"),
                () -> assertThatThrownBy(() -> builder.overridableSymbols((String[]) null))
                        .hasMessage("names"),
                () -> assertThatThrownBy(() -> builder.overridableSymbols("A", null))
                        .hasMessage("names[1]"),
                () -> assertThatThrownBy(() -> builder.scripts((ScriptMode) null)).hasMessage("ceiling"),
                () -> assertThatThrownBy(() -> builder.scriptsBelow(null, ScriptMode.DENY))
                        .hasMessage("directory"),
                () -> assertThatThrownBy(() -> builder.scriptsBelow(Path.of("."), null))
                        .hasMessage("ceiling"),
                () -> assertThatThrownBy(() -> builder.scriptsForModule(null, ScriptMode.DENY))
                        .hasMessage("module"),
                () -> assertThatThrownBy(() -> builder.scriptsForModule("app", null))
                        .hasMessage("ceiling"),
                () -> assertThatThrownBy(() -> builder.writePolicy(null)).hasMessage("policy"),
                () -> assertThatThrownBy(() -> builder.listenerExecutor(null)).hasMessage("executor"),
                () -> assertThatThrownBy(() -> builder.load((Path) null)).hasMessage("file"),
                () -> assertThatThrownBy(() -> builder.load((XiniSource) null)).hasMessage("source"),
                () -> assertThatThrownBy(() -> loader.load((Path) null)).hasMessage("file"),
                () -> assertThatThrownBy(() -> loader.load((XiniSource) null)).hasMessage("source"),
                () -> assertThatThrownBy(() -> config.has(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.hasKey(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.hasSection(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.section((String) null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.section((XiniPath) null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.requireSection(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.section((String) null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.section((XiniPath) null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.requireSection(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getString(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getString(null, "x")).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getString("a", null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.findString(null)).hasMessage("path"));
    }

    @Test
    @DisplayName("live write parameters name their nulls")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void liveWriteParametersNameTheirNulls() {
        final XiniConfig config = Xini.parse("#xini 1\n[a]\nk = 1\n");
        final XiniLiveSection section = config.section("a");
        final SnapshotView view = (SnapshotView) config.snapshot();
        final XiniChange change = new LiveChange(view, view, XiniChange.Cause.SET, List.of(XiniPath.parse("a.k")));
        assertAll(
                () -> assertThatThrownBy(() -> config.set((String) null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.set((XiniPath) null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.set("a.k", (Object) null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> config.trySet(null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.trySet("a.k", null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> config.remove(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.reset(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.replaceScript(null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.replaceScript("a.k", null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> config.writability(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.isModified(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.edit(null)).hasMessage("changes"),
                () -> assertThatThrownBy(() -> config.tryEdit(null)).hasMessage("changes"),
                () -> assertThatThrownBy(() -> config.save(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.trySave(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.saveTo(null)).hasMessage("file"),
                () -> assertThatThrownBy(() -> config.reload(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.tryReload(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.document(null)).hasMessage("file"),
                () -> assertThatThrownBy(() -> config.saveDocument(null)).hasMessage("document"),
                () -> assertThatThrownBy(() -> config.snapshot().export(null)).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.onChange(null)).hasMessage("listener"),
                () -> assertThatThrownBy(() -> config.onChange(null, null)).hasMessage("pathPrefix"),
                () -> assertThatThrownBy(() -> config.onChange("a..b", null)).hasMessage("listener"),
                () -> assertThatThrownBy(() -> change.affects(null)).hasMessage("pathPrefix"),
                () -> assertThatThrownBy(() -> section.set((String) null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.set((XiniPath) null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.set("k", (Object) null)).hasMessage("value"),
                () -> assertThatThrownBy(() -> section.trySet(null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.remove(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.reset(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.replaceScript(null, 1)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.writability(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> section.isModified(null)).hasMessage("path"));
    }

    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void typedAndLenientParametersNameTheirNullsBeforeParsingOrLookup() {
        final XiniConfig config = Xini.parse("a = 1\n");
        final XiniLenient lenient = config.lenient();
        final Map<String, String> nullValueMap = new HashMap<>();
        nullValueMap.put("x", null);
        assertAll(
                () -> assertThatThrownBy(() -> config.getInt(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getBigInt("a", null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.getEnum(null, null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getEnum("a", null)).hasMessage("type"),
                () -> assertThatThrownBy(() -> config.getList("a..b", null)).hasMessage("elementType"),
                () -> assertThatThrownBy(() -> config.getList("a", String.class, null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.getMap("a..b", null)).hasMessage("valueType"),
                () -> assertThatThrownBy(() -> config.getMap("a", String.class, null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.get((String) null, String.class)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.get("a", (Class<String>) null)).hasMessage("type"),
                () -> assertThatThrownBy(() -> config.get("a", String.class, null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.get((de.splatgames.aether.xini.model.path.XiniPath) null,
                        String.class)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getValue(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.getValue("a", null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.entry(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.findEntry(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> lenient.getString(null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> lenient.getString("a", null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> lenient.getEnum(null, null)).hasMessage("path"),
                () -> assertThatThrownBy(() -> lenient.getEnum("a", null)).hasMessage("type"),
                () -> assertThatThrownBy(() -> lenient.getList("a..b", null)).hasMessage("elementType"),
                () -> assertThatThrownBy(() -> lenient.getList("a", String.class, null)).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.getList("missing", String.class,
                        java.util.Arrays.asList("a", null))).hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.getMap("missing", String.class, nullValueMap))
                        .hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.get((String) null, (XiniCodec<String>) null))
                        .hasMessage("path"),
                () -> assertThatThrownBy(() -> config.get("a", (XiniCodec<String>) null))
                        .hasMessage("codec"),
                () -> assertThatThrownBy(() -> config.get("missing", stringCodec(), null))
                        .hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.find(null, stringCodec())).hasMessage("path"),
                () -> assertThatThrownBy(() -> config.find("a", (XiniCodec<String>) null))
                        .hasMessage("codec"),
                () -> assertThatThrownBy(() -> config.get((XiniKey<String>) null)).hasMessage("key"),
                () -> assertThatThrownBy(() -> config.get(XiniKey.ofString("missing"), null))
                        .hasMessage("fallback"),
                () -> assertThatThrownBy(() -> config.find((XiniKey<String>) null)).hasMessage("key"),
                () -> assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofString("a")).validate(null))
                        .hasMessage("section"),
                () -> assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofString("a"))
                        .validate(config, null)).hasMessage("handling"));
        assertThatCode(() -> config.getList("missing", String.class, List.of())).doesNotThrowAnyException();
    }

    /**
     * Returns a non-null codec for null-ordering checks.
     *
     * @return string codec
     */
    @NotNull
    private static XiniCodec<String> stringCodec() {
        return de.splatgames.aether.xini.bind.XiniCodecs.STRING;
    }
}
