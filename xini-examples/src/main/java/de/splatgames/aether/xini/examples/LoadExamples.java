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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.host.XiniHostOptions;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Provides compiled examples for the configuration facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private LoadExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads a disk file and reads one key.
     *
     * @param file configuration file
     * @return the general name
     */
    @NotNull
    public static String facadeLoadFile(@NotNull final Path file) {
        // @formatter:off
        // @start region="facadeLoadFile"
        final XiniConfig config = Xini.load(file);
        return config.getString("general.name");
        // @end
        // @formatter:on
    }

    /**
     * Loads a disk file without converting content failures to exceptions.
     *
     * @param file configuration file
     * @return the loaded name or the diagnostic codes
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    public static List<String> facadeTryLoad(@NotNull final Path file) {
        // @formatter:off
        // @start region="facadeTryLoad"
        final XiniLoadResult result = Xini.tryLoad(file);
        if (result.hasErrors()) {
            return result.codes();
        }
        return List.of(result.config().getString("general.name"));
        // @end
        // @formatter:on
    }

    /**
     * Reads a typed value without converting an access failure to an exception.
     *
     * @param config configuration to read
     * @return the configured worker count, or four when the key cannot be read
     * @throws NullPointerException if {@code config} is {@code null}
     */
    public static int facadeTryGet(@NotNull final XiniConfig config) {
        // @formatter:off
        // @start region="facadeTryGet"
        final XiniResult<Integer> workers = config.tryGet("server.workers", Integer.class);
        return workers.hasErrors() ? 4 : workers.valueOrThrow();
        // @end
        // @formatter:on
    }

    /**
     * Renders a bounded plain diagnostic report for a failed load.
     *
     * @param file configuration file
     * @return a plain report on failure, or an empty string on success
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the path belongs to another file system
     */
    @NotNull
    public static String facadeRenderDiagnostics(@NotNull final Path file) {
        // @formatter:off
        // @start region="facadeRenderDiagnostics"
        final XiniLoadResult result = Xini.tryLoad(file);
        return result.hasErrors() ? result.render(XiniRender.plain().withMaxDiagnostics(3)) : "";
        // @end
        // @formatter:on
    }

    /**
     * Parses text at XINI level.
     *
     * @return the port spelling
     */
    @NotNull
    public static String facadeParseText() {
        // @formatter:off
        // @start region="facadeParseText"
        return Xini.parse("[server]\nport = 8080\n").getString("server.port");
        // @end
        // @formatter:on
    }

    /**
     * Uses all three string lookup forms.
     *
     * @return the present value, fallback and nullable result
     */
    @NotNull
    public static List<String> facadeStringTriad() {
        // @formatter:off
        // @start region="facadeStringTriad"
        final XiniConfig config = Xini.parse("host = example.org\n");
        return List.of(config.getString("host"), config.getString("port", "8080"),
                String.valueOf(config.findString("missing")));
        // @end
        // @formatter:on
    }

    /**
     * Contrasts opaque and split INI section names.
     *
     * @return the two equal certificate values
     */
    @NotNull
    public static List<String> facadeIniSections() {
        // @formatter:off
        // @start region="facadeIniSections"
        final XiniConfig opaque = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
        final XiniConfig split = Xini.loader().iniSectionSeparator('.').load(
                XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
        return List.of(opaque.getString("\"server.tls\".cert"), split.getString("server.tls.cert"));
        // @end
        // @formatter:on
    }

    /**
     * Loads one named file from a live memory set.
     *
     * @return the configured name
     */
    @NotNull
    public static String facadeMemoryFiles() {
        // @formatter:off
        // @start region="facadeMemoryFiles"
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "name = demo\n"));
        return Xini.load(XiniSource.memory(files, "app.xini")).getString("name");
        // @end
        // @formatter:on
    }

    /**
     * Loads a root file from a memory set whose include is found in the same set.
     *
     * @return the port of the root file and the seed of the included file
     */
    @NotNull
    public static List<String> facadeMemoryIncludes() {
        // @formatter:off
        // @start region="facadeMemoryIncludes"
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("server.xini", "#xini 1\n#include 'world.xini'\n[server]\nport = 25565\n")
                .put("world.xini", "#xini 1\n[world]\nseed = 42\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
        return List.of(config.getString("server.port"), config.getString("world.seed"));
        // @end
        // @formatter:on
    }

    /**
     * Handles a missing key by stable code and suggestion.
     *
     * @param config configuration with a similar key
     * @return code and suggested path
     */
    @NotNull
    public static List<String> facadeMissingKey(@NotNull final XiniConfig config) {
        // @formatter:off
        // @start region="facadeMissingKey"
        try {
            config.getString("server.prot");
            return List.of("present");
        } catch (final XiniMissingKeyException exception) {
            return List.of(exception.code(), exception.suggestion() == null ? "" : exception.suggestion());
        }
        // @end
        // @formatter:on
    }

    /**
     * Ends a load with a host token that reports cancellation.
     *
     * @return the code of the cancellation
     * @since 0.2.0
     */
    @NotNull
    public static String facadeCancelledLoad() {
        // @formatter:off
        // @start region="facadeCancelledLoad"
        final AtomicBoolean stop = new AtomicBoolean(true);
        final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancelWhen(stop::get)).build();
        try {
            loader.load(XiniSource.text("app.xini", "port = 8080\n"));
            return "loaded";
        } catch (final XiniCancelledException cancelled) {
            return cancelled.code();                                // XINI5014
        }
        // @end
        // @formatter:on
    }

    /**
     * Reuses one immutable loader.
     *
     * @return values from independent loads
     */
    @NotNull
    public static List<String> facadeLoaderReuse() {
        // @formatter:off
        // @start region="facadeLoaderReuse"
        final XiniLoader loader = Xini.loader().build();
        return List.of(loader.load(XiniSource.text("a.ini", "k = one\n")).getString("k"),
                loader.load(XiniSource.text("b.ini", "k = two\n")).getString("k"));
        // @end
        // @formatter:on
    }

    /**
     * Reads root name and revision from a snapshot.
     *
     * @param config loaded configuration
     * @return the root name and revision
     */
    @NotNull
    public static String facadeSnapshot(@NotNull final XiniConfig config) {
        // @formatter:off
        // @start region="facadeSnapshot"
        final XiniSnapshot snapshot = config.snapshot();
        return snapshot.files().getFirst().name() + "@" + snapshot.revision();
        // @end
        // @formatter:on
    }

    /**
     * Contrasts a snapshot with the live configuration after a write.
     *
     * @return the level read through the snapshot and through the configuration
     */
    @NotNull
    public static List<Integer> facadeSnapshotContrast() {
        // @formatter:off
        // @start region="facadeSnapshotContrast"
        final XiniConfig config = Xini.parse("level = 1\n");
        final XiniSnapshot snapshot = config.snapshot();
        config.set("level", 2);
        return List.of(snapshot.getInt("level"), config.getInt("level"));
        // @end
        // @formatter:on
    }

    /**
     * Loads with a strict preset whose key cap is selectively widened.
     *
     * @return configured key cap and the third value
     */
    @NotNull
    public static String facadeLimits() {
        // @formatter:off
        // @start region="facadeLimits"
        final XiniLimits limits = XiniLimits.strict().withMaxKeys(500);
        final XiniConfig config = Xini.loader().limits(limits).load(
                XiniSource.text("#xini 1\na = 1\nb = 2\nc = 3\n"));
        return limits.maxKeys() + ":" + config.getInt("c");
        // @end
        // @formatter:on
    }

    /**
     * Supplies typed host symbols to conditional loading.
     *
     * @return the selected pool size
     */
    public static int facadeHostSymbols() {
        // @formatter:off
        // @start region="facadeHostSymbols"
        final XiniConfig config = Xini.loader()
                .define("ENV", "production")
                .define("WORKERS", 8)
                .load(XiniSource.text("""
                        #xini 1
                        #if ENV == "production" && WORKERS >= 8
                        size = 64
                        #else
                        size = 1
                        #endif
                        """));
        return config.getInt("size");
        // @end
        // @formatter:on
    }

    /**
     * Grants the scripts of a load one host function through the policy of the loader.
     *
     * @return the computed value
     */
    public static long facadeScriptPolicy() {
        // @formatter:off
        // @start region="facadeScriptPolicy"
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("twice", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(call.getLong(0) * 2L)))
                .build();
        final XiniConfig config = Xini.loader().scripts(policy).load(XiniSource.text("""
                #xini 1
                #scripts allow
                script {
                  extern fn twice(x: long) -> long;
                }
                base: long = 21
                doubled: long = ${ host::twice(self.base) }
                """));
        return config.getLong("doubled");
        // @end
        // @formatter:on
    }

    /**
     * Configures a deny-by-default ceiling with one module grant.
     *
     * @return whether the content-free loader summary names both settings
     */
    public static boolean facadeScriptGrants() {
        // @formatter:off
        // @start region="facadeScriptGrants"
        final XiniLoader loader = Xini.loader()
                .scripts(ScriptMode.DENY)
                .scriptsForModule("app.main", ScriptMode.TEXT)
                .build();
        return loader.toString().contains("scripts=DENY")
                && loader.toString().contains("scriptsForModule=1");
        // @end
        // @formatter:on
    }

    /**
     * Resolves an include below the example class's package.
     *
     * @return the included default host
     */
    @NotNull
    public static String facadeClasspathInclude() {
        // @formatter:off
        // @start region="facadeClasspathInclude"
        final XiniLoader loader = Xini.loader().resources(LoadExamples.class).build();
        final XiniConfig config = loader.load(XiniSource.text("root.xini",
                "#xini 1\n#include 'defaults.xini'\n"));
        return config.getString("server.host");
        // @end
        // @formatter:on
    }

    /**
     * Looks up the explanation shipped for an access code.
     *
     * @return whether the explanation begins with its identifier
     */
    public static boolean explainAccessCode() {
        // @formatter:off
        // @start region="explainAccessCode"
        return XiniCodeSpace.SPACE.explanation(XiniAccessCodes.KEY_MISSING)
                .startsWith("# XINI5000");
        // @end
        // @formatter:on
    }

    /**
     * Finds a runtime code in the facade's catalog, which holds no command-line code.
     *
     * @return whether the catalog knows {@code XINI3002} and not {@code XINI7100}
     */
    public static boolean catalogFindsRuntimeCode() {
        // @formatter:off
        // @start region="catalogFindsRuntimeCode"
        return XiniCodeCatalog.registry().find("XINI3002") != null
                && XiniCodeCatalog.registry().find("XINI7100") == null;
        // @end
        // @formatter:on
    }
}
