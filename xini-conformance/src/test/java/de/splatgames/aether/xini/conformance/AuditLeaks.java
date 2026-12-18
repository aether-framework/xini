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

import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Proves that no audit of a case with a secret shows the secret marker.
 *
 * <p>Each case whose sources or host profile carry the marker is audited twice: once through the {@code audit}
 * snapshot of the conformance load, with the host grants of the case, and once through the public audit of the facade
 * under the {@code allow} policy with the host symbols of the case, whose every row and text form the secret-view
 * oracle searches. The snapshot is searched whether or not the case commits it, so a case that does not ask for an
 * audit is covered as well.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditLeaks {

    /**
     * Secret marker written into the sources of the script and escape cases.
     */
    static final String MARKER = "HUSH";

    /**
     * Upper bound of files visited below one root.
     */
    private static final int MAX_FILES = 100_000;

    /**
     * Prevents instantiation of the helper.
     */
    private AuditLeaks() {
    }

    /**
     * Audits every case below a root that carries the marker and lists what reveals it.
     *
     * <p>A directory with a manifest is one case; a corpus file holds one case per block, loaded with the corpus host.
     *  The cases are read with the parser of the corpus runner.
     *
     * @param root directory searched recursively
     * @return number of audited cases and the leaks found
     * @throws IOException if a file cannot be read
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static Result below(@NotNull final Path root) throws IOException {
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(Objects.requireNonNull(root, "root"))) {
            files = walk.filter(Files::isRegularFile).limit(MAX_FILES).sorted().toList();
        }
        int audited = 0;
        final List<String> leaks = new ArrayList<>();
        for (final Path file : files) {
            final String name = root.relativize(file).toString().replace('\\', '/');
            if (file.getFileName().toString().equals(ConformanceLayout.MANIFEST)) {
                final Path directory = file.getParent();
                final String caseName = root.relativize(directory).toString().replace('\\', '/');
                final CaseManifest manifest = CaseManifest.parse(CaseDirectories.readManifest(file, caseName),
                        caseName);
                final ConformanceCase subject = new ConformanceCase(caseName, directory, manifest);
                final Map<String, byte[]> sources = new LinkedHashMap<>();
                boolean marked = read(file).contains(MARKER);
                for (final String source : subject.files()) {
                    final byte[] bytes = subject.bytes(source);
                    sources.put(source, bytes);
                    marked |= new String(bytes, StandardCharsets.UTF_8).contains(MARKER);
                }
                if (marked) {
                    audited++;
                    leaks.addAll(leaks(caseName, sources, manifest.root(), manifest.profile(), manifest.host()));
                }
            } else if (name.endsWith(ConformanceLayout.CORPUS_SUFFIX)) {
                final List<String> inputs = inputs(file);
                for (int index = 0; index < inputs.size(); index++) {
                    final String input = inputs.get(index);
                    if (input.contains(MARKER)) {
                        audited++;
                        final Map<String, byte[]> sources = new LinkedHashMap<>();
                        sources.put(ScriptLoad.CORPUS_FILE, input.getBytes(StandardCharsets.UTF_8));
                        leaks.addAll(leaks(name + '#' + index, sources,
                                ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST));
                    }
                }
            }
        }
        return new Result(audited, List.copyOf(leaks));
    }

    /**
     * Audits one case both ways and lists what reveals the marker.
     *
     * @param name case name for the findings
     * @param files content files by relative name
     * @param root name of the root file
     * @param profile INI loader profile
     * @param host host profile of the case
     * @return findings, empty when neither audit shows the marker
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static List<String> leaks(@NotNull final String name,
                              @NotNull final Map<String, byte[]> files,
                              @NotNull final String root,
                              @NotNull final XiniProfile profile,
                              @NotNull final CaseHost host) {
        final List<String> findings = new ArrayList<>();
        final String snapshot = AuditSnapshots.audit(ScriptLoad.of(files, root, profile, host));
        if (snapshot.contains(MARKER)) {
            findings.add(name + ": the audit snapshot shows the marker");
        }
        final XiniAudit audit = facade(profile, host).audit(XiniSource.memory(memory(files), root));
        if (audit.files().isEmpty()) {
            findings.add(name + ": the facade audit lists no file, so its rows prove nothing");
        }
        for (final String leak : SecretViews.leaksOfAudit(MARKER, audit)) {
            findings.add(name + ": " + leak);
        }
        return findings;
    }

    /**
     * Builds the facade loader of a case: the {@code allow} policy, its profile and its host symbols.
     *
     * @param profile INI loader profile
     * @param host host profile of the case
     * @return loader that audits under the most permissive policy
     */
    @NotNull
    private static XiniLoader facade(@NotNull final XiniProfile profile, @NotNull final CaseHost host) {
        XiniLoader.Builder builder = Xini.loader().scripts(ScriptMode.ALLOW).profile(profile);
        for (final Map.Entry<String, SymbolValue> symbol : host.symbols().entrySet()) {
            final SymbolValue.Constant value = (SymbolValue.Constant) symbol.getValue();
            builder = switch (value.type()) {
                case BOOL -> builder.define(symbol.getKey(), value.booleanValue());
                case LONG -> builder.define(symbol.getKey(), value.longValue());
                case STRING -> builder.define(symbol.getKey(), value.stringValue());
            };
        }
        return builder.build();
    }

    /**
     * Copies content files into the facade's memory files.
     *
     * @param files content files by relative name
     * @return memory files with the same bytes
     */
    @NotNull
    private static XiniMemoryFiles memory(@NotNull final Map<String, byte[]> files) {
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            memory.putBytes(file.getKey(), file.getValue());
        }
        return memory;
    }

    /**
     * Reads a UTF-8 case file as it is.
     *
     * @param file case file
     * @return decoded text
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * Reads the inputs of the cases of one corpus file with the parser of the corpus runner, so that the cases it
     * skips and the line ends it normalises are the ones the group runs.
     *
     * @param file corpus file
     * @return the input of each case, in file order
     */
    @NotNull
    static List<String> inputs(@NotNull final Path file) {
        final List<String> result = new ArrayList<>();
        final TestGroup group = Corpus.of(file).expected(input -> {
            throw new Collected(input);
        }).errorPredicate(input -> false).toTests();
        for (final TestNode node : group.children()) {
            if (!(node instanceof final TestCase test)) {
                continue;
            }
            try {
                test.body().run();
            } catch (final Collected collected) {
                result.add(collected.input());
            } catch (final Throwable failure) {
                throw new IllegalStateException("corpus case " + test.name() + " could not be read", failure);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Carries the input of a corpus case out of the snapshot function of the corpus runner.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Collected extends RuntimeException {

        /**
         * Serial version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Input of the case.
         */
        private final String input;

        /**
         * Creates the carrier.
         *
         * @param input input of the case
         */
        Collected(@NotNull final String input) {
            super("collected", null, false, false);
            this.input = input;
        }

        /**
         * Returns the input of the case.
         *
         * @return the input
         */
        @NotNull
        String input() {
            return this.input;
        }
    }

    /**
     * Outcome of a search below one root.
     *
     * @param audited number of cases that carry the marker and were audited
     * @param leaks findings, empty when no audit shows the marker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(int audited, @NotNull @Unmodifiable List<String> leaks) {
    }
}
