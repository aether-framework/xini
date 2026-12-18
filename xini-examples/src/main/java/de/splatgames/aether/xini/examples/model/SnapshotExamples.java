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

package de.splatgames.aether.xini.examples.model;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Provides compiled examples for model loading and standalone document parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SnapshotExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private SnapshotExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Defines host symbols and grants one file override.
     *
     * @return the selected profile literal and override state
     */
    @NotNull
    public static String hostSymbols() {
        // @formatter:off
        // @start region="hostSymbols"
        final XiniSymbols symbols = XiniSymbols.builder()
                .define("PROFILE", "prod")
                .define("DEBUG")
                .overridable("DEBUG")
                .build();
        return ((SymbolValue.Constant) symbols.find("PROFILE")).literal()
                + ":" + symbols.isOverridable("DEBUG");
        // @end
        // @formatter:on
    }

    /**
     * Reads the symbol-reference metadata attached to one declaration.
     *
     * @return symbol name and resolved declaration value
     */
    @NotNull
    public static String symbolReference() {
        // @formatter:off
        // @start region="symbolReference"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini", """
                #xini 1
                #define PORT 8080
                port: int = ${PORT}
                """.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final FileKey file = new FileKey(load, load.root());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources))
                .build();
        final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES, file);
        final Declaration declaration = entries.find(XiniPath.of("port")).getFirst();
        return Objects.requireNonNull(entries.symbolReference(declaration), "symbol reference").name()
                + " " + declaration.value();
        // @end
        // @formatter:on
    }

    /**
     * Evaluates conditional items with host-defined symbols.
     *
     * @return the number of inactive ranges and whether the profile remains defined
     */
    @NotNull
    public static String activeItems() {
        // @formatter:off
        // @start region="activeItems"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini",
                "#xini 1\n#if PROFILE == \"prod\"\nport = 8080\n#else\nport = 9090\n#endif\n"
                        .getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey load = LoadKey.of(found.resource());
        final FileKey key = new FileKey(load, load.root());
        final XiniSymbols symbols = XiniSymbols.builder().define("PROFILE", "prod").build();
        final XiniLoadOptions options = XiniLoadOptions.of(resources).withSymbols(symbols);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, options)
                .build();
        final ActiveItems active = evaluator.get(XiniModelQueries.ACTIVE_ITEMS, key);
        return active.inactiveRanges().size() + ":" + active.symbols().isDefined("PROFILE");
        // @end
        // @formatter:on
    }

    /**
     * Loads an in-memory root and reads a resolved value.
     *
     * @return the port text, {@code "absent"}, or {@code "not found"}
     */
    @NotNull
    public static String loadSnapshot() {
        // @formatter:off
        // @start region="loadSnapshot"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(
                Map.of("app.ini", "[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        if (!(resources.resolve("app.ini", null) instanceof final ResourceLookup.Found found)) {
            return "not found";
        }
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final ResolvedEntry port = snapshot.find(XiniPath.of("server", "port"));
        return port == null || port.value() == null ? "absent" : port.value().text();
        // @end
        // @formatter:on
    }

    /**
     * Reads a path's resolved declared type.
     *
     * @return canonical declared type name
     */
    @NotNull
    public static String declaredType() {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(
                Map.of("app.xini", "port: u16 = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        // @formatter:off
        // @start region="declaredType"
        return evaluator.get(XiniModelQueries.DECLARED_TYPE,
                new KeyRef(key, XiniPath.of("port"))).type().name();
        // @end
        // @formatter:on
    }

    /**
     * Reads hierarchical sections from a resolved snapshot.
     *
     * @return root-section existence and the immediate child list
     */
    @NotNull
    public static String snapshotSections() {
        // @formatter:off
        // @start region="snapshotSections"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini",
                "[server.http]\nport = 8080\n[server]\nhttp.host = \"x\"\n"
                        .getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        return snapshot.hasSection(XiniPath.of("server")) + " "
                + snapshot.childSections(XiniPath.of("server"));
        // @end
        // @formatter:on
    }

    /**
     * Splits a legacy INI section name without changing its key spelling.
     *
     * @return whether the split path contains the expected key
     */
    public static boolean iniSectionSeparator() {
        // @formatter:off
        // @start region="iniSectionSeparator"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of("legacy.ini",
                "[server.http]\nport = 9090\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("legacy.ini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources).withIniSectionSeparator('.');
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        return snapshot.contains(XiniPath.of("server", "http", "port"));
        // @end
        // @formatter:on
    }

    /**
     * Collects duplicate diagnostics from a complete model check.
     *
     * @return code and anchor offset strings in execution order
     */
    @NotNull
    public static List<String> modelDiagnostics() {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 1_048_576);
        final ResourceResolver files = XiniResolvers.memory(
                Map.of("app.ini", "[s]\na = 1\na = 2\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.ini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        // @formatter:off
        // @start region="modelDiagnostics"
        final SourceMap sources = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).sources();
        final List<String> messages = evaluator.accumulated(
                        XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> {
                    final Span anchor = diagnostic.anchorSpan();
                    if (anchor == null) {
                        return diagnostic.code().id();
                    }
                    final SourceUnit unit = sources.unit(anchor.unit());
                    final int start = anchor.range().start();
                    return diagnostic.code().id() + " " + (unit.text().lines().lineOf(start) + 1) + ":"
                            + (unit.text().lines().column(start, ColumnUnit.CODE_POINT) + 1);
                })
                .toList();
        return messages;
        // @end
        // @formatter:on
    }

    /**
     * Parses standalone text and obtains its typed root view.
     *
     * @return the root kind name, or {@code "missing"}
     */
    @NotNull
    public static String parseDocument() {
        // @formatter:off
        // @start region="parseDocument"
        final FileView file = XiniDocument.parse("app.ini", "[server]\nport = 8080\n").view();
        return file == null ? "missing" : file.syntax().kind().name();
        // @end
        // @formatter:on
    }

    /**
     * Maps a later spelling of a section and a key to the first one.
     *
     * @return the path the model uses
     */
    @NotNull
    public static String modelDocumentNames() {
        // @formatter:off
        // @start region="modelDocumentNames"
        final XiniLanguage language = XiniLanguage.ini(
                XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
        final XiniParse parse = language.parse(SourceUnit.standalone(
                SourceText.of("server.ini", "[Server]\nPort = 80\nPORT = 81\n")));
        final FileView file = new FileView(parse.tree().root());
        final DocumentNames names = DocumentNames.of(
                file, language, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Cancellation.NONE);

        final XiniPath section = names.section(XiniPath.of("SERVER"));
        final XiniPath key = names.key(section, XiniPath.of("PORT"));
        final String path = section.resolve(key).toString();  // "Server.Port"
        // @end
        // @formatter:on
        return path;
    }

    /**
     * Derives a finite key limit without changing the shared default preset.
     *
     * @return the selected limit
     */
    public static int loadLimits() {
        // @formatter:off
        // @start region="loadLimits"
        final int maximumKeys = LoadLimits.defaults().withMaxKeys(1_000).maxKeys();
        // @end
        // @formatter:on
        return maximumKeys;
    }
}
