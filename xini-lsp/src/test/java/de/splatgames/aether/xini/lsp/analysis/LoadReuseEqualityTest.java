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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares a load that is kept over many edits with a load that starts anew.
 *
 * <p>Every run edits a small workspace at random: the open files, files on disk, files that come and go, and the
 * settings. Some requests are cancelled at a random point. After each edit, what the kept load has computed and what
 * the editor shows must equal the answers of a new load and of a new server.
 *
 * <p>The system property {@code xini.reuse.seeds} runs that many seeds instead of the fixed ones, from the one that
 * {@code xini.reuse.first} names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 3_600, unit = TimeUnit.SECONDS)
final class LoadReuseEqualityTest {

    /**
     * Edits of one run.
     */
    private static final int EDITS = 250;

    /**
     * Runs of a build.
     */
    private static final int SEEDS = 12;

    /**
     * Folder of the workspace.
     */
    private static final String FOLDER = "file:///w/";

    /**
     * The open file, which includes others.
     */
    private static final String ROOT = """
            #xini 1.1
            #module app.main
            #include 'b.xini'
            #include 'c.xini'
            #include? 'e.xini'
            #scripts allow
            #define LIMIT 3
            unit Ticks: long { t = 1, sec = 20t }
            limit: int = 10
            script {
                use app.lib::twice;
                /// Adds two numbers.
                fn add(a: int, b: int) -> int { a + b }
                struct P { x: int }
                enum Shape { Dot, Circle(int, string) }
                impl P { fn moved(self, by: int) -> P { P { x: self.x + by } } }
                const FOUR: int = twice(2);
            }
            [server]
            port: int = 8080
            override host = "root"
            pause: Ticks = 5sec
            total = ${ add(root.server.port, limit) }
            #if DEBUG
            debug = true
            #elif LIMIT > 2
            debug = "x"
            #else
            debug = 1
            #endif
            [server.inner]
            list = [1, 2, 3]
            point = ${ P { x: 1 }.moved(max(1, 2)) }
            fn fee(amount: int) -> int { amount * root.shared.rate }
            """;

    /**
     * An included file, which is open too.
     */
    private static final String LIBRARY = """
            #xini 1.1
            #module app.lib
            #include 'c.xini'
            #scripts allow
            pub unit Dist { m = 1, km = 1000m }
            script {
                pub fn twice(a: int) -> int { a * 2 }
                pub struct Q { y: string }
            }
            [server]
            final host = "lib"
            secret key = "abc"
            way: Dist = 5km
            [shared]
            rate: int = 3
            local own = 1
            name = ${ twice(rate) }
            """;

    /**
     * An included file on disk.
     */
    private static final String BASE = """
            #xini 1
            #include 'd.ini'
            [server]
            host = "base"
            port: int = 1
            [shared]
            rate: int = 4
            secret token = "t"
            required late: string
            """;

    /**
     * A plain file on disk.
     */
    private static final String PLAIN = "[server]\nhost=plain\n; note\n[old]\na = 1\nb: 2\n";

    /**
     * The files that exist at first.
     */
    private static final Map<String, String> FILES = Map.of("a.xini", ROOT, "b.xini", LIBRARY, "c.xini", BASE,
            "d.ini", PLAIN);

    /**
     * Texts that an edit writes.
     */
    private static final List<String> PIECES = List.of("final ", "secret ", "local ", "override ", "required ", "pub ",
            "#include 'b.xini'\n", "#include 'c.xini'\n", "#include 'd.ini'\n", "#include? 'e.xini'\n",
            "#include 'a.xini'\n", "#include '", "#if DEBUG\n", "#if LIMIT > 1\n", "#else\n", "#endif\n",
            "#define DEBUG 1\n", "#scripts allow\n", "#scripts deny\n", "#module app.lib\n", "#xini 1\n", "#xini 1.1\n",
            "#xini 9\n", "[server]\n", "[shared]\n", "[", "]", "{", "}", "\"", "'", "(", ")", "${ ", "\n", " ", ";",
            "#", "host = 1\n", "port: string = \"p\"\n", "rate = 1.5\n", "key = 5\n", "script {\n",
            "fn add(a: int) -> int { a }\n", "use app.lib::twice;\n", "unit Ticks { t = 1 }\n",
            "pub unit Ticks { t = 2, sec = 3t }\n", "x", "1", "= ", ": int", "add(1, ", "root.",
            "root.server.", "root.shared.rate", "twice(", "\u00e4", "\ud83d\ude00",
            "/// text\n", "// c\n", "+", "::", "app.lib::", "\r\n", "\\");

