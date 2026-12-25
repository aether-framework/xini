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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.lsp.convert.DiskFileLoader;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * The context of a request that reads closed files as they are on disk now.
 *
 * <p>The host reads a closed file once and again when the editor tells it about a change. An editor that watches no
 * files, and one whose file lies outside of its project, never does. So every closed file that a load asks for is
 * read here once for each request, and its text on disk wins over the one of the host. The host is asked as well,
 * because it records what a request depends on.
 *
 * <p>Line ends and a byte order mark do not make a text another one. A file that cannot be read keeps the text of the
 * host. A missing file is only gone when its folder is still there, so an unreachable drive takes nothing away.
 *
 * <h2>Thread safety</h2>
 * Thread-safe within its request.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DiskContext implements FeatureContext {

    /**
     * The context of the host.
     */
    @NotNull
    private final FeatureContext host;

    /**
     * The files that the editor has open, whose texts it reports itself.
     */
    @NotNull
    private final Set<String> open;

    /**
     * What each file that was asked for has on disk, by its canonical name.
     */
    @NotNull
    private final Map<String, Found> found = new ConcurrentHashMap<>();

    /**
     * Reads the closed files.
     */
    @NotNull
    private final ResourceResolver resolver = new Disk();

    /**
     * Wraps the context of a request.
     *
     * @param host the context that the host made
     * @throws NullPointerException if {@code host} is {@code null}
     */
    DiskContext(@NotNull final FeatureContext host) {
        this.host = Objects.requireNonNull(host, "host");
        final Analysis analysis = host.analysis();
        this.open = analysis.openFiles().stream().map(file -> analysis.path(file).value())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Returns the files that the request has read so far and that the host has with another text.
     *
     * @return the texts on disk by the names of the files, empty for a file that is gone
     */
    @NotNull
    Map<String, Optional<String>> changes() {
        final Map<String, Optional<String>> changes = new TreeMap<>();
        this.found.forEach((name, file) -> {
            if (file.isChanged()) {
                changes.put(name, Optional.ofNullable(file.text()).map(SourceText::asString));
            }
        });
        return changes;
    }

    /**
     * Reads a closed file, once for the request.
     *
     * @param resource the file
     * @param known the text that the host has, or {@code null} when it has none
     * @return what the disk has
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Blocking
    @NotNull
    private Found read(@NotNull final ResourceId resource, @Nullable final SourceText known) {
        final String name = resource.canonical();
        final Found earlier = this.found.get(name);
        if (earlier != null) {
            return earlier;
        }
        final Path path = this.open.contains(name) ? null : resource.toPath();
        Found read = Found.SAME;
        if (path != null) {
            final LoadedFile disk = DiskFileLoader.strict().load(VfsPath.of(name), this.cancellation());
            if (disk == null) {
                final Path folder = path.getParent();
                read = known != null && Files.notExists(path) && folder != null && Files.isDirectory(folder)
                        ? new Found(true, null) : Found.SAME;
            } else if (disk.loadDiagnostics().stream().noneMatch(one -> one.severity() == Severity.ERROR)
                    && (known == null || !plain(disk.text()).equals(plain(known)))) {
                read = new Found(true, disk.text());
            }
        }
        final Found other = this.found.putIfAbsent(name, read);
        return other == null ? read : other;
    }

    /**
     * Returns a text without what a loader may leave out or replace.
     *
     * @param text the text
     * @return the text without a byte order mark and with one kind of line end
     */
    @NotNull
    private static String plain(@NotNull final SourceText text) {
        final String written = text.asString();
        final String unmarked = written.startsWith("\uFEFF") ? written.substring(1) : written;
        return unmarked.indexOf('\r') < 0 ? unmarked : unmarked.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Returns the analysis of the host, which has its own texts of closed files.
     *
     * @return the analysis
     */
    @NotNull
    @Override
    public Analysis analysis() {
        return this.host.analysis();
    }

    /**
     * Returns the document of the request.
     *
     * @return its file
     */
    @NotNull
    @Override
    public FileId file() {
        return this.host.file();
    }

    /**
     * Returns the path of the document.
     *
     * @return the path
     */
    @NotNull
    @Override
    public VfsPath path() {
        return this.host.path();
    }

    /**
     * Returns the text of the document in the editor.
     *
     * @return the text
     */
    @NotNull
    @Override
    public SourceText text() {
        return this.host.text();
    }

    /**
     * Returns the tree of the document.
     *
     * @return the parsed document
     */
    @NotNull
    @Override
    public ParsedFile syntax() {
        return this.host.syntax();
    }

    /**
     * Returns the unit of the document in the host.
     *
     * @return the unit
     */
    @NotNull
    @Override
    public SourceUnit unit() {
        return this.host.unit();
    }

    /**
     * Finds the file of a span of the host.
     *
     * @param span the span
     * @return the place, or {@code null} when the host has none
     */
    @Nullable
    @Override
    public FileRange locate(@NotNull final Span span) {
        return this.host.locate(span);
    }

    /**
     * Returns the token of the request.
     *
     * @return the token
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return this.host.cancellation();
    }

    /**
     * Returns the resolver that reads closed files from the disk.
     *
     * @return the resolver
     */
    @NotNull
    @Override
    public ResourceResolver resolver() {
        return this.resolver;
    }

    /**
     * Returns the settings of the workspace.
     *
     * @return the settings
     */
    @NotNull
    @Override
    public IdeSettings settings() {
        return this.host.settings();
    }

    /**
     * Asks the host, whose answer rests on its own texts of closed files.
     *
     * @param <K> the type of the key
     * @param <V> the type of the answer
     * @param query the query
     * @param key the key
     * @return the answer
     */
    @NotNull
    @Override
    public <K, V> V query(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        return this.host.query(query, key);
    }

    /**
     * What the disk has for a file.
     *
     * @param isChanged whether that differs from what the host has
     * @param text the changed text, or {@code null} for a file that is gone or did not change
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Found(boolean isChanged, @Nullable SourceText text) {

        /**
         * A file that the host has as it is, and one that is not read.
         */
        @NotNull
        private static final Found SAME = new Found(false, null);
    }

    /**
     * Answers like the host, but for closed files that changed.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private final class Disk implements ResourceResolver {

        /**
         * Creates the resolver.
         */
        private Disk() {
        }

        /**
         * Resolves a path like the host, but finds a file that is new and misses one that is gone.
         *
         * @param request the requested path
         * @param base the including file, or {@code null} for a root
         * @return the answer
         */
        @Blocking
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            final ResourceResolver known = DiskContext.this.host.resolver();
            final ResourceLookup answer = known.resolve(request, base);
            if (answer instanceof final ResourceLookup.Found file) {
                final Found read = DiskContext.this.read(file.resource(), known.load(
                        file.resource(), DiskContext.this.cancellation()) instanceof final LoadResult.Loaded loaded
                        ? loaded.text() : null);
                return read.isChanged() && read.text() == null
                        ? new ResourceLookup.NotFound(List.of(file.resource().canonical())) : answer;
            }
            if (answer instanceof final ResourceLookup.NotFound missing) {
                for (final String tried : missing.tried()) {
                    final ResourceId resource = ResourceId.parse(tried);
                    if (DiskContext.this.read(resource, null).text() != null) {
                        return new ResourceLookup.Found(resource);
                    }
                }
            }
            return answer;
        }

        /**
         * Reads a file like the host, or from the disk when it changed there.
         *
         * @param resource the file
         * @param cancellation the token of the read
         * @return the text or the failure
         */
        @Blocking
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            final LoadResult answer = DiskContext.this.host.resolver().load(resource, cancellation);
            final Found read = DiskContext.this.read(resource,
                    answer instanceof final LoadResult.Loaded loaded ? loaded.text() : null);
            if (!read.isChanged()) {
                return answer;
            }
            final SourceText text = read.text();
            return text == null ? new LoadResult.Failed(new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1,
                    "no such file"), null) : new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
        }
    }
}
