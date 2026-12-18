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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.state.SaveFiles;
import de.splatgames.aether.xini.internal.load.SourceSpec;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Finds loaded disk files that the configuration would not load any more because a link leads elsewhere.
 *
 * <p>A loaded file is identified by its real path. A symbolic link on the way to it can point to another file later.
 * The old file then still has the loaded content, so comparing contents finds nothing. The way is followed again
 * instead: from the path of the source to the root file, and through every include that leads to a file.
 *
 * <p>A file that is gone is not reported here; whoever compares the contents finds it missing.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadedRoutes {

    /**
     * Settings of the load.
     */
    @NotNull
    private final LoadSettings settings;

    /**
     * Files of the configuration.
     */
    @NotNull
    private final SaveFiles files;

    /**
     * Creates the routes of one configuration.
     *
     * @param settings settings of the load
     * @param files files of the configuration
     * @throws NullPointerException if an argument is {@code null}
     */
    LoadedRoutes(@NotNull final LoadSettings settings, @NotNull final SaveFiles files) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.files = Objects.requireNonNull(files, "files");
    }

    /**
     * Follows the ways to some files again.
     *
     * @param state published state
     * @param source source of the load, or null for a state without one
     * @param wanted loaded files
     * @return first file on one of the ways that another file took the place of, or null when there is none
     */
    @Nullable
    @Blocking
    ResourceId firstRetargeted(@NotNull final PublishedState state, @Nullable final SourceSpec source,
                               @NotNull final Collection<ResourceId> wanted) {
        final XiniSourceGraph graph = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load());
        final ResourceId root = state.snapshot().load().root();
        final Set<ResourceId> seen = new LinkedHashSet<>(wanted);
        final Deque<ResourceId> open = new ArrayDeque<>(seen);
        ResourceResolver resolver = null;
        while (!open.isEmpty()) {
            final ResourceId resource = open.remove();
            if (resource.equals(root) && this.isRootRetargeted(resource, source)) {
                return resource;
            }
            for (final IncludeEdgeInfo edge : graph.edges()) {
                if (!edge.isLoaded() || !resource.equals(edge.target())) {
                    continue;
                }
                if (resource.toPath() != null) {
                    resolver = resolver != null ? resolver
                            : LoadSession.includeFiles(this.settings, root.toPath(), Cancellation.NONE);
                    if (resolver != null && leadsElsewhere(resolver, edge, resource)) {
                        return resource;
                    }
                }
                if (seen.add(edge.includer())) {
                    open.add(edge.includer());
                }
            }
        }
        return null;
    }

    /**
     * Reports whether the path of a file source leads to another file now.
     *
     * @param root loaded root
     * @param source source of the load, or null
     * @return whether a load would open another file
     */
    @Blocking
    private boolean isRootRetargeted(@NotNull final ResourceId root, @Nullable final SourceSpec source) {
        final Path requested = source == null ? null : source.file();
        final Path loaded = root.toPath();
        if (requested == null || loaded == null) {
            return false;
        }
        try {
            return !this.files.realPath(requested.toAbsolutePath()).equals(loaded);
        } catch (final IOException missing) {
            return Files.exists(loaded);
        }
    }

    /**
     * Reports whether an include leads to another file now.
     *
     * @param resolver resolver that looks at the disk
     * @param edge include of the load
     * @param loaded file it led to
     * @return whether a load would open another file, or none although the loaded one still exists
     */
    @Blocking
    private static boolean leadsElsewhere(@NotNull final ResourceResolver resolver,
                                          @NotNull final IncludeEdgeInfo edge, @NotNull final ResourceId loaded) {
        final ResourceLookup lookup = resolver.resolve(edge.request(), edge.includer());
        if (lookup instanceof final ResourceLookup.Found found) {
            return !found.resource().equals(loaded);
        }
        final Path path = loaded.toPath();
        return path != null && Files.exists(path);
    }
}