    @Test
    @DisplayName("a load kept over random edits answers like a new one")
    void keptLoadAnswersLikeNewLoad() {
        final long first = Long.getLong("xini.reuse.first", 1L);
        final long seeds = Long.getLong("xini.reuse.seeds", SEEDS);
        final Tally tally = new Tally(new AtomicLong(), new AtomicLong(), new AtomicLong(), new AtomicLong());
        LongStream.range(first, first + seeds).parallel().forEach(seed -> run(seed, tally));
        assertThat(tally.edits().get()).as("edits").isEqualTo(seeds * EDITS);
        assertThat(tally.reused().get()).as("edits after which the load was kept").isGreaterThan(seeds * EDITS / 3);
        assertThat(tally.cancelled().get()).as("cancelled requests").isGreaterThan(seeds * EDITS / 50);
        assertThat(tally.answers().get()).as("answers with content").isGreaterThan(seeds * EDITS / 2);
    }

    /**
     * Counts what the runs did, so that a run on nothing does not pass.
     *
     * @param edits the edits
     * @param reused the edits after which the same load went on
     * @param cancelled the requests that ended as cancelled
     * @param answers the answers of the editor that had content
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Tally(@NotNull AtomicLong edits, @NotNull AtomicLong reused, @NotNull AtomicLong cancelled,
                         @NotNull AtomicLong answers) {
    }

    /**
     * Edits one workspace and compares after each edit.
     *
     * @param seed the seed of the run
     * @param tally counts what the run did
     */
    private static void run(final long seed, @NotNull final Tally tally) {
        final Random random = new Random(seed);
        final Map<String, String> disk = new TreeMap<>(FILES);
        final Map<String, String> open = new TreeMap<>(Map.of("a.xini", ROOT));
        final MapFileLoader loader = new MapFileLoader();
        disk.forEach((name, text) -> loader.put(FOLDER + name, text));
        Map<String, String> settings = Map.of();
        final Probe probe = new Probe();
        final List<String> history = new ArrayList<>();
        try (XiniAnalysis kept = XiniAnalysis.open(FOLDER + "a.xini", ROOT, probe.features(), loader)) {
            for (int edit = 0; edit < EDITS; edit++) {
                tally.edits().incrementAndGet();
                final int kind = random.nextInt(100);
                final String name = List.of("a.xini", "a.xini", "a.xini", "b.xini", "b.xini", "c.xini", "d.ini",
                        "e.xini").get(random.nextInt(8));
                if (kind < 2) {
                    settings = random.nextBoolean() ? Map.of() : Map.of("xini.symbols.DEBUG",
                            String.valueOf(random.nextInt(2)));
                    kept.settings(settings);
                    history.add("settings " + settings);
                } else if (kind < 6 && !"a.xini".equals(name)) {
                    if (open.remove(name) != null) {
                        kept.removeOverlay(FOLDER + name);
                    } else if (disk.remove(name) != null) {
                        loader.remove(FOLDER + name);
                        kept.diskChanged(FOLDER + name);
                    }
                    history.add("remove " + name);
                } else if (kind < 8 && disk.containsKey("c.xini")) {
                    final String moved = Objects.requireNonNull(disk.remove("c.xini"));
                    disk.put("e.xini", moved);
                    loader.remove(FOLDER + "c.xini").put(FOLDER + "e.xini", moved);
                    kept.diskChanged(FOLDER + "c.xini");
                    kept.diskChanged(FOLDER + "e.xini");
                    history.add("rename c.xini to e.xini");
                } else {
                    final String before = open.getOrDefault(name, disk.getOrDefault(name, ""));
                    final String after = kind < 14 ? FILES.getOrDefault(name, BASE) : edited(before, random);
                    if (open.containsKey(name) || ("b.xini".equals(name) && random.nextInt(4) > 0)) {
                        open.put(name, after);
                        kept.overlay(FOLDER + name, after);
                    } else {
                        disk.put(name, after);
                        loader.put(FOLDER + name, after);
                        kept.diskChanged(FOLDER + name);
                    }
                    history.add("write " + name);
                }
                final String where = "seed " + seed + ", edit " + edit + " (" + history.getLast() + ")";
                try {
                    compare(kept, probe, open, disk, settings, random, where, tally);
                } catch (final AssertionError | RuntimeException failure) {
                    throw new AssertionError(where + "\nopen " + open + "\ndisk " + disk + "\nsettings " + settings,
                            failure);
                }
            }
        }
    }

    /**
     * Changes a text at one place.
     *
     * @param text the text
     * @param random the source of the choice
     * @return the changed text
     */
    @NotNull
    private static String edited(@NotNull final String text, @NotNull final Random random) {
        final int at = place(text, random);
        final int end = Math.min(text.length(), at + 1 + random.nextInt(random.nextInt(4) == 0 ? 40 : 3));
        final String piece = PIECES.get(random.nextInt(PIECES.size()));
        return switch (random.nextInt(5)) {
            case 0 -> text.substring(0, at) + text.substring(end);
            case 1 -> {
                // the same length, so that nothing behind it moves
                final StringBuilder changed = new StringBuilder(text);
                if (at < text.length()) {
                    changed.setCharAt(at, "\n x1;#\"}".charAt(random.nextInt(8)));
                }
                yield changed.toString();
            }
            default -> {
                final int line = text.lastIndexOf('\n', Math.max(0, at - 1)) + 1;
                final int start = random.nextBoolean() ? line : at;
                yield text.substring(0, start) + piece + text.substring(start);
            }
        };
    }

    /**
     * Picks an offset that splits no surrogate pair.
     *
     * @param text the text
     * @param random the source of the choice
     * @return the offset, at most the length
     */
    private static int place(@NotNull final String text, @NotNull final Random random) {
        final int at = random.nextInt(text.length() + 1);
        return at > 0 && at < text.length() && Character.isLowSurrogate(text.charAt(at)) ? at - 1 : at;
    }

    /**
     * Compares the kept load with a new one, and the server with a new server.
     *
     * @param kept the server that saw every edit
     * @param probe its request for the model
     * @param open the texts of the open files
     * @param disk the texts of the files on disk
     * @param settings the settings
     * @param random the source of the choices
     * @param where names the edit
     * @param tally counts what is done
     */
    private static void compare(@NotNull final XiniAnalysis kept, @NotNull final Probe probe,
                                @NotNull final Map<String, String> open, @NotNull final Map<String, String> disk,
                                @NotNull final Map<String, String> settings, @NotNull final Random random,
                                @NotNull final String where, @NotNull final Tally tally) {
        final List<String> roots = new ArrayList<>(open.keySet());
        final String root = roots.get(random.nextInt(4) == 0 ? random.nextInt(roots.size()) : 0);
        final String text = open.get(root);
        final int caret = place(text, random);
        if (random.nextInt(4) == 0) {
            final AtomicLong polls = new AtomicLong(1L << random.nextInt(13));
            try {
                ask(kept, FOLDER + root, random.nextInt(5), caret, () -> polls.decrementAndGet() < 0);
            } catch (final CancelledException cancelled) {
                tally.cancelled().incrementAndGet();
            }
        }
        if (random.nextInt(3) > 0) {
            probe.request(kept, FOLDER + root);
            probe.anew.forEach((question, answer) ->
                    assertThat(probe.kept.get(question)).as("%s: %s of %s", where, question, root).isEqualTo(answer));
            assertThat(probe.kept).as("%s: %s", where, root).hasSameSizeAs(probe.anew);
            if (probe.reused) {
                tally.reused().incrementAndGet();
            }
        }
        final MapFileLoader files = new MapFileLoader();
        disk.forEach((name, content) -> files.put(FOLDER + name, content));
        try (XiniAnalysis fresh = XiniAnalysis.open(FOLDER + root, text, XiniLanguageFeatures.create(), files)) {
            open.forEach((name, content) -> fresh.overlay(FOLDER + name, content));
            fresh.settings(settings);
            for (int round = 0; round < 2; round++) {
                final int offset = round == 0 ? caret : place(text, random);
                final int request = random.nextInt(5);
                final Object expected = ask(fresh, FOLDER + root, request, offset, Cancellation.none());
                assertThat(ask(kept, FOLDER + root, request, offset, Cancellation.none()))
                        .as("%s: request %d at %d of %s", where, request, offset, root).isEqualTo(expected);
                if (expected != null && !List.of().equals(expected)) {
                    tally.answers().incrementAndGet();
                }
            }
        }
    }

    /**
     * Sends one request of an editor.
     *
     * @param server the server
     * @param uri the document
     * @param request the kind of the request
     * @param offset the caret
     * @param cancellation the token of the request
     * @return the answer without identities of the server
     */
    @Nullable
    private static Object ask(@NotNull final XiniAnalysis server, @NotNull final String uri, final int request,
                              final int offset, @NotNull final Cancellation cancellation) {
        final Analysis analysis = server.analysis();
        final FileId file = Objects.requireNonNull(server.file(uri), uri);
        final FilePosition caret = new FilePosition(file, offset);
        return switch (request) {
            case 0 -> analysis.completion(caret, CompletionTrigger.invoked(), cancellation).items();
            case 1 -> analysis.hover(caret, cancellation);
            case 2 -> analysis.signatureHelp(caret, SignatureHelpTrigger.invoked(), cancellation);
            case 3 -> analysis.highlights(file, null, cancellation);
            default -> analysis.definition(caret, cancellation).stream().map(target -> analysis.path(target.file())
                    + " " + target.fullRange() + " " + target.focusRange()).toList();
        };
    }

    /**
     * Reads the model through a kept load and through a new one within one request.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Probe {

        /**
         * What the kept load answered last.
         */
        @NotNull
        private Map<String, Object> kept = Map.of();

        /**
         * What the new load answered last.
         */
        @NotNull
        private Map<String, Object> anew = Map.of();

        /**
         * The load of each root that the last request used.
         */
        @NotNull
        private final Map<String, LoadKey> loads = new LinkedHashMap<>();

        /**
         * Whether the last request went on with a load of an earlier one.
         */
        private boolean reused;

        /**
         * Creates the probe.
         */
        private Probe() {
            // the answers come with the requests
        }

        /**
         * Builds the features of a server whose request for marks is this probe.
         *
         * @return the features
         */
        @NotNull
        private LanguageFeatures features() {
            return XiniLanguageFeatures.builder(XiniParseOptions.defaults()).documentHighlights((context, _) -> {
                this.read(context);
                return List.of();
            }).build();
        }

        /**
         * Sends the request.
         *
         * @param server the server
         * @param uri the root
         */
        private void request(@NotNull final XiniAnalysis server, @NotNull final String uri) {
            final FileId file = Objects.requireNonNull(server.file(uri), uri);
            server.analysis().documentHighlights(new FilePosition(file, 0), Cancellation.none());
        }

        /**
         * Reads both loads.
         *
         * @param context the context of the request
         */
        private void read(@NotNull final FeatureContext context) {
            try (XiniEditorLoad load = XiniEditorLoad.openShared(context, context.path())) {
                final String root = context.path().value();
                // the identity of the key tells the states apart, because each state makes its own
                this.reused = this.loads.put(root, load.key()) == load.key();
                this.kept = answers(load);
            }
            this.anew = answers(XiniEditorLoad.open(context, context.path()));
        }

        /**
         * Reads what the editor features are built on.
         *
         * @param load the load
         * @return the answers by their question
         */
        @NotNull
        private static Map<String, Object> answers(@NotNull final XiniEditorLoad load) {
            final QueryEngine engine = load.evaluator();
            final LoadKey key = load.key();
            final Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("model reports", engine.accumulated(XiniModelQueries.MODEL_CHECK, key,
                    Accumulator.DIAGNOSTICS));
            answers.put("script reports", engine.accumulated(XiniScriptQueries.SCRIPT_CHECK, key,
                    Accumulator.DIAGNOSTICS));
            answers.put("graph", load.graph());
            answers.put("modules", engine.get(XiniModelQueries.MODULE_TABLE, key));
            answers.put("snapshot", engine.get(XiniModelQueries.SNAPSHOT, key));
            answers.put("types", engine.get(XiniScriptQueries.TYPE_TABLE, key));
            answers.put("scopes", engine.get(XiniScriptQueries.SCOPES, key));
            answers.put("dependencies", engine.get(XiniScriptQueries.KEY_DEPENDENCIES, key));
            answers.put("forms", engine.get(XiniScriptQueries.SCRIPT_FORMS, key));
            answers.put("effects", engine.get(XiniScriptQueries.SCRIPT_EFFECTS, key));
            final Set<XiniPath> paths = new LinkedHashSet<>();
            for (final XiniDocument document : load.graph().documents()) {
                final FileKey file = new FileKey(key, document.unit().resource());
                final FileEntries entries = engine.get(XiniModelQueries.FILE_ENTRIES, file);
                answers.put("entries " + file, entries);
                answers.put("header " + file, engine.get(XiniModelQueries.HEADER, file));
                answers.put("mode " + file, engine.get(XiniModelQueries.SCRIPT_MODE, file));
                answers.put("items " + file, engine.get(XiniScriptQueries.SCRIPT_ITEMS, file));
                answers.put("quantities " + file, engine.get(XiniModelQueries.QUANTITY_TYPES, file));
                paths.addAll(entries.chainPaths());
                for (final XiniPath path : entries.paths()) {
                    final KeyDefinition definition = new KeyDefinition(file, path);
                    answers.put("facts " + definition, engine.get(XiniScriptQueries.KEY_FACTS, definition));
                    answers.put("reads " + definition, engine.get(XiniScriptQueries.KEY_READS, definition));
                }
            }
            for (final XiniPath path : paths) {
                final KeyRef winner = new KeyRef(key, path);
                answers.put("chain " + path, engine.get(XiniModelQueries.DECLARATION_CHAIN, winner));
                answers.put("declared " + path, engine.get(XiniModelQueries.DECLARED_TYPE, winner));
                answers.put("type " + path, engine.get(XiniScriptQueries.KEY_TYPE, winner));
            }
            return answers;
        }
    }
}
